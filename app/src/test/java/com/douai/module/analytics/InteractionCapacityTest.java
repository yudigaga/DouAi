package com.douai.module.analytics;

import android.database.sqlite.SQLiteDatabase;
import org.json.JSONObject;
import org.junit.Rule;
import org.junit.Test;
import org.junit.rules.TemporaryFolder;
import org.junit.runner.RunWith;
import org.robolectric.RobolectricTestRunner;
import org.robolectric.annotation.Config;

import java.io.File;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.time.Clock;
import java.time.Instant;
import java.time.ZoneOffset;
import java.util.List;
import java.util.concurrent.Executors;
import java.util.concurrent.TimeUnit;
import java.util.concurrent.atomic.AtomicLong;

import static org.junit.Assert.*;

/** Measure a report at the two independent detail caps with a full year of day summaries. */
@RunWith(RobolectricTestRunner.class)
@Config(manifest=Config.NONE, sdk=35)
public final class InteractionCapacityTest {
    @Rule public final TemporaryFolder temp=new TemporaryFolder();

    private static long heap(){
        Runtime rt=Runtime.getRuntime();
        return rt.totalMemory()-rt.freeMemory();
    }

    @Test public void yearWithFullDetailTablesRetainsOneSetOfConsistentInteractionAndTimingCounts() throws Exception {
        File dir=temp.newFolder();
        Clock clock=Clock.fixed(Instant.parse("2026-12-31T23:59:59Z"),ZoneOffset.UTC);
        try(LocalAnalytics store=new LocalAnalytics(dir,clock)){
            store.setEnabled(true);
            store.snapshot(1);
            try(SQLiteDatabase db=SQLiteDatabase.openDatabase(new File(dir,"usage.db").getPath(),null,0)){
                seed(db);
                assertEquals(365,size(db,"daily"));
                assertEquals(20_000,size(db,"visits"));
                assertEquals(25_000,size(db,"actions"));
                assertEquals(5_000,size(db,"flow_events"));
            }

            long before=heap();
            AtomicLong peak=new AtomicLong(before);
            var sampler=Executors.newSingleThreadScheduledExecutor();
            sampler.scheduleAtFixedRate(()->peak.accumulateAndGet(heap(),Math::max),0,10,TimeUnit.MILLISECONDS);
            try {
                long started=System.nanoTime();
                AnalyticsSnapshot report=store.snapshot(0);
                long read=System.nanoTime()-started;
                var evidence=report.portrait.evidence;
                var data=evidence.interactions;
                assertEquals(365,report.portrait.days.size());
                assertEquals(365,report.portrait.browseDays);
                assertEquals(20_335,report.totalViews);
                assertEquals(20_000,evidence.behavior.visits);
                assertEquals(20_000,data.metric("like").samples);
                assertEquals(2_500,data.metric("comment").counts.manual);
                assertEquals(2_500,data.metric("share_im").counts.manual);
                assertEquals(5_000,data.targets.counts.manual);
                assertEquals(5,data.metric("follow").counts.manual);
                assertEquals(12_505,data.manualVisits);
                assertEquals(65,data.topics.size());
                assertEquals("2026-12-02",data.startDate);
                assertEquals("2026-12-31",data.endDate);
                long visits=0,manual=0;
                for(int w=0;w<7;w++)for(int h=0;h<24;h++){
                    var cell=evidence.rhythm.cell(w,h);
                    if(cell!=null){visits+=cell.visits;manual+=cell.manualVisits;}
                }
                assertEquals(20_000,visits);
                assertEquals(data.manualVisits,manual);

                long matrixStart=System.nanoTime();
                for(var topic:data.topics)for(int i=0;i<6;i++){
                    var rate=topic.cell(i);
                    assertEquals(20_000,rate.withTopic.denominator+rate.withoutTopic.denominator);
                    assertEquals(data.metrics.get(i).manualVisits,rate.withTopic.numerator+rate.withoutTopic.numerator);
                }
                long matrixTime=System.nanoTime()-matrixStart;
                long after=heap();
                peak.accumulateAndGet(after,Math::max);
                var result=new JSONObject().put("environment","Robolectric SDK 35, JVM heap sampled every 10 ms")
                        .put("summaryDays",365).put("visits",20_000).put("actions",25_000).put("flowEvents",5_000)
                        .put("topics",data.topics.size()).put("columns",6)
                        .put("snapshotMillis",read/1e6).put("allCellsMillis",matrixTime/1e6)
                        .put("heapBeforeBytes",before).put("heapAfterBytes",after).put("sampledPeakHeapBytes",peak.get());
                File files=new File("build/reports/portrait-preview");
                Files.createDirectories(files.toPath());
                Files.write(new File(files,"interaction-capacity.json").toPath(),result.toString(2).getBytes(StandardCharsets.UTF_8));
            } finally {
                sampler.shutdownNow();
            }
        }
    }

    private static long size(SQLiteDatabase db,String name){
        try(var c=db.rawQuery("SELECT COUNT(*) FROM "+name,null)){
            assertTrue(c.moveToFirst());
            return c.getLong(0);
        }
    }

    private static void seed(SQLiteDatabase db){
        db.beginTransaction();
        try {
            db.execSQL("UPDATE collection_boundaries SET ts=1767225600000");
            db.execSQL("INSERT OR REPLACE INTO meta VALUES ('collection_start',1767225600000),('first_seen',1767225600000)");
            for(String source:List.of("visits","events","like","collect","follow","comment","share_im","share_out"))
                db.execSQL("INSERT OR REPLACE INTO source_coverage VALUES (?,'available',1767225600000,NULL)",new Object[]{source});
            db.execSQL("CREATE TEMP TABLE sequence(n INTEGER PRIMARY KEY)");
            db.execSQL("WITH RECURSIVE s(n) AS (SELECT 0 UNION ALL SELECT n+1 FROM s WHERE n<19999) INSERT INTO sequence SELECT n FROM s");
            db.execSQL("CREATE TEMP TABLE samples AS SELECT n,date('2026-12-02','+'||(n*30/20000)||' days') AS day,"
                    +"'v'||n AS token,'a'||(n%40) AS author,n%24 AS hour FROM sequence");
            db.execSQL("INSERT INTO visits(token,work_hash,type,day,hour,source,started,visible_ms,ended,end_reason,author_hash,duration_band,is_ad) "
                    +"SELECT token,'w'||n,'short_video',day,hour,'manual',strftime('%s',day)*1000+hour*3600000+n*100,1500,1,"
                    +"'selection_changed',author,'15_59s',0 FROM samples");
            db.execSQL("INSERT INTO visit_topics SELECT token,'标签'||(n%64) FROM samples");
            db.execSQL("INSERT INTO visit_topics SELECT token,'共同话题' FROM samples");
            db.execSQL("INSERT INTO daily SELECT date('2026-01-01','+'||n||' days'),1,0,0,15000 FROM sequence WHERE n<335");
            db.execSQL("INSERT INTO daily SELECT day,COUNT(*),0,0,COUNT(*)*15000 FROM samples GROUP BY day");
            db.execSQL("INSERT INTO hours SELECT day,8,1 FROM daily WHERE day<'2026-12-02'");
            db.execSQL("INSERT INTO hours SELECT day,hour,COUNT(*) FROM samples GROUP BY day,hour");
            db.execSQL("INSERT INTO work_days SELECT day,'old'||day FROM daily WHERE day<'2026-12-02'");
            db.execSQL("INSERT INTO work_days SELECT day,work_hash FROM visits");
            db.execSQL("INSERT INTO ranks SELECT day,'topic',topic,topic,COUNT(*) FROM samples JOIN visit_topics USING(token) GROUP BY day,topic");
            db.execSQL("INSERT INTO ranks SELECT day,'author',author,author,COUNT(*) FROM samples GROUP BY day,author");
            db.execSQL("INSERT INTO ranks SELECT day,'type','short_video','短视频',views FROM daily");
            db.execSQL("INSERT INTO actions(day,token,feature,source,stage,ts) SELECT v.day,v.token,"
                    +"CASE s.n%8 WHEN 0 THEN 'work_like' WHEN 1 THEN 'work_collect' WHEN 2 THEN 'work_follow' "
                    +"WHEN 3 THEN 'work_comment' WHEN 4 THEN 'work_reply' WHEN 5 THEN 'work_share_im' "
                    +"WHEN 6 THEN 'copy_text' ELSE 'save_media' END,'manual',"
                    +"CASE WHEN s.n%8=7 THEN 'entry' ELSE 'success' END,v.started+100 "
                    +"FROM visits v JOIN samples s ON v.token=s.token");
            for(int offset=1;offset<=2;offset++)db.execSQL("INSERT INTO actions(day,token,feature,source,stage,ts) "
                    +"SELECT day,token,'work_share_target','manual','success',ts+? FROM actions WHERE feature='work_share_im'",
                    new Object[]{offset});
            db.execSQL("INSERT INTO flow_events(operation_id,token,kind,stage,task,day,ts,seq) "
                    +"SELECT 'op'||n,s.token,'ai','followup_click',0,s.day,v.started+200,1 FROM samples s JOIN visits v ON v.token=s.token WHERE n%4=0");
            db.setTransactionSuccessful();
        } finally {
            db.endTransaction();
        }
    }
}
