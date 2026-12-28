package com.douai.module.analytics;

import android.database.sqlite.SQLiteDatabase;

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
import java.time.LocalDate;
import java.time.ZoneId;
import java.time.ZoneOffset;
import java.util.List;

import static org.junit.Assert.*;

@RunWith(RobolectricTestRunner.class)
@Config(manifest = Config.NONE, sdk = 35)
public final class BrowsingBehaviorTest {
    @Rule public final TemporaryFolder temp = new TemporaryFolder();
    private final TestClock clock = new TestClock();
    private LocalAnalytics store;
    private File directory;

    @Before public void setup() throws Exception {
        directory = temp.newFolder();
        store = new LocalAnalytics(directory, clock);
        store.setEnabled(true);
    }
    @After public void close() { store.close(); }

    @Test public void splitsAfterFocusLossAndGapsAndShowsUnsampledIntervalsSeparately() {
        visit("a", "manual", 0, "selection_changed");
        visit("b", "manual", 750, "window_covered");
        visit("c", "system", 300, "selection_changed");
        clock.advance(10_000);
        visit("d", "unknown", 1500, "background");
        BrowsingBehavior b = store.snapshot(7).portrait.evidence.behavior;
        assertEquals(4, b.visits);
        assertEquals(2, b.incompleteIntervals);
        assertEquals(3, b.sessions);
        assertEquals(2550, b.visibleMillis);
        assertTrue(String.join(" ", b.details).contains("50.0%"));
    }

    @Test public void countsManualActionsOncePerVisitAndKeepsSourceDurationAndStageDistinct() {
        String token = begin("a", "manual", 14_000);
        action(token, "a", "save_media", "manual", "entry");
        action(token, "a", "save_media", "manual", "entry");
        action(token, "a", "copy_text", "manual", "request");
        action(token, "a", "copy_text", "automatic", "success");
        action(token, "a", "auto_like", "automatic", "request");
        finish(token, 1500, "selection_changed");
        String next = begin("b", "automatic", 14_000);
        action(token, "a", "copy_text", "manual", "success");
        action(next, "b", "copy_text", "manual", "success");
        finish(next, 1500, "selection_changed");
        visit("c", "unknown", 0, "selection_changed");
        finish(begin("d", "manual", 35_000), 1500, "selection_changed");
        BrowsingBehavior b = store.snapshot(7).portrait.evidence.behavior;
        assertEquals(4, b.visits);
        assertEquals(1, b.saved);
        assertEquals(1, b.copied);
        assertEquals(2, b.manual);
        assertEquals(1, b.unknown);
        assertEquals(1, b.automatic);
        String text = String.join(" ", b.details);
        assertTrue(text, text.contains("手动到达") && text.contains("自动到达"));
        assertTrue(text, text.contains("不足 15 秒") && text.contains("15–59 秒"));
    }

    @Test public void usesVisitDateAcrossMidnightAndLeavesExpiredDaysInLongTermTotals() {
        visit("day-one", "manual", 750, "selection_changed");
        store.snapshot(1);
        clock.set("2026-01-30T23:59:59Z");
        String token = begin("midnight", "manual", 12_000);
        store.snapshot(1);
        clock.advance(1500);
        action(token, "midnight", "copy_text", "manual", "success");
        store.finishVisit(token, 1500, "selection_changed");
        AnalyticsSnapshot p = store.snapshot(90);
        assertEquals(2, p.totalViews);
        assertEquals(1, p.hours[23]);
        assertEquals(1, p.portrait.evidence.behavior.visits);
        assertEquals(1, p.portrait.evidence.behavior.copied);
        assertEquals("2026-01-30", p.portrait.evidence.behavior.startDate);
        assertEquals("2026-01-30", p.portrait.evidence.behavior.endDate);
        assertEquals(1, p.portrait.typeActions.size());
        assertEquals(0, store.snapshot(1).portrait.typeActions.size());
        assertTrue(store.snapshot(1).portrait.evidence.behavior.details.isEmpty());
    }

    @Test public void ninetyDayTrendKeepsOnlyThirtyDaysOfActionAndDwellEvidence() {
        LocalDate first = LocalDate.of(2026, 1, 1);
        for (int i = 0; i < 90; i++) {
            clock.set(first.plusDays(i) + "T12:00:00Z");
            String id = "day-" + i;
            String token = begin(id, "manual", 5000);
            action(token, id, "save_media", "manual", "entry");
            finish(token, 750, "selection_changed");
            if (i % 20 == 19) store.snapshot(90);
        }
        AnalyticsSnapshot snapshot = store.snapshot(90);
        BrowsingBehavior b = snapshot.portrait.evidence.behavior;
        assertEquals(90, snapshot.totalViews);
        assertEquals(90, snapshot.totalFeatureUses);
        assertEquals(90, snapshot.portrait.browseDays);
        assertEquals(first.plusDays(60).toString(), b.startDate);
        assertEquals(first.plusDays(89).toString(), b.endDate);
        assertEquals(30, b.sessions);
        assertEquals(30, b.visits);
        assertEquals(30, b.saved);
        assertEquals(30 * 750, b.visibleMillis);
    }

    @Test public void moduleComparisonExcludesAdvertisingAndTrimmedVisitsButKeepsIndependentCounts() {
        String old=begin("old","manual",14_000);
        finish(old,750,"selection_changed");
        long cut=clock.millis()-1;
        String ad=store.beginVisit(store.generation(),"ad","short_video","author","广告",
                List.of("A"),true,14_000,"manual");
        action(ad,"ad","save_media","manual","entry");
        finish(ad,750,"selection_changed");
        String kept=begin("last","manual",14_000);
        action(kept,"last","copy_text","manual","success");
        finish(kept,750,"selection_changed");
        store.snapshot(1);
        try(SQLiteDatabase db=SQLiteDatabase.openDatabase(new File(directory,"usage.db").getPath(),null,0)){
            db.execSQL("UPDATE source_coverage SET trimmed_before=? WHERE source='events'",new Object[]{cut});
        }
        var report=store.snapshot(1);
        assertEquals(3,report.totalViews);
        assertEquals(2,report.totalFeatureUses);
        assertEquals(1,report.advertisementViews);
        var evidence=report.portrait.evidence;
        assertEquals(3,evidence.behavior.visits);
        assertEquals(1,evidence.behavior.actionVisits);
        assertEquals(1,evidence.behavior.copied);
        assertEquals(0,evidence.behavior.saved);
        var copy=evidence.actionRates.stream().filter(r->r.action.equals("copy_text:success")&&r.topic.equals("A")).findFirst().get();
        assertEquals(1,copy.withTopic.denominator);
        assertEquals(1,copy.withTopic.numerator);
    }

    @Test public void retainedSamplesNoteCollectionGapsAndIndependentCapacityTrims() {
        visit("first", "manual", 750, "selection_changed");
        store.snapshot(7);
        store.setEnabled(false);
        clock.advance(400);
        store.setEnabled(true);
        visit("second", "manual", 1500, "selection_changed");
        store.snapshot(7);
        try (SQLiteDatabase db = SQLiteDatabase.openDatabase(new File(directory, "usage.db").getPath(), null, 0)) {
            db.execSQL("INSERT OR REPLACE INTO source_coverage VALUES ('events','available',0,?)", new Object[]{clock.millis()-1700});
            db.execSQL("INSERT INTO queue_gaps VALUES ('2026-01-01','dwell')");
            BrowsingBehavior b = BrowsingBehavior.read(db, LocalDate.parse("2026-01-01"),
                    LocalDate.parse("2026-01-02"), ZoneOffset.UTC);
            assertEquals(2, b.visits);
            assertEquals(1, b.actionVisits);
            assertEquals(2, b.sessions);
            String text = String.join(" ", b.details);
            assertTrue(text, text.contains("裁剪") && text.contains("停采") && text.contains("写入"));
        }
    }

    @Test public void liveRequestsKeepTheOriginalVisitAndResolveSameMillisecondChangesWithoutAds() {
        store.reactionAvailable("like");
        store.reactionAvailable("collect");
        String first=begin("one","manual",12_000);
        var like=store.beginReaction("one","like",true,"manual");
        var collect=store.beginReaction("one","collect",true,"manual");
        finish(first,750,"selection_changed");
        String second=begin("two","automatic",36_000);
        like.success("one");
        like.success("one");
        collect.success("one");
        store.beginReaction("two","like",true,"automatic").success("two");
        store.beginReaction("two","collect",true,"manual").failure();
        finish(second,750,"selection_changed");
        String ad=store.beginVisit(store.generation(),"promo","short_video","author","测试",
                List.of("A"),true,12_000,"manual");
        assertNull(store.beginReaction("promo","like",true,"manual"));
        finish(ad,750,"selection_changed");
        var snapshot=store.snapshot(1).portrait.evidence;
        String text=String.join(" ",snapshot.behavior.reactionDetails);
        assertTrue(text,text.contains("手动点赞 1/2")&&text.contains("自动 1")&&text.contains("手动收藏 1/2"));
        assertTrue(snapshot.behavior.details.stream().anyMatch(line->line.contains("手动到达")&&line.contains("手动点赞 1/1")));
        assertTrue(snapshot.behavior.details.stream().anyMatch(line->line.contains("自动到达")&&line.contains("手动点赞 0/1")));
        var rate=snapshot.actionRates.stream().filter(r->r.action.equals("work_like:success")).findFirst().get();
        assertEquals(1,rate.withTopic.numerator);
        assertEquals(2,rate.withTopic.denominator);
        String revisit=begin("one","manual",12_000);
        store.beginReaction("one","like",false,"manual").success("one");
        store.beginReaction("one","collect",false,"manual").success("one");
        store.beginReaction("one","like",true,"manual").success("one");
        finish(revisit,750,"selection_changed");
        var after=store.snapshot(1).portrait.evidence;
        String changed=String.join(" ",after.behavior.reactionDetails);
        assertTrue(changed,changed.contains("手动点赞 1/3")&&changed.contains("取消点赞 1 次")
                &&changed.contains("手动收藏 0/3")&&changed.contains("取消收藏 1 次"));
    }

    @Test public void confirmedReactionsFollowWorkAndOriginalVisitWithoutPromotingNonManualOrCancelledActions() {
        visit("before","manual",750,"selection_changed");
        long since=clock.millis();
        String first=begin("one","manual",12_000);
        finish(first,750,"selection_changed");
        String second=begin("two","automatic",12_000);
        finish(second,750,"selection_changed");
        String revisit=begin("one","manual",12_000);
        finish(revisit,750,"selection_changed");
        String other=begin("three","unknown",12_000);
        finish(other,750,"selection_changed");
        store.snapshot(1);
        try(SQLiteDatabase db=SQLiteDatabase.openDatabase(new File(directory,"usage.db").getPath(),null,0)){
            db.execSQL("INSERT OR REPLACE INTO source_coverage VALUES ('like','available',?,NULL),('collect','available',?,NULL)",
                    new Object[]{since,since+850});
            reaction(db,revisit,"work_unlike","manual",since+1730);
            reaction(db,first,"work_like","manual",since+120);
            reaction(db,second,"work_like","automatic",since+880);
            reaction(db,other,"work_like","unknown",since+2600);
            reaction(db,second,"work_collect","manual",since+890);
            reaction(db,second,"work_collect","manual",since+890);
            db.execSQL("INSERT INTO actions(day,token,feature,source,stage,ts) VALUES ('2026-01-01',?,'work_like','manual','request',?)",
                    new Object[]{revisit,since+1720});
        }
        var evidence=store.snapshot(1).portrait.evidence;
        String text=String.join(" ",evidence.behavior.reactionDetails);
        assertTrue(text,text.contains("手动点赞 0/4")&&text.contains("自动 1")&&text.contains("未知 1"));
        assertTrue(text,text.contains("取消点赞 1 次")&&text.contains("手动收藏 1/3"));
        assertTrue(evidence.behavior.details.stream().anyMatch(s->s.contains("自动到达")&&s.contains("手动收藏 1/1")));
        assertFalse(text.contains(first));
        var rate=evidence.actionRates.stream().filter(r->r.action.equals("work_like:success")).findFirst().get();
        assertEquals(0,rate.withTopic.numerator);assertEquals(4,rate.withTopic.denominator);
        assertFalse(rate.eligible);
    }

    @Test public void unknownOrTrimmedReactionHistoryIsNotANegativeSample() {
        visit("before","manual",750,"selection_changed");
        long cutoff=clock.millis();
        String later=begin("later","manual",12_000);
        finish(later,750,"selection_changed");
        store.snapshot(1);
        try(SQLiteDatabase db=SQLiteDatabase.openDatabase(new File(directory,"usage.db").getPath(),null,0)){
            db.execSQL("DELETE FROM source_coverage WHERE source IN ('like','collect')");
            var old=BrowsingBehavior.read(db,LocalDate.parse("2026-01-01"),LocalDate.parse("2026-01-01"),ZoneOffset.UTC);
            assertTrue(String.join(" ",old.reactionDetails).contains("覆盖未知"));
            assertFalse(String.join(" ",old.details).contains("手动点赞 0/"));
            db.execSQL("INSERT OR REPLACE INTO source_coverage VALUES ('like','available',0,NULL),('events','available',0,?)",
                    new Object[]{cutoff-1});
            reaction(db,later,"work_like","manual",cutoff+10);
        }
        var e=store.snapshot(1).portrait.evidence;
        String text=String.join(" ",e.behavior.reactionDetails);
        assertTrue(text,text.contains("手动点赞 1/1")&&text.contains("收藏")&&text.contains("覆盖未知"));
        assertFalse(e.actionRates.stream().anyMatch(r->r.action.equals("work_collect:success")));
    }

    private static void reaction(SQLiteDatabase db,String token,String feature,String source,long at){
        db.execSQL("INSERT INTO actions(day,token,feature,source,stage,ts) VALUES ('2026-01-01',?,?,?,'success',?)",
                new Object[]{token,feature,source,at});
    }

    private String begin(String id, String source, long duration) {
        return store.beginVisit(store.generation(), id, "short_video", "author", "测试", List.of("A", "B"),
                false, duration, source);
    }
    private void action(String token, String id, String name, String source, String stage) {
        store.recordAction(store.generation(), token, id, name, name, source, stage);
    }
    private void visit(String id, String source, int ms, String reason) {
        finish(begin(id, source, 14_000), ms, reason);
    }
    private void finish(String token, int ms, String reason) {
        clock.advance(ms);
        store.finishVisit(token, ms, reason);
        clock.advance(100);
    }
    private static final class TestClock extends Clock {
        volatile Instant now = Instant.parse("2026-01-01T00:00:00Z");
        void set(String time) { now = Instant.parse(time); }
        void advance(long ms) { now = now.plusMillis(ms); }
        @Override public ZoneId getZone() { return ZoneOffset.UTC; }
        @Override public Clock withZone(ZoneId zone) { return Clock.fixed(now, zone); }
        @Override public Instant instant() { return now; }
    }
}
