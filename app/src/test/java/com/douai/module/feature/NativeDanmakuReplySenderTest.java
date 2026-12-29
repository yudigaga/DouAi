package com.douai.module.feature;

import org.junit.After;
import org.junit.Before;
import org.junit.Test;

import java.util.ArrayList;
import java.util.List;
import java.util.concurrent.ScheduledFuture;
import java.util.concurrent.ScheduledThreadPoolExecutor;
import java.util.concurrent.TimeUnit;
import java.util.concurrent.atomic.AtomicLong;

import static org.junit.Assert.*;

public final class NativeDanmakuReplySenderTest {
    private final AtomicLong account = new AtomicLong(101);
    private final Work work = new Work();
    private final List<String> events = new ArrayList<>();
    private final List<String> logs = new ArrayList<>();
    private final Api api = new Api();
    private final Timer worker = new Timer();
    private NativeDanmakuReplySender sender;

    @Before public void setUp() throws Exception {
        Factory.api = api;
        sender = new NativeDanmakuReplySender(new ClassLoader(getClass().getClassLoader()) {
            @Override public Class<?> loadClass(String name) throws ClassNotFoundException {
                return switch (name) {
                    case "X.1Pyd" -> Factory.class;
                    case "X.1Pba" -> Api.class;
                    case "X.0I2o" -> Highlight.class;
                    case "io.reactivex.Single" -> Single.class;
                    case "io.reactivex.functions.Consumer" -> Callback.class;
                    case "io.reactivex.Scheduler", "io.reactivex.schedulers.Schedulers" -> Scheduler.class;
                    case "io.reactivex.disposables.Disposable" -> Disposable.class;
                    case "com.ss.android.ugc.aweme.feed.model.Aweme" -> Work.class;
                    case "com.ss.android.ugc.aweme.feed.danmaku.model.DanmakuPrivilegeResp" -> Permission.class;
                    case "com.ss.android.ugc.aweme.feed.danmaku.model.SendDanmakuResp" -> Receipt.class;
                    case "com.ss.android.ugc.aweme.base.api.BaseResponse" -> Response.class;
                    default -> super.loadClass(name);
                };
            }
        }, account::get, logs::add, worker);
    }

    @After public void tearDown() throws Exception {
        sender.close();
        assertTrue(worker.awaitTermination(3, TimeUnit.SECONDS));
        Factory.api = null;
    }

    private void drain() throws Exception {
        worker.submit(() -> { }).get(3, TimeUnit.SECONDS);
    }

    private void send(String text) throws Exception {
        CommentReplyEvent event = CommentReplyEvent.danmaku("notice", "12", "77", "33", "102",
                "sender", "incoming", "original", 123, work, new CommentReplyEvent.Danmaku(101, 950, true));
        sender.send(event, text, null, () -> true, () -> events.add("barrier"),
                () -> events.add("accepted"), events::add, id -> events.add("id=" + id));
        drain();
    }

    private void allow() throws Exception {
        api.privilege.success.accept(new Permission());
        drain();
    }

    @Test public void sendsTextToTheIncomingDanmakuAndBindsOnlyItsOwnReceipt() throws Exception {
        send("  好的\r\n谢谢  ");
        assertTrue(sender.isTextOnly());
        assertTrue(events.isEmpty());
        assertNull(api.publish.success);
        allow();
        assertEquals("12", api.aid);
        assertEquals("77", api.parent);
        assertEquals("101", api.user);
        assertTrue(api.author);
        assertEquals(899, api.offset);
        assertEquals(api.offset, api.inputOffset);
        assertEquals("好的谢谢", api.text);
        assertEquals(List.of("barrier", "accepted"), events);
        api.privilege.error.accept(new IllegalStateException());
        api.publish.success.accept(new Receipt("88"));
        api.publish.success.accept(new Receipt("99"));
        drain();
        assertEquals(List.of("barrier", "accepted", "id=88", "sent"), events);
    }

    @Test public void refusesBlankOversizeAndProhibitedInputsBeforeSending() throws Exception {
        send(" \n | ");
        send("界".repeat(NativeDanmakuReplySender.MAX_LENGTH + 1));
        work.danmakuControl.isPostDenied = true;
        send("test");
        work.danmakuControl.isPostDenied = false;
        work.danmakuControl.enableDanmaku = false;
        send("test");
        assertEquals(List.of("failed", "failed", "cancelled", "cancelled"), events);
        assertNull(api.privilege.success);
        assertNull(api.publish.success);
    }

    @Test public void rechecksAccountAndWorkAfterThePermissionResponse() throws Exception {
        send("hello");
        account.set(103);
        allow();
        account.set(101);
        send("hello");
        work.id = "21";
        allow();
        assertEquals(List.of("cancelled", "cancelled"), events);
        assertNull(api.publish.success);
    }

    @Test public void aDeniedOrExpiredPermissionCannotReachThePostingBarrier() throws Exception {
        send("hello");
        Permission denied = new Permission();
        denied.isDenied = true;
        api.privilege.success.accept(denied);
        drain();
        send("hello");
        worker.expire();
        allow();
        assertEquals(List.of("cancelled", "failed"), events);
        assertNull(api.publish.success);
        assertTrue(api.privilege.cancel.disposed);
    }

    @Test public void noRetrySignalAfterAnUncertainTransportFailure() throws Exception {
        send("hello");
        allow();
        api.publish.error.accept(new IllegalStateException("private response"));
        drain();
        assertEquals(List.of("barrier", "accepted", "submitted"), events);
        assertFalse(logs.toString().contains("private response"));
    }

    @Test public void missingReceiptKeepsTheSubmissionClaim() throws Exception {
        send("hello");
        allow();
        api.publish.success.accept(new Receipt(""));
        drain();
        assertEquals(List.of("barrier", "accepted", "submitted"), events);
    }

    @Test public void explicitRejectionDoesNotRecordASuccess() throws Exception {
        send("hello");
        allow();
        Receipt rejected = new Receipt("91");
        rejected.status_code = 9;
        api.publish.success.accept(rejected);
        drain();
        assertEquals(List.of("barrier", "accepted", "failed"), events);
    }

    @Test public void expiryDisposesOnlyThePendingRequestAndIgnoresItsLateCallback() throws Exception {
        send("hello");
        allow();
        worker.expire();
        api.publish.success.accept(new Receipt("88"));
        drain();
        assertTrue(api.publish.cancel.disposed);
        assertEquals(List.of("barrier", "accepted", "submitted"), events);
    }

    @Test public void closeDuringPostReportsUnknownExactlyOnce() throws Exception {
        send("hello");
        allow();
        sender.close();
        assertTrue(worker.awaitTermination(3, TimeUnit.SECONDS));
        api.publish.success.accept(new Receipt("88"));
        assertTrue(api.publish.cancel.disposed);
        assertEquals(List.of("barrier", "accepted", "submitted"), events);
    }

    private static final class Timer extends ScheduledThreadPoolExecutor {
        private Runnable timeout;
        Timer() { super(1); }
        @Override public ScheduledFuture<?> schedule(Runnable action, long delay, TimeUnit unit) {
            if (unit == TimeUnit.SECONDS && delay > 0) timeout = action;
            return super.schedule(action, delay, unit);
        }
        void expire() { execute(timeout); }
    }

    public static final class Factory {
        static Api api;
        public static Api LIZ() { return api; }
    }

    public static final class Highlight {
        public static Object LIZ(Work work) { return null; }
    }

    public static final class Work {
        String id = "12";
        public Control danmakuControl = new Control();
        public String getAid() { return id; }
        public String getAuthorUid() { return "101"; }
        public Video getVideo() { return new Video(); }
        public boolean getAd() { return false; }
    }
    public static final class Video { public int x = 900; }
    public static final class Control { public boolean enableDanmaku = true, isPostDenied; }
    public static class Response { public int status_code, error_code; }
    public static final class Permission extends Response { public boolean isDenied; }
    public static final class Receipt extends Response {
        public String danmaKuId;
        Receipt(String id) { danmaKuId = id; }
    }

    public interface Callback { void accept(Object value); }
    public static final class Scheduler { public static Scheduler io() { return new Scheduler(); } }
    public static final class Disposable {
        boolean disposed;
        public void dispose() { disposed = true; }
    }
    public static final class Single {
        Callback success, error;
        final Disposable cancel = new Disposable();
        public Single subscribeOn(Scheduler scheduler) { return this; }
        public Disposable subscribe(Callback success, Callback error) {
            this.success = success;
            this.error = error;
            return cancel;
        }
    }

    public static final class Api {
        final Single privilege = new Single(), publish = new Single();
        String aid, user, parent;
        CharSequence text;
        long inputOffset, offset;
        boolean author;

        public Single getDanmakuPrivilege(String item, String highlight, String token) {
            return privilege;
        }

        public Single LJFF(String aid, long inputOffset, long offset, CharSequence text, String user,
                           Integer bonus, Integer pendant, Integer material, String from, String previous, int ad,
                           boolean author, String highlight, String token, int type, String parent, long elapsed,
                           long inputTime, String edit, String extra) {
            this.aid = aid;
            this.inputOffset = inputOffset;
            this.offset = offset;
            this.text = text;
            this.user = user;
            this.author = author;
            this.parent = parent;
            return publish;
        }
    }
}
