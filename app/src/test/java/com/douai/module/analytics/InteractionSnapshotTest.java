package com.douai.module.analytics;

import android.database.sqlite.SQLiteDatabase;
import org.junit.After;
import org.junit.Before;
import org.junit.Test;
import org.junit.runner.RunWith;
import org.robolectric.RobolectricTestRunner;
import org.robolectric.annotation.Config;
import java.time.LocalDate;
import java.util.List;
import static org.junit.Assert.*;

@RunWith(RobolectricTestRunner.class)
@Config(manifest = Config.NONE, sdk = 35)
public final class InteractionSnapshotTest {
    private SQLiteDatabase db;
    @Before public void setup() {
        db=SQLiteDatabase.create(null);
        db.execSQL("CREATE TABLE daily(day TEXT,views INTEGER)");
        db.execSQL("CREATE TABLE ranks(day TEXT,kind TEXT,item_key TEXT,label TEXT,count INTEGER)");
        db.execSQL("CREATE TABLE visits(token TEXT,work_hash TEXT,type TEXT,day TEXT,started INTEGER,author_hash TEXT,is_ad INTEGER)");
        db.execSQL("CREATE TABLE visit_topics(token TEXT,topic TEXT)");
        db.execSQL("CREATE TABLE actions(token TEXT,feature TEXT,source TEXT,stage TEXT,day TEXT,ts INTEGER)");
        db.execSQL("CREATE TABLE collection_boundaries(id INTEGER PRIMARY KEY,ts INTEGER,enabled INTEGER)");
        db.execSQL("CREATE TABLE source_coverage(source TEXT,status TEXT,since INTEGER,trimmed_before INTEGER)");
        db.execSQL("INSERT INTO collection_boundaries VALUES (1,0,1)");
        for (String source: List.of("like","collect","follow","comment","share_im","share_out","visits","events"))
            db.execSQL("INSERT INTO source_coverage VALUES (?,'available',0,NULL)",new Object[]{source});
    }
    @After public void close(){db.close();}
    private void visit(int index,String topic){
        String token="v"+index;
        db.execSQL("INSERT INTO visits VALUES (?,?,'image',?,?,'author',0)",new Object[]{token,token,"2026-11-0"+(index%3+1),index});
        db.execSQL("INSERT INTO visit_topics VALUES (?,?)",new Object[]{token,topic});
    }
    private void event(int index,String key,String source){
        db.execSQL("INSERT INTO actions VALUES (?,?,?,?,'2026-11-03',?)",
                new Object[]{"v"+index,key,source,key.startsWith("share_intent_")?"entry":"success",index});
    }
    private InteractionSnapshot read(){
        return PortraitEvidenceQuery.read(db,LocalDate.parse("2026-11-01"),LocalDate.parse("2026-11-03")).interactions;
    }

    @Test public void multiLabelPostsAndTargetsCountOncePerVisitButKeepTheirEventUnits(){
        visit(1,"A");visit(2,"C");
        db.execSQL("INSERT INTO visit_topics VALUES ('v1','B'),('v1','A')");
        event(1,"work_like","manual"); event(1,"work_follow","manual");event(2,"work_unfollow","manual");
        event(1,"work_comment","manual");event(1,"work_comment","manual");event(1,"work_comment","automatic");
        event(1,"work_reply","unknown");
        event(1,"work_share_im","manual");
        for(int i=0;i<3;i++)event(1,"work_share_target","manual");
        event(1,"share_intent_weixin","manual");event(1,"share_intent_weixin","manual");
        event(2,"share_intent_copy","manual");
        var result=read();
        assertEquals(0,result.metric("follow").counts.manual);
        assertEquals(1,result.metric("follow").undone.manual);
        assertEquals(2,result.metric("comment").counts.manual);
        assertEquals(1,result.metric("comment").counts.automatic);
        assertEquals(1,result.metric("reply").counts.unknown);
        assertEquals(1,result.manualVisits);
        assertEquals(1,result.metric("share_im").counts.manual);
        assertEquals(3,result.targets.counts.manual);
        assertEquals(3,result.external.counts.manual);
        assertEquals(2,result.externalChannels.size());
        for(var topic:result.topics){
            assertEquals(topic.label.equals("C")?0:1,topic.cell(3).withTopic.numerator);
            assertEquals(1,topic.cell(3).withTopic.denominator);
        }
    }

    @Test public void commonRowsIncludeTheTailAndKeepColumnCoverageSeparate(){
        for(int i=0;i<10;i++)visit(i,"topic-"+i);
        for(int i=10;i<24;i++)visit(i,"topic-0");
        db.execSQL("UPDATE source_coverage SET since=8 WHERE source='collect'");
        db.execSQL("UPDATE source_coverage SET status='unknown' WHERE source='comment'");
        db.execSQL("UPDATE visits SET is_ad=1 WHERE token='v21'");
        db.execSQL("INSERT INTO ranks VALUES ('2026-11-01','topic','topic-0','topic-0',120)");
        event(9,"work_collect","manual");event(21,"work_like","manual");
        var result=read();
        assertEquals(10,result.topics.size());
        assertEquals(120,result.topics.get(0).exposures);
        assertEquals(0,result.topics.get(0).cell(0).withTopic.numerator);
        assertEquals(14,result.topics.get(0).cell(0).withTopic.denominator);
        assertEquals(13,result.topics.get(0).cell(1).withTopic.denominator);
        assertEquals(1,result.topics.get(9).cell(1).withTopic.numerator);
        assertEquals(0,result.topics.get(1).cell(1).withTopic.denominator);
        assertEquals(PortraitEvidence.ActionCoverage.UNKNOWN,result.topics.get(0).cell(3).actionCoverage);
        assertFalse(result.topics.get(0).cell(3).eligible);
    }

    @Test public void ninetyDayExposureAndSevenDayCollectionCoverageNeverShareADenominator(){
        LocalDate today=LocalDate.parse("2026-11-30");
        var zone=java.time.ZoneId.systemDefault();
        long since=today.minusDays(6).atStartOfDay(zone).toInstant().toEpochMilli();
        db.execSQL("UPDATE source_coverage SET since=? WHERE source='collect'",new Object[]{since});
        db.beginTransaction();
        try {
            for(int i=0;i<90;i++){
                LocalDate day=today.minusDays(i);
                db.execSQL("INSERT INTO daily VALUES (?,10)",new Object[]{day.toString()});
                db.execSQL("INSERT INTO ranks VALUES (?,'topic','A','A',10)",new Object[]{day.toString()});
                if(i>=30)continue;
                for(int n=0;n<10;n++){
                    String token="row"+i+"-"+n;
                    long at=day.atStartOfDay(zone).toInstant().toEpochMilli()+n;
                    db.execSQL("INSERT INTO visits VALUES (?,?,'image',?,?,'a',0)",new Object[]{token,token,day.toString(),at});
                    db.execSQL("INSERT INTO visit_topics VALUES (?,'A')",new Object[]{token});
                    if(n==0&&i<7)db.execSQL("INSERT INTO actions VALUES (?,'work_collect','manual','success',?,?)",
                            new Object[]{token,day.toString(),at});
                }
            }
            db.setTransactionSuccessful();
        } finally {db.endTransaction();}
        var data=PortraitEvidenceQuery.read(db,today.minusDays(89),today).interactions;
        var photography=data.exposureTopics.get(0);
        assertEquals(900,photography.exposures);
        assertEquals(300,photography.visits);
        assertEquals("2026-11-24",photography.cell(1).startDate);
        assertEquals(7,photography.cell(1).withTopic.numerator);
        assertEquals(70,photography.cell(1).withTopic.denominator);
        assertEquals(.1,photography.cell(1).withTopic.rate,1e-10);
    }

    @Test public void otherGroupUsesDistinctWorksAndComparisonGates(){
        for(int i=0;i<40;i++){
            visit(i,i<20?"A":"B");
            if(i<5||i==20)event(i,"work_like","manual");
        }
        db.execSQL("UPDATE visits SET work_hash='v0' WHERE token='v39'");
        var rate=read().topics.get(0).cell(0);
        assertEquals(20,rate.withTopic.uniqueWorks);
        assertEquals(20,rate.withoutTopic.uniqueWorks);
        assertEquals(.25,rate.withTopic.rate,0);
        assertEquals(.05,rate.withoutTopic.rate,0);
        assertEquals(20,rate.differencePoints,1e-6);
        assertTrue(rate.eligible);
        db.execSQL("INSERT INTO collection_boundaries VALUES (2,1793534400000,0)");
        var partial=read().topics.get(0).cell(0);
        assertFalse(partial.eligible);
        assertNull(partial.differencePoints);
    }
}
