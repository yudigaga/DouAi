package com.douai.module.feature;

import android.content.Context;
import android.os.Handler;
import android.os.Looper;
import android.view.Choreographer;
import com.douai.module.config.AiModelSettings;
import com.douai.module.config.CommentAiSettings;
import com.douai.module.config.LocalOptions;
import com.douai.module.config.ConfigurationApplyAction;
import com.douai.module.diagnostics.DouAiLog;
import com.douai.module.scan.HostAdaptation;
import io.github.libxposed.api.XposedInterface;
import org.json.JSONObject;
import java.lang.ref.WeakReference;
import java.lang.reflect.Constructor;
import java.lang.reflect.Field;
import java.lang.reflect.Method;
import java.util.ArrayList;
import java.util.ArrayDeque;
import java.util.Collections;
import java.util.HashSet;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.UUID;
import java.util.WeakHashMap;
import java.util.concurrent.ArrayBlockingQueue;
import java.util.concurrent.CancellationException;
import java.util.concurrent.Future;
import java.util.concurrent.ThreadPoolExecutor;
import java.util.concurrent.TimeUnit;
import java.util.concurrent.atomic.AtomicLong;
import java.util.function.Consumer;
import java.util.function.Supplier;

/** Opt-in interception of the native comment analysis scene. */
public final class CommentAiAnalysisHook implements AutoCloseable {
    private static final String SCENE = "comment_ai_analysis";
    private final Context applicationContext;
    private final Bindings host;
    private final BehaviorHookGroup hooks;
    private final Supplier<AiModelSettings> modelSettings;
    private final DouyinSearch search;
    private final Consumer<String> log;
    private final Handler main = new Handler(Looper.getMainLooper());
    private final RetainedConfigurationAction.Owner configurationActions = new RetainedConfigurationAction.Owner();
    private final Map<Object, Conversation> conversations = new WeakHashMap<>();
    private final ArrayDeque<ConfigurationCancellation> configurationCancellations = new ArrayDeque<>();
    private boolean configurationPrefetchPending;
    private final AtomicLong optionsEpoch = new AtomicLong();
    private final ThreadPoolExecutor worker = new ThreadPoolExecutor(1, 2, 30, TimeUnit.SECONDS,
            new ArrayBlockingQueue<>(4), task -> {
                Thread thread = new Thread(task, "DouAi-comment-ai"); thread.setDaemon(true); return thread;
            });
    private volatile LocalOptions options;
    private volatile boolean closed;
    private AutoCloseable accountListener;
    private CommentAiSuggestionRows suggestionRows;
    private HostCommentAiVideos videoCards;
    private HostCommentAiPaging videoPaging;

    private CommentAiAnalysisHook(Context context, Bindings host, LocalOptions options,
            Supplier<AiModelSettings> modelSettings, DouyinSearch search, Consumer<String> log) {
        Context application = context.getApplicationContext();
        this.applicationContext = application == null ? context : application;
        this.host = host;
        this.options = options;
        this.modelSettings = modelSettings;
        this.search = search;
        this.log = log == null ? ignored -> { } : log;
        hooks = new BehaviorHookGroup("comment_ai", this.log);
    }

    public static CommentAiAnalysisHook install(XposedInterface framework, ClassLoader loader,
            Context context, LocalOptions options, Supplier<AiModelSettings> modelSettings,
            DouyinSearch search, Consumer<String> log) throws Exception {
        if (framework == null || loader == null || context == null || modelSettings == null) {
            throw new IllegalArgumentException("Comment AI requires host bindings and model settings");
        }
        // PackageManager's display version can already be intercepted by VersionInfoHook.
        if (!supportsHost(context.getPackageName(), HostAdaptation.currentProfile())) {
            throw new IllegalStateException("Unsupported comment AI host");
        }
        CommentAiAnalysisHook feature = new CommentAiAnalysisHook(context,
                new Bindings(loader, HostAdaptation.currentProfile() == HostAdaptation.PROFILE_417), options,
                modelSettings, search, log);
        try {
            feature.accountListener = NativeFollowLists.listen(feature::forgetPreviousAccounts);
            feature.hooks.add(framework, feature.host.request, feature::request);
            // Both 41.7 entry points already create the native composer with their original callbacks.
            if (feature.host.entry != null) feature.hooks.add(framework, feature.host.entry.create, feature::nativeEntry);
            feature.hooks.add(framework, feature.host.prefetch, chain -> {
                if (feature.readySettings() != null && feature.host.canOwnPrefetch(chain.getArgs().get(1))
                        && feature.nativeSchemaReady()) return null;
                return chain.proceed();
            });
            feature.hooks.add(framework, feature.host.cancel, chain -> {
                feature.cancelManager(chain.getThisObject(), false, false);
                return chain.proceed();
            });
            feature.hooks.add(framework, feature.host.reset, chain -> {
                feature.cancelManager(chain.getThisObject(), true, false);
                return chain.proceed();
            });
            feature.hooks.add(framework, feature.host.pageChanged, chain -> {
                if (Boolean.TRUE.equals(chain.getArgs().get(1))) feature.closePanel(chain.getThisObject(), true, null);
                else if (feature.host.panel != null && chain.getArgs().get(0) != null)
                    feature.closePanel(chain.getThisObject(), true, chain.getArgs().get(0));
                return chain.proceed();
            });
            feature.hooks.add(framework, feature.host.visible, chain -> {
                if (Boolean.FALSE.equals(chain.getArgs().get(0))) feature.closePanel(chain.getThisObject(), false, null);
                return chain.proceed();
            });
            for (Method method : new Method[]{feature.host.dismiss, feature.host.destroy}) {
                feature.hooks.add(framework, method, chain -> {
                    feature.closePanel(chain.getThisObject(), true, null);
                    return chain.proceed();
                });
            }
            try {
                CommentAiSuggestionRows rows = new CommentAiSuggestionRows(loader);
                feature.hooks.add(framework, rows.bind, chain -> {
                    Object result = chain.proceed();
                    try { rows.bind(chain.getThisObject(), chain.getArgs().get(0)); }
                    catch (Exception failure) {
                        feature.safeLog("comment_ai_followup_bind_failed; error=" + failure.getClass().getSimpleName());
                    }
                    return result;
                });
                feature.suggestionRows = rows;
            } catch (Exception unavailable) {
                feature.safeLog("comment_ai_followups_unavailable; error=" + unavailable.getClass().getSimpleName());
            }
            try { feature.videoCards = HostCommentAiVideos.create(loader); }
            catch (Exception unavailable) {
                feature.safeLog("comment_ai_video_cards_unavailable; error=" + unavailable.getClass().getSimpleName());
            }
            try {
                HostCommentAiPaging paging = HostCommentAiPaging.create(loader);
                feature.hooks.add(framework, paging.stateChanged, chain -> {
                    paging.scrollStateChanged(chain.getThisObject(), ((Number) chain.getArgs().get(0)).intValue());
                    return chain.proceed();
                });
                feature.hooks.add(framework, paging.scrolled, chain -> {
                    try { paging.scrolled(chain.getThisObject(), ((Number) chain.getArgs().get(1)).intValue()); }
                    catch (Exception failure) { feature.safeLog("comment_ai_paging_scroll_failed; error=" + failure.getClass().getSimpleName()); }
                    return chain.proceed();
                });
                feature.hooks.add(framework, paging.automaticLoad, chain -> {
                    try { if (paging.ownsAutomaticLoader(chain.getThisObject())) return null; }
                    catch (ReflectiveOperationException | RuntimeException failure) {
                        feature.safeLog("comment_ai_paging_owner_unavailable; error=" + failure.getClass().getSimpleName());
                    }
                    return chain.proceed();
                });
                feature.hooks.add(framework, paging.touch, chain -> {
                    try { paging.touched(chain.getThisObject(), (android.view.MotionEvent) chain.getArgs().get(0)); }
                    catch (Exception failure) { feature.safeLog("comment_ai_paging_touch_failed; error=" + failure.getClass().getSimpleName()); }
                    return chain.proceed();
                });
                feature.videoPaging = paging;
            } catch (Exception unavailable) {
                feature.safeLog("comment_ai_paging_unavailable; error=" + unavailable.getClass().getSimpleName());
            }
            feature.cancelLegacyPrefetch();
            return feature;
        } catch (Throwable failure) {
            feature.close();
            if (failure instanceof Exception) throw (Exception) failure;
            throw failure;
        }
    }

    static boolean shouldTakeover(LocalOptions options, boolean modelReady, String scene) {
        return options != null && options.enabled(CommentAiSettings.TAKEOVER) && modelReady && SCENE.equals(scene);
    }

    public static boolean supportsHost(String packageName, HostAdaptation.Profile profile) {
        return HostAdaptation.TARGET_PACKAGE.equals(packageName)
                && (profile == HostAdaptation.PROFILE_410 && profile.updateVersionCode == 41009900L
                || profile == HostAdaptation.PROFILE_417 && profile.updateVersionCode == 41709900L);
    }

    public void setOptions(LocalOptions next) {
        LocalOptions previous = options;
        boolean changed = configurationChanged(previous, next);
        if (changed) optionsEpoch.incrementAndGet();
        options = next;
        if (changed) {
            onMain(() -> {
                cancelAll(true, true);
                cancelLegacyPrefetch();
            });
        }
    }

    private static boolean configurationChanged(LocalOptions previous, LocalOptions next) {
        return previous == null || next == null
                || previous.enabled(CommentAiSettings.TAKEOVER) != next.enabled(CommentAiSettings.TAKEOVER)
                || previous.enabled(CommentAiSettings.SEARCH) != next.enabled(CommentAiSettings.SEARCH)
                || !previous.text(CommentAiSettings.PROMPT, "").equals(next.text(CommentAiSettings.PROMPT, ""))
                || !previous.text(AiModelSettings.KEY, "").equals(next.text(AiModelSettings.KEY, ""))
                || !previous.text(CommentAiSettings.MODEL_ID, "").equals(next.text(CommentAiSettings.MODEL_ID, ""));
    }

    public ConfigurationApplyAction prepareOptions(LocalOptions next) {
        return new RetainedConfigurationAction(main, () -> !closed, configurationActions) {
            private boolean accepted;
            @Override void advance(Attempt attempt) {
                if (!accepted) {
                    attempt.check();
                    if (configurationChanged(options, next)) {
                        configurationPrefetchPending = true;
                        synchronized (conversations) {
                            for (Conversation owner : conversations.values()) configurationCancellations.addLast(new ConfigurationCancellation(owner, owner.round));
                            conversations.clear();
                        }
                        optionsEpoch.incrementAndGet();
                    }
                    options = next;
                    accepted = true;
                }
                drainConfigurationCancellations(attempt::check, false);
                if (configurationPrefetchPending) {
                    attempt.check();
                    cancelLegacyPrefetch();
                    configurationPrefetchPending = false;
                }
                attempt.success();
            }
        };
    }

    private void drainConfigurationCancellations(Runnable current, boolean closing) {
        while (!configurationCancellations.isEmpty()) {
            ConfigurationCancellation tail = configurationCancellations.peekFirst();
            try { resumeConfigurationCancellation(tail, current); }
            catch (ConfigurationApplyAction.PermanentFailure failure) {
                if (!closing) throw failure;
                safeLog("comment_ai_configuration_cleanup_unknown; replay=false");
            }
            configurationCancellations.removeFirst();
        }
    }

    private void resumeConfigurationCancellation(ConfigurationCancellation tail, Runnable current) {
        if (tail.failure != null) throw tail.failure;
        if (!tail.detached) {
            configurationOnce(tail, current, () -> { tail.owner.generation.incrementAndGet(); tail.owner.round = null; });
            tail.detached = true;
        }
        Session session = tail.session;
        if (session != null) {
            if (!tail.invalidated) {
                configurationOnce(tail, current, () -> invalidateConfigurationSession(session));
                tail.invalidated = true;
            }
            if (!tail.pagingClosed) {
                // The handle sets its own closed guard before cleanup; a thrown tail cannot be replayed.
                configurationOnce(tail, current, () -> { if (session.paging != null) { session.paging.close(); session.paging = null; } });
                tail.pagingClosed = true;
            }
            if (!tail.suggestionsClosed) {
                configurationOnce(tail, current, () -> { if (session.suggestions != null) { session.suggestions.close(); session.suggestions = null; } });
                tail.suggestionsClosed = true;
            }
            if (!tail.finished) {
                configurationOnce(tail, current, () -> finishConfigurationCancellation(session));
                tail.finished = true;
            }
        }
        if (!tail.historyCleared) {
            configurationOnce(tail, current, tail.owner.client::clearHistory);
            tail.historyCleared = true;
        }
    }

    private void configurationOnce(ConfigurationCancellation tail, Runnable current, Runnable mutation) {
        current.run();
        try { mutation.run(); }
        catch (Throwable failure) {
            tail.failure = new ConfigurationApplyAction.PermanentFailure("Configuration cancellation has an unknown effect", failure);
            throw tail.failure;
        }
    }

    private static final class ConfigurationCancellation {
        final Conversation owner;
        final Session session;
        boolean detached, invalidated, pagingClosed, suggestionsClosed, finished, historyCleared;
        ConfigurationApplyAction.PermanentFailure failure;
        ConfigurationCancellation(Conversation owner, Session session) {
            this.owner = owner;
            this.session = session;
            invalidated = finished = session != null && session.cancelled;
        }
    }

    private void invalidateConfigurationSession(Session session) {
        synchronized (session) {
            if (session.cancelled) return;
            session.cancelled = true;
        }
        session.cancelStream();
        session.media.cancel();
        session.owner.client.cancelCurrentRequest();
        session.textFallbackClient.cancelCurrentRequest();
        session.recommendationClient.cancelCurrentRequest();
        session.pages.close();
        DouyinSearch.Request searchOperation, pageOperation;
        synchronized (session) {
            searchOperation = session.recommendationSearch; pageOperation = session.pageSearch;
            session.recommendationSearch = null; session.pageSearch = null;
            session.recommendationWorks.clear(); session.pendingVideos.clear(); session.videoIds.clear();
        }
        if (searchOperation != null) try { searchOperation.cancel(); } catch (RuntimeException ignored) { }
        if (pageOperation != null) try { pageOperation.cancel(); } catch (RuntimeException ignored) { }
    }

    private void finishConfigurationCancellation(Session session) {
        Future<?> work = session.work;
        if (work != null) work.cancel(true);
        Future<?> pageWork = session.pageWork;
        if (pageWork != null) pageWork.cancel(true);
        if (!session.finished) {
            Object manager = session.manager.get();
            if (manager != null) try {
                host.cancelRound(manager, session);
            } catch (Exception ignored) { safeLog("comment_ai_cancel_dispatch_failed"); }
            safeLog("comment_ai_model_cancelled; notify_host=true");
        }
    }

    public boolean isActive() { return !closed && hooks.isActive(); }

    @Override public void close() {
        if (closed) return;
        closed = true;
        configurationActions.cancel();
        if (accountListener != null) try { accountListener.close(); }
        catch (Exception failure) { safeLog("comment_ai_account_listener_close_failed; error=" + failure.getClass().getSimpleName()); }
        hooks.close();
        cancelAll(true, true);
        onMain(() -> {
            configurationPrefetchPending = false;
            drainConfigurationCancellations(() -> { }, true);
            if (suggestionRows != null) suggestionRows.close();
            if (videoPaging != null) videoPaging.close();
        });
        worker.shutdownNow();
    }

    private AiModelSettings readySettings() {
        LocalOptions current = options;
        if (closed || current == null || !current.enabled(CommentAiSettings.TAKEOVER)) return null;
        try {
            AiModelSettings settings = modelSettings.get();
            if (settings == null) return null;
            settings.selected();
            return settings;
        } catch (RuntimeException unavailable) { return null; }
    }

    private boolean nativeSchemaReady() {
        try { return host.validateNativeSchema(); }
        catch (Exception | LinkageError failure) {
            safeLog("comment_ai_native_schema_unavailable; native_path_preserved=true; stage="
                    + host.nativeSchemaStage + "; error=" + failure.getClass().getSimpleName());
            return false;
        }
    }

    private Object nativeEntry(XposedInterface.Chain chain) throws Throwable {
        if (readySettings() == null || !nativeSchemaReady() || Looper.myLooper() != Looper.getMainLooper()) {
            return chain.proceed();
        }
        try {
            Object entry = host.entry.create(chain.getArgs().get(0), (String) chain.getArgs().get(1));
            safeLog("comment_ai_native_entry_selected; schema_verified=true");
            return entry;
        } catch (Exception failure) {
            safeLog("comment_ai_native_entry_unavailable; native_path_preserved=true; error=" + failure.getClass().getSimpleName());
            return chain.proceed();
        }
    }

    private Object request(XposedInterface.Chain chain) throws Throwable {
        long requestedAt = System.nanoTime();
        Object manager = chain.getThisObject();
        long requestEpoch = optionsEpoch.get();
        AiModelSettings settings = readySettings();
        if (!shouldTakeover(options, settings != null, host.scene(manager))) {
            String reason = options == null || !options.enabled(CommentAiSettings.TAKEOVER) ? "disabled"
                    : settings == null ? "model_unavailable" : "scene_mismatch";
            safeLog("comment_ai_request_declined; reason=" + reason + "; native_path_preserved=true");
            return chain.proceed();
        }
        if (!nativeSchemaReady()) {
            safeLog("comment_ai_request_declined; reason=native_schema_unavailable; native_path_preserved=true");
            return chain.proceed();
        }
        if (Looper.myLooper() != Looper.getMainLooper()) {
            safeLog("comment_ai_request_declined; reason=off_main_thread; native_path_preserved=true");
            return chain.proceed();
        }
        if (requestEpoch != optionsEpoch.get()) {
            safeLog("comment_ai_request_declined; reason=configuration_changed; native_path_preserved=true");
            return chain.proceed();
        }
        Object parameter = chain.getArgs().get(0);
        Object aweme;
        String source, query;
        try {
            aweme = host.aweme(manager);
            source = text(field(aweme, "aid"));
            query = text(host.query.get(parameter));
            if (host.v2 != null) query = host.v2.question(parameter, query);
        } catch (ReflectiveOperationException | RuntimeException | LinkageError unavailable) {
            safeLog("comment_ai_request_declined; reason=native_input_unavailable; native_path_preserved=true");
            return chain.proceed();
        }
        if (source.isEmpty() || query == null) {
            safeLog("comment_ai_request_declined; reason=native_input; native_path_preserved=true");
            return chain.proceed();
        }
        if (requestEpoch != optionsEpoch.get() || readySettings() == null) {
            safeLog("comment_ai_request_declined; reason=configuration_changed; native_path_preserved=true");
            return chain.proceed();
        }
        if (query.trim().isEmpty()) query = "总结这条内容";
        Session session = null;
        boolean hostSessionClaimed = false;
        String claimedConversationId = "";
        int claimedRank = -1;
        try {
            String selectedModel = settings.selected().id;
            cancelManager(manager, false, false);
            if (host.panel != null) host.panel.cancelPrefetch.invoke(null, source);
            else cancelLegacyPrefetch();
            host.initialize(manager, parameter);
            hostSessionClaimed = true;
            if (host.panel != null) host.panel.prepareRound(manager, host.context.get(manager));
            // Host initialization assigns the current follow-up/retry rank.
            int rank = host.rank.getInt(parameter);
            claimedRank = rank;
            if (rank < 1) throw new IllegalStateException("Host did not initialize a positive conversation rank");
            Object ledger = host.ledger.get(manager);
            Object conversationState = host.currentConversation.get(ledger);
            claimedConversationId = text(host.conversationId.get(conversationState));
            if (host.v2 != null && !claimedConversationId.equals(host.v2.requestId(parameter))) {
                throw new IllegalStateException("Conversation does not own the initialized request");
            }
            if (requestEpoch != optionsEpoch.get()) {
                if (!claimedConversationId.isEmpty()) {
                    host.dispatch(manager, parameter, host.cancelEvent.newInstance(claimedConversationId, rank));
                } else host.cancelOfficial.invoke(manager);
                return null;
            }
            if (host.v2 == null) host.cancelOfficial.invoke(manager);
            if (claimedConversationId.isEmpty()) throw new IllegalStateException("Host did not initialize a conversation id");
            NativeFollowLists.currentAccountUid();
            FollowListSnapshot.State account = FollowListSnapshot.current();
            Conversation owner;
            synchronized (conversations) {
                owner = conversations.get(manager);
                if (owner == null || !owner.matches(source, selectedModel, claimedConversationId, account)) {
                    if (owner != null) owner.client.clearHistory();
                    owner = new Conversation(source, selectedModel, claimedConversationId, account);
                    conversations.put(manager, owner);
                }
            }
            session = new Session(manager, owner, owner.generation.incrementAndGet(),
                    new CommentAiNativeStream(claimedConversationId, rank, query, "douai_comment_" + UUID.randomUUID()),
                    claimedConversationId, rank, requestEpoch, requestedAt);
            session.parameter = new WeakReference<>(parameter);
            session.analytics = com.douai.module.analytics.LocalAnalytics.get(applicationContext).beginOperation(source, "ai");
            owner.round = session;
            host.startRound(manager, parameter, claimedConversationId, rank);
            if (!current(session)) {
                cancelSession(session, true);
                safeLog("comment_ai_round_changed; generation_started=false");
                return null;
            }
            host.frame(manager, session, session.stream.firstFrame());
            if (!current(session)) return null;
            safeLog("comment_ai_first_frame_dispatched; native_render_result=unconfirmed");
            String document = CommentAiAnalysisSource.document(aweme);
            CommentAiAnalysisMedia.Source media = CommentAiAnalysisMedia.capture(aweme);
            String prompt = query;
            String instructions = options.text(CommentAiSettings.PROMPT, "");
            boolean useSearch = options != null && options.enabled(CommentAiSettings.SEARCH);
            Session activeSession = session;
            Choreographer frames = Choreographer.getInstance();
            activeSession.updates = new CommentAiTextUpdates(main::post,
                    action -> frames.postFrameCallback(ignored -> action.run()),
                    (text, complete) -> publish(activeSession, text, complete));
            try {
                activeSession.work = worker.submit(() -> generate(activeSession, settings, prompt, instructions, document, media, useSearch));
            } catch (RuntimeException rejected) {
                fail(activeSession, rejected);
            }
            safeLog("comment_ai_model_started; original_ai_request_suppressed=true; source_context=preparing_media");
            return null;
        } catch (Exception failure) {
            if (!hostSessionClaimed) {
                cancelManager(manager, false, false);
                safeLog("comment_ai_preflight_failed; native_path_preserved=true; error=" + failure.getClass().getSimpleName());
                return chain.proceed();
            }
            if (session != null) fail(session, failure);
            else {
                cancelManager(manager, false, false);
                try {
                    if (claimedConversationId.isEmpty()) host.cancelOfficial.invoke(manager);
                else host.dispatch(manager, parameter, host.cancelEvent.newInstance(claimedConversationId, claimedRank));
                } catch (Exception cleanupFailure) { safeLog("comment_ai_claim_cleanup_failed"); }
            }
            safeLog("comment_ai_start_failed_after_host_claim; native_fallback=false; error=" + failure.getClass().getSimpleName());
            return null;
        }
    }

    private void generate(Session session, AiModelSettings settings, String prompt, String instructions, String document,
            CommentAiAnalysisMedia.Source source, boolean useSearch) {
        try {
            ensureGenerating(session);
            CommentAiAnalysisMedia.Read read = new CommentAiAnalysisMedia.Read();
            CommentAiAnalysisMedia.Result media = CommentAiAnalysisMedia.load(applicationContext, source, session.media,
                    session.owner.client.commentFrames(), read);
            NativeFollowLists.currentAccountUid();
            ensureGenerating(session);
            safeLog("comment_ai_source_loaded; kind=" + media.kind + "; images=" + media.images.size()
                    + "; video_downloads=" + read.downloads + "; video_extractions=" + read.extractions
                    + "; frames_reused=" + read.reused + "; failure=" + media.failure + "; audio=false; full_comments=false");
            Consumer<String> partials = partial -> {
                if (!session.modelTextSeen && partial != null && !partial.isEmpty()) {
                    NativeFollowLists.currentAccountUid();
                    ensureGenerating(session);
                    session.modelTextSeen = true;
                }
                session.updates.partial(partial);
            };
            String conversation = "comment_ai:" + session.owner.source;
            DouyinSearch observedSearch = useSearch && search != null ? observeSearch(session) : null;
            ChatCompletionClient.CommentAnswer answer;
            // A cancelled older worker must not acquire the client later and start another request.
            synchronized (session.owner.client) {
                ensureGenerating(session);
                try {
                    answer = session.owner.client.replyCommentAnalysis(conversation, session.rank, prompt, document, media,
                        session.owner.canRetainFrames && !read.reused, settings, instructions, observedSearch, partials, () -> {
                                NativeFollowLists.currentAccountUid();
                                ensureGenerating(session);
                            });
                } catch (Exception failure) {
                    ensureGenerating(session);
                    if (!canRetryTextOnly(failure, !media.images.isEmpty(), session.modelTextSeen)) throw failure;
                    int status = ((ChatCompletionClient.ReplyFailure) failure).httpStatus();
                    safeLog("comment_ai_text_fallback; http_status=" + status + "; image_support=unconfirmed");
                    // A fresh client prevents earlier turns' images from re-entering this text-only retry.
                    String fallback = session.textFallbackClient.replyWithSearch(conversation, prompt, Collections.emptyList(),
                        settings, instructions, false, document + "\n本次带画面的请求未被模型服务接受（HTTP " + status
                            + "），现仅依据当前作品文字资料独立重试，未提供作品画面或此前对话。不能声称已看过画面。"
                            + "仅当问题需要画面时，简短说明可改用支持图片输入的模型和接口。",
                            observedSearch, partials);
                    NativeFollowLists.currentAccountUid();
                    synchronized (session) {
                        ensureGenerating(session);
                        answer = session.owner.client.commentTextFallback(conversation, session.rank, prompt, fallback, settings);
                    }
                }
            }
            synchronized (session) {
                ensureGenerating(session);
                session.acceptHistory = answer.accept();
            }
            session.updates.finish(answer.text());
            generateRecommendations(session, settings, prompt, document, answer.text(), useSearch);
        } catch (CancellationException cancelled) {
            onMain(() -> cancelSession(session, false));
        } catch (Exception failure) {
            onMain(() -> fail(session, failure));
        }
    }

    private DouyinSearch observeSearch(Session session) {
        return (query, limit) -> {
            DouyinSearch.Request original = search.preparePage(query, limit, 0, "");
            return new DouyinSearch.Request() {
                @Override public DouyinSearch.Result run(long deadlineNanos) throws Exception {
                    ensureGenerating(session);
                    DouyinSearch.Result result = original.run(deadlineNanos);
                    recordRecommendations(session, result);
                    return result;
                }
                @Override public void cancel() { original.cancel(); }
            };
        };
    }

    private void recordRecommendations(Session session, DouyinSearch.Result result) {
        synchronized (session) {
            ensureRecommending(session);
            if (result == null) return;
            if (!session.recommendationWorks.isEmpty() && !session.recommendationQuery.equals(result.query)) return;
            int size = Math.min(result.items.size(), result.nativeAwemes.size());
            for (int index = 0; index < size && session.recommendationWorks.size() < 50; index++) {
                DouyinSearch.Item item = result.items.get(index);
                Object work = result.nativeAwemes.get(index);
                if (item == null || work == null || item.awemeId.isEmpty() || session.owner.source.equals(item.awemeId)) continue;
                session.recommendationWorks.putIfAbsent(item.awemeId, work);
            }
            if (!session.recommendationWorks.isEmpty() || result.hasMore && result.nextOffset > 0 && !result.searchId.isEmpty()) {
                session.recommendationQuery = result.query;
                session.pages.seed(result);
            }
        }
    }

    private void generateRecommendations(Session session, AiModelSettings settings, String prompt,
            String document, String answer, boolean useSearch) {
        if (suggestionRows == null && videoCards == null) return;
        try {
            ensureRecommending(session);
            CommentAiRecommendationPlan plan = CommentAiRecommendationPlan.fallback(prompt, document);
            List<Object> existingVideos;
            synchronized (session) { existingVideos = new ArrayList<>(session.recommendationWorks.values()); }
            boolean eligibleForSearch = useSearch && search != null && videoCards != null;
            boolean hasResults = !existingVideos.isEmpty() || session.pages.hasMore();
            boolean needsSearch = shouldPlanRecommendationSearch(eligibleForSearch, hasResults);
            if (hasResults) onMain(() -> publishVideoRecommendations(session, existingVideos));
            if (needsSearch) {
                try {
                    String proposed = session.recommendationClient.replyStructuredAnalysisBounded(
                            "comment_ai_recommendations:" + session.owner.source,
                            CommentAiRecommendationPlan.request(prompt, document, answer), settings, "", "", 15);
                    ensureRecommending(session);
                    plan = CommentAiRecommendationPlan.parse(proposed, prompt, document);
                } catch (CancellationException cancelled) { throw cancelled; }
                catch (Exception unavailable) {
                    ensureRecommending(session);
                    safeLog("comment_ai_followup_plan_fallback; error=" + unavailable.getClass().getSimpleName());
                }
            }
            ensureRecommending(session);
            flow(session, "generated");
            CommentAiRecommendationPlan completedPlan = plan;
            onMain(() -> publishRecommendations(session, completedPlan));
            if (needsSearch) {
                DouyinSearch.Request operation = null;
                try {
                    operation = search.preparePage(plan.searchQuery, 5, 0, "");
                    synchronized (session) {
                        ensureRecommending(session);
                        session.recommendationSearch = operation;
                    }
                    recordRecommendations(session, operation.run(System.nanoTime() + TimeUnit.SECONDS.toNanos(15)));
                } catch (CancellationException cancelled) { throw cancelled; }
                catch (Exception unavailable) {
                    ensureRecommending(session);
                    safeLog("comment_ai_recommendation_search_unavailable; error=" + unavailable.getClass().getSimpleName());
                } finally {
                    synchronized (session) { session.recommendationSearch = null; }
                    if (operation != null) try { operation.cancel(); } catch (RuntimeException ignored) { }
                }
                ensureRecommending(session);
                List<Object> videos;
                synchronized (session) { videos = new ArrayList<>(session.recommendationWorks.values()); }
                onMain(() -> publishVideoRecommendations(session, videos));
            }
        } catch (CancellationException cancelled) {
            onMain(() -> cancelSession(session, false));
        } catch (Exception failure) {
            safeLog("comment_ai_recommendations_failed; error=" + failure.getClass().getSimpleName());
        }
    }

    static boolean shouldPlanRecommendationSearch(boolean eligibleForSearch, boolean hasVideos) {
        return eligibleForSearch && !hasVideos;
    }

    private void publishRecommendations(Session session, CommentAiRecommendationPlan plan) {
        if (!belongs(session) || !session.finished || session.recommendationsPublished) return;
        session.recommendationsPublished = true;
        Object manager = session.manager.get();
        if (suggestionRows != null) {
            WeakReference<Session> reference = new WeakReference<>(session);
            try {
                session.suggestions = suggestionRows.insert(manager, session.conversationId, session.rank, plan.questions, question -> {
                    Session active = reference.get();
                    if (active == null || !belongs(active)) return;
                    Object target = active.manager.get();
                    if (target == null) return;
                    if (active.analytics != null) active.analytics.click("followup_click");
                    try { suggestionRows.ask(target, question); }
                    catch (Exception failure) {
                        safeLog("comment_ai_followup_click_failed; error=" + failure.getClass().getSimpleName());
                    }
                });
                if (session.suggestions != null) flow(session, "dispatched");
                safeLog("comment_ai_followups_dispatched; questions=" + (session.suggestions == null ? 0 : plan.questions.size())
                        + "; ui_result=unconfirmed");
            } catch (Exception failure) {
                safeLog("comment_ai_followup_insert_failed; error=" + failure.getClass().getSimpleName());
            }
        }
    }

    private void publishVideoRecommendations(Session session, List<Object> videos) {
        if (!belongs(session) || !session.finished || session.videosPublished) return;
        session.videosPublished = true;
        if (videoCards != null && !videos.isEmpty()) {
            try {
                synchronized (session) {
                    session.videoIds.addAll(session.recommendationWorks.keySet());
                    session.pendingVideos.addAll(videos);
                }
                int inserted = dispatchVideoBatch(session);
                safeLog("comment_ai_video_cards_dispatched; inserted=" + inserted + "; ui_and_playback=unconfirmed");
            } catch (Exception failure) {
                safeLog("comment_ai_video_card_insert_failed; error=" + failure.getClass().getSimpleName());
            }
        }
        synchronized (session) { session.recommendationWorks.clear(); }
        syncVideoPaging(session);
    }

    private void syncVideoPaging(Session session) {
        boolean buffered;
        synchronized (session) { buffered = !session.pendingVideos.isEmpty(); }
        boolean needed = videoPaging != null && videoCards != null && search != null && belongs(session)
                && options.enabled(CommentAiSettings.SEARCH) && session.pages.needsPaging(buffered);
        if (!needed) {
            if (session.paging != null) session.paging.close();
            session.paging = null;
        } else if (session.paging == null) {
            WeakReference<Session> reference = new WeakReference<>(session);
            try {
                session.paging = videoPaging.attach(session.manager.get(), () -> {
                    Session active = reference.get();
                    if (active != null) onMain(() -> loadMoreVideos(active));
                });
            } catch (Exception failure) {
                safeLog("comment_ai_paging_attach_failed; error=" + failure.getClass().getSimpleName());
            }
        }
    }

    private void loadMoreVideos(Session session) {
        if (!belongs(session) || !session.finished || !session.videosPublished || session.paging == null
                || search == null || videoCards == null || options == null || !options.enabled(CommentAiSettings.SEARCH)) return;
        long now = android.os.SystemClock.elapsedRealtime();
        if (now - session.lastPageAttempt < 1_500) return;
        synchronized (session) {
            if (!session.pendingVideos.isEmpty()) {
                session.lastPageAttempt = now;
                try {
                    int inserted = dispatchVideoBatch(session);
                    syncVideoPaging(session);
                    safeLog("comment_ai_buffered_page_appended; inserted=" + inserted + "; ui_and_playback=unconfirmed");
                } catch (Exception failure) {
                    safeLog("comment_ai_buffered_page_failed; error=" + failure.getClass().getSimpleName());
                    android.widget.Toast.makeText(applicationContext, "视频加载失败，再向下滑动重试", android.widget.Toast.LENGTH_SHORT).show();
                }
                return;
            }
        }
        CommentAiVideoPageState.Next page = session.pages.begin();
        if (page == null) return;
        session.lastPageAttempt = now;
        try {
            session.pageWork = worker.submit(() -> {
                DouyinSearch.Request operation = null;
                try {
                    ensureRecommending(session);
                    operation = search.preparePage(page.query, 5, page.offset, page.searchId);
                    synchronized (session) {
                        ensureRecommending(session);
                        session.pageSearch = operation;
                    }
                    DouyinSearch.Result result = operation.run(System.nanoTime() + TimeUnit.SECONDS.toNanos(15));
                    ensureRecommending(session);
                    onMain(() -> {
                        if (!belongs(session)) return;
                        try {
                            if (!page.query.equals(result.query)) throw new IllegalStateException("Search page query changed");
                            int fresh = bufferVideoPage(session, result);
                        if (!session.pages.complete(page, result, fresh)) return;
                        int inserted = dispatchVideoBatch(session);
                        syncVideoPaging(session);
                            safeLog("comment_ai_page_appended; inserted=" + inserted + "; has_more=" + session.pages.hasMore()
                                    + "; ui_and_playback=unconfirmed");
                            if (!session.pages.hasMore() && session.pendingVideos.isEmpty()) android.widget.Toast.makeText(applicationContext,
                                    "没有更多相关视频", android.widget.Toast.LENGTH_SHORT).show();
                        } catch (Exception failure) { pageFailed(session, page, failure); }
                    });
                } catch (CancellationException cancelled) {
                    session.pages.failed(page);
                } catch (Exception failure) {
                    onMain(() -> pageFailed(session, page, failure));
                } finally {
                    synchronized (session) { if (session.pageSearch == operation) session.pageSearch = null; }
                    if (operation != null) try { operation.cancel(); } catch (RuntimeException ignored) { }
                }
            });
        } catch (RuntimeException busy) { pageFailed(session, page, busy); }
    }

    private int dispatchVideoBatch(Session session) throws Exception {
        synchronized (session) {
            if (!belongs(session) || session.pendingVideos.isEmpty()) return 0;
            List<Object> batch = new ArrayList<>();
            for (Object video : session.pendingVideos) {
                batch.add(video);
                if (batch.size() == 5) break;
            }
            int inserted = !session.insertedVideos ? videoCards.insert(session.manager.get(), session.conversationId, session.rank, batch)
                    : videoCards.append(session.manager.get(), session.conversationId, session.rank, batch);
            for (int index = 0; index < batch.size() && !session.pendingVideos.isEmpty(); index++) session.pendingVideos.removeFirst();
            if (inserted > 0) {
                session.insertedVideos = true;
                flow(session, "dispatched");
            }
            return inserted;
        }
    }

    private static int bufferVideoPage(Session session, DouyinSearch.Result page) {
        synchronized (session) {
            if (session.cancelled) return 0;
            int fresh = 0;
            int size = Math.min(50, Math.min(page.items.size(), page.nativeAwemes.size()));
            for (int index = 0; index < size; index++) {
                DouyinSearch.Item item = page.items.get(index);
                Object video = page.nativeAwemes.get(index);
                if (item == null || video == null || item.awemeId.isEmpty() || session.owner.source.equals(item.awemeId)
                        || !session.videoIds.add(item.awemeId)) continue;
                session.pendingVideos.addLast(video);
                fresh++;
            }
            return fresh;
        }
    }

    private void pageFailed(Session session, CommentAiVideoPageState.Next page, Exception failure) {
        session.pages.failed(page);
        if (!belongs(session)) return;
        safeLog("comment_ai_page_failed; error=" + failure.getClass().getSimpleName() + "; can_retry=true");
        android.widget.Toast.makeText(applicationContext, "视频加载失败，再向下滑动重试", android.widget.Toast.LENGTH_SHORT).show();
    }

    static boolean canRetryTextOnly(Exception failure, boolean hasImages, boolean textSeen) {
        if (!hasImages || textSeen || !(failure instanceof ChatCompletionClient.ReplyFailure)) return false;
        ChatCompletionClient.ReplyFailure replyFailure = (ChatCompletionClient.ReplyFailure) failure;
        if (replyFailure.kind() != ChatCompletionClient.ReplyFailure.Kind.HTTP) return false;
        int status = replyFailure.httpStatus();
        return status == 400 || status == 413 || status == 415 || status == 422;
    }

    private void ensureGenerating(Session session) {
        if (session.finished) throw new CancellationException("Comment AI answer is already complete");
        ensureRecommending(session);
    }

    private void ensureRecommending(Session session) {
        LocalOptions current = options;
        if (closed || session.cancelled || Thread.currentThread().isInterrupted()
                || current == null || !current.enabled(CommentAiSettings.TAKEOVER)
                || session.optionsEpoch != optionsEpoch.get() || session.owner.round != session
                || !session.owner.currentAccount() || session.owner.generation.get() != session.generation || session.manager.get() == null) {
            throw new CancellationException("Comment AI session is no longer active");
        }
    }

    private void publish(Session session, String text, boolean complete) {
        if (!current(session)) return;
        Object manager = session.manager.get();
        try {
            JSONObject frame = session.stream.update(text, complete);
            if (frame == null) return;
            host.frame(manager, session, frame);
            session.textFrames++;
            if (!session.firstTextDispatched && text != null && !text.trim().isEmpty()) {
                session.firstTextDispatched = true;
                safeLog("comment_ai_first_text_dispatched; elapsed_ms="
                        + TimeUnit.NANOSECONDS.toMillis(System.nanoTime() - session.requestedAt) + "; native_render_result=unconfirmed");
            }
            if (complete) {
                // The host can synchronously cancel or retry the same rank while applying the last card.
                if (!current(session)) return;
                host.finishRound(manager, session);
                synchronized (session) {
                    if (!current(session)) return;
                    session.finished = true;
                    Runnable accept = session.acceptHistory;
                    session.acceptHistory = null;
                    if (accept != null) accept.run();
                }
                safeLog("comment_ai_model_completed; native_stream_dispatched=true" + session.updates.counts()
                        + "; text_frames=" + session.textFrames + "; ui_result=unconfirmed");
            }
        } catch (Exception failure) {
            cancelSession(session, true);
            safeLog("comment_ai_render_dispatch_failed; error=" + failure.getClass().getSimpleName());
        }
    }

    private void fail(Session session, Exception failure) {
        if (!current(session)) return;
        safeLog("comment_ai_model_failed; error=" + failure.getClass().getSimpleName());
        try {
            session.cancelStream();
            host.dispatch(session.manager.get(), session.parameter.get(), host.error.newInstance(session.conversationId,
                    session.rank, new IllegalStateException("Module AI generation failed"), host.errorKind,
                    "module_ai_generation_failed", null));
            session.finished = true;
        } catch (Exception dispatchFailure) {
            cancelSession(session, true);
            safeLog("comment_ai_error_dispatch_failed; error=" + dispatchFailure.getClass().getSimpleName());
        }
    }

    private boolean current(Session session) {
        return !session.finished && belongs(session);
    }

    private boolean belongs(Session session) {
        if (closed || session.cancelled || options == null
                || !options.enabled(CommentAiSettings.TAKEOVER)
                || session.optionsEpoch != optionsEpoch.get() || !session.owner.currentAccount()) return false;
        Object manager = session.manager.get();
        if (manager == null) return false;
        synchronized (conversations) {
            if (conversations.get(manager) != session.owner || session.owner.round != session
                    || session.generation != session.owner.generation.get()) return false;
        }
        try { return session.owner.source.equals(text(field(host.aweme(manager), "aid"))) && host.ownsRound(manager, session); }
        catch (Exception failure) { return false; }
    }

    private void forgetPreviousAccounts() {
        List<Object> expired = new ArrayList<>();
        synchronized (conversations) {
            for (Map.Entry<Object, Conversation> entry : conversations.entrySet()) {
                if (!entry.getValue().currentAccount()) expired.add(entry.getKey());
            }
        }
        for (Object manager : expired) cancelManager(manager, true, false);
    }

    private void closePanel(Object receiver, boolean clearHistory, Object replacement) {
        if (host.panel == null) {
            cancelAll(clearHistory, false);
            return;
        }
        try {
            synchronized (conversations) { if (conversations.isEmpty()) return; }
            Object composer = host.panel.composer(receiver);
            if (composer == null) return;
            Object next = replacement == null ? null : host.panel.pageWork.invoke(replacement);
            if (replacement != null && next == null) return;
            String nextId = next == null ? null : text(field(next, "aid"));
            List<Object> closing = new ArrayList<>();
            synchronized (conversations) {
                for (Map.Entry<Object, Conversation> e : conversations.entrySet()) {
                    Object manager = e.getKey();
                    if (manager != null && host.context.get(manager) == composer && !e.getValue().source.equals(nextId))
                        closing.add(manager);
                }
            }
            for (Object manager : closing) cancelManager(manager, clearHistory, true);
        } catch (ReflectiveOperationException | RuntimeException unavailable) {
            safeLog("comment_ai_page_unavailable; error=" + unavailable.getClass().getSimpleName());
        }
    }

    private void cancelManager(Object manager, boolean clearHistory, boolean notifyHost) {
        Conversation owner;
        synchronized (conversations) { owner = clearHistory ? conversations.remove(manager) : conversations.get(manager); }
        if (owner != null) {
            owner.generation.incrementAndGet();
            Session round = owner.round;
            owner.round = null;
            if (round != null) cancelSession(round, notifyHost);
            if (clearHistory) owner.client.clearHistory();
        }
    }

    private void cancelSession(Session session, boolean notifyHost) {
        synchronized (session) {
            if (session.cancelled) return;
            session.cancelled = true;
        }
        session.cancelStream();
        session.media.cancel();
        session.owner.client.cancelCurrentRequest();
        session.textFallbackClient.cancelCurrentRequest();
        session.recommendationClient.cancelCurrentRequest();
        session.pages.close();
        DouyinSearch.Request searchOperation;
        DouyinSearch.Request pageOperation;
        synchronized (session) {
            searchOperation = session.recommendationSearch;
            pageOperation = session.pageSearch;
            session.recommendationSearch = null;
            session.pageSearch = null;
            session.recommendationWorks.clear();
            session.pendingVideos.clear();
            session.videoIds.clear();
        }
        if (searchOperation != null) try { searchOperation.cancel(); } catch (RuntimeException ignored) { }
        if (pageOperation != null) try { pageOperation.cancel(); } catch (RuntimeException ignored) { }
        onMain(() -> {
            if (session.paging != null) {
                session.paging.close();
                session.paging = null;
            }
            if (session.suggestions != null) {
                session.suggestions.close();
                session.suggestions = null;
            }
        });
        Future<?> work = session.work;
        if (work != null) work.cancel(true);
        Future<?> pageWork = session.pageWork;
        if (pageWork != null) pageWork.cancel(true);
        if (notifyHost && !session.finished) onMain(() -> {
            Object manager = session.manager.get();
            if (manager != null) try {
                host.cancelRound(manager, session);
            } catch (Exception ignored) { safeLog("comment_ai_cancel_dispatch_failed"); }
        });
        if (!session.finished) safeLog("comment_ai_model_cancelled; notify_host=" + notifyHost);
    }

    private void cancelAll(boolean clearHistory, boolean notifyHost) {
        List<Conversation> owners;
        synchronized (conversations) {
            owners = new ArrayList<>(conversations.values());
            if (clearHistory) conversations.clear();
        }
        for (Conversation owner : owners) {
            owner.generation.incrementAndGet();
            Session round = owner.round;
            owner.round = null;
            if (round != null) cancelSession(round, notifyHost);
            if (clearHistory) owner.client.clearHistory();
        }
    }

    private void cancelLegacyPrefetch() {
        if (readySettings() == null || host.panel != null || !nativeSchemaReady()) return;
        try { host.prefetchCancel.invoke(host.prefetchSingleton.invoke(null)); }
        catch (Exception failure) { safeLog("comment_ai_prefetch_cancel_failed; error=" + failure.getClass().getSimpleName()); }
    }

    private void onMain(Runnable action) {
        if (Looper.myLooper() == Looper.getMainLooper()) action.run(); else main.post(action);
    }
    private void safeLog(String value) {
        // Fixed adapter metadata needs its own event; legacy logs are hashed and shared across features.
        try {
            int separator = value.indexOf(';');
            DouAiLog.event("comment_ai", "adapter_state", separator < 0 ? value : value.substring(0, separator), value);
        } catch (RuntimeException ignored) { }
    }

    static void validateNativeAppend(Object appendCommand, Object gson, Method fromJson, Class<?> messageType)
            throws ReflectiveOperationException {
        validateNativeAppend(appendCommand, gson, fromJson, messageType, false);
    }

    static void validateNativeAppend(Object appendCommand, Object gson, Method fromJson, Class<?> messageType,
                                     boolean modern) throws ReflectiveOperationException {
        // The host owns a Gson JsonObject here, not an org.json JSONObject from the module.
        Object displayJson = field(appendCommand, "display");
        if (displayJson == null) throw new IllegalStateException("The host did not decode the append display");
        Object message = fromJson.invoke(gson, displayJson.toString(), messageType);
        Object messageDisplay = field(message, modern ? "v" : "LIZ");
        Object rawSpans = field(messageDisplay, modern ? "z" : "LIZIZ");
        if (!(rawSpans instanceof List) || ((List<?>) rawSpans).size() != 1) {
            throw new IllegalStateException("The host did not decode native comment AI message spans");
        }
        Object text = field(((List<?>) rawSpans).get(0), modern ? "K" : "LJIIL");
        if (text == null || !"schema".equals(field(text, modern ? "v" : "LIZ"))) {
            throw new IllegalStateException("The host did not decode native comment AI message text");
        }
    }

    static Object createNativeSchemaGson(Object gson, Object businessFactory, Class<?> factoryType)
            throws ReflectiveOperationException {
        // A fresh host Gson keeps preflight adapters out of the shared cache before page registration.
        Object builder = gson.getClass().getMethod("newBuilder").invoke(gson);
        builder.getClass().getMethod("registerTypeAdapterFactory", factoryType).invoke(builder, businessFactory);
        return builder.getClass().getMethod("create").invoke(builder);
    }

    private static String text(Object value) { return value == null ? "" : String.valueOf(value); }
    private static Object field(Object receiver, String name) throws ReflectiveOperationException {
        if (receiver == null) return null;
        Class<?> type = receiver.getClass();
        while (type != null) {
            try { Field field = type.getDeclaredField(name); field.setAccessible(true); return field.get(receiver); }
            catch (NoSuchFieldException absent) { type = type.getSuperclass(); }
        }
        throw new NoSuchFieldException(name);
    }

    static final class Conversation {
        final String source;
        final String modelId;
        final String conversationId;
        final long accountEpoch;
        final boolean canRetainFrames;
        final ChatCompletionClient client = new ChatCompletionClient();
        final AtomicLong generation = new AtomicLong();
        volatile Session round;
        Conversation(String source, String modelId, String conversationId, FollowListSnapshot.State account) {
            this.source = source;
            this.modelId = modelId;
            this.conversationId = conversationId;
            this.accountEpoch = account.accountEpoch;
            this.canRetainFrames = !account.accountUid.isEmpty();
        }

        boolean matches(String work, String model, String id, FollowListSnapshot.State account) {
            return account.accountEpoch == accountEpoch
                    && source.equals(work) && modelId.equals(model) && conversationId.equals(id);
        }

        boolean currentAccount() { return FollowListSnapshot.current().accountEpoch == accountEpoch; }
    }
    private static void flow(Session session, String stage) {
        if (session.analytics != null) session.analytics.stage(stage);
    }
    private static final class Session {
        com.douai.module.analytics.LocalAnalytics.FlowOperation analytics;
        final WeakReference<Object> manager;
        WeakReference<Object> parameter;
        final Conversation owner;
        final long generation;
        final CommentAiNativeStream stream;
        final String conversationId;
        final int rank;
        final long optionsEpoch;
        final long requestedAt;
        boolean firstTextDispatched;
        int textFrames;
        volatile CommentAiTextUpdates updates;
        final MediaReadCancellation media = new MediaReadCancellation();
        final ChatCompletionClient textFallbackClient = new ChatCompletionClient();
        final ChatCompletionClient recommendationClient = new ChatCompletionClient();
        final Map<String, Object> recommendationWorks = new LinkedHashMap<>();
        final CommentAiVideoPageState pages = new CommentAiVideoPageState();
        final ArrayDeque<Object> pendingVideos = new ArrayDeque<>();
        final Set<String> videoIds = new HashSet<>();
        String recommendationQuery = "";
        long lastPageAttempt = -1_500;
        volatile DouyinSearch.Request recommendationSearch;
        volatile DouyinSearch.Request pageSearch;
        CommentAiSuggestionRows.Handle suggestions;
        HostCommentAiPaging.Handle paging;
        boolean recommendationsPublished;
        boolean videosPublished;
        boolean insertedVideos;
        volatile Future<?> work;
        volatile Future<?> pageWork;
        volatile boolean cancelled;
        volatile boolean finished;
        volatile boolean modelTextSeen;
        Runnable acceptHistory;

        synchronized void cancelStream() {
            acceptHistory = null;
            if (updates != null) updates.cancel();
            stream.cancel();
        }

        Session(Object manager, Conversation owner, long generation, CommentAiNativeStream stream,
                String conversationId, int rank, long optionsEpoch, long requestedAt) {
            this.requestedAt = requestedAt;
            this.manager = new WeakReference<>(manager); this.owner = owner; this.generation = generation;
            this.stream = stream; this.conversationId = conversationId; this.rank = rank;
            this.optionsEpoch = optionsEpoch;
        }
    }

    /** 41.0 needs the native composer branch. In 41.7 the host supplies it on both entry paths. */
    private static final class Entry410 {
        final Method create, compose, getLazyValue;
        final Constructor<?> composerLambda, adapter;
        final Object commentScene, nativeFlag;

        Entry410(ClassLoader loader, Class<?> fragment) throws Exception {
            Class<?> service = Bindings.type(loader, "com.ss.android.ugc.aweme.c2recommend.commentai.service.C2FeedCommentAiAnalysisService");
            create = Bindings.method(service, "LIZ", Bindings.type(loader, "X.12L3"), fragment, String.class);
            Class<?> sceneType = Bindings.type(loader, "X.1B3O");
            commentScene = sceneType.getField("COMMENT_AI_ANALYSIS").get(null);
            composerLambda = Bindings.type(loader, "X.1B46").getConstructor(fragment, String.class, boolean.class);
            Class<?> composer = Bindings.type(loader, "com.ss.android.ugc.aweme.c2page.common.newarchitecture.assemble.IC2Composer");
            compose = Bindings.method(Bindings.type(loader, "X.1AyY"), "LIZ", composer, sceneType, Bindings.type(loader, "kotlin.jvm.functions.Function3"));
            adapter = Bindings.type(loader, "X.1B8r").getConstructor(composer, String.class);
            nativeFlag = Bindings.type(loader, "X.00lO").getField("LIZIZ").get(null);
            getLazyValue = Bindings.type(loader, "kotlin.Lazy").getMethod("getValue");
        }

        Object create(Object fragment, String from) throws Exception {
            boolean flag = Boolean.TRUE.equals(getLazyValue.invoke(nativeFlag));
            Object assembled = compose.invoke(null, commentScene, composerLambda.newInstance(fragment, from, flag));
            return adapter.newInstance(assembled, from);
        }
    }

    /** 41.7 video and gallery fragments share a page adapter, but have different outer lifecycles. */
    private static final class Panel417 {
        final Class<?> page;
        final Field adapter, owner, scene;
        final Object comment;
        final Method pageWork, trigger, cancelPrefetch;
        final Method flow, cancelRefresh, searchComponent, cardController;
        final Constructor<?> clearSkeleton;

        Panel417(ClassLoader loader, Class<?> wrapper, Class<?> aweme, Class<?> prefetchParams) throws Exception {
            page = Bindings.type(loader, "X.16DO");
            adapter = wrapper.getDeclaredField("h");
            adapter.setAccessible(true);
            owner = page.getField("d");
            Class<?> composer = Bindings.type(loader, "com.ss.android.ugc.aweme.c2page.impl.newarchitecture.C2ComposerImpl");
            scene = composer.getField("d");
            Class<?> flowType = Bindings.type(loader, "X.0hj1");
            flow = Bindings.method(composer, "LJFF", flowType);
            cancelRefresh = Bindings.method(flowType, "LLLIILIL", void.class);
            Class<?> component = Bindings.type(loader,
                    "com.ss.android.ugc.aweme.c2page.impl.newarchitecture.ai.component.SearchAIComponent");
            searchComponent = Bindings.method(Bindings.type(loader, "X.0hnD"), "LJI", component);
            Class<?> controller = Bindings.type(loader, "X.0hme");
            cardController = Bindings.method(component, "LJJIIJZLJL", controller);
            clearSkeleton = Bindings.type(loader, "X.0hlu").asSubclass(Runnable.class).getConstructor(controller, boolean.class);
            comment = Bindings.type(loader, "X.0hnY").getField("COMMENT_AI_ANALYSIS").get(null);
            pageWork = Bindings.method(Bindings.type(loader, "X.0cdZ"), "LJJLIIIJJI", aweme);
            trigger = Bindings.method(prefetchParams, "CT", String.class);
            cancelPrefetch = Bindings.method(Bindings.type(loader, "X.0hqc"), "LIZ", void.class, String.class);
        }

        void prepareRound(Object manager, Object composer) throws ReflectiveOperationException {
            // A pending non-AI refresh resets this composer's conversation when it completes.
            cancelRefresh.invoke(flow.invoke(composer));
            Object controller = cardController.invoke(searchComponent.invoke(manager));
            ((Runnable) clearSkeleton.newInstance(controller, true)).run();
        }

        Object composer(Object receiver) throws IllegalAccessException {
            Object entry = page.isInstance(receiver) ? receiver : adapter.get(receiver);
            return page.isInstance(entry) ? owner.get(entry) : null;
        }
    }

    private static final class Bindings {
        final Entry410 entry;
        final Panel417 panel;
        final CommentAi417Events v2;
        final Method request, initialize, cancelOfficial, receive, cancel, reset, scene;
        final Method prefetch, prefetchCancel, prefetchSingleton;
        final Method pageChanged, visible, dismiss, destroy;
        final Constructor<?> start, streamEvent, finish, error, cancelEvent;
        final Field ledger, currentConversation, context, query, rank, conversationId;
        final Class<?> awemeType, commandDataType, nativeTextType, messageType;
        final Object aiCardType, errorKind;
        final Method gsonProvider, getGson, fromJson;
        final Class<?> typeAdapterFactory;
        final Constructor<?> businessDataFactory;
        private boolean nativeSchemaValidated;
        private volatile String nativeSchemaStage = "not_started";

        Bindings(ClassLoader loader, boolean modern) throws Exception {
            Class<?> manager = type(loader, modern ? "X.0hnD" : "X.1B3z");
            Class<?> param = type(loader, modern ? "X.0hmv" : "X.1B3X");
            Class<?> state = type(loader, modern ? "X.0hmr" : "X.1B4M");
            Class<?> contextType = type(loader, "com.ss.android.ugc.aweme.c2page.common.newarchitecture.context.IC2ArchContext");
            request = method(manager, modern ? "LIZJ" : "LIZLLL", void.class, param);
            initialize = modern ? method(manager, "LJIIJJI", void.class, param, boolean.class)
                    : method(manager, "LJIIJ", void.class, param);
            cancelOfficial = method(manager, modern ? "LIZ" : "LIZJ", void.class);
            receive = modern ? method(manager, "LJIIL", void.class, state, param, boolean.class)
                    : method(manager, "LJIILIIL", void.class, state);
            cancel = method(manager, "LIZIZ", void.class);
            reset = method(manager, modern ? "LJIILLIIL" : "LJIIL", void.class);
            scene = method(type(loader, modern ? "X.0iJa" : "X.1BaN"), "LIZ", String.class, contextType);
            context = manager.getDeclaredField("LIZIZ"); context.setAccessible(true);
            ledger = manager.getDeclaredField("LIZ"); ledger.setAccessible(true);
            currentConversation = ledger.getType().getDeclaredField("LIZIZ"); currentConversation.setAccessible(true);
            query = param.getDeclaredField(modern ? "v" : "LIZ"); query.setAccessible(true);
            rank = param.getDeclaredField(modern ? "K" : "LJIIJ"); rank.setAccessible(true);
            conversationId = currentConversation.getType().getDeclaredField(modern ? "v" : "LIZ"); conversationId.setAccessible(true);
            if (rank.getType() != int.class || query.getType() != String.class || conversationId.getType() != String.class)
                throw new NoSuchFieldException("Unexpected comment AI query or conversation type");
            Class<?> base = type(loader, "com.ss.android.ugc.aweme.c2page.common.newarchitecture.ai.BaseSSEResponse");
            Class<?> eventType = type(loader, modern ? "X.0hnL" : "X.1Ape");
            aiCardType = eventType.getField("AI_CARD").get(null);
            if (modern) {
                v2 = new CommentAi417Events(param, currentConversation.getType(), state, eventType,
                        type(loader, "X.0hnF"), type(loader, "X.0hqW"));
                start = type(loader, "X.0hnG").getConstructor(int.class, param, String.class);
                streamEvent = null;
                finish = null;
            } else {
                v2 = null;
                start = type(loader, "X.1BUJ").getConstructor(String.class, int.class, param);
                streamEvent = type(loader, "X.1BqP").getConstructor(String.class, int.class, eventType,
                        String.class, long.class, long.class, base);
                finish = type(loader, "X.1Brw").getConstructor(String.class, int.class, base, String.class);
            }
            Class<?> errorType = type(loader, modern ? "X.0hnC" : "X.1Brg");
            error = type(loader, modern ? "X.0hnV" : "X.0end").getConstructor(String.class, int.class, Throwable.class,
                    errorType, String.class, base);
            errorKind = errorType.getField("TryCatch").get(null);
            cancelEvent = type(loader, modern ? "X.0hnJ" : "X.0enb").getConstructor(String.class, int.class);
            awemeType = type(loader, "com.ss.android.ugc.aweme.feed.model.Aweme");
            entry = modern ? null : new Entry410(loader, type(loader, "androidx.fragment.app.Fragment"));
            Class<?> prefetchType = type(loader, "com.ss.android.ugc.aweme.c2recommend.commentai.service.C2FeedCommentAiAnalysisSSEPrefetcherImpl");
            Class<?> prefetchParams = type(loader, "com.ss.android.ugc.aweme.ability.CommentAiAnalysisSSEPrefetchParams");
            prefetch = method(prefetchType, "LIZ", void.class, awemeType, prefetchParams);
            prefetchCancel = modern ? null : method(prefetchType, "cancel", void.class);
            prefetchSingleton = modern ? null : method(prefetchType, "LIZIZ", prefetchType);
            Class<?> wrapper = type(loader, "com.ss.android.ugc.aweme.comment.aianalysis.AIAnalysisWrapperFragmentV2");
            panel = modern ? new Panel417(loader, wrapper, awemeType, prefetchParams) : null;
            Class<?> page = modern ? panel.page : wrapper;
            pageChanged = method(page, modern ? "h1" : "b0", void.class, type(loader, modern ? "X.0cdZ" : "X.11ue"), boolean.class);
            visible = method(page, "setUserVisibleHint", void.class, boolean.class);
            dismiss = method(page, modern ? "C1" : "X1", void.class, type(loader, "androidx.fragment.app.FragmentActivity"), String.class);
            destroy = method(wrapper, "onDestroyView", void.class);
            Class<?> gson = type(loader, "com.google.gson.Gson");
            Class<?> provider = type(loader, "com.ss.android.ugc.aweme.utils.GsonProvider");
            gsonProvider = method(type(loader, "com.ss.android.ugc.aweme.utils.GsonHolder"), "LIZIZ", provider);
            getGson = method(provider, "getGson", gson);
            fromJson = gson.getMethod("fromJson", String.class, Class.class);
            typeAdapterFactory = type(loader, "com.google.gson.TypeAdapterFactory");
            businessDataFactory = type(loader,
                    "com.ss.ugc.android.cachalot.common.CachalotBusinessDataItemTypeAdapterFactory").getConstructor();
            commandDataType = type(loader, "com.ss.android.ugc.aweme.search.ai.specificbiz.bizmodule.chat.data.AiStreamCommandData");
            nativeTextType = type(loader, "com.ss.android.ugc.aweme.search.ai.specificbiz.container.card.quick.text.model.AiTextModel");
            messageType = type(loader, "com.ss.android.ugc.aweme.search.ai.specificbiz.container.card.quick.text.model.Message");
        }

        String scene(Object manager) {
            try {
                Object composer = context.get(manager);
                // The KMP double feed can advertise an arbitrary event_type in its fragment arguments.
                if (panel != null && panel.scene.get(composer) != panel.comment) return "";
                return (String) scene.invoke(null, composer);
            }
            catch (Exception unavailable) { return ""; }
        }
        boolean canOwnPrefetch(Object params) {
            if (panel == null) return true;
            if (params == null) return false;
            try {
                String source = (String) panel.trigger.invoke(params);
                return source == null || CommentAi417Events.defaultSource(source);
            } catch (ReflectiveOperationException | RuntimeException unavailable) { return false; }
        }
        Object aweme(Object manager) throws Exception {
            Object owner = context.get(manager);
            return owner.getClass().getMethod(v2 == null ? "LIZJ" : "LIZLLL", Class.class).invoke(owner, awemeType);
        }

        void initialize(Object manager, Object parameter) throws ReflectiveOperationException {
            // The 41.7 initializer closes the previous request and assigns J/K itself.
            if (v2 != null) initialize.invoke(manager, parameter, false);
            else initialize.invoke(manager, parameter);
        }

        void dispatch(Object manager, Object parameter, Object event) throws ReflectiveOperationException {
            if (v2 == null) receive.invoke(manager, event);
            else receive.invoke(manager, event, parameter, false);
        }

        boolean ownsRound(Object manager, Session session) throws ReflectiveOperationException {
            if (v2 == null) return true;
            Object conversation = currentConversation.get(ledger.get(manager));
            Object parameter = session.parameter.get();
            return conversation != null && parameter != null && session.conversationId.equals(conversationId.get(conversation))
                    && rank.getInt(parameter) == session.rank && panel.scene.get(context.get(manager)) == panel.comment
                    && v2.owns(conversation, parameter, session.conversationId, session.rank);
        }

        void startRound(Object manager, Object parameter, String id, int number) throws ReflectiveOperationException {
            Object event = v2 == null ? start.newInstance(id, number, parameter) : start.newInstance(number, parameter, id);
            dispatch(manager, parameter, event);
        }

        void frame(Object manager, Session session, JSONObject data) throws Exception {
            if (data == null) return;
            String json = data.toString();
            Object event = v2 == null ? streamEvent.newInstance(session.conversationId, session.rank, aiCardType, json, 0L, 0L, null)
                    : v2.card(session.conversationId, session.rank, aiCardType, json);
            dispatch(manager, session.parameter.get(), event);
        }

        void finishRound(Object manager, Session session) throws ReflectiveOperationException {
            Object event = v2 == null ? finish.newInstance(session.conversationId, session.rank, null, null)
                    : v2.finish(session.conversationId, session.rank);
            dispatch(manager, session.parameter.get(), event);
        }

        void cancelRound(Object manager, Session session) throws ReflectiveOperationException {
            if (ownsRound(manager, session)) dispatch(manager, session.parameter.get(),
                    cancelEvent.newInstance(session.conversationId, session.rank));
        }

        synchronized boolean validateNativeSchema() throws Exception {
            if (nativeSchemaValidated) return true;
            CommentAiNativeStream stream = new CommentAiNativeStream("douai_schema", 1, "schema", "douai_schema_card");
            JSONObject fixture = stream.firstFrame();
            nativeSchemaStage = "isolated_host_gson";
            Object sharedGson = getGson.invoke(gsonProvider.invoke(null));
            Object gson = createNativeSchemaGson(sharedGson, businessDataFactory.newInstance(), typeAdapterFactory);
            nativeSchemaStage = "new_card_decode";
            Object parsed = fromJson.invoke(gson, fixture.toString(), commandDataType);
            Object command = ((List<?>) field(parsed, "data")).get(0);
            Object container = field(command, "containerInfo");
            Object business = ((List<?>) field(container, "businessData")).get(0);
            Object model = field(business, "data");
            nativeSchemaStage = "native_text_model_type";
            if (!nativeTextType.isInstance(model)) {
                throw new IllegalStateException("The host did not decode native comment AI text data");
            }
            nativeSchemaStage = "native_card_data";
            if (field(model, "cardData") == null) throw new IllegalStateException("The host did not decode native card data");
            JSONObject appendFrame = stream.update("schema", true);
            nativeSchemaStage = "append_decode";
            Object appended = fromJson.invoke(gson, appendFrame.toString(), commandDataType);
            Object appendCommand = ((List<?>) field(appended, "data")).get(0);
            nativeSchemaStage = "append_message_text";
            validateNativeAppend(appendCommand, gson, fromJson, messageType, v2 != null);
            if (v2 != null) {
                nativeSchemaStage = "native_event_mapping";
                v2.verify(gson, aiCardType);
            }
            ClassLoader loader = nativeTextType.getClassLoader();
            nativeSchemaStage = "business_type_id";
            Class<?> dataType = Class.forName("com.ss.android.ugc.aweme.search.ai.specificbiz.container.card.quick.text.SearchAiTextDataType", false, loader);
            if (!"999670".equals(dataType.getMethod("getType").invoke(dataType.getMethod("LIZ").invoke(null)))) {
                throw new IllegalStateException("The host text data adapter type changed");
            }
            nativeSchemaStage = "renderer_type_id";
            Class<?> factory = Class.forName("com.ss.android.ugc.aweme.search.ai.specificbiz.container.card.quick.text.AiStreamTextCardFactory", false, loader);
            Object factoryInstance = factory.getMethod("LIZLLL").invoke(null);
            if (!String.valueOf(CommentAiNativeStream.CARD_TYPE).equals(factory.getMethod("getCardType").invoke(factoryInstance))) {
                throw new IllegalStateException("The host native text renderer changed");
            }
            nativeSchemaValidated = true;
            nativeSchemaStage = "verified";
            return true;
        }
        private static Class<?> type(ClassLoader loader, String name) throws ClassNotFoundException {
            return Class.forName(name, false, loader);
        }
        private static Method method(Class<?> owner, String name, Class<?> result, Class<?>... arguments) throws NoSuchMethodException {
            Method method = owner.getDeclaredMethod(name, arguments);
            if (method.getReturnType() != result) throw new NoSuchMethodException(owner.getName() + "." + name + " return type changed");
            method.setAccessible(true);
            return method;
        }
    }
}
