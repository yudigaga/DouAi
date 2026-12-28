package com.douai.module.analytics;

import android.database.sqlite.SQLiteDatabase;
import org.junit.After;
import org.junit.Before;
import org.junit.Test;
import org.junit.runner.RunWith;
import org.robolectric.RobolectricTestRunner;
import org.robolectric.annotation.Config;
import java.time.LocalDate;
import java.time.ZoneOffset;
import static org.junit.Assert.*;

@RunWith(RobolectricTestRunner.class)
@Config(manifest = Config.NONE, sdk = 35)
public class PortraitPeriodsTest {
    private final LocalDate today = LocalDate.of(2026,11,17);
    private SQLiteDatabase db;

    @Before public void setup() {
        db=SQLiteDatabase.create(null);
        db.execSQL("CREATE TABLE ranks(day TEXT,kind TEXT,item_key TEXT,label TEXT,count INTEGER)");
        db.execSQL("CREATE TABLE daily(day TEXT,views INTEGER,features INTEGER)");
        db.execSQL("CREATE TABLE collection_boundaries(id INTEGER PRIMARY KEY,ts INTEGER,enabled INTEGER)");
        db.execSQL("INSERT INTO collection_boundaries VALUES(1,1,1)");
        db.execSQL("CREATE TABLE queue_gaps(day TEXT,source TEXT)");
        db.execSQL("CREATE TABLE visits(token TEXT PRIMARY KEY,work_hash TEXT,day TEXT,hour INTEGER,type TEXT,started INTEGER,is_ad INTEGER)");
        db.execSQL("CREATE TABLE visit_topics(token TEXT,topic TEXT)");
        db.execSQL("CREATE TABLE actions(token TEXT,feature TEXT,source TEXT,stage TEXT,day TEXT,ts INTEGER)");
        db.execSQL("CREATE TABLE source_coverage(source TEXT,status TEXT,since INTEGER,trimmed_before INTEGER)");
        for (int i=1;i<=14;i++) db.execSQL("INSERT INTO daily VALUES (?,100,0)",new Object[]{today.minusDays(i).toString()});
    }
    @After public void close(){db.close();}

    private void rank(int ago,String kind,String key,String name,int count) {
        db.execSQL("INSERT INTO ranks VALUES(?,?,?,?,?)",new Object[]{today.minusDays(ago).toString(),kind,key,name,count});
    }
    private PortraitSnapshot.Comparison period() {
        return PortraitTrends.comparison(db,today.minusDays(6),today,1,ZoneOffset.UTC,today);
    }
    @Test public void realRanksIncludeOutsideTopEightAndPreserveTiesAndHomonyms() {
        for(int i=0;i<10;i++){
            rank(8,"topic","p"+i,"旧"+i,i==0?9:10);
            rank(1,"topic","p"+i,"旧"+i,i<5?8:9);
        }
        rank(8,"topic","target","山海",1);
        for(int i=1;i<=3;i++)rank(i,"topic","target","山海",5);
        rank(8,"author","a","同名",3); rank(8,"author","b","同名",8);
        rank(1,"author","a","同名",5); rank(1,"author","b","同名",5);
        var p=period();
        var moved=p.topicChanges.get(0);
        assertEquals("山海",moved.label);
        assertEquals(11,moved.previous.rank); assertEquals(1,moved.current.rank);
        assertEquals(3,moved.current.days); assertEquals(14,moved.differencePoints,1e-9);
        assertFalse(moved.newInPeriod);
        assertEquals(2,p.authorChanges.size());
        assertNotEquals(p.authorChanges.get(0).label,p.authorChanges.get(1).label);
        assertEquals(3,p.authorChanges.get(0).previous.count);
        assertEquals(8,p.authorChanges.get(1).previous.count);
        assertTrue(p.authorChanges.get(0).current.tied);
        assertEquals(1,p.authorChanges.get(1).current.rank);
    }
    @Test public void missingCoverageAndZeroDenominatorsNeverSuggestANewInterest() {
        rank(1,"topic","a","甲",15);
        assertNull(period().topicChanges.get(0).differencePoints);
        assertFalse(period().topicChanges.get(0).newInPeriod);
        rank(8,"topic","b","乙",8);
        assertTrue(period().topicChanges.get(0).newInPeriod);
        db.execSQL("INSERT INTO queue_gaps VALUES ('2026-11-08','history')");
        assertFalse(period().topicChanges.get(0).newInPeriod);
        assertNull(period().topicChanges.get(0).differencePoints);
    }
    @Test public void heatmapUsesOriginalVisitHourAndRetainsLongTailWithoutReplayingUndos() {
        db.execSQL("INSERT INTO source_coverage VALUES('share_im','available',1,NULL),('like','available',1,NULL)");
        db.execSQL("INSERT INTO visits VALUES('v','work','2026-11-16',23,'short_video',100,0),"
                +"('later','work','2026-11-17',0,'short_video',200,0),('ad','other','2026-11-16',23,'image',90,1)");
        db.execSQL("INSERT INTO actions VALUES ('v','work_like','manual','success','2026-11-16',100),"
                +"('v','work_share_im','manual','success','2026-11-17',150),"
                +"('later','work_unlike','manual','success','2026-11-17',200)");
        db.execSQL("INSERT INTO visit_topics VALUES('v','长尾话题'),('ad','广告')");
        for(int i=0;i<55;i++)db.execSQL("INSERT INTO visit_topics VALUES('later',?)",new Object[]{"主话题"+i});
        var gaps=new PortraitEvidenceQuery.Gaps(db,ZoneOffset.UTC);
        var reactions=ReactionSummary.read(db,today.minusDays(29),today,ZoneOffset.UTC,gaps);
        var facts=RhythmEvidence.read(db,today.minusDays(89),today,today,ZoneOffset.UTC,gaps,reactions);
        var monday=facts.cell(0,23);
        assertEquals(1,monday.visits); assertEquals(1,monday.manualVisits);
        assertEquals("长尾话题",monday.topics.get(0).label);
        assertEquals("短视频",monday.types.get(0).label);
        assertEquals(1,monday.actions.get("work_share_im").manual);
        assertEquals(0,monday.actions.get("work_like").manual);
        assertEquals(0,facts.cell(1,0).manualVisits);
        assertEquals(55,facts.hour(0).topics.size());
        assertEquals(1,facts.day("2026-11-16").visits);
        assertNull(facts.day("2026-09-12"));
        assertTrue(facts.completeDay("2026-11-15"));
        assertFalse(facts.completeDay("2026-11-17"));
    }

    @Test public void weekdayCoverageIsLocalAndActionDenominatorsStartAtTheirOwnWatermark() {
        var zone=java.time.ZoneId.of("Asia/Shanghai");
        long first=today.minusDays(8).atTime(10,0).atZone(zone).toInstant().toEpochMilli();
        long second=today.minusDays(1).atTime(10,0).atZone(zone).toInstant().toEpochMilli();
        db.execSQL("INSERT INTO visits VALUES('early','a','2026-11-09',10,'short_video',?,0),"
                +"('recent','b','2026-11-16',10,'image',?,0)",new Object[]{first,second});
        db.execSQL("INSERT INTO source_coverage VALUES('like','available',1,NULL),('collect','available',?,NULL)",
                new Object[]{second});
        db.execSQL("INSERT INTO actions VALUES ('recent','work_collect','manual','success','2026-11-16',?)",
                new Object[]{second});
        db.execSQL("INSERT INTO queue_gaps VALUES('2026-11-09','history')");
        db.execSQL("INSERT INTO collection_boundaries VALUES(2,?,0),(3,?,1)",new Object[]{
                today.minusDays(3).atTime(23,50).atZone(zone).toInstant().toEpochMilli(),
                today.minusDays(2).atTime(0,10).atZone(zone).toInstant().toEpochMilli()});
        var start=today.minusDays(13);
        var gaps=new PortraitEvidenceQuery.Gaps(db,zone);
        var source=ReactionSummary.read(db,start,today,zone,gaps);
        var rhythm=RhythmEvidence.read(db,start,today,today,zone,gaps,source);
        var bucket=rhythm.cell(0,10);
        assertEquals(2,bucket.visits);
        assertEquals(2,bucket.actions.get("work_like").samples);
        assertEquals(1,bucket.actions.get("work_collect").samples);
        assertEquals(1,bucket.actions.get("work_collect").manual);
        assertEquals("2026-11-16",bucket.actions.get("work_collect").first);
        assertFalse(rhythm.completeWeekday(0));
        assertFalse(rhythm.completeDay("2026-11-14"));
        assertFalse(rhythm.completeDay("2026-11-15"));
        assertTrue(rhythm.completeWeekday(2));
    }
}
