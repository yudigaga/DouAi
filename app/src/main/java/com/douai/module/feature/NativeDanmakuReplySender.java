package com.douai.module.feature;

import java.lang.reflect.Field;
import java.lang.reflect.Method;
import java.lang.reflect.Modifier;
import java.lang.reflect.Proxy;
import java.util.concurrent.ScheduledFuture;
import java.util.concurrent.ScheduledThreadPoolExecutor;
import java.util.concurrent.TimeUnit;
import java.util.function.BooleanSupplier;
import java.util.function.Consumer;
import java.util.function.LongSupplier;

/** 41.7 video danmaku replies use the host's text-only Single and a parent danmaku ID. */
final class NativeDanmakuReplySender implements CommentReplyHook.Sender {
    static final int MAX_LENGTH = 30;
    private static final long INTERVAL_NANOS = TimeUnit.SECONDS.toNanos(5);
    private final LongSupplier ownAccount;
    private final Consumer<String> log;
    private final ScheduledThreadPoolExecutor worker;
    private final Class<?> consumer, permissionResponse, postResponse;
    private final Method service, checkPost, post, io, subscribeOn, subscribe, dispose;
    private final Method aid, authorUid, video, ad, highlight;
    private final Field control, enabled, denied, duration, status, errorCode, permissionDenied, publishedId;
    private volatile boolean closed;
    private Attempt active;
    private long lastPostNanos;

    NativeDanmakuReplySender(ClassLoader loader, LongSupplier ownAccount, Consumer<String> log) throws Exception {
        this(loader, ownAccount, log, new ScheduledThreadPoolExecutor(1));
    }

    NativeDanmakuReplySender(ClassLoader loader, LongSupplier ownAccount, Consumer<String> log,
                             ScheduledThreadPoolExecutor worker) throws Exception {
        this.ownAccount = ownAccount;
        this.log = log == null ? ignored -> { } : log;
        this.worker = worker;
        worker.setRemoveOnCancelPolicy(true);
        worker.setExecuteExistingDelayedTasksAfterShutdownPolicy(false);
        Class<?> api = NativeDanmakuDetails.hostType(loader, "X.1Pba");
        Class<?> single = loader.loadClass("io.reactivex.Single");
        Class<?> scheduler = loader.loadClass("io.reactivex.Scheduler");
        Class<?> disposable = loader.loadClass("io.reactivex.disposables.Disposable");
        consumer = loader.loadClass("io.reactivex.functions.Consumer");
        Class<?> factory = NativeDanmakuDetails.hostType(loader, "X.1Pyd");
        service = factory.getMethod("LIZ");
        checkPost = api.getMethod("getDanmakuPrivilege", String.class, String.class, String.class);
        post = api.getMethod("LJFF", String.class, long.class, long.class, CharSequence.class,
                String.class, Integer.class, Integer.class, Integer.class, String.class, String.class,
                int.class, boolean.class, String.class, String.class, int.class, String.class,
                long.class, long.class, String.class, String.class);
        io = loader.loadClass("io.reactivex.schedulers.Schedulers").getMethod("io");
        subscribeOn = single.getMethod("subscribeOn", scheduler);
        subscribe = single.getMethod("subscribe", consumer, consumer);
        dispose = disposable.getMethod("dispose");
        consumer.getMethod("accept", Object.class);
        Class<?> aweme = loader.loadClass("com.ss.android.ugc.aweme.feed.model.Aweme");
        aid = aweme.getMethod("getAid");
        authorUid = aweme.getMethod("getAuthorUid");
        video = aweme.getMethod("getVideo");
        duration = video.getReturnType().getField("x");
        ad = aweme.getMethod("getAd");
        Class<?> highlightResolver = NativeDanmakuDetails.hostType(loader, "X.0I2o");
        highlight = highlightResolver.getMethod("LIZ", aweme);
        control = aweme.getField("danmakuControl");
        enabled = control.getType().getField("enableDanmaku");
        denied = control.getType().getField("isPostDenied");
        permissionResponse = loader.loadClass("com.ss.android.ugc.aweme.feed.danmaku.model.DanmakuPrivilegeResp");
        postResponse = loader.loadClass("com.ss.android.ugc.aweme.feed.danmaku.model.SendDanmakuResp");
        Class<?> response = loader.loadClass("com.ss.android.ugc.aweme.base.api.BaseResponse");
        status = response.getField("status_code");
        errorCode = response.getField("error_code");
        permissionDenied = permissionResponse.getField("isDenied");
        publishedId = postResponse.getField("danmaKuId");
        if (!Modifier.isStatic(service.getModifiers()) || service.getReturnType() != api
                || checkPost.getReturnType() != single || post.getReturnType() != single
                || !consumer.isInterface() || subscribe.getReturnType() != disposable
                || !response.isAssignableFrom(permissionResponse) || !response.isAssignableFrom(postResponse)
                || publishedId.getType() != String.class || permissionDenied.getType() != boolean.class)
            throw new NoSuchMethodException("Danmaku reply contract changed");
    }

    @Override public boolean isTextOnly() { return true; }

    static String body(String text) {
        // Match DanmakuInputFragmentNew.wJ before preview and submission.
        return text == null ? "" : text.replaceAll("[\\r|\\n]+", "").trim();
    }

    @Override public void send(CommentReplyEvent event, String text, BooleanSupplier valid,
                               BooleanSupplier beforeSend, Runnable accepted, Consumer<String> result) {
        send(event, text, null, valid, beforeSend, accepted, result, ignored -> { });
    }

    @Override public void send(CommentReplyEvent event, String text, SpeechPreparation.Audio audio, BooleanSupplier valid,
                               BooleanSupplier beforeSend, Runnable accepted, Consumer<String> result,
                               Consumer<String> publishedCommentId) {
        String body = body(text);
        if (audio != null || body.trim().isEmpty() || body.length() > MAX_LENGTH
                || event == null || event.danmaku == null || event.danmaku.offsetMillis() < 0
                || invalid(event.incomingId) || invalid(event.aid) || invalid(event.senderUid)) {
            result.accept("failed");
            return;
        }
        Attempt request = new Attempt(event, body, valid, beforeSend, accepted, result, publishedCommentId);
        if (!enqueue(request::begin)) result.accept("cancelled");
    }

    private static boolean invalid(String id) {
        return id == null || id.isEmpty() || "0".equals(id) || id.chars().anyMatch(Character::isWhitespace);
    }

    private synchronized boolean enqueue(Runnable action) {
        if (closed) return false;
        worker.execute(action);
        return true;
    }

    @Override public synchronized void close() {
        if (closed) return;
        closed = true;
        worker.execute(() -> {
            if (active != null) active.finish(active.submitted ? "submitted" : "cancelled");
            worker.shutdown();
        });
    }

    private void diagnostic(String message) {
        try { log.accept("Danmaku reply " + message); }
        catch (RuntimeException ignored) { /* A diagnostic must not change the send result. */ }
    }

    private final class Attempt {
        final CommentReplyEvent event;
        final String body;
        final BooleanSupplier valid, beforeSend;
        final Runnable accepted;
        final Consumer<String> result, receipt;
        Object api, subscription;
        ScheduledFuture<?> deadline;
        boolean submitted;

        Attempt(CommentReplyEvent event, String body, BooleanSupplier valid, BooleanSupplier beforeSend,
                Runnable accepted, Consumer<String> result, Consumer<String> receipt) {
            this.event = event;
            this.body = body;
            this.valid = valid;
            this.beforeSend = beforeSend;
            this.accepted = accepted;
            this.result = result;
            this.receipt = receipt;
        }

        void begin() {
            if (closed) { result.accept("cancelled"); return; }
            if (active != null) { result.accept("failed"); return; }
            active = this;
            long wait = lastPostNanos == 0 ? 0 : INTERVAL_NANOS - (System.nanoTime() - lastPostNanos);
            if (wait > 0) worker.schedule(this::check, wait, TimeUnit.NANOSECONDS);
            else check();
        }

        private boolean eligible() throws ReflectiveOperationException {
            long account = event.danmaku.account();
            if (closed || !valid.getAsBoolean() || account <= 0 || ownAccount.getAsLong() != account
                    || Long.toString(account).equals(event.senderUid)
                    || !aid.getDeclaringClass().isInstance(event.work) || !event.aid.equals(aid.invoke(event.work))
                    || (boolean) ad.invoke(event.work) || highlight.invoke(null, event.work) != null) return false;
            String author = (String) authorUid.invoke(event.work);
            if (invalid(author) || event.danmaku.author() != Long.toString(account).equals(author)) return false;
            Object flags = control.get(event.work);
            return flags == null || enabled.getBoolean(flags) && !denied.getBoolean(flags);
        }

        private void check() {
            if (active != this) return;
            try {
                if (!eligible()) { finish("cancelled"); return; }
                api = service.invoke(null);
                observe(checkPost.invoke(api, event.aid, null, null));
            } catch (ReflectiveOperationException | RuntimeException | LinkageError failure) {
                diagnostic("permission unavailable");
                finish("failed");
            }
        }

        private void observe(Object single) throws ReflectiveOperationException {
            Object scheduled = subscribeOn.invoke(single, io.invoke(null));
            boolean publication = submitted;
            subscription = subscribe.invoke(scheduled, callback(publication, false), callback(publication, true));
            deadline = worker.schedule(() -> finish(publication ? "submitted" : "failed"),
                    publication ? 30 : 12, TimeUnit.SECONDS);
        }

        private Object callback(boolean publication, boolean error) {
            return Proxy.newProxyInstance(consumer.getClassLoader(), new Class<?>[]{consumer}, (proxy, method, arguments) -> {
                switch (method.getName()) {
                    case "hashCode": return System.identityHashCode(proxy);
                    case "equals": return proxy == arguments[0];
                    case "toString": return "DouAiDanmakuReply";
                    case "accept":
                        Object value = arguments[0];
                        enqueue(() -> received(publication, error, value));
                        return null;
                    default: throw new UnsupportedOperationException(method.getName());
                }
            });
        }

        private void received(boolean publication, boolean error, Object value) {
            if (active != this || submitted != publication) return;
            deadline.cancel(false);
            subscription = null;
            try {
                if (error) {
                    diagnostic(publication ? "transport outcome unknown" : "permission check failed");
                    finish(publication ? "submitted" : "failed");
                } else if (publication) {
                    if (!postResponse.isInstance(value)) { finish("submitted"); return; }
                    if (status.getInt(value) != 0 || errorCode.getInt(value) != 0) { finish("failed"); return; }
                    String id = (String) publishedId.get(value);
                    if (invalid(id) || id.equals(event.incomingId) || id.equals(event.rootId)) {
                        finish("submitted");
                        return;
                    }
                    receipt.accept(id);
                    finish("sent");
                } else if (!permissionResponse.isInstance(value) || status.getInt(value) != 0 || errorCode.getInt(value) != 0) {
                    finish("failed");
                } else if (permissionDenied.getBoolean(value) || !eligible()) {
                    finish("cancelled");
                } else {
                    publish();
                }
            } catch (ReflectiveOperationException | RuntimeException | LinkageError failure) {
                diagnostic("callback unavailable");
                finish(submitted ? "submitted" : "failed");
            }
        }

        private void publish() throws ReflectiveOperationException {
            long position = event.danmaku.offsetMillis();
            Object media = video.invoke(event.work);
            int length = media == null ? 0 : duration.getInt(media);
            if (length > 0) position = Math.min(position, length - 1L);
            String user = Long.toString(event.danmaku.account());
            // The host Single is cold. Commit the durable attempt immediately before subscribing.
            Object single = post.invoke(api, event.aid, position, position, body, user, null, null, null,
                    "message", "", 0, event.danmaku.author(), null, null, 0, event.incomingId, 0L, 0L, "unknown", null);
            if (!eligible() || !beforeSend.getAsBoolean()) { finish("cancelled"); return; }
            submitted = true;
            lastPostNanos = System.nanoTime();
            observe(single);
            accepted.run();
        }

        private void finish(String outcome) {
            if (active != this) return;
            active = null;
            if (deadline != null) deadline.cancel(false);
            if (subscription != null) {
                try { dispose.invoke(subscription); }
                catch (ReflectiveOperationException | RuntimeException | LinkageError failure) {
                    diagnostic("subscription disposal failed");
                }
            }
            result.accept(outcome);
        }
    }
}
