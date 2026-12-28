package com.douai.module.analytics;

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

import java.time.Clock;
import java.time.Instant;
import java.time.ZoneId;
import java.time.ZoneOffset;
import java.util.List;
import static org.junit.Assert.*;

@RunWith(RobolectricTestRunner.class)
@Config(manifest = Config.NONE, sdk = 35)
public class NativeReactionTest {
    @Rule public TemporaryFolder temporary = new TemporaryFolder();
    private final TestClock clock = new TestClock();
    private LocalAnalytics store;

    private static final class TestClock extends Clock {
        Instant now = Instant.parse("2026-12-01T23:59:40Z");
        public ZoneId getZone() { return ZoneOffset.UTC; }
        public Clock withZone(ZoneId zone) { return Clock.fixed(now, zone); }
        public Instant instant() { return now; }
    }

    @Before public void create() throws Exception {
        store = new LocalAnalytics(temporary.newFolder(), clock);
        store.setEnabled(true);
        store.reactionAvailable("like");
        store.reactionAvailable("collect");
    }

    @After public void close() { store.close(); }

    private String visit(String work) {
        return store.beginVisit(store.generation(), work, "image", null, "", List.of("摄影"), false, 0, "manual");
    }

    private JSONArray actions() throws Exception {
        return store.exportBackup().getJSONObject("tables").getJSONArray("actions");
    }

    @Test public void laterCardAndSameWorkRevisitCannotBorrowDelayedResults() throws Exception {
        String first = visit("private-a");
        var like = store.beginReaction("private-a", "like", true, "manual");
        var collect = store.beginReaction("private-a", "collect", true, "manual");
        assertNull(store.beginReaction("wrong-card", "like", true, "manual"));
        assertEquals(0, actions().length());
        clock.now = clock.now.plusSeconds(40);
        visit("private-b");
        like.success("private-a");
        like.success("private-a");
        assertNotEquals(first, visit("private-a"));
        collect.success("private-a");
        JSONArray rows = actions();
        assertEquals(2, rows.length());
        for (int i = 0; i < 2; i++) {
            JSONArray row = rows.getJSONArray(i);
            assertEquals(first, row.getString(2));
            assertEquals("2026-12-01", row.getString(1));
            assertEquals("success", row.getString(5));
        }
        assertEquals(0, store.snapshot(7).totalFeatureUses);
        assertTrue(store.snapshot(7).portrait.typeActions.isEmpty());
        String document = AnalyticsAiAnalysis.document(store.snapshot(7), 7, "");
        JSONObject data = new JSONObject(document);
        assertTrue(data.getJSONArray("chartSources").toString().contains("features"));
        JSONArray details = data.getJSONObject("portraitEvidence").getJSONArray("behaviorDetails");
        StringBuilder behavior = new StringBuilder();
        for (int index = 0; index < details.length(); index++) behavior.append(details.getString(index));
        assertTrue(behavior.toString(), behavior.toString().contains("手动点赞 1/3"));
        assertTrue(behavior.toString(), behavior.toString().contains("手动收藏 1/3"));
        assertFalse(document.contains(first));
        assertFalse(document.contains("private-a"));
    }

    @Test public void duplicatesAndOlderSuccessCannotUndoNewerConfirmation() throws Exception {
        visit("item");
        var original = store.beginReaction("item", "like", true, "manual");
        var cancellation = store.beginReaction("item", "like", false, "manual");
        cancellation.success("item");
        original.success("item");
        store.beginReaction("item", "like", false, "manual").success("item");
        store.beginReaction("item", "like", true, "automatic").success("item");
        store.beginReaction("item", "like", true, "manual").success("item");
        store.beginReaction("item", "collect", true, "unknown").success("item");
        var failed = store.beginReaction("item", "collect", false, "manual");
        failed.failure();
        failed.success("item");
        JSONArray rows = actions();
        assertEquals(3, rows.length());
        assertEquals("work_unlike", rows.getJSONArray(0).getString(3));
        assertEquals("automatic", rows.getJSONArray(1).getString(4));
        assertEquals("unknown", rows.getJSONArray(2).getString(4));
        store.beginReaction("item", "collect", false, "manual").success("item");
        assertEquals("work_uncollect", actions().getJSONArray(3).getString(3));
        store.beginReaction("item", "like", false, "unknown").success("item");
        String report = String.join("\n", store.snapshot(7).portrait.evidence.behavior.reactionDetails);
        assertTrue(report, report.contains("手动点赞 0/1") && report.contains("取消点赞 2 次（手动 1、自动 0、来源未知 1）"));
        assertTrue(report, report.contains("手动收藏 0/1") && report.contains("取消收藏 1 次（手动 1、自动 0、来源未知 0）"));
    }

    @Test public void successAndUndoOnDifferentVisitsSurviveBackupWithTheirOwnSources() throws Exception {
        String original = visit("item");
        store.beginReaction("item", "like", true, "manual").success("item");
        visit("other");
        String undo = visit("item");
        store.beginReaction("item", "like", false, "manual").success("item");
        JSONObject backup = store.exportBackup().put("context", new JSONObject().put("purpose", "").put("feedback",""));
        var pending = store.beginReaction("item", "collect", true, "manual");
        store.replaceBackup(AnalyticsBackup.inspect(backup), () -> {});
        pending.success("item");
        JSONArray events = actions();
        assertEquals(2, events.length());
        assertEquals(original, events.getJSONArray(0).getString(2));
        assertEquals(undo, events.getJSONArray(1).getString(2));
        assertFalse(backup.toString().contains("\"item\""));
    }

    @Test public void failuresMismatchesAdsAndExpiredOperationsNeverCreateReactions() throws Exception {
        visit("a");
        store.beginReaction("a", "like", true, "manual").success("b");
        var pending = store.beginReaction("a", "like", true, "manual");
        store.setEnabled(false);
        assertNull(store.beginReaction("a", "like", true, "manual"));
        store.setEnabled(true);
        visit("a");
        pending.success("a");
        var cleared = store.beginReaction("a", "collect", true, "manual");
        assertEquals(0, actions().length());
        store.clear();
        visit("a");
        cleared.success("a");
        store.beginVisit(store.generation(), "ad", "image", null, "", List.of(), true, 0, "manual");
        assertNull(store.beginReaction("ad","like",true,"manual"));
        visit("old");
        var expired = store.beginReaction("old", "collect", true, "manual");
        clock.now = clock.now.plusSeconds(31 * 86400L);
        expired.success("old");
        assertEquals(0, actions().length());
    }

    @Test public void aReusedVisitCannotTakePendingStateFromAnEarlierHookRegistration() throws Exception {
        visit("a");
        var old = store.beginReaction("a", "like", true, "manual");
        store.detachReactions();
        assertNull(store.beginReaction("a", "collect", true, "manual"));
        store.reactionAvailable("like");
        old.success("a");
        assertEquals(0, actions().length());
        store.beginReaction("a", "like", true, "manual").success("a");
        assertEquals(1, actions().length());
    }
}
