package com.douai.module.analytics;

import android.database.sqlite.SQLiteDatabase;

import org.json.JSONArray;
import org.json.JSONObject;
import org.junit.After;
import org.junit.Before;
import org.junit.Rule;
import org.junit.Test;
import org.junit.rules.TemporaryFolder;
import org.junit.runner.RunWith;
import org.robolectric.RobolectricTestRunner;
import org.robolectric.annotation.Config;

import java.io.File;
import java.time.Clock;
import java.time.Instant;
import java.time.ZoneId;
import java.time.ZoneOffset;
import java.util.List;

import static org.junit.Assert.*;

@RunWith(RobolectricTestRunner.class)
@Config(manifest = Config.NONE, sdk = 35)
public final class NativeSocialActionsTest {
    @Rule public TemporaryFolder temp = new TemporaryFolder();
    private LocalAnalytics store;
    private File dir;
    private final TestClock clock = new TestClock();

    private static final class TestClock extends Clock {
        Instant now = Instant.parse("2026-11-30T23:59:50Z");
        public Instant instant() { return now; }
        public ZoneId getZone() { return ZoneOffset.UTC; }
        public Clock withZone(ZoneId zone) { return Clock.fixed(now, zone); }
    }

    @Before public void open() throws Exception {
        dir = temp.newFolder();
        store = new LocalAnalytics(dir, clock);
        store.setEnabled(true);
        enable();
    }

    private void enable() {
        for (String kind : List.of("comment","follow","share_im","share_out")) store.reactionAvailable(kind);
    }

    @After public void close() { store.close(); }

    private String visit(String aid, String author) {
        return store.beginVisit(store.generation(), aid, "short_video", author, "作者", List.of("摄影"),
                false, 15000, "manual");
    }

    private JSONObject backup() throws Exception {
        return store.exportBackup().put("context",new JSONObject().put("purpose","").put("feedback",""));
    }

    private JSONArray actions() throws Exception { return backup().getJSONObject("tables").getJSONArray("actions"); }

    private String summary() {
        return String.join("\n", store.snapshot(7).portrait.evidence.behavior.reactionDetails);
    }

    @Test public void lateCommentAndReplyDeduplicateByCidWithoutCountingTheModuleTwice() throws Exception {
        String token = visit("original-work", "owner");
        store.finishVisit(token, 1200, "window_covered");
        var first = store.beginPublication("original-work", false, "manual");
        var duplicate = store.beginPublication("original-work", true, "unknown");
        var reply = store.beginPublication("original-work", true, "automatic");
        var failed = store.beginPublication("original-work", false, "manual");
        assertNull(store.beginPublication("other-work", false, "manual"));
        clock.now = clock.now.plusSeconds(20);
        visit("other-work","other-owner");
        failed.failure();
        failed.success("original-work","unaccepted-cid");
        first.success("original-work","private-cid");
        first.success("original-work","replayed-cid");
        duplicate.success("original-work","private-cid");
        reply.success("original-work","private-reply");
        JSONArray rows = actions();
        assertEquals(2, rows.length());
        for (int i = 0; i < 2; i++) {
            assertEquals(token, rows.getJSONArray(i).getString(2));
            assertEquals("2026-11-30", rows.getJSONArray(i).getString(1));
        }
        assertTrue(summary(), summary().contains("评论成功次数 · 手动 1"));
        assertTrue(summary(), summary().contains("回复成功次数 · 手动 0、自动 1"));
        assertEquals(0, store.snapshot(7).totalFeatureUses);
        assertTrue(store.snapshot(7).portrait.typeActions.isEmpty());
        assertFalse(backup().toString().contains("private-"));
    }

    @Test public void mixedMultiTargetSessionRemainsOneShareAfterRevisitBackupAndReplay() throws Exception {
        String first = visit("original-work","owner");
        var origin = store.captureImShare("original-work");
        var failed = origin.begin("manual","share-session");
        var cancelled = origin.begin("manual","no-confirmation");
        cancelled.failure();
        visit("other-work","owner");
        visit("original-work","owner");
        assertEquals(0, actions().length());
        failed.failure();
        failed.success("original-work","private-msg-invalid");
        origin.begin("manual","share-session").success("original-work","private-msg-1");
        origin.begin("manual","share-session").success("original-work","private-msg-1");
        origin.begin("manual","share-session").success("original-work","private-msg-2");
        JSONObject saved = backup();
        assertFalse(saved.toString().contains("private-msg"));
        assertFalse(saved.toString().contains("share-session"));
        store.replaceBackup(AnalyticsBackup.inspect(saved), () -> {});
        assertNull(origin.begin("manual","late"));
        visit("original-work","owner");
        store.beginImShare("original-work","manual","share-session").success("original-work","private-msg-1");
        JSONArray rows = actions();
        assertEquals(3, rows.length());
        for (int i=0; i<rows.length(); i++) assertEquals(first, rows.getJSONArray(i).getString(2));
        assertTrue(summary(), summary().contains("站内分享成功次数 · 手动 1"));
        assertTrue(summary(), summary().contains("成功目标累计 · 手动 2"));
        store.beginImShare("original-work","unknown","another-session").success("original-work","private-msg-3");
        assertTrue(summary(), summary().contains("站内分享成功次数 · 手动 1、自动 0、来源未知 1"));
        String payload = AnalyticsAiAnalysis.document(store.snapshot(7), 7, "");
        for (String value : List.of("private-msg","share-session",first,"original-work",
                rows.getJSONArray(0).getString(7))) assertFalse(payload.contains(value));
    }

    @Test public void retryRequiresFailedPublicationAndKeepsItsFirstVisit() throws Exception {
        String token = visit("work-a", "owner");
        var post = store.beginPublication("work-a", true, "automatic");
        assertNull(post.retry());
        post.failure();
        visit("work-b","owner");
        var retry = post.retry();
        assertNotNull(retry);
        assertNull(post.retry());
        retry.success("work-a","unique-retry");
        retry.failure();
        assertNull(retry.retry());
        assertEquals(token, actions().getJSONArray(0).getString(2));
        assertEquals("automatic", actions().getJSONArray(0).getString(4));
        var stale = store.beginPublication("work-b",false,"manual");
        stale.failure();
        store.setEnabled(false);
        store.setEnabled(true);
        assertNull(stale.retry());
    }

    @Test public void authorStatePersistsAcrossWorksAndLateConfirmationCannotUndoUnfollow() throws Exception {
        visit("a","author-one");
        assertNull(store.beginFollow("a","author-two",true,"manual",false));
        var early = store.beginFollow("a","author-one",true,"manual",false);
        visit("b","author-one");
        store.beginFollow("b","author-one",false,"manual",true).success("b");
        early.success("a");
        assertEquals(1, actions().length());
        assertTrue(summary(), summary().contains("手动关注 0/2"));
        assertTrue(summary(), summary().contains("取消关注 1 次"));
        store.beginFollow("b","author-one",true,"automatic",false).success("b");
        visit("c","author-one");
        store.beginFollow("c","author-one",true,"manual",false).success("c");
        assertEquals(2, actions().length());
        visit("d","author-two");
        store.beginFollow("d","author-two",true,"manual",false).success("d");
        assertTrue(summary(), summary().contains("手动关注 1/4 段，自动 1"));
        assertFalse(backup().toString().contains("author-one"));
    }

    @Test public void externalIntentHasNoSuccessOrTopicRateAndOldGenerationsCannotReappear() throws Exception {
        visit("a","owner");
        store.externalShareIntent("a","weixin","manual");
        store.externalShareIntent("a","copy","manual");
        store.externalShareIntent("a","im","manual");
        store.externalShareIntent("b","qq","manual");
        assertEquals(2, actions().length());
        assertEquals("entry", actions().getJSONArray(0).getString(5));
        assertTrue(summary().contains("站外分享意图"));
        assertTrue(summary().contains("微信好友 · 手动 1"));
        assertTrue(summary().contains("复制链接 · 手动 1"));
        assertTrue(summary().contains("站内分享成功次数 · 手动 0"));
        assertFalse(store.snapshot(7).portrait.evidence.actionRates.stream().anyMatch(r -> r.action.contains("intent")));
        var send = store.beginImShare("a","manual","session");
        var post = store.beginPublication("a",false,"manual");
        store.clear();
        visit("a","owner");
        send.success("a","message");
        post.success("a","post");
        assertEquals(0, actions().length());
    }

    @Test public void versionFourStorageAndVersionThreeBackupPreserveExistingActions() throws Exception {
        String original = visit("a","owner");
        store.recordAction(store.generation(),"a","copy_text","复制","manual","success");
        JSONObject legacy = backup().put("version",3);
        legacy.getJSONObject("tables").getJSONArray("actions").getJSONArray(0).remove(7);
        store.close();
        try (SQLiteDatabase db = SQLiteDatabase.openDatabase(new File(dir,"usage.db").getAbsolutePath(),null,0)) {
            db.execSQL("CREATE TABLE old_actions AS SELECT id,day,token,feature,source,stage,ts FROM actions");
            db.execSQL("DROP TABLE actions");
            db.execSQL("ALTER TABLE old_actions RENAME TO actions");
            db.setVersion(4);
        }
        store = new LocalAnalytics(dir,clock);
        assertEquals(original, actions().getJSONArray(0).getString(2));
        assertTrue(actions().getJSONArray(0).isNull(7));
        store.replaceBackup(AnalyticsBackup.inspect(legacy), () -> {});
        assertEquals(1, actions().length());
        assertEquals("copy_text", actions().getJSONArray(0).getString(3));
    }

    @Test public void promptCanSelectEachManualSignalAndCountsVisitsSeparatelyFromMessages() throws Exception {
        clock.now = Instant.parse("2026-12-01T08:00:00Z");
        for (int day = 0; day < 3; day++) {
            for (int i = 0; i < 16; i++) {
                int n = day * 16 + i;
                String work = "example-work-" + n, author = "example-author-" + n;
                store.beginVisit(store.generation(), work, "short_video", author, "作者",
                        List.of(i < 8 ? "摄影" : "旅行"), false, 25000, "manual");
                if (i < 2) {
                    store.beginPublication(work,false,"manual").success(work,"first-" + n);
                    store.beginPublication(work,false,"manual").success(work,"second-" + n);
                    store.beginPublication(work,true,"manual").success(work,"reply-" + n);
                    store.beginFollow(work,author,true,"manual",false).success(work);
                    for (String recipient : List.of("a","b"))
                        store.beginImShare(work,"manual","session-" + n).success(work,recipient + n);
                } else if (i >= 8) {
                    store.beginPublication(work,false,"automatic").success(work,"automatic-" + n);
                    store.beginFollow(work,author,true,"automatic",false).success(work);
                    store.externalShareIntent(work,"weixin","manual");
                }
            }
            if (day < 2) clock.now = clock.now.plusSeconds(86400);
        }
        var snapshot = store.snapshot(7);
        assertTrue(summary().contains("评论成功次数 · 手动 12、自动 24"));
        assertTrue(summary().contains("站内分享成功次数 · 手动 6"));
        assertTrue(summary().contains("成功目标累计 · 手动 12"));
        for (String word : List.of("评论", "回复", "关注", "分享")) {
            var focused = snapshot.focused("重点解释" + word);
            var chosen = focused.portrait.evidence.observations.get(0);
            assertTrue(chosen.title, chosen.title.contains(word));
            var evidence = new JSONObject(AnalyticsAiAnalysis.document(focused,7,"")).getJSONArray("selectedEvidence");
            assertEquals(chosen.id, evidence.getJSONObject(0).getString("id"));
            assertTrue(chosen.body, chosen.body.contains("6/24") && chosen.body.contains("0/24"));
        }
    }
}
