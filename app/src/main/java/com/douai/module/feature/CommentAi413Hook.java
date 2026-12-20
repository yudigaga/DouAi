package com.douai.module.feature;

import android.app.Activity;
import android.os.Bundle;
import android.os.Handler;
import android.os.Looper;
import android.text.InputFilter;
import android.view.Choreographer;
import android.view.Gravity;
import android.view.View;
import android.view.inputmethod.InputMethodManager;
import android.widget.Button;
import android.widget.EditText;
import android.widget.FrameLayout;
import android.widget.LinearLayout;
import android.widget.ScrollView;
import android.widget.TextView;
import android.widget.Toast;

import com.douai.module.R;
import com.douai.module.config.AiModelSettings;
import com.douai.module.config.CommentAiSettings;
import com.douai.module.config.ConfigurationApplyAction;
import com.douai.module.config.LocalOptions;
import com.douai.module.diagnostics.DouAiLog;
import com.douai.module.scan.HostAdaptation;
import com.douai.module.ui.ModuleUiStrings;

import io.github.libxposed.api.XposedInterface;

import java.lang.ref.WeakReference;
import java.lang.reflect.Field;
import java.lang.reflect.Method;
import java.util.Collections;
import java.util.List;
import java.util.Map;
import java.util.Objects;
import java.util.WeakHashMap;
import java.util.concurrent.ArrayBlockingQueue;
import java.util.concurrent.CancellationException;
import java.util.concurrent.Future;
import java.util.concurrent.RejectedExecutionException;
import java.util.concurrent.ThreadPoolExecutor;
import java.util.concurrent.TimeUnit;
import java.util.function.Consumer;
import java.util.function.Supplier;

/** Displays DouAi analysis inside the visible 41.3 comment analysis page. */
public final class CommentAi413Hook implements AutoCloseable {
    static final String SCENE = "comment_ai_analysis";
    private static final int WRAPPER_ROOT = 0x7f0a117c;
    private static final int WRAPPER_CONTENT = 0x7f0a117b;
    interface Types { Class<?> load(String name) throws ClassNotFoundException; }
    private final Handler main = new Handler(Looper.getMainLooper());
    private final RetainedConfigurationAction.Owner configuration = new RetainedConfigurationAction.Owner();
    private final ThreadPoolExecutor worker = new ThreadPoolExecutor(0, 1, 15, TimeUnit.SECONDS,
            new ArrayBlockingQueue<>(2), action -> {
                Thread thread = new Thread(action, "DouAi-comment-analysis");
                thread.setDaemon(true);
                return thread;
            });
    private final BehaviorHookGroup hooks;
    private final Host host;
    private final Supplier<AiModelSettings> modelSettings;
    private final DouyinSearch search;
    private final Map<Object, Entry> entries = new WeakHashMap<>();
    private volatile LocalOptions options;
    private volatile boolean closed;
    private AutoCloseable accountListener;
    private Session session;

    private CommentAi413Hook(Host host, LocalOptions options, Supplier<AiModelSettings> modelSettings,
            DouyinSearch search, Consumer<String> log) {
        this.host = host;
        this.options = options;
        this.modelSettings = modelSettings;
        this.search = search;
        hooks = new BehaviorHookGroup("comment_ai", log);
    }

    public static boolean supports(HostAdaptation.Profile profile) {
        return profile == HostAdaptation.PROFILE_413 && profile.updateVersionCode == 41309900L;
    }

    public static CommentAi413Hook install(XposedInterface framework, ClassLoader loader, LocalOptions options,
            Supplier<AiModelSettings> models, DouyinSearch search, Consumer<String> log) throws Exception {
        return install(framework, name -> Class.forName(name, false, loader), options, models, search, log);
    }

    static CommentAi413Hook install(XposedInterface framework, Types types, LocalOptions options,
            Supplier<AiModelSettings> models, DouyinSearch search, Consumer<String> log) throws Exception {
        if (!supports(HostAdaptation.currentProfile())) throw new IllegalStateException("41.3 comment profile required");
        CommentAi413Hook feature = new CommentAi413Hook(new Host(types), options, models, search, log);
        try {
            feature.hooks.add(framework, feature.host.request, feature::request);
            feature.hooks.add(framework, feature.host.viewCreated, chain -> {
                Object result = chain.proceed();
                try {
                    feature.attachEntry(chain.getThisObject(), chain.getArg(0));
                } catch (RuntimeException | LinkageError unavailable) {
                    DouAiLog.failure("comment_ai", "wrapper_entry_attach", unavailable);
                }
                return result;
            });
            feature.hooks.add(framework, feature.host.destroy, chain -> {
                feature.dismissFor(chain.getThisObject());
                feature.removeEntry(chain.getThisObject());
                return chain.proceed();
            });
            feature.hooks.add(framework, feature.host.dismiss, chain -> {
                feature.dismissFor(chain.getThisObject());
                return chain.proceed();
            });
            feature.hooks.add(framework, feature.host.visibility, chain -> {
                if (Boolean.FALSE.equals(chain.getArg(0))) feature.dismissFor(chain.getThisObject());
                return chain.proceed();
            });
            feature.hooks.add(framework, feature.host.pageChanged, chain -> {
                if (Boolean.TRUE.equals(chain.getArg(1))) feature.dismissFor(chain.getThisObject());
                return chain.proceed();
            });
            feature.accountListener = NativeFollowLists.listen(() -> feature.onMain(feature::dismissForeignAccount));
            return feature;
        } catch (Exception | LinkageError failure) {
            feature.close();
            throw failure;
        }
    }

    private Object request(XposedInterface.Chain chain) throws Throwable {
        if (Looper.myLooper() != main.getLooper()) return chain.proceed();
        LocalOptions snapshot = options;
        if (!enabled(snapshot)) return chain.proceed();
        Trigger trigger = null;
        try {
            trigger = trigger(chain.getThisObject(), chain.getArg(0));
        } catch (ReflectiveOperationException | RuntimeException | LinkageError unavailable) {
            DouAiLog.event("comment_ai", "prepare", "panel_or_model_unavailable", "profile=41.3.0");
        }
        if (trigger == null) return chain.proceed();
        if (open(trigger, snapshot)) return null;
        return chain.proceed();
    }

    private boolean enabled(LocalOptions snapshot) {
        return !closed && snapshot != null && snapshot.enabled(CommentAiSettings.TAKEOVER);
    }

    private boolean open(Trigger trigger, LocalOptions snapshot) {
        Session opened = null;
        try {
            Session existing = session;
            if (existing != null && existing.matches(trigger.entry, trigger.workId, trigger.account, trigger.epoch)) {
                return true;
            }
            dismiss();
            opened = new Session(trigger.activity, trigger.workOwner, trigger.fragment, trigger.entry,
                    trigger.workId, trigger.account, trigger.epoch, trigger.models,
                    CommentAiAnalysisSource.document(trigger.work), CommentAiAnalysisMedia.capture(trigger.work),
                    snapshot.enabled(CommentAiSettings.SEARCH) ? search : null);
            session = opened;
            if (!opened.show(trigger.query)) {
                dismiss();
                return false;
            }
            DouAiLog.event("comment_ai", "view", "douai_analysis_mounted", "profile=41.3.0;scope=current_work");
            return true;
        } catch (RuntimeException | LinkageError unavailable) {
            if (opened != null && session == opened) dismiss();
            DouAiLog.event("comment_ai", "prepare", "douai_analysis_unavailable", "profile=41.3.0");
        }
        return false;
    }

    private Trigger trigger(Object manager, Object parameter) throws ReflectiveOperationException {
        Object composer = host.context.get(manager);
        if (!host.composer.isInstance(composer) || !SCENE.equals(host.scene.invoke(null, composer))) return null;
        return trigger(composer, host.fragment.invoke(composer), (String) host.query.get(parameter));
    }

    private Trigger trigger(Object workOwner, Object fragment, String question) throws ReflectiveOperationException {
        if (!host.isResumed(fragment)) return null;
        Entry entry = entryFor(fragment);
        Object wrapper = entry == null ? null : entry.wrapper.get();
        if (wrapper == null || !entry.ownsPage()) return null;
        if ((session == null || session.entry != entry) && !host.visible(fragment)) return null;
        Activity activity = (Activity) host.activity.invoke(fragment);
        if (activity == null || activity.isFinishing() || activity.isDestroyed()) return null;
        Object work = host.currentWork(workOwner);
        String workId = host.workId(work);
        if (workId.isEmpty() || !workId.equals(host.workId(host.currentWork(wrapper)))) return null;
        String account = NativeFollowLists.currentAccountUid();
        AiModelSettings models = modelSettings.get();
        if (account.isEmpty() || models == null) return null;
        models.selected();
        return new Trigger(activity, workOwner, fragment, entry, work, workId, account,
                FollowListSnapshot.current().accountEpoch, models, question);
    }

    private Entry entryFor(Object fragment) throws ReflectiveOperationException {
        for (Object ancestor = fragment; ancestor != null; ancestor = host.parent.invoke(ancestor)) {
            Entry entry = entries.get(ancestor);
            if (entry != null) return entry;
        }
        View child = (View) host.view.invoke(fragment);
        for (Entry entry : entries.values()) {
            FrameLayout root = entry.root.get();
            for (View ancestor = child; ancestor != null;
                 ancestor = ancestor.getParent() instanceof View parent ? parent : null) {
                if (root != null && ancestor == root) return entry;
            }
        }
        return null;
    }

    private record Trigger(Activity activity, Object workOwner, Object fragment, Entry entry, Object work, String workId,
                           String account, long epoch, AiModelSettings models, String query) { }

    private void attachEntry(Object wrapper, Object inflatedView) {
        if (closed || Looper.myLooper() != main.getLooper() || !host.wrapper.isInstance(wrapper)
                || !(inflatedView instanceof FrameLayout root) || root.getId() != WRAPPER_ROOT) return;
        View view = root.findViewById(WRAPPER_CONTENT);
        if (!(view instanceof FrameLayout content) || content.getParent() != root
                || !(content.getLayoutParams() instanceof FrameLayout.LayoutParams)) return;
        removeEntry(wrapper);
        Button button = new Button(root.getContext());
        button.setTag("comment.ai.413.open");
        button.setText(ModuleUiStrings.get(root.getContext(), R.string.comment_ai_work_entry, "用 DouAi 分析作品"));
        button.setAllCaps(false);
        button.setVisibility(View.GONE);
        int height = Math.round(48 * root.getResources().getDisplayMetrics().density);
        WeakReference<Object> owner = new WeakReference<>(wrapper);
        button.setOnClickListener(ignored -> openFromEntry(owner.get(), root));
        root.addView(button, new FrameLayout.LayoutParams(FrameLayout.LayoutParams.MATCH_PARENT, height, Gravity.TOP));
        Entry entry = new Entry(wrapper, root, content, button, height);
        entries.put(wrapper, entry);
        entry.update(enabled(options));
    }

    private void openFromEntry(Object wrapper, View root) {
        LocalOptions snapshot = options;
        if (wrapper == null || !root.isAttachedToWindow() || !enabled(snapshot)) return;
        try {
            Trigger ready = trigger(wrapper, wrapper, null);
            if (ready != null && open(ready, snapshot)) return;
        } catch (ReflectiveOperationException | RuntimeException | LinkageError unavailable) {
            DouAiLog.event("comment_ai", "prepare", "panel_or_model_unavailable", "profile=41.3.0");
        }
        Toast.makeText(root.getContext(), ModuleUiStrings.get(root.getContext(),
                R.string.comment_ai_work_unavailable, "作品或模型未就绪"), Toast.LENGTH_SHORT).show();
    }

    private void removeEntry(Object wrapper) {
        onMain(() -> {
            Entry entry = entries.remove(wrapper);
            if (entry == null) return;
            if (session != null && session.entry == entry) dismiss();
            entry.remove();
        });
    }

    private static final class Entry {
        final WeakReference<Object> wrapper;
        final WeakReference<FrameLayout> root;
        final WeakReference<View> content;
        final WeakReference<Button> button;
        final int height;
        boolean reserved;
        int originalMargin;
        int originalVisibility;
        WeakReference<View> mounted = new WeakReference<>(null);

        Entry(Object wrapper, FrameLayout root, View content, Button button, int height) {
            this.wrapper = new WeakReference<>(wrapper);
            this.root = new WeakReference<>(root);
            this.content = new WeakReference<>(content);
            this.button = new WeakReference<>(button);
            this.height = height;
        }

        void update(boolean show) {
            View hostView = content.get();
            Button action = button.get();
            if (hostView == null || action == null || !(hostView.getLayoutParams() instanceof FrameLayout.LayoutParams layout)) return;
            if (show && !reserved) {
                originalMargin = layout.topMargin;
                layout.topMargin = originalMargin + height;
                hostView.setLayoutParams(layout);
                reserved = true;
            } else if (!show && reserved) {
                if (layout.topMargin == originalMargin + height) {
                    layout.topMargin = originalMargin;
                    hostView.setLayoutParams(layout);
                }
                reserved = false;
            }
            action.setVisibility(!show ? View.GONE : mounted.get() == null ? View.VISIBLE : View.INVISIBLE);
        }

        boolean ownsPage() {
            FrameLayout page = root.get();
            View hostView = content.get();
            return page != null && page.isAttachedToWindow() && page.isShown()
                    && hostView != null && hostView.getParent() == page;
        }

        boolean mount(View panel) {
            FrameLayout page = root.get();
            View hostView = content.get();
            if (!ownsPage() || mounted.get() != null
                    || !(hostView.getLayoutParams() instanceof FrameLayout.LayoutParams layout)) return false;
            originalVisibility = hostView.getVisibility();
            FrameLayout.LayoutParams inlineLayout = new FrameLayout.LayoutParams(layout);
            if (reserved && inlineLayout.topMargin == originalMargin + height) {
                inlineLayout.topMargin = originalMargin;
            }
            page.addView(panel, inlineLayout);
            mounted = new WeakReference<>(panel);
            hostView.setVisibility(View.INVISIBLE);
            update(true);
            return true;
        }

        void unmount(View panel, boolean enabled) {
            if (mounted.get() != panel) return;
            FrameLayout page = root.get();
            if (page != null && panel.getParent() == page) page.removeView(panel);
            mounted.clear();
            View hostView = content.get();
            if (hostView != null && hostView.getParent() == page && hostView.getVisibility() == View.INVISIBLE) {
                hostView.setVisibility(originalVisibility);
            }
            update(enabled);
        }

        void remove() {
            View inlinePanel = mounted.get();
            if (inlinePanel != null) unmount(inlinePanel, false);
            update(false);
            FrameLayout panel = root.get();
            Button action = button.get();
            if (panel != null && action != null && action.getParent() == panel) panel.removeView(action);
        }
    }

    public boolean isActive() { return !closed && hooks.isActive(); }

    public ConfigurationApplyAction prepareOptions(LocalOptions value) {
        return new RetainedConfigurationAction(main, () -> !closed, configuration) {
            @Override void advance(Attempt attempt) {
                attempt.check();
                LocalOptions previous = options;
                options = value;
                for (Entry entry : entries.values()) entry.update(enabled(value));
                if (previous == null || value == null
                        || previous.enabled(CommentAiSettings.TAKEOVER) != value.enabled(CommentAiSettings.TAKEOVER)
                        || previous.enabled(CommentAiSettings.SEARCH) != value.enabled(CommentAiSettings.SEARCH)
                        || !previous.text(AiModelSettings.KEY, "").equals(value.text(AiModelSettings.KEY, ""))
                        || !previous.text(CommentAiSettings.MODEL_ID, "").equals(value.text(CommentAiSettings.MODEL_ID, ""))) {
                    dismiss();
                }
                attempt.complete(null);
            }
        };
    }

    private void dismissFor(Object fragment) {
        onMain(() -> {
            Session current = session;
            if (current == null) return;
            if (fragment == current.entry.wrapper.get() || fragment == current.fragment.get()
                    || host.belongsTo(current.fragment.get(), fragment)) dismiss();
        });
    }

    private void dismissForeignAccount() {
        Session current = session;
        if (current != null && !current.ownsAccount()) dismiss();
    }

    private void dismiss() {
        Session current = session;
        session = null;
        if (current != null) current.dismiss();
    }

    private void onMain(Runnable action) {
        if (Looper.myLooper() == main.getLooper()) action.run();
        else main.post(action);
    }

    @Override public void close() {
        closed = true;
        configuration.cancel();
        hooks.close();
        onMain(() -> {
            dismiss();
            for (Entry entry : entries.values()) entry.remove();
            entries.clear();
        });
        worker.shutdownNow();
        if (accountListener != null) {
            try { accountListener.close(); }
            catch (Exception unavailable) { DouAiLog.failure("comment_ai", "account_listener_close", unavailable); }
            accountListener = null;
        }
    }

    private final class Session {
        final Activity activity;
        final WeakReference<Object> workOwner;
        final WeakReference<Object> fragment;
        final String workId;
        final String account;
        final long accountEpoch;
        final AiModelSettings models;
        final String document;
        final CommentAiAnalysisMedia.Source source;
        final DouyinSearch searchBridge;
        final ChatCompletionClient client = new ChatCompletionClient();
        final ChatCompletionClient textFallback = new ChatCompletionClient();
        final EditText input;
        final TextView answer;
        final TextView status;
        final Button resultButton;
        final Button sendButton;
        final Entry entry;
        final LinearLayout panel;
        final LinearLayout resultRows;
        List<DouyinSearch.Item> results = Collections.emptyList();
        volatile Round round;
        volatile boolean released;
        CommentAiAnalysisMedia.Result retainedFrames;
        final Runnable check = new Runnable() {
            @Override public void run() {
                if (!ownsView()) {
                    if (session == Session.this) CommentAi413Hook.this.dismiss();
                } else main.postDelayed(this, 350);
            }
        };

        Session(Activity activity, Object workOwner, Object fragment, Entry entry, String workId, String account,
                long accountEpoch, AiModelSettings models, String document,
                CommentAiAnalysisMedia.Source source, DouyinSearch searchBridge) {
            this.activity = activity;
            this.workOwner = new WeakReference<>(workOwner);
            this.fragment = new WeakReference<>(fragment);
            this.entry = entry;
            this.workId = workId;
            this.account = account;
            this.accountEpoch = accountEpoch;
            this.models = models;
            this.document = document;
            this.source = source;
            this.searchBridge = searchBridge;
            panel = new LinearLayout(activity);
            panel.setTag("comment.ai.413.panel");
            panel.setOrientation(LinearLayout.VERTICAL);
            int inset = Math.round(16 * activity.getResources().getDisplayMetrics().density);
            panel.setPadding(inset, 0, inset, 0);
            panel.setFocusableInTouchMode(true);
            status = new TextView(activity);
            status.setText(ModuleUiStrings.get(activity, R.string.comment_ai_work_status,
                    "%1$s · 当前作品", models.selected().name));
            panel.addView(status);
            ScrollView scroll = new ScrollView(activity);
            LinearLayout body = new LinearLayout(activity);
            body.setOrientation(LinearLayout.VERTICAL);
            answer = new TextView(activity);
            answer.setTextIsSelectable(true);
            answer.setTag("comment.ai.413.answer");
            body.addView(answer);
            scroll.addView(body);
            panel.addView(scroll, new LinearLayout.LayoutParams(-1, 0, 1f));
            resultButton = new Button(activity);
            resultButton.setTag("comment.ai.413.videos");
            resultButton.setVisibility(View.GONE);
            resultButton.setOnClickListener(button -> toggleResults());
            body.addView(resultButton);
            resultRows = new LinearLayout(activity);
            resultRows.setTag("comment.ai.413.video_list");
            resultRows.setVisibility(View.GONE);
            resultRows.setOrientation(LinearLayout.VERTICAL);
            body.addView(resultRows);
            input = new EditText(activity);
            input.setHint(ModuleUiStrings.get(activity, R.string.comment_ai_work_prompt_hint, "询问当前作品"));
            input.setTag("comment.ai.413.question");
            input.setFilters(new InputFilter[]{new InputFilter.LengthFilter(2000)});
            input.setMaxLines(3);
            panel.addView(input);
            LinearLayout actions = new LinearLayout(activity);
            Button back = new Button(activity);
            back.setTag("comment.ai.413.back");
            back.setAllCaps(false);
            back.setText(ModuleUiStrings.get(activity, R.string.comment_ai_work_back, "返回抖音分析"));
            back.setOnClickListener(button -> {
                if (session == this) CommentAi413Hook.this.dismiss();
            });
            sendButton = new Button(activity);
            sendButton.setTag("comment.ai.413.send");
            sendButton.setText(ModuleUiStrings.get(activity, R.string.comment_ai_work_send, "发送"));
            sendButton.setOnClickListener(button -> send(input.getText().toString()));
            actions.addView(back, new LinearLayout.LayoutParams(0, -2, 1f));
            actions.addView(sendButton, new LinearLayout.LayoutParams(0, -2, 1f));
            panel.addView(actions);
        }

        boolean show(String prompt) {
            String question = prompt == null || prompt.trim().isEmpty() ? "总结这条内容" : prompt.trim();
            input.setText(question);
            if (!entry.mount(panel)) return false;
            panel.requestFocus();
            main.postDelayed(check, 350);
            return true;
        }

        boolean matches(Entry entry, String workId, String account, long accountEpoch) {
            return !released && this.entry == entry && this.workId.equals(workId)
                    && this.account.equals(account) && this.accountEpoch == accountEpoch && ownsView();
        }

        boolean ownsAccount() {
            return account.equals(NativeFollowLists.currentAccountUid())
                    && FollowListSnapshot.current().accountEpoch == accountEpoch;
        }

        boolean ownsView() {
            if (released || closed || session != this || !entry.ownsPage() || !panel.isShown()
                    || panel.getParent() != entry.root.get() || !ownsAccount()) return false;
            Object owner = workOwner.get();
            Object wrapper = entry.wrapper.get();
            try {
                return owner != null && wrapper != null && host.isResumed(fragment.get())
                        && workId.equals(host.workId(host.currentWork(wrapper)))
                        && workId.equals(host.workId(host.currentWork(owner)));
            } catch (ReflectiveOperationException | LinkageError | RuntimeException unavailable) { return false; }
        }

        void send(String raw) {
            String question = raw.trim();
            if (question.isEmpty() || round != null || !ownsView()) return;
            question = question.substring(0, Math.min(2000, question.length()));
            answer.setText("");
            results = Collections.emptyList();
            resultButton.setVisibility(View.GONE);
            resultRows.removeAllViews();
            resultRows.setVisibility(View.GONE);
            status.setText(ModuleUiStrings.get(activity, R.string.comment_ai_work_loading,
                    "正在分析 · %1$s", models.selected().name));
            sendButton.setEnabled(false);
            input.setText("");
            Round next = new Round();
            round = next;
            String prompt = question;
            try {
                next.work = worker.submit(() -> generate(next, prompt));
            } catch (RejectedExecutionException busy) {
                finish(next, null);
            }
        }

        void generate(Round next, String question) {
            try {
                ensure(next);
                CommentAiAnalysisMedia.Result media = CommentAiAnalysisMedia.load(activity.getApplicationContext(), source,
                        next.media, retainedFrames, new CommentAiAnalysisMedia.Read());
                ensure(next);
                String result;
                DouyinSearch observed = next.results.observe(searchBridge);
                try {
                    result = client.replyCommentAnalysis("comment_ai:" + workId, question, document, media,
                            true, models, observed, next::partial, () -> ensure(next));
                    if (media.videoFrames()) retainedFrames = media;
                } catch (Exception failure) {
                    ensure(next);
                    if (!CommentAiAnalysisHook.canRetryTextOnly(failure, !media.images.isEmpty(), next.textSeen)) throw failure;
                    result = textFallback.replyWithSearch("comment_ai:" + workId, question,
                            Collections.emptyList(), models, "", false, document + "\n本轮仅提供作品文字，未提供作品画面。",
                            observed, next::partial);
                }
                ensure(next);
                next.updates.finish(result);
            } catch (CancellationException cancelled) {
                main.post(() -> {
                    if (released || session != this || round != next) return;
                    if (ownsView()) finish(next, null);
                    else CommentAi413Hook.this.dismiss();
                });
            } catch (Exception failure) {
                main.post(() -> finish(next, null));
            }
        }

        void ensure(Round next) {
            if (released || closed || round != next || next.cancelled
                    || Thread.currentThread().isInterrupted() || !ownsAccount()) throw new CancellationException();
        }

        void finish(Round next, String result) {
            if (round != next || !ownsView()) return;
            if (result != null) {
                answer.setText(result);
                results = next.results.snapshot();
                if (!results.isEmpty()) {
                    resultButton.setText(ModuleUiStrings.get(activity, R.string.comment_ai_work_videos_count,
                            "查看相关视频（%1$d）", results.size()));
                    resultButton.setVisibility(View.VISIBLE);
                }
            }
            status.setText(result == null
                    ? ModuleUiStrings.get(activity, R.string.comment_ai_work_error, "分析失败，可以重新提问")
                    : ModuleUiStrings.get(activity, R.string.comment_ai_work_done, "分析完成 · %1$s", models.selected().name));
            round = null;
            sendButton.setEnabled(true);
        }

        void toggleResults() {
            if (!ownsView() || results.isEmpty()) return;
            if (resultRows.getVisibility() == View.VISIBLE) {
                resultRows.setVisibility(View.GONE);
                return;
            }
            List<DouyinSearch.Item> displayed = results;
            resultRows.removeAllViews();
            for (DouyinSearch.Item item : displayed) {
                String title = item.title.isEmpty()
                        ? ModuleUiStrings.get(activity, R.string.comment_ai_work_video, "抖音作品") : item.title;
                Button row = new Button(activity);
                row.setAllCaps(false);
                row.setText(item.authorName.isEmpty() ? title : ModuleUiStrings.get(activity,
                        R.string.comment_ai_work_video_with_author, "%1$s · %2$s", title, item.authorName));
                row.setOnClickListener(view -> {
                    if (!ownsView() || displayed != results) return;
                    try {
                        PlaybackBookmarks.route(activity, item.awemeId);
                        CommentAi413Hook.this.dismiss();
                    } catch (ReflectiveOperationException | RuntimeException | LinkageError unavailable) {
                        Toast.makeText(activity, ModuleUiStrings.get(activity, R.string.comment_ai_work_video_unavailable,
                                "暂时无法打开该作品"), Toast.LENGTH_SHORT).show();
                    }
                });
                resultRows.addView(row, new LinearLayout.LayoutParams(-1, -2));
            }
            resultRows.setVisibility(View.VISIBLE);
        }

        void dismiss() {
            released = true;
            main.removeCallbacks(check);
            Round active = round;
            round = null;
            if (active != null) {
                active.cancelled = true;
                active.updates.cancel();
                active.media.cancel();
                if (active.work != null) active.work.cancel(true);
                worker.purge();
            }
            client.cancelCurrentRequest();
            textFallback.cancelCurrentRequest();
            if (input.hasFocus() && input.getWindowToken() != null) {
                InputMethodManager keyboard = activity.getSystemService(InputMethodManager.class);
                if (keyboard != null) keyboard.hideSoftInputFromWindow(input.getWindowToken(), 0);
            }
            entry.unmount(panel, enabled(options));
        }

        final class Round {
            final MediaReadCancellation media = new MediaReadCancellation();
            final CommentAiSearchResults results = new CommentAiSearchResults(workId);
            final CommentAiTextUpdates updates = new CommentAiTextUpdates(main::post, action -> main.post(
                    () -> Choreographer.getInstance().postFrameCallback(ignored -> action.run())), (text, complete) -> {
                if (complete) finish(this, text);
                else if (round == this && ownsView()) {
                    answer.setText(text);
                }
            });
            volatile Future<?> work;
            volatile boolean cancelled;
            volatile boolean textSeen;
            void partial(String text) {
                if (text != null && !text.trim().isEmpty()) textSeen = true;
                updates.partial(text);
            }
        }
    }

    private static final class Host {
        final Class<?> composer;
        final Class<?> aweme;
        final Class<?> fragmentType;
        final Class<?> wrapper;
        final Field context;
        final Field query;
        final Field wrapperWork;
        final Method request;
        final Method scene;
        final Method fragment;
        final Method currentWork;
        final Method aid;
        final Method activity;
        final Method view;
        final Method resumed;
        final Method parent;
        final Method viewCreated;
        final Method destroy;
        final Method dismiss;
        final Method visibility;
        final Method pageChanged;

        Host(Types types) throws Exception {
            Class<?> manager = types.load("X.0O6Z");
            Class<?> parameter = types.load("X.0O5f");
            Class<?> arch = types.load("com.ss.android.ugc.aweme.c2page.common.newarchitecture.context.IC2ArchContext");
            composer = types.load("com.ss.android.ugc.aweme.c2page.impl.newarchitecture.C2ComposerImpl");
            fragmentType = types.load("androidx.fragment.app.Fragment");
            Class<?> fragmentActivity = types.load("androidx.fragment.app.FragmentActivity");
            wrapper = types.load("com.ss.android.ugc.aweme.comment.aianalysis.AIAnalysisWrapperFragmentV2");
            aweme = types.load("com.ss.android.ugc.aweme.feed.model.Aweme");
            context = HostTargets.field(manager, "LIZIZ");
            query = HostTargets.field(parameter, "LIZ");
            wrapperWork = HostTargets.field(wrapper, "a");
            if (context.getType() != arch || query.getType() != String.class || wrapperWork.getType() != aweme)
                throw new NoSuchFieldException("Comment analysis contract");
            request = contract(manager, "LIZIZ", void.class, parameter);
            scene = contract(types.load("X.0Oti"), "LIZ", String.class, arch);
            fragment = contract(composer, "LJIIL", fragmentType);
            currentWork = contract(composer, "LIZJ", Object.class, Class.class);
            aid = contract(aweme, "getAid", String.class);
            activity = contract(fragmentType, "getActivity", fragmentActivity);
            view = contract(fragmentType, "getView", View.class);
            resumed = contract(fragmentType, "isResumed", boolean.class);
            parent = contract(fragmentType, "getParentFragment", fragmentType);
            viewCreated = contract(wrapper, "onViewCreated", void.class, View.class, Bundle.class);
            destroy = contract(wrapper, "onDestroyView", void.class);
            dismiss = contract(wrapper, "I1", void.class, fragmentActivity, String.class);
            visibility = contract(wrapper, "setUserVisibleHint", void.class, boolean.class);
            pageChanged = contract(wrapper, "LLLJ", void.class, types.load("X.0fjv"), boolean.class);
        }

        Object currentWork(Object owner) throws ReflectiveOperationException {
            return wrapper.isInstance(owner) ? wrapperWork.get(owner) : currentWork.invoke(owner, aweme);
        }

        String workId(Object work) throws ReflectiveOperationException {
            return aweme.isInstance(work) ? Objects.toString(aid.invoke(work), "") : "";
        }

        boolean visible(Object fragment) throws ReflectiveOperationException {
            if (!isResumed(fragment)) return false;
            View root = (View) view.invoke(fragment);
            return root != null && root.isAttachedToWindow() && root.isShown();
        }

        boolean isResumed(Object fragment) throws ReflectiveOperationException {
            return fragmentType.isInstance(fragment) && Boolean.TRUE.equals(resumed.invoke(fragment));
        }

        boolean belongsTo(Object fragment, Object ancestor) {
            try {
                for (int depth = 0; depth < 12 && fragment != null; depth++, fragment = parent.invoke(fragment)) {
                    if (fragment == ancestor) return true;
                }
            } catch (ReflectiveOperationException | RuntimeException unavailable) {
                return false;
            }
            return false;
        }

        static Method contract(Class<?> type, String name, Class<?> result, Class<?>... parameters)
                throws NoSuchMethodException {
            Method method = type.getMethod(name, parameters);
            if (method.getReturnType() != result) throw new NoSuchMethodException(type.getName() + "." + name);
            return method;
        }
    }
}
