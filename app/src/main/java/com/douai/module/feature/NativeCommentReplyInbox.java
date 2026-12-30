package com.douai.module.feature;

import android.content.Context;

import com.douai.module.config.AutomationHistoryStore;
import com.douai.module.config.LocalOptions;
import com.douai.module.diagnostics.DebugLog;
import com.douai.module.diagnostics.DouAiLog;

import com.douai.module.scan.HostAdaptation;
import com.douai.module.scan.HostScanReport;
import io.github.libxposed.api.XposedInterface;

import java.lang.reflect.Field;
import java.lang.reflect.InvocationTargetException;
import java.lang.reflect.Method;
import java.lang.reflect.Modifier;
import java.util.ArrayList;
import java.util.Comparator;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.HashSet;
import java.util.LinkedHashSet;
import java.util.concurrent.CancellationException;
import java.util.concurrent.Future;
import java.util.concurrent.TimeUnit;
import java.util.concurrent.TimeoutException;
import java.util.function.BooleanSupplier;
import java.util.function.Consumer;
import java.util.function.Supplier;

/** Read-only notice pagination. No notification read state or host UI state is changed. */
final class NativeCommentReplyInbox implements AutoCloseable {
    interface ThreadLookup extends AutoCloseable {
        List<NativeCommentThreadLookup.Match> resolve(long account, List<NativeCommentThreadLookup.Hint> hints,
                                                     BooleanSupplier valid) throws Exception;
        @Override default void close() { }
    }
    enum FailureReason {
        API_INITIALIZATION, API_NOT_READY, REQUEST_INVOKE, REQUEST_FUTURE, REQUEST_WAIT,
        RESPONSE_MODEL, RESPONSE_STATUS, RESPONSE_PAGE, NOTICE_MODEL, BASELINE_TIMESTAMPS,
        BASELINE_LIMIT, PAGINATION_NO_PROGRESS, PAGINATION_LIMIT, ACCOUNT_NOT_READY, ROUTE_RESOLUTION,
        MODEL_RESOLUTION, STATE_MIGRATION, THREAD_LOOKUP
    }

    /** Only module-owned codes and numeric status values may cross the diagnostic boundary. */
    static final class ScanFailure extends IllegalStateException {
        final FailureReason reason;
        final Integer status;
        final PageTrace page;
        ScanFailure(FailureReason reason) { this(reason, null, null, null); }
        ScanFailure(FailureReason reason, Throwable cause) { this(reason, null, cause, null); }
        ScanFailure(FailureReason reason, int status) { this(reason, Integer.valueOf(status), null, null); }
        private ScanFailure(FailureReason reason, Integer status, Throwable cause, PageTrace page) {
            super(reason.name(), cause);
            this.reason = reason;
            this.status = status;
            this.page = page;
        }
    }

    static String failureDiagnostic(Throwable failure) {
        StringBuilder detail = new StringBuilder("type=").append(failure.getClass().getSimpleName());
        Throwable current = failure;
        ScanFailure known = null;
        for (int depth = 0; current != null && depth < 8; depth++) {
            if (known == null && current instanceof ScanFailure) known = (ScanFailure) current;
            Throwable next = current.getCause();
            if (next == null || next == current) break;
            current = next;
        }
        detail.append("; reason=").append(known == null ? "unexpected"
                : known.reason.name().toLowerCase(java.util.Locale.ROOT));
        if (known != null && known.status != null) detail.append("; status=").append(known.status);
        if (known != null && known.page != null) detail.append(known.page.diagnostic());
        if (current != failure) detail.append("; cause=").append(current.getClass().getSimpleName());
        return detail.toString();
    }

    static final int PAGE_SIZE = 20;
    static final int MAX_PAGES = 50;
    private static final int CATCH_UP_PAGES = 5;
    static final int MAX_STALLED_PAGES = 3;
    private static final long REQUEST_TIMEOUT_NANOS = TimeUnit.SECONDS.toNanos(20);
    private final Consumer<String> log;
    private final ThreadLookup threadLookup;
    private final DanmakuReplyResolver danmaku;
    private final Method fetch, accountService, currentUser, parsePush, receivedGroupResolver;
    private final Method commentPayloadResolver, incomingResolver, replyDetailResolver, isReply, generalWork, cloneComment, effectiveCommentUser;
    private final Field api, responseStatus, responseItems, responseMore, responseMax, responseMin;
    private final Field noticeComment, noticeGeneral, noticeId, noticeTime, noticeDisabled, itemDisabled;
    private final Field incoming, originalReply, levelOne, noticeWork, invisible;
    private final Field cid, commentAid, commentUser, commentText, commentTime, commentImages;
    private final Field replyId, replyToReplyId, replyToUserId;
    private final Field uid, nickname, workAid, pushType;
    private final Field detailCurrent, detailInvisible, detailLevelOne, detailParentId, payloadParentId;
    private final Class<?> responseClass, noticeClass, commentNoticeClass, commentClass, userClass, workClass;
    private XposedInterface.HookHandle handle;
    private volatile boolean closed;
    private volatile long scannedThrough;
    private Continuation continuation;
    private record Continuation(long account, int group, long since, long max, long min, long ceiling) {}
    private record PendingParent(String id, String sender, String aid, String parent, long arrival) {}
    private Set<PendingParent> lastMisses = java.util.Collections.emptySet();
    private long lastLookupAccount, lastLookupNanos;
    private List<String> baselineIds = java.util.Collections.emptyList();
    private CommentReplyLedger ledger;
    private AutomationHistoryStore history;
    private Supplier<LocalOptions> options;

    void bindReplies(CommentReplyLedger ledger, AutomationHistoryStore history, Supplier<LocalOptions> options) {
        this.ledger = ledger;
        this.history = history;
        this.options = options;
    }

    NativeCommentReplyInbox(HostScanReport report, ClassLoader loader, Consumer<String> log) throws Exception {
        this(report, loader, log, null);
    }

    NativeCommentReplyInbox(HostScanReport report, ClassLoader loader, Consumer<String> log,
                            ThreadLookup threadLookup) throws Exception {
        this(report, loader, log, threadLookup, null);
    }

    NativeCommentReplyInbox(HostScanReport report, ClassLoader loader, Consumer<String> log,
                            ThreadLookup threadLookup, DanmakuReplyResolver.Lookup danmakuLookup) throws Exception {
        this.log = log;
        this.threadLookup = threadLookup;
        fetch = HostTargets.method(report, "comment_reply_notice_fetch", loader);
        receivedGroupResolver = HostTargets.method(report, "comment_reply_received_group", loader);
        if (!Modifier.isStatic(receivedGroupResolver.getModifiers())
                || receivedGroupResolver.getParameterCount() != 0 || receivedGroupResolver.getReturnType() != int.class) {
            throw new IllegalStateException("Comment reply received group resolver contract changed");
        }
        Class<?> provider = HostTargets.type(report, "comment_reply_notice_provider", loader);
        api = HostTargets.field(provider, "b");
        Class<?>[] expected = {long.class, long.class, int.class, int.class, Integer.class, int.class,
                Integer.class, Integer.class, int.class, String.class, String.class, String.class,
                int.class, String.class, int.class, String.class, int.class, int.class,
                String.class, int.class, int.class, Integer.class, int.class};
        if (!java.util.Arrays.equals(expected, fetch.getParameterTypes())
                || !Future.class.isAssignableFrom(fetch.getReturnType())
                || !Modifier.isStatic(api.getModifiers()) || api.getType() != fetch.getDeclaringClass()) {
            throw new IllegalStateException("Comment reply notice API contract changed");
        }
        responseClass = HostTargets.type(report, "comment_reply_notice_response", loader);
        noticeClass = HostTargets.type(report, "comment_reply_base_notice", loader);
        commentNoticeClass = HostTargets.type(report, "comment_reply_comment_notice", loader);
        commentClass = HostTargets.type(report, "comment_reply_comment_model", loader);
        userClass = HostTargets.type(report, "comment_reply_user_model", loader);
        workClass = HostTargets.type(report, "comment_reply_work_model", loader);
        danmaku = danmakuLookup == null ? null : new DanmakuReplyResolver(noticeClass, userClass, workClass, danmakuLookup);
        effectiveCommentUser = report.getResults().containsKey("comment_reply_comment_user")
                ? HostTargets.method(report, "comment_reply_comment_user", loader) : null;
        if (effectiveCommentUser != null && (Modifier.isStatic(effectiveCommentUser.getModifiers())
                || effectiveCommentUser.getDeclaringClass() != commentClass
                || effectiveCommentUser.getParameterCount() != 0 || effectiveCommentUser.getReturnType() != userClass)) {
            throw new IllegalStateException("Comment reply effective user contract changed");
        }
        Class<?> detailClass = HostTargets.type(report, "comment_reply_reply_detail_model", loader);
        commentPayloadResolver = modelAccessor(report, loader, "comment_reply_notice_comment_model", commentNoticeClass);
        incomingResolver = modelAccessor(report, loader, "comment_reply_notice_incoming", commentClass);
        isReply = HostAdaptation.currentProfile() == HostAdaptation.PROFILE_417
                ? modelAccessor(report, loader, "comment_reply_notice_is_reply", boolean.class) : null;
        detailParentId = isReply == null ? null : field(detailClass, "f", String.class);
        payloadParentId = isReply == null ? null : field(commentNoticeClass, "parentId", String.class);
        replyDetailResolver = modelAccessor(report, loader, "comment_reply_notice_reply_detail", detailClass);
        responseStatus = field(responseClass, "status_code", int.class);
        responseItems = field(responseClass, "items", List.class);
        responseMore = field(responseClass, "hasMore", boolean.class);
        responseMax = field(responseClass, "maxTime", long.class);
        responseMin = field(responseClass, "minTime", long.class);
        noticeComment = field(noticeClass, "commentNotice", commentNoticeClass);
        noticeGeneral = HostTargets.field(noticeClass, "interactiveGeneralNoticeStruct");
        generalWork = noticeGeneral.getType().getMethod("getAweme");
        if (Modifier.isStatic(generalWork.getModifiers()) || generalWork.getReturnType() != workClass) {
            throw new IllegalStateException("Comment reply general work contract changed");
        }
        generalWork.setAccessible(true);
        noticeId = field(noticeClass, "nid", String.class);
        noticeTime = field(noticeClass, "createTime", long.class);
        noticeDisabled = field(noticeClass, "noticeDisable", boolean.class);
        itemDisabled = field(noticeClass, "itemDisable", boolean.class);
        incoming = field(commentNoticeClass, "comment", commentClass);
        originalReply = field(commentNoticeClass, "replyComment", commentClass);
        levelOne = field(commentNoticeClass, "level1Comment", commentClass);
        noticeWork = field(commentNoticeClass, "aweme", workClass);
        invisible = field(commentNoticeClass, "commentUnvisible", int.class);
        detailCurrent = field(detailClass, "a", commentClass);
        detailInvisible = field(detailClass, "b", int.class);
        detailLevelOne = field(detailClass, "e", commentClass);
        cid = field(commentClass, "cid", String.class);
        commentAid = field(commentClass, "awemeId", String.class);
        commentUser = field(commentClass, "user", userClass);
        commentText = field(commentClass, "text", String.class);
        commentTime = field(commentClass, "createTime", long.class);
        replyId = field(commentClass, "replyId", String.class);
        replyToReplyId = field(commentClass, "replyToReplyId", String.class);
        replyToUserId = field(commentClass, "replyToUserId", String.class);
        commentImages = field(commentClass, "imageList", List.class);
        cloneComment = HostTargets.method(report, "comment_reply_comment_clone", loader);
        if (Modifier.isStatic(cloneComment.getModifiers()) || cloneComment.getParameterCount() != 0
                || cloneComment.getDeclaringClass() != commentClass
                || cloneComment.getReturnType() != Object.class && cloneComment.getReturnType() != commentClass) {
            throw new IllegalStateException("Comment reply clone contract changed");
        }
        uid = field(userClass, "uid", String.class);
        nickname = field(userClass, "nickname", String.class);
        workAid = field(workClass, "aid", String.class);
        accountService = HostTargets.method(report, "media_account_service", loader);
        currentUser = HostTargets.method(report, "media_current_user", loader);
        if (!Modifier.isStatic(accountService.getModifiers()) || currentUser.getReturnType() != userClass) {
            throw new IllegalStateException("Comment reply account contract changed");
        }
        parsePush = HostTargets.method(report, "comment_reply_push_parse", loader);
        Class<?> pushClass = HostTargets.type(report, "comment_reply_push_model", loader);
        pushType = field(pushClass, "aggrNoticeType", String.class);
        if (!Modifier.isStatic(parsePush.getModifiers()) || parsePush.getReturnType() != pushClass) {
            throw new IllegalStateException("Comment reply push contract changed");
        }
    }

    static NativeCommentReplyInbox install(XposedInterface framework, HostScanReport report,
                                          ClassLoader loader, Context context, Consumer<String> log,
                                          Runnable incomingSignal) throws Exception {
        return install(framework, report, loader, context, log, incomingSignal, false);
    }

    static NativeCommentReplyInbox install(XposedInterface framework, HostScanReport report, ClassLoader loader,
                                          Context context, Consumer<String> log, Runnable incomingSignal,
                                          boolean danmaku) throws Exception {
        NativeCommentReplyInbox inbox = danmaku
                ? new NativeCommentReplyInbox(report, loader, log, null, new NativeDanmakuDetails(loader)::fetch)
                : forHost(report, loader, context, log);
        try {
            Method receive = HostTargets.method(report, "comment_reply_push_receive", loader);
            if (receive.getParameterTypes().length != 2
                    || receive.getParameterTypes()[0] != inbox.parsePush.getParameterTypes()[0]
                    || receive.getParameterTypes()[1] != boolean.class) {
                throw new IllegalStateException("Comment reply push receiver contract changed");
            }
            String hookId = danmaku ? "DouAi.DanmakuReply.Incoming" : "DouAi.CommentReply.Incoming";
            inbox.handle = framework.hook(receive).setId(hookId)
                    .setExceptionMode(XposedInterface.ExceptionMode.PASSTHROUGH).intercept(chain -> {
                        try {
                            if (!inbox.closed && inbox.isCommentPush(chain.getArg(0))) incomingSignal.run();
                        } catch (Exception failure) {
                            inbox.safeLog("Comment reply push observation failed: " + failure.getClass().getSimpleName());
                        }
                        return chain.proceed();
                    });
            if (inbox.handle == null) throw new IllegalStateException("Empty comment reply push hook");
            return inbox;
        } catch (Exception failure) { inbox.close(); throw failure; }
    }

    static NativeCommentReplyInbox forHost(HostScanReport report, ClassLoader loader, Context context,
                                          Consumer<String> log) throws Exception {
        ThreadLookup lookup;
        try {
            lookup = new NativeCommentThreadLookup(report, loader, log, NativeCommentThreadLookup.preferencesStore(context));
        } catch (Exception | LinkageError unavailable) {
            if (!HostAdaptation.is413Or417()) throw unavailable;
            lookup = null;
            DouAiLog.event("comment_reply_inbox", "availability", "thread_lookup_unavailable",
                    "error=" + unavailable.getClass().getSimpleName());
        }
        try {
            NativeCommentReplyInbox inbox = new NativeCommentReplyInbox(report, loader, log, lookup);
            if (lookup == null) inbox.safeLog("Comment reply context lookup unavailable");
            return inbox;
        } catch (Exception failure) {
            if (lookup != null) lookup.close();
            throw failure;
        }
    }

    boolean isCommentPush(Object message) throws Exception {
        Object parsed = invoke(parsePush, null, message);
        return parsed != null && (danmaku == null ? "comment" : "danmaku").equals(pushType.get(parsed));
    }

    synchronized long baseline(long account, BooleanSupplier valid) throws Exception {
        continuation = null;
        int group = resolveReceivedGroup(account, valid);
        long newest = 0, max = 0, min = 0;
        Set<String> ids = new LinkedHashSet<>();
        PaginationProgress progress = new PaginationProgress();
        ModelCounts models = new ModelCounts();
        for (int index = 0; index < MAX_PAGES; index++) {
            Page page = page(account, group, max, min, valid);
            for (Object notice : page.items) {
                if (!noticeClass.isInstance(notice)) throw new ScanFailure(FailureReason.NOTICE_MODEL);
                if (danmaku != null) {
                    long time = eventTime(notice, null);
                    newest = Math.max(newest, time);
                    String incomingId = danmaku.incomingId(notice);
                    if (incomingId.isEmpty()) {
                        DanmakuReplyResolver.Hint hint = danmaku.candidate(notice, id(noticeId.get(notice)), time, account);
                        if (hint != null) incomingId = hint.incoming();
                    }
                    if (!incomingId.isEmpty()) ids.add(incomingId);
                    continue;
                }
                NoticeModels model = readModels(notice);
                models.observe(model, account);
                newest = Math.max(newest, eventTime(notice, model.target));
                Object comment = model.target;
                if (comment != null) {
                    String value = id(cid.get(comment));
                    if (!value.isEmpty()) ids.add(value);
                }
            }
            progress.observe(page, index + 1);
            if (newest <= 0 && !page.items.isEmpty()) throw new ScanFailure(FailureReason.BASELINE_TIMESTAMPS);
            // Only finish collecting the newest second, never traverse the full historical inbox.
            if (!page.more || seconds(page.min) > 0 && seconds(page.min) < newest) {
                verifyAccount(account, valid);
                baselineIds = new ArrayList<>(ids);
                if (danmaku != null) {
                    DouAiLog.event("danmaku_reply_inbox", "baseline_ready", "host_pages_evaluated",
                            "pages=" + (index + 1) + ";notices=" + progress.totalItems + ";existing=" + ids.size());
                    return newest > 0 ? newest : System.currentTimeMillis() / 1000;
                }
                DouAiLog.event("comment_reply_inbox", "baseline_ready", "host_pages_evaluated", "pages=" + (index + 1) + ";notices=" + progress.totalItems + ";existing_comments=" + ids.size());
                safeLog("Comment reply inbox baseline ready: pages=" + (index + 1)
                        + "; notices=" + progress.totalItems + "; existing_comments=" + ids.size() + models.diagnostic());
                return newest > 0 ? newest : System.currentTimeMillis() / 1000;
            }
            progress.requireProgress();
            max = page.max;
            min = page.min;
        }
        throw new ScanFailure(FailureReason.BASELINE_LIMIT, null, null, progress.last);
    }

    synchronized List<String> baselineCommentIds() { return new ArrayList<>(baselineIds); }
    long scannedThrough() { return scannedThrough; }

    List<CommentReplyEvent> scan(long account, long sinceSeconds, BooleanSupplier valid) throws Exception {
        return scan(account, sinceSeconds, valid, false);
    }

    synchronized List<CommentReplyEvent> scan(long account, long sinceSeconds, BooleanSupplier valid,
                                               boolean periodic) throws Exception {
        if (sinceSeconds <= 0) throw new IllegalArgumentException("Comment reply scan requires an established baseline");
        Map<String, Integer> skipped = danmaku == null && !DebugLog.isEnabled() ? new LinkedHashMap<>() : null;
        try {
            return scanPages(account, sinceSeconds, valid, periodic, skipped);
        } finally {
            if (skipped != null) skipped.forEach((reason, count) -> {
                DouAiLog.event("comment_reply_inbox", "notice_skipped", reason.replace(' ', '_'), "count=" + count);
                safeLog("Comment reply notice skipped; count=" + count + "; " + reason);
            });
        }
    }

    private List<CommentReplyEvent> scanPages(long account, long sinceSeconds, BooleanSupplier valid,
                                               boolean periodic, Map<String, Integer> skipped) throws Exception {
        int group = resolveReceivedGroup(account, valid);
        Continuation previous = continuation;
        if (previous != null && (previous.account != account || previous.group != group || previous.since != sinceSeconds)) {
            previous = continuation = null;
        }
        Map<String, CommentReplyEvent> events = new LinkedHashMap<>();
        PaginationProgress progress = new PaginationProgress();
        ModelCounts models = new ModelCounts();
        Map<String, NativeCommentThreadLookup.Hint> hints = new LinkedHashMap<>();
        Map<String, DanmakuReplyResolver.Hint> conversations = new LinkedHashMap<>();
        Set<String> ambiguous = new HashSet<>();
        CommentReplyLedger.ScanIndex indexById = ledger == null ? null : ledger.scanIndex(account);
        int beforeStart = 0, noticeBeforeStart = 0;
        long max = 0, min = 0, newestNotice = 0;
        for (int index = 0; index < MAX_PAGES; index++) {
            Page page = page(account, group, max, min, valid);
            for (Object notice : page.items) {
                if (!noticeClass.isInstance(notice)) throw new ScanFailure(FailureReason.NOTICE_MODEL);
                if (danmaku != null) {
                    long time = eventTime(notice, null);
                    newestNotice = Math.max(newestNotice, time);
                    if (time < sinceSeconds || noticeDisabled.getBoolean(notice) || itemDisabled.getBoolean(notice)) continue;
                    DanmakuReplyResolver.Hint hint = danmaku.candidate(notice, id(noticeId.get(notice)), time, account);
                    if (hint == null || ambiguous.contains(hint.incoming())) continue;
                    if (indexById != null && indexById.blockingStatus(hint.incoming()) != null) continue;
                    DanmakuReplyResolver.Hint prior = conversations.putIfAbsent(hint.incoming(), hint);
                    if (prior != null && (!prior.parent().equals(hint.parent()) || !prior.aid().equals(hint.aid())
                            || !prior.sender().equals(hint.sender()))) {
                        conversations.remove(hint.incoming());
                        ambiguous.add(hint.incoming());
                    }
                    continue;
                }
                NoticeModels model = readModels(notice);
                models.observe(model, account);
                long arrival = eventTime(notice, model.target);
                newestNotice = Math.max(newestNotice, arrival);
                if (arrival > 0 && arrival < sinceSeconds) noticeBeforeStart++;
                if (indexById != null && model.target != null) {
                    String status = indexById.blockingStatus(id(cid.get(model.target)));
                    // A pending claim may still be deferred by a foreground transition.
                    if (status != null && !"pending".equals(status) && !"submitted".equals(status)) continue;
                }
                CommentReplyEvent event = extract(notice, account, model, skipped);
                if (event != null) {
                    if (event.createdAt >= sinceSeconds) events.putIfAbsent(event.incomingId, event);
                    else beforeStart++;
                } else if (threadLookup != null && arrival >= sinceSeconds) {
                    NativeCommentThreadLookup.Hint hint = threadHint(notice, model, account, arrival);
                    if (hint != null) hints.putIfAbsent(hint.incomingId, hint);
                }
            }
            progress.observe(page, index + 1);
            // The host retains both cursors: 0dHG:339-351 -> 0dHH:318/322/540.
            boolean complete = !page.more || seconds(page.min) > 0 && seconds(page.min) < sinceSeconds;
            // Only a ledger-backed reader can safely revisit a delivered slice after restart.
            boolean split = !complete && ledger != null && index + 1 == CATCH_UP_PAGES;
            if (complete || split) {
                if (split) progress.requireProgress();
                verifyAccount(account, valid);
                if (!conversations.isEmpty()) {
                    events.putAll(danmaku.resolve(account, conversations.values(), valid));
                    verifyAccount(account, valid);
                }
                int threadRecovered = 0;
                Set<PendingParent> pending = new HashSet<>();
                for (NativeCommentThreadLookup.Hint hint : hints.values()) {
                    pending.add(new PendingParent(hint.incomingId, hint.senderUid, hint.aid, hint.parentId, hint.createdAt));
                }
                // Keep the heavy history lookup on its minute cadence for identical misses only.
                // Push, resume and delivery rechecks always read fresh evidence.
                boolean unchanged = periodic && account == lastLookupAccount && pending.equals(lastMisses)
                        && System.nanoTime() - lastLookupNanos < TimeUnit.MINUTES.toNanos(1);
                if (!hints.isEmpty() && !unchanged) {
                    List<NativeCommentThreadLookup.Match> matches = java.util.Collections.emptyList();
                    try { matches = threadLookup.resolve(account, new ArrayList<>(hints.values()), valid); }
                    catch (CancellationException failure) { throw failure; }
                    catch (InterruptedException failure) { Thread.currentThread().interrupt(); throw failure; }
                    catch (Exception | LinkageError failure) {
                        ScanFailure known = new ScanFailure(FailureReason.THREAD_LOOKUP, failure);
                        if (events.isEmpty()) throw known;
                        safeLog("Comment reply thread lookup deferred: " + failureDiagnostic(known));
                    }
                    verifyAccount(account, valid);
                    if (matches == null) throw new ScanFailure(FailureReason.THREAD_LOOKUP);
                    for (NativeCommentThreadLookup.Match match : matches) {
                        checkValid(valid);
                        if (match == null || match.hint == null || hints.get(match.hint.incomingId) != match.hint) continue;
                        CommentReplyEvent recovered = threadEvent(match, account);
                        if (recovered == null) continue;
                        if (events.putIfAbsent(recovered.incomingId, recovered) == null) threadRecovered++;
                        hints.remove(recovered.incomingId);
                    }
                    verifyAccount(account, valid);
                    lastLookupAccount = account;
                    lastLookupNanos = System.nanoTime();
                    lastMisses = threadRecovered == 0 ? pending : java.util.Collections.emptySet();
                }
                List<CommentReplyEvent> ordered = new ArrayList<>(events.values());
                ordered.sort(Comparator.comparingLong((CommentReplyEvent event) -> event.createdAt)
                        .thenComparing(event -> event.incomingId));
                long through = previous == null ? newestNotice : Math.min(previous.ceiling, newestNotice);
                for (NativeCommentThreadLookup.Hint hint : hints.values()) through = Math.min(through, Math.max(0, hint.createdAt - 1));
                if (split) {
                    // A later slice cannot prove that the dispatcher accepted this slice's candidates.
                    for (CommentReplyEvent event : ordered) through = Math.min(through, event.createdAt - 1);
                    continuation = new Continuation(account, group, sinceSeconds, page.max, page.min, through);
                    through = 0;
                } else continuation = null;
                scannedThrough = through;
                if (danmaku != null) {
                    DouAiLog.event("danmaku_reply_inbox", "scan_ready", "host_pages_evaluated",
                            "pages=" + (index + 1) + ";notices=" + progress.totalItems + ";pairs=" + conversations.size()
                                    + ";ambiguous=" + ambiguous.size() + ";replies=" + ordered.size() + ";more=" + split);
                    return ordered;
                }
                DouAiLog.event("comment_reply_inbox", "scan_ready", "host_pages_evaluated", "pages=" + (index + 1) + ";notices=" + progress.totalItems + ";replies=" + ordered.size() + ";thread_recovered=" + threadRecovered + ";thread_pending=" + hints.size() + ";watermark_held=" + (through < newestNotice) + ";more=" + split + ";lookup_deferred=" + (!hints.isEmpty() && unchanged));
                safeLog("Comment reply inbox scan complete: pages=" + (index + 1)
                        + "; notices=" + progress.totalItems + "; replies=" + ordered.size()
                        + "; before_start=" + beforeStart + "; notice_before_start=" + noticeBeforeStart
                        + "; thread_recovered=" + threadRecovered + "; thread_pending=" + hints.size()
                        + "; watermark_held=" + (through < newestNotice ? 1 : 0) + models.diagnostic());
                return ordered;
            }
            progress.requireProgress();
            // Read the head every round, then resume the old range with the host's exact cursor pair.
            max = index == 0 && previous != null ? previous.max : page.max;
            min = index == 0 && previous != null ? previous.min : page.min;
        }
        throw new ScanFailure(FailureReason.PAGINATION_LIMIT, null, null, progress.last);
    }

    private int resolveReceivedGroup(long account, BooleanSupplier valid) throws Exception {
        verifyAccount(account, valid);
        if (danmaku != null) return DanmakuReplyResolver.RECEIVED_GROUP;
        Object value;
        try { value = invoke(receivedGroupResolver, null); }
        catch (Exception failure) { throw new ScanFailure(FailureReason.ROUTE_RESOLUTION, failure); }
        if (!(value instanceof Integer) || (Integer) value <= 0) {
            throw new ScanFailure(FailureReason.ROUTE_RESOLUTION);
        }
        verifyAccount(account, valid);
        int group = (Integer) value;
        DouAiLog.event("comment_reply_inbox", "route_resolved", "host_received_comments", "group=" + group);
        safeLog("Comment reply inbox route: source=host_received_comments; group=" + group);
        return group;
    }

    private Page page(long account, int group, long max, long min, BooleanSupplier valid) throws Exception {
        verifyAccount(account, valid);
        Object service;
        try { service = api.get(null); }
        catch (LinkageError unavailable) { throw new ScanFailure(FailureReason.API_INITIALIZATION, unavailable); }
        if (service == null || !fetch.getDeclaringClass().isInstance(service)) {
            throw new ScanFailure(FailureReason.API_NOT_READY);
        }
        // Fetch the native group without marking notifications as read.
        Object value;
        try {
            value = invoke(fetch, service, max, min, PAGE_SIZE, group, Integer.valueOf(0), 0,
                    Integer.valueOf(0), Integer.valueOf(0), 1, "", "", "", -1, "", 0, "", 0, 0, "", 0, 1, null, 0);
        } catch (Exception failure) { throw new ScanFailure(FailureReason.REQUEST_INVOKE, failure); }
        if (!(value instanceof Future<?>)) throw new ScanFailure(FailureReason.REQUEST_FUTURE);
        Future<?> future = (Future<?>) value;
        Object response;
        long deadline = System.nanoTime() + REQUEST_TIMEOUT_NANOS;
        try {
            while (true) {
                checkValid(valid);
                long remaining = deadline - System.nanoTime();
                if (remaining <= 0) throw new TimeoutException("Comment reply notice request timed out");
                try { response = future.get(Math.min(remaining, TimeUnit.MILLISECONDS.toNanos(500)), TimeUnit.NANOSECONDS); break; }
                catch (TimeoutException waiting) { if (System.nanoTime() >= deadline) throw waiting; }
            }
        } catch (Exception failure) {
            future.cancel(true);
            if (failure instanceof InterruptedException) Thread.currentThread().interrupt();
            if (failure instanceof CancellationException || failure instanceof InterruptedException
                    || failure instanceof TimeoutException) throw failure;
            throw new ScanFailure(FailureReason.REQUEST_WAIT, failure);
        }
        verifyAccount(account, valid);
        if (!responseClass.isInstance(response)) throw new ScanFailure(FailureReason.RESPONSE_MODEL);
        int status = responseStatus.getInt(response);
        if (status != 0) throw new ScanFailure(FailureReason.RESPONSE_STATUS, status);
        Object list = responseItems.get(response);
        boolean more = responseMore.getBoolean(response);
        if (list == null && more || list != null && !(list instanceof List<?>)) {
            throw new ScanFailure(FailureReason.RESPONSE_PAGE);
        }
        return new Page(list == null ? java.util.Collections.emptyList() : new ArrayList<>((List<?>) list),
                more, responseMax.getLong(response), responseMin.getLong(response));
    }

    CommentReplyEvent extract(Object notice, long account) throws Exception {
        if (!noticeClass.isInstance(notice)) throw new ScanFailure(FailureReason.NOTICE_MODEL);
        return extract(notice, account, readModels(notice), null);
    }

    private CommentReplyEvent extract(Object notice, long account, NoticeModels models,
                                      Map<String, Integer> skipped) throws Exception {
        String nid = string(noticeId.get(notice));
        Object model = models.payload;
        Object target = models.target;
        if (target == null) return skip(skipped, nid, "unsupported or missing comment notice payload");
        Object legacyTarget = model == null ? null : incoming.get(model);
        String targetId = id(cid.get(target));
        boolean legacyContext = legacyTarget != null && (legacyTarget == target
                || !targetId.isEmpty() && targetId.equals(id(cid.get(legacyTarget))));
        if (noticeDisabled.getBoolean(notice) || itemDisabled.getBoolean(notice)
                || models.detailSelected && detailInvisible.getInt(models.detail) != 0
                || legacyContext && invisible.getInt(model) != 0) {
            return skip(skipped, nid, "disabled or invisible comment");
        }
        // 0dN5 uses the unified incoming resolver; its 0dN2 parent binds the general work.
        Object work = models.general == null ? null : invoke(generalWork, models.general);
        if (work == null && legacyContext) work = noticeWork.get(model);
        if (work == null) return skip(skipped, nid, "missing incoming comment or work");
        String incomingId = id(cid.get(target));
        String aid = id(workAid.get(work));
        String originAid = string(commentAid.get(target));
        Object sender = commentAuthor(target);
        String senderId = sender == null ? "" : id(uid.get(sender));
        boolean nativeWorkBound = models.detailSelected || models.payload != models.legacy;
        if (incomingId.isEmpty() || aid.isEmpty() || senderId.isEmpty()
                || (originAid.isEmpty() ? !nativeWorkBound : !aid.equals(originAid))) {
            return skip(skipped, nid, "incomplete or inconsistent incoming identity");
        }
        String me = Long.toString(account);
        if (me.equals(senderId)) return skip(skipped, nid, "incoming comment is own message");
        String recipient = id(replyToUserId.get(target));
        if (!recipient.isEmpty() && !me.equals(recipient)) {
            return skip(skipped, nid, "incoming reply explicitly addresses another account");
        }
        String direct = id(replyToReplyId.get(target));
        String root = id(replyId.get(target));
        boolean missingRoot = root.isEmpty();
        String parent = direct.isEmpty() ? root : direct;
        // A notice parent_id can also be the work ID. Only use it with a directed
        // recipient and an exact successful publish receipt for this account and work.
        String reference = direct;
        if (reference.isEmpty() && me.equals(recipient)) {
            reference = parentHint(models, legacyContext);
        }
        String sentRoot = ledger == null || reference.isEmpty() || reference.equals(aid)
                ? "" : ledger.publishedRoot(account, aid, reference);
        if (!sentRoot.isEmpty()) {
            if (!root.isEmpty() && !root.equals(sentRoot)) return skip(skipped, nid, "published reply root mismatch");
            root = sentRoot;
            parent = reference;
        }
        if (parent.equals(incomingId) || root.equals(incomingId)) return skip(skipped, nid, "self referencing comment");
        Object original = null;
        boolean parentless = parent.isEmpty();
        if (parentless) {
            original = parentlessOriginal(models, me, aid, incomingId, recipient);
            if (original == null) return skip(skipped, nid, "missing reply parent and verified own recipient context");
            root = parent = id(cid.get(original));
        }
        List<Object> originals = new ArrayList<>();
        if (models.detailSelected) originals.add(detailLevelOne.get(models.detail));
        if (legacyContext) {
            originals.add(originalReply.get(model));
            originals.add(levelOne.get(model));
        }
        for (Object candidate : originals) {
            if (candidate == null || !parent.equals(id(cid.get(candidate)))) continue;
            Object author = commentAuthor(candidate);
            if (author == null || !me.equals(id(uid.get(author)))) {
                return skip(skipped, nid, "referenced comment author is not current account");
            }
            String candidateAid = id(commentAid.get(candidate));
            if (!candidateAid.isEmpty() && !aid.equals(candidateAid)) return skip(skipped, nid, "referenced work differs");
            String candidateRoot = id(replyId.get(candidate));
            if (!candidateRoot.isEmpty() && !root.isEmpty() && !root.equals(candidateRoot)) {
                return skip(skipped, nid, "referenced root differs");
            }
            if (root.isEmpty() && !candidateRoot.isEmpty() && !candidateRoot.equals(parent)) root = candidateRoot;
            original = candidate;
        }
        if (original == null && sentRoot.isEmpty()) return skip(skipped, nid, "cannot prove reply references own comment");
        if (root.isEmpty() || root.equals(incomingId)) return skip(skipped, nid, "missing or conflicting reply root");
        String text = string(commentText.get(target)).trim();
        String originalText = originalText(original, account, aid, root, parent, !sentRoot.isEmpty());
        if (originalText.isEmpty() || text.isEmpty() && !AutomationReplyMedia.hasCommentImages(target)) {
            return skip(skipped, nid, "missing reply content or own comment context");
        }
        long created = eventTime(notice, target);
        if (created <= 0) return skip(skipped, nid, "incoming reply lacks timestamp");
        if (missingRoot) {
            target = copyWithParent(target, root, parent);
            if (target == null) return skip(skipped, nid, "cannot copy verified reply target");
            safeLog("Comment reply parent context restored: evidence=" + (parentless ? "own_recipient_and_level1"
                    : sentRoot.isEmpty() ? "verified_child" : "publish_receipt"));
        }
        return new CommentReplyEvent(nid, aid, incomingId, root,
                senderId, string(nickname.get(sender)), text, originalText, created, work, target, nativeWorkBound, parent);
    }

    private String parentHint(NoticeModels models, boolean legacyMatches) throws Exception {
        if (detailParentId == null) return "";
        String value = models.detailSelected ? id(detailParentId.get(models.detail)) : "";
        return value.isEmpty() && legacyMatches ? id(payloadParentId.get(models.payload)) : value;
    }

    static boolean hasAudio(Object comment) {
        Object audio = HostTargets.read(comment, "commentAudio");
        Object duration = HostTargets.read(audio, "e");
        return duration instanceof Long && (Long) duration > 0 && !id(HostTargets.read(audio, "a")).trim().isEmpty();
    }

    private String originalText(Object parent, long account, String aid, String root, String parentId,
                                boolean confirmed) throws Exception {
        String body = parent == null ? "" : string(commentText.get(parent)).trim();
        if (!body.isEmpty()) return body;
        boolean voice = hasAudio(parent);
        boolean top = root.equals(parentId);
        String kind = top ? AutomationHistoryStore.COMMENT : AutomationHistoryStore.COMMENT_REPLY;
        if ((confirmed || voice) && history != null && options.get().enabled(top ? "comment_save_history" : "reply_save_history")) {
            for (AutomationHistoryStore.Entry entry : history.read(kind)) {
                AutomationHistoryStore.Location location = entry.location;
                if ("sent".equals(entry.status) && kind.equals(entry.kind) && Long.toString(account).equals(location.accountId)
                        && aid.equals(location.awemeId) && (top || root.equals(location.rootCommentId))
                        && parentId.equals(location.commentId) && !parentId.equals(location.messageId)
                        && !entry.output.trim().isEmpty()) return entry.output;
            }
        }
        if (voice) return "（我的语音评论，未提供转写）";
        return confirmed ? "（我的上一条回复，正文不可用）" : "";
    }

    /** Module compatibility inference, requiring both a directed recipient and an own level-one comment. */
    private Object parentlessOriginal(NoticeModels models, String me, String aid,
                                      String incomingId, String recipient) throws Exception {
        if (!models.detailSelected || !me.equals(recipient)) return null;
        Object original = detailLevelOne.get(models.detail);
        if (original == null) return null;
        String originalId = id(cid.get(original));
        Object author = commentAuthor(original);
        String originalAid = id(commentAid.get(original));
        if (originalId.isEmpty() || originalId.equals(incomingId) || author == null
                || !me.equals(id(uid.get(author))) || string(commentText.get(original)).trim().isEmpty() && !hasAudio(original)
                || !id(replyId.get(original)).isEmpty() || !id(replyToReplyId.get(original)).isEmpty()
                || !originalAid.isEmpty() && !aid.equals(originalAid)) return null;
        return original;
    }

    /** Native clone preserves the incoming identity and media; only the private copy gets a root. */
    private Object copyWithParent(Object target, String root, String parent) {
        try {
            Object copy = invoke(cloneComment, target);
            if (copy == target || !commentClass.isInstance(copy)
                    || !java.util.Objects.equals(cid.get(copy), cid.get(target))
                    || !java.util.Objects.equals(commentAid.get(copy), commentAid.get(target))
                    || !java.util.Objects.equals(commentText.get(copy), commentText.get(target))
                    || !java.util.Objects.equals(replyToUserId.get(copy), replyToUserId.get(target))
                    || commentTime.getLong(copy) != commentTime.getLong(target)
                    || commentImages.get(copy) != commentImages.get(target)
                    || !id(replyId.get(copy)).isEmpty() || !id(replyId.get(target)).isEmpty()
                    || !id(replyToReplyId.get(copy)).equals(id(replyToReplyId.get(target)))
                    || !id(replyToReplyId.get(target)).isEmpty() && !parent.equals(id(replyToReplyId.get(target)))) return null;
            // The native clone obtains user via LLLLZLL(), which may select commentUser.
            Object copiedUser = commentAuthor(copy), sourceUser = commentAuthor(target);
            if (copiedUser == null || sourceUser == null
                    || !id(uid.get(sourceUser)).equals(id(uid.get(copiedUser)))) return null;
            replyId.set(copy, root);
            replyToReplyId.set(copy, parent.equals(root) ? "0" : parent);
            return copy;
        } catch (Exception failure) { return null; }
    }

    private Object commentAuthor(Object comment) throws Exception {
        return comment == null ? null : effectiveCommentUser == null ? commentUser.get(comment)
                : invoke(effectiveCommentUser, comment);
    }

    /** A sparse record is only a lookup hint. It never authorizes a reply on its own. */
    private NativeCommentThreadLookup.Hint threadHint(Object notice, NoticeModels models, long account, long arrival) throws Exception {
        Object target = models.target;
        if (target == null || noticeDisabled.getBoolean(notice) || itemDisabled.getBoolean(notice)
                || models.detailSelected && detailInvisible.getInt(models.detail) != 0) return null;
        Object model = models.payload;
        Object legacy = model == null ? null : incoming.get(model);
        String incomingId = id(cid.get(target)), me = Long.toString(account);
        boolean legacyMatches = legacy == target || legacy != null && !incomingId.isEmpty() && incomingId.equals(id(cid.get(legacy)));
        if (legacyMatches && invisible.getInt(model) != 0) return null;
        Object sender = commentAuthor(target);
        String senderId = sender == null ? "" : id(uid.get(sender));
        String to = id(replyToUserId.get(target));
        if (incomingId.isEmpty() || senderId.isEmpty() || me.equals(senderId) || !to.isEmpty() && !me.equals(to)) return null;
        String direct = id(replyToReplyId.get(target)), root = id(replyId.get(target));
        String parentId = direct.isEmpty() ? root : direct;
        if (incomingId.equals(parentId) || incomingId.equals(root)) return null;
        Object work = models.general == null ? null : invoke(generalWork, models.general);
        if (work == null && legacyMatches) work = noticeWork.get(model);
        String boundAid = work == null ? "" : id(workAid.get(work)), repeatedAid = id(commentAid.get(target));
        if (!boundAid.isEmpty() && !repeatedAid.isEmpty() && !boundAid.equals(repeatedAid)) return null;
        if (boundAid.isEmpty()) boundAid = repeatedAid;
        if (!parentId.isEmpty()) {
            // Never use a later lookup to override contrary authorship in the notice.
            Object[] candidates = {models.detailSelected ? detailLevelOne.get(models.detail) : null,
                    legacyMatches ? originalReply.get(model) : null, legacyMatches ? levelOne.get(model) : null};
            for (Object candidate : candidates) {
                if (candidate == null || !parentId.equals(id(cid.get(candidate)))) continue;
                Object author = commentAuthor(candidate);
                // A directed notice can omit its child ID while still carrying somebody else's root.
                if (author != null && !me.equals(id(uid.get(author)))
                        && (!direct.isEmpty() || !me.equals(to))) return null;
                String candidateAid = id(commentAid.get(candidate)), candidateRoot = id(replyId.get(candidate));
                if (!candidateAid.isEmpty() && !boundAid.isEmpty() && !candidateAid.equals(boundAid)
                        || !candidateRoot.isEmpty() && !root.isEmpty() && !candidateRoot.equals(root)) return null;
            }
        }
        Object original = null;
        if (isReply != null) {
            if (models.detailSelected) original = detailLevelOne.get(models.detail);
            if (original == null && legacyMatches) {
                original = levelOne.get(model);
                if (original == null) original = originalReply.get(model);
            }
            // Native parent metadata warrants a read, but cannot prove the reply recipient.
            if (parentId.isEmpty()) parentId = parentHint(models, legacyMatches);
            if (parentId.equals(boundAid)) parentId = "";
            if (original == null && parentId.isEmpty() && to.isEmpty() && !Boolean.TRUE.equals(invoke(isReply, null, notice))) {
                return null;
            }
        }
        return new NativeCommentThreadLookup.Hint(string(noticeId.get(notice)), boundAid, incomingId, senderId,
                arrival, target, work, original, parentId);
    }

    /** Independently recheck the complete raw thread model before handing it to generation or publishing. */
    private CommentReplyEvent threadEvent(NativeCommentThreadLookup.Match match, long account) throws Exception {
        Object target = match.incoming, original = match.original, parent = match.parent, work = match.work;
        NativeCommentThreadLookup.Hint hint = match.hint;
        if (!commentClass.isInstance(target) || !commentClass.isInstance(original) || !workClass.isInstance(work)
                || !commentClass.isInstance(hint.target) || !commentClass.isInstance(parent) || hint.createdAt <= 0) return null;
        String me = Long.toString(account), aid = id(workAid.get(work)), incomingId = id(cid.get(target));
        String root = id(cid.get(original)), parentId = id(cid.get(parent));
        Object author = commentAuthor(parent), sender = commentAuthor(target), hintedSender = commentAuthor(hint.target);
        if (aid.isEmpty() || incomingId.isEmpty() || root.isEmpty() || root.equals(incomingId)
                || !hint.incomingId.equals(incomingId) || !hint.incomingId.equals(id(cid.get(hint.target)))
                || !hint.aid.isEmpty() && !hint.aid.equals(aid)
                || author == null || !me.equals(id(uid.get(author))) || sender == null || hintedSender == null
                || !hint.senderUid.equals(id(uid.get(sender))) || !hint.senderUid.equals(id(uid.get(hintedSender)))
                || me.equals(hint.senderUid) || !id(replyId.get(original)).isEmpty() || !id(replyToReplyId.get(original)).isEmpty()
                || !root.equals(id(replyId.get(target)))) return null;
        String direct = id(replyToReplyId.get(target));
        if (parentId.isEmpty() || parentId.equals(incomingId)
                || !parentId.equals(direct.isEmpty() ? root : direct)) return null;
        Object rootAuthor = commentAuthor(original);
        if (rootAuthor == null || id(uid.get(rootAuthor)).isEmpty()) return null;
        if (parentId.equals(root)) {
            if (!me.equals(id(uid.get(rootAuthor))) || !id(replyId.get(parent)).isEmpty()
                    || !id(replyToReplyId.get(parent)).isEmpty()) return null;
        } else if (!root.equals(id(replyId.get(parent)))) return null;
        for (Object comment : new Object[]{target, original, parent, hint.target}) {
            String repeatedAid = id(commentAid.get(comment));
            if (!repeatedAid.isEmpty() && !aid.equals(repeatedAid)) return null;
        }
        for (Object comment : new Object[]{target, hint.target}) {
            String to = id(replyToUserId.get(comment));
            if (!to.isEmpty() && !me.equals(to)) return null;
        }
        // Explicit references in the original notice must agree with the fetched thread.
        String hintedRoot = id(replyId.get(hint.target)), hintedDirect = id(replyToReplyId.get(hint.target));
        if (!hintedRoot.isEmpty() && !root.equals(hintedRoot) || !hintedDirect.isEmpty() && !parentId.equals(hintedDirect)) return null;
        boolean confirmed = ledger != null && root.equals(ledger.publishedRoot(account, aid, parentId));
        String ownText = originalText(parent, account, aid, root, parentId, confirmed);
        String body = string(commentText.get(target)).trim();
        if (ownText.isEmpty() || body.isEmpty() && !AutomationReplyMedia.hasCommentImages(target)) return null;
        return new CommentReplyEvent(hint.noticeId, aid, incomingId, root, hint.senderUid,
                string(nickname.get(sender)), body, ownText, hint.createdAt, work, target, true, parentId);
    }

    /** Watermarks describe notice arrival, including replies published earlier but delivered later. */
    private long eventTime(Object notice, Object comment) throws Exception {
        long created = noticeTime.getLong(notice);
        if (created > 0) return seconds(created);
        return comment == null ? 0 : seconds(commentTime.getLong(comment));
    }

    private Method modelAccessor(HostScanReport report, ClassLoader loader, String id, Class<?> resultType) throws Exception {
        Method method = HostTargets.method(report, id, loader);
        if (!Modifier.isStatic(method.getModifiers()) || method.getReturnType() != resultType
                || !java.util.Arrays.equals(method.getParameterTypes(), new Class<?>[]{noticeClass})) {
            throw new IllegalStateException("Comment reply model accessor contract changed: " + id);
        }
        return method;
    }

    private Object resolveIncoming(Object notice) throws Exception {
        try { return invoke(incomingResolver, null, notice); }
        catch (Exception failure) { throw new ScanFailure(FailureReason.MODEL_RESOLUTION, failure); }
    }

    private NoticeModels readModels(Object notice) throws Exception {
        try {
            Object target = resolveIncoming(notice);
            Object detail = invoke(replyDetailResolver, null, notice);
            return new NoticeModels(noticeComment.get(notice), invoke(commentPayloadResolver, null, notice),
                    target, detail, noticeGeneral.get(notice),
                    detail != null && target != null && detailCurrent.get(detail) == target);
        } catch (ScanFailure failure) { throw failure; }
        catch (Exception failure) { throw new ScanFailure(FailureReason.MODEL_RESOLUTION, failure); }
    }

    private static final class NoticeModels {
        final Object legacy, payload, target, detail, general;
        final boolean detailSelected;
        NoticeModels(Object legacy, Object payload, Object target, Object detail, Object general, boolean detailSelected) {
            this.legacy = legacy; this.payload = payload; this.target = target; this.detail = detail;
            this.general = general; this.detailSelected = detailSelected;
        }
    }

    private final class ModelCounts {
        int legacy, nested, detail, noTarget;
        int parentMissing, recipientOwn, recipientOther, recipientMissing;
        int levelOneOwn, levelOneOther, levelOneMissing, parentContextReady, diagnosticErrors;
        void observe(NoticeModels model, long account) {
            if (model.target == null) noTarget++;
            else if (model.detailSelected) detail++;
            else if (model.payload != model.legacy) nested++;
            else legacy++;
            if (model.target == null) return;
            try {
                if (!id(replyId.get(model.target)).isEmpty() || !id(replyToReplyId.get(model.target)).isEmpty()) return;
                parentMissing++;
                String me = Long.toString(account), recipient = id(replyToUserId.get(model.target));
                if (recipient.isEmpty()) recipientMissing++;
                else if (me.equals(recipient)) recipientOwn++;
                else recipientOther++;
                Object original = model.detailSelected ? detailLevelOne.get(model.detail) : null;
                Object author = original == null ? null : commentAuthor(original);
                if (author == null || id(uid.get(author)).isEmpty()) levelOneMissing++;
                else if (me.equals(id(uid.get(author)))) levelOneOwn++;
                else levelOneOther++;
                Object work = model.general == null ? null : invoke(generalWork, model.general);
                if (work != null && parentlessOriginal(model, me, id(workAid.get(work)),
                        id(cid.get(model.target)), recipient) != null) parentContextReady++;
            } catch (Exception failure) { diagnosticErrors++; }
        }
        String diagnostic() {
            return "; legacy=" + legacy + "; nested=" + nested + "; detail=" + detail + "; no_target=" + noTarget
                    + "; parent_missing=" + parentMissing + "; recipient_own=" + recipientOwn
                    + "; recipient_other=" + recipientOther + "; recipient_missing=" + recipientMissing
                    + "; level1_own=" + levelOneOwn + "; level1_other=" + levelOneOther
                    + "; level1_missing=" + levelOneMissing + "; parent_context_ready=" + parentContextReady
                    + "; diagnostic_errors=" + diagnosticErrors;
        }
    }

    /** Cursor values are opaque; progress can also come from additional notice identities. */
    private final class PaginationProgress {
        final Set<String> cursors = new HashSet<>();
        final Set<String> notices = new HashSet<>();
        int stalled, totalItems;
        PageTrace last;

        PaginationProgress() { cursors.add("0:0"); }

        void observe(Page page, int number) throws Exception {
            boolean newCursor = cursors.add(page.max + ":" + page.min);
            int added = 0;
            for (Object notice : page.items) {
                String nid = id(noticeId.get(notice));
                boolean fresh = !nid.isEmpty() && notices.add("n:" + nid);
                Object target = danmaku == null ? resolveIncoming(notice) : null;
                if (target != null) {
                    String commentId = id(cid.get(target));
                    if (!commentId.isEmpty() && notices.add("c:" + commentId)) fresh = true;
                }
                if (fresh) added++;
            }
            totalItems += page.items.size();
            stalled = newCursor || added > 0 ? 0 : stalled + 1;
            last = new PageTrace(number, page.items.size(), Long.compare(page.max, 0),
                    Long.compare(page.min, 0), newCursor, added, stalled);
        }

        void requireProgress() {
            // 0dU3:838-916 allows bounded requests after empty pages, zero cursors,
            // and repeated cursor pairs. Never turn an incomplete read into a baseline.
            if (stalled >= MAX_STALLED_PAGES) {
                throw new ScanFailure(FailureReason.PAGINATION_NO_PROGRESS, null, null, last);
            }
        }
    }

    private static final class PageTrace {
        final int number, items, maxSign, minSign, added, stalled;
        final boolean newCursor;
        PageTrace(int number, int items, int maxSign, int minSign, boolean newCursor, int added, int stalled) {
            this.number = number; this.items = items; this.maxSign = maxSign; this.minSign = minSign;
            this.newCursor = newCursor; this.added = added; this.stalled = stalled;
        }
        String diagnostic() {
            return "; page=" + number + "; items=" + items + "; max_sign=" + maxSign
                    + "; min_sign=" + minSign + "; new_cursor=" + newCursor
                    + "; new_notices=" + added + "; stalled=" + stalled;
        }
    }

    // InteractiveSessionInteract:34-77/304-317 accepts either seconds or milliseconds at this threshold.
    private static long seconds(long value) { return value >= 10_000_000_000L ? value / 1000 : value; }

    private void verifyAccount(long account, BooleanSupplier valid) throws Exception {
        checkValid(valid);
        Object service = invoke(accountService, null);
        if (account <= 0 || !currentUser.getDeclaringClass().isInstance(service)) {
            throw new ScanFailure(FailureReason.ACCOUNT_NOT_READY);
        }
        Object user = invoke(currentUser, service);
        if (!userClass.isInstance(user) || !Long.toString(account).equals(uid.get(user))) {
            throw new CancellationException("Comment reply account changed");
        }
    }

    private void checkValid(BooleanSupplier valid) {
        if (closed || Thread.currentThread().isInterrupted() || !valid.getAsBoolean()) {
            throw new CancellationException("Comment reply scan no longer valid");
        }
    }

    private CommentReplyEvent skip(Map<String, Integer> skipped, String nid, String reason) {
        if (skipped != null) {
            skipped.merge(reason, 1, Integer::sum);
        } else {
            String reference = DouAiLog.reference(nid);
            DouAiLog.event("comment_reply_inbox", "notice_skipped", reason.replace(' ', '_'), "notice_ref=" + reference);
            safeLog("Comment reply notice skipped; notice_ref=" + reference + "; " + reason);
        }
        return null;
    }
    private void safeLog(String message) { try { log.accept(message); } catch (RuntimeException ignored) { } }
    private static String string(Object value) { return value instanceof String ? (String) value : ""; }
    private static String id(Object value) { String text = string(value); return "0".equals(text) ? "" : text; }
    private static Field field(Class<?> owner, String name, Class<?> expected) throws Exception {
        Field result = HostTargets.field(owner, name);
        if (result.getType() != expected) throw new IllegalStateException("Comment reply model changed: " + name);
        return result;
    }
    private static Object invoke(Method method, Object owner, Object... arguments) throws Exception {
        try { return method.invoke(owner, arguments); }
        catch (LinkageError unavailable) { throw new IllegalStateException("Host notice target is unavailable", unavailable); }
        catch (InvocationTargetException failure) {
            Throwable cause = failure.getCause();
            if (cause instanceof Exception) throw (Exception) cause;
            throw new IllegalStateException("Host notice invocation failed", cause);
        }
    }
    @Override public void close() {
        closed = true;
        if (threadLookup != null) { try { threadLookup.close(); } catch (RuntimeException ignored) { } }
        if (handle != null) { try { handle.unhook(); } catch (RuntimeException ignored) { } handle = null; }
    }
    private static final class Page {
        final List<?> items;
        final boolean more;
        final long max, min;
        Page(List<?> items, boolean more, long max, long min) { this.items = items; this.more = more; this.max = max; this.min = min; }
    }
}
