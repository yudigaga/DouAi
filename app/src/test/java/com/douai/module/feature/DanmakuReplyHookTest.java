package com.douai.module.feature;

import android.app.Activity;
import android.content.Context;
import com.douai.module.config.AutomationHistoryStore;
import com.douai.module.config.LocalOptions;
import java.time.Duration;
import java.util.ArrayList;
import java.util.List;
import java.util.Map;
import java.util.function.BooleanSupplier;
import java.util.function.Consumer;
import org.junit.After;
import org.junit.Before;
import org.junit.Test;
import org.junit.runner.RunWith;
import org.robolectric.Robolectric;
import org.robolectric.RobolectricTestRunner;
import org.robolectric.android.util.concurrent.PausedExecutorService;
import org.robolectric.annotation.Config;
import org.robolectric.shadows.ShadowLooper;

import static org.junit.Assert.*;

@RunWith(RobolectricTestRunner.class)
@Config(manifest = Config.NONE, sdk = 35, packageName = "com.douai.module")
public final class DanmakuReplyHookTest {
    private final List<PausedExecutorService> workers = new ArrayList<>();
    private final List<CommentReplyHook> hooks = new ArrayList<>();
    private final Inbox inbox = new Inbox();
    private final TextSender sender = new TextSender();
    private Activity activity;
    private AutomationDispatcher dispatcher;
    private AutomationHistoryStore history;

    @Before public void setUp() {
        activity = Robolectric.buildActivity(Activity.class).setup().get();
        for (String file : List.of("douai_danmaku_reply_ledger", "douai_comment_reply_ledger",
                "douai_automation_limits", "douai_automation_history")) {
            activity.getSharedPreferences(file, Context.MODE_PRIVATE).edit().clear().commit();
        }
        history = new AutomationHistoryStore(activity);
        dispatcher = new AutomationDispatcher(activity, ignored -> { }, worker());
        dispatcher.onActivityResumed(activity);
    }

    @After public void close() {
        for (CommentReplyHook hook : hooks) hook.close();
        dispatcher.close();
        activity.finish();
        ShadowLooper.idleMainLooper();
    }

    @Test public void firstScanBaselinesOldIdsAndTextReplyWaitsForReceiptWithVoiceEnabled() {
        CommentReplyEvent incoming = danmaku("301", 100);
        inbox.events = List.of(danmaku("300", 100), danmaku("302", 101), comment(), incoming, incoming);
        LocalOptions settings = options(false, true, "收到啦");
        CommentReplyHook hook = open(settings, true);
        assertEquals(1, inbox.baselines);
        assertEquals(0, inbox.scans);
        assertTrue(sender.events.isEmpty());
        assertTrue(new CommentReplyLedger(activity, true).contains(100, "300"));
        assertFalse(new CommentReplyLedger(activity).initialized(100));

        hook.requestScan();
        hook.requestScan();
        drain();
        assertEquals(1, AutomationDispatcher.overview(activity, "100").danmakuReplies());
        assertTrue(sender.events.isEmpty());
        advanceDelay();
        assertEquals(List.of(incoming), sender.events);
        assertEquals(List.of("收到啦"), sender.texts);
        assertEquals("sending", history.read(AutomationHistoryStore.REPLY).get(0).status);
        sender.receipts.get(0).accept("sent");
        drain();

        List<AutomationHistoryStore.Entry> replies = history.read(AutomationHistoryStore.REPLY);
        assertEquals(1, replies.size());
        AutomationHistoryStore.Entry entry = replies.get(0);
        assertEquals(AutomationHistoryStore.DANMAKU_REPLY, entry.kind);
        assertEquals(AutomationHistoryStore.DELIVERY_TEXT, entry.deliveryMode);
        assertEquals("sent", entry.status);
        assertEquals("我的原弹幕：时间刚好\n对方的回复：确实", entry.input);
        assertEquals("收到啦", entry.output);
        assertEquals("100", entry.location.accountId);
        assertEquals("900", entry.location.awemeId);
        assertEquals("301", entry.location.messageId);
        assertTrue(entry.location.commentId.isEmpty());
        assertTrue(entry.location.rootCommentId.isEmpty());
        assertTrue(history.read(AutomationHistoryStore.COMMENT_REPLY).isEmpty());
        history.clear(AutomationHistoryStore.REPLY);
        hook.requestScan();
        advanceDelay();
        assertEquals(1, sender.events.size());
        assertTrue(history.read(AutomationHistoryStore.DANMAKU_REPLY).isEmpty());
    }

    @Test public void cancellingDanmakuBeforeGenerationLeavesTheSameCommentIdSendable() {
        LocalOptions settings = options(true, false, "好的");
        CommentReplyHook danmaku = open(settings, true);
        CommentReplyHook comments = open(settings, false);
        assertEquals(2, inbox.baselines);
        CommentReplyEvent comment = comment();
        inbox.events = List.of(danmaku("301", 100), comment);
        danmaku.requestScan();
        comments.requestScan();
        drain();
        AutomationDispatcher.Overview pending = AutomationDispatcher.overview(activity, "100");
        assertEquals(1, pending.danmakuReplies());
        assertEquals(1, pending.commentReplies());
        dispatcher.cancelKind(AutomationHistoryStore.DANMAKU_REPLY);
        advanceDelay();
        assertEquals(List.of(comment), sender.events);
        sender.receipts.get(0).accept("sent");
        drain();
        danmaku.requestScan();
        comments.requestScan();
        advanceDelay();
        assertEquals(List.of(comment), sender.events);
        assertEquals("cancelled", history.read(AutomationHistoryStore.DANMAKU_REPLY).get(0).status);
        assertEquals("sent", history.read(AutomationHistoryStore.COMMENT_REPLY).get(0).status);
        assertEquals(2, history.read(AutomationHistoryStore.REPLY).size());
        assertEquals(1, new AutomationRateLimiter(activity).today(100).repliesToday());
    }

    @Test public void oversizedTextDoesNotEnterNativeSendingOrConsumeAReservation() {
        CommentReplyHook hook = open(options(false, true, "字".repeat(NativeDanmakuReplySender.MAX_LENGTH + 1)), true);
        inbox.events = List.of(danmaku("301", 100));
        hook.requestScan();
        advanceDelay();
        assertTrue(sender.events.isEmpty());
        assertEquals("failed", history.read(AutomationHistoryStore.DANMAKU_REPLY).get(0).status);
        assertEquals(0, new AutomationRateLimiter(activity).today(100).repliesToday());
    }

    @Test public void adjacentRepliesWaitForTheFirstReceiptAndKeepTheirOwnTarget() {
        CommentReplyHook hook = open(options(false, true, "回复\n正文"), true);
        CommentReplyEvent first = danmaku("301", 100), next = danmaku("302", 100);
        inbox.events = List.of(first, next);
        hook.requestScan();
        advanceDelay();
        hook.requestScan();
        advanceDelay();
        assertEquals(List.of(first), sender.events);
        assertEquals("回复正文", sender.texts.get(0));
        sender.receipts.get(0).accept("sent");
        drain();
        hook.requestScan();
        advanceDelay();
        assertEquals(List.of(first, next), sender.events);
        sender.receipts.get(1).accept("sent");
        drain();
    }

    private static LocalOptions options(boolean comments, boolean voice, String body) {
        return new LocalOptions(Map.of("native_auto_reply", true, LocalOptions.DANMAKU_REPLY_ENABLED, true,
                LocalOptions.COMMENT_REPLY_ENABLED, comments, LocalOptions.REPLY_VOICE, voice,
                "reply_mode", "fixed", "auto_message_text", body, "reply_delay_seconds", "2",
                "reply_tip", false, "reply_save_history", true));
    }

    private CommentReplyHook open(LocalOptions settings, boolean danmaku) {
        dispatcher.setOptions(settings);
        CommentReplyHook hook = new CommentReplyHook(activity, settings, dispatcher, inbox, sender,
                new CommentReplyHook.SharedReplyGenerator(), () -> 100L, worker(), worker(), worker(), null, danmaku);
        hooks.add(hook);
        hook.onActivityResumed(activity);
        drain();
        return hook;
    }

    private PausedExecutorService worker() {
        PausedExecutorService worker = new PausedExecutorService();
        workers.add(worker);
        return worker;
    }

    private void drain() {
        int completed;
        do {
            ShadowLooper.idleMainLooper();
            completed = 0;
            for (PausedExecutorService worker : workers) completed += worker.runAll();
        } while (completed > 0);
    }

    private void advanceDelay() {
        drain();
        ShadowLooper.getShadowMainLooper().idleFor(Duration.ofSeconds(2));
        drain();
    }

    private static CommentReplyEvent danmaku(String id, long account) {
        return CommentReplyEvent.danmaku("notice-" + id, "900", id, "200", "101", "对方",
                "确实", "时间刚好", 1000, new Object(), new CommentReplyEvent.Danmaku(account, 4850, false));
    }

    private static CommentReplyEvent comment() {
        return new CommentReplyEvent("notice-301", "900", "301", "200", "101", "对方",
                "同感", "原评论", 1000, new Object(), new Object());
    }

    private static final class Inbox implements CommentReplyHook.Source {
        int baselines, scans;
        List<CommentReplyEvent> events = List.of();
        @Override public long baseline(long account, BooleanSupplier valid) {
            baselines++;
            return 1000;
        }
        @Override public List<String> baselineIds() { return List.of("300"); }
        @Override public List<CommentReplyEvent> scan(long account, long since, BooleanSupplier valid) {
            scans++;
            return events;
        }
    }

    private static final class TextSender implements CommentReplyHook.Sender {
        final List<CommentReplyEvent> events = new ArrayList<>();
        final List<String> texts = new ArrayList<>();
        final List<Consumer<String>> receipts = new ArrayList<>();
        @Override public boolean isTextOnly() { return true; }
        @Override public void send(CommentReplyEvent event, String text, BooleanSupplier valid,
                                   BooleanSupplier beforeSend, Runnable accepted, Consumer<String> result) {
            assertTrue(valid.getAsBoolean());
            assertTrue(beforeSend.getAsBoolean());
            events.add(event);
            texts.add(text);
            receipts.add(result);
            accepted.run();
        }
    }
}
