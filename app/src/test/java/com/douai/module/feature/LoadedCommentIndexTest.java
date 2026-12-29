package com.douai.module.feature;

import static org.junit.Assert.*;
import java.util.Arrays;
import java.util.Collections;
import org.junit.Test;

public class LoadedCommentIndexTest {
    private static LoadedCommentIndex.Row translated(String id, String root, String original, String translation) {
        return new LoadedCommentIndex.Row(id,root,original,"",0,0,"7",true,false,2L,60L,
                CommentSegments.NONE,root,"林野",translation);
    }

    @Test public void searchMatchesVisibleTranslationsOnceAndDropsFoldedTranslations() {
        var index = new LoadedCommentIndex();
        long token = index.open("1","2");
        var root = translated("20","","Tone curve","曲线 · Tone");
        var reply = translated("21","20","In the shadows","调整暗部曲线");
        index.update(token,Arrays.asList(root,reply),false);
        assertEquals(1,index.find("tone").size());
        assertFalse(root.translationHit("tone"));
        assertEquals(2,index.find("曲线",0,true,false,1).size());
        assertTrue(reply.translationHit("暗部"));
        assertEquals("调整暗部曲线",reply.match("暗部"));
        index.update(token,Collections.singletonList(root),false);
        assertTrue(index.find("暗部").isEmpty());
        assertEquals(-1,index.find("shadows").get(0).position);
        assertEquals("",index.find("shadows").get(0).translation);
        index.update(token,Arrays.asList(root,reply),false);
        assertEquals(1,index.find("暗部").size());
        index.update(token,Arrays.asList(root,translated("21","20","In the shadows","")),false);
        assertTrue(index.find("暗部").isEmpty());
        assertEquals(1,index.find("shadows").size());
    }
    @Test public void absentAndZeroTimestampsAreUnknown(){
        assertNull(LoadedCommentIndex.timestamp(null));assertNull(LoadedCommentIndex.timestamp(0L));
        assertNull(LoadedCommentIndex.timestamp(-1L));assertEquals(Long.valueOf(123L),LoadedCommentIndex.timestamp(123L));
    }
    @Test public void filtersKeepIdentityUnknownsAndFoldedMetadata() {
        LoadedCommentIndex ix=new LoadedCommentIndex();long token=ix.open("11","21");
        LoadedCommentIndex.Row a=new LoadedCommentIndex.Row("1","","hello","",0,1,"9",true,false,7L,20L);
        LoadedCommentIndex.Row b=new LoadedCommentIndex.Row("2","1","hello","",1,2,"8",false,true,null,null);
        ix.update(token,Arrays.asList(a,b),false);
        assertEquals("1",ix.find("hello",3,true,false,0).get(0).id);
        assertEquals("2",ix.find("hello",3,false,true,0).get(0).id);
        assertEquals("1",ix.find("",0,false,false,1).get(0).id);
        ix.update(token,Collections.singletonList(a),false);
        assertEquals(-1,ix.find("",2,false,true,0).get(0).position);
        assertNull(ix.find("",2,false,true,0).get(0).likes);
        assertEquals("8",ix.find("",2,false,true,0).get(0).authorUid);
    }
    @Test public void equalSortKeysKeepOriginalOrderAndUnknownsLast() {
        LoadedCommentIndex ix=new LoadedCommentIndex();long token=ix.open("11","21");
        ix.update(token,Arrays.asList(new LoadedCommentIndex.Row("3","","","",0,0,"",null,null,null,null),
                new LoadedCommentIndex.Row("2","","","",1,0,"",null,null,4L,8L),
                new LoadedCommentIndex.Row("1","","","",2,0,"",null,null,4L,8L)),false);
        assertEquals("2",ix.find("",0,false,false,1).get(0).id);
        assertEquals("1",ix.find("",0,false,false,1).get(1).id);
        assertEquals("3",ix.find("",0,false,false,3).get(2).id);
    }
    private static LoadedCommentIndex.Row row(String id, String root, String text, String asr, int pos) {
        return new LoadedCommentIndex.Row(id, root, text, asr, pos);
    }
    @Test public void refreshCollapseOverlapAndTranscript() {
        LoadedCommentIndex ix = new LoadedCommentIndex();
        long token = ix.open("11","21");
        ix.update(token, Arrays.asList(row("1","","same","",1), row("2","","same","",2),
                row("1","","same","",3), row("3","1","","Quiet voice",4)), false);
        assertEquals(3, ix.size()); assertEquals(2,ix.find("same").size());
        assertEquals("3",ix.find("QUIET").get(0).id);
        ix.update(token, Arrays.asList(row("1","","same","",0),row("2","","same","",1)), false);
        assertEquals(-1,ix.find("quiet").get(0).position);
        ix.refresh(token);
        ix.update(token, Collections.singletonList(row("2","","same","",0)), false);
        assertTrue(ix.find("quiet").isEmpty()); assertEquals(1, ix.size());
    }
    @Test public void futurePanelRefusesPriorRowsAndMarksPartialCoverage() {
        LoadedCommentIndex ix = new LoadedCommentIndex();
        long a=ix.open("11","21"), b=ix.open("12","22");
        ix.update(b, Collections.singletonList(row("2","","b","",0)), true);
        ix.update(a, Collections.singletonList(row("1","","a","",0)), false);
        assertTrue(ix.partial()); assertTrue(ix.find("a").isEmpty());
        ix.close(); ix.update(b, Collections.singletonList(row("2","","b","",0)), false);
        assertEquals(0,ix.size());
    }
    @Test public void capacityAndRootRemovalNeverResurrectOldText() {
        LoadedCommentIndex ix=new LoadedCommentIndex(); long token=ix.open("1","2");
        java.util.List<LoadedCommentIndex.Row> rows=new java.util.ArrayList<>();
        for(int i=1;i<=LoadedCommentIndex.LIMIT+1;i++)rows.add(row(""+i,"","text","",i));
        ix.update(token,rows,false); assertTrue(ix.partial());assertEquals(LoadedCommentIndex.LIMIT,ix.size());
        ix.update(token,Arrays.asList(row("1","","one","",1),row("3","1","reply","",2)),false);
        ix.update(token,Collections.singletonList(row("9","","nine","",1)),false);
        assertTrue(ix.find("reply").isEmpty());
    }
}
