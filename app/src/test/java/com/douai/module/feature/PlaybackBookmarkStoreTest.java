package com.douai.module.feature;

import static org.junit.Assert.*;
import java.io.File;
import java.io.*;
import java.nio.file.Files;
import java.util.UUID;
import java.util.StringJoiner;
import org.junit.Rule;
import org.junit.Test;
import org.junit.rules.TemporaryFolder;

public class PlaybackBookmarkStoreTest {
    @Rule public TemporaryFolder temporary = new TemporaryFolder();

    @Test public void readingMarksPersistTheExactClipAndKeepNotesSeparateFromTheirSource() throws Exception {
        File dir = temporary.newFolder();
        var store = new PlaybackBookmarkStore(dir);
        var chapter = store.addReading("11", "123", -1, -1, "章节要点 · 蓝调", "手动测光", "周末试试");
        var clip = store.addReading("11", "123", 78540, 81012, "字幕片段", "等灯亮起\n再调快门", "");
        var reopened = new PlaybackBookmarkStore(dir);
        assertEquals(java.util.List.of(clip, chapter), reopened.readings("11"));
        assertEquals("01:18.540 – 01:21.012", clip.position());
        assertEquals("无时间码", chapter.position());
        assertTrue(clip.clip());assertFalse(chapter.clip());
        assertTrue(reopened.readings("22").isEmpty());
        assertTrue(reopened.list("11","").isEmpty());
        assertTrue(reopened.photos("11").isEmpty());
        assertTrue(reopened.editReading("11",chapter.key(),"修改备注"));
        assertTrue(reopened.removeReading("11",clip.key()));
        var saved = store.readings("11").get(0);
        assertEquals("修改备注",saved.note());
        assertEquals("手动测光",saved.excerpt());
        assertEquals(-1,saved.start());
        assertFalse(reopened.removeReading("22",saved.key()));
    }

    @Test public void invalidReadingCannotOverwriteAnEarlierNoteOrCrossTheAccountDirectory() throws Exception {
        File dir=temporary.newFolder();
        var store=new PlaybackBookmarkStore(dir);
        var valid=store.addReading("11","123",5000,-1,"章节详情","画面构图","笔记");
        assertThrows(IOException.class,()->store.addReading("11","123",5000,5999,"字幕片段","无效",""));
        assertThrows(IOException.class,()->store.addReading("11","123",-1,8000,"字幕片段","无效",""));
        assertThrows(IOException.class,()->store.addReading("11","123",10,-1,"章节要点","字".repeat(4001),""));
        assertThrows(IllegalArgumentException.class,()->store.readings("../11"));
        assertEquals(java.util.List.of(valid),store.readings("11"));
    }

    @Test public void albumPagesKeepNotesAndNeverChangeVideoPositions() throws Exception {
        File dir = temporary.newFolder();
        var store = new PlaybackBookmarkStore(dir);
        store.add("1","2",12000,"片段",31);
        File file = new File(dir,"1.bookmarks");
        byte[] original = Files.readAllBytes(file.toPath());
        var page = new PhotoPageAccess.Page(2,5,"a".repeat(64));
        var saved = store.addPhoto("1","2",page,"作者","环岛");
        assertEquals("第 3 / 5 张",saved.label());
        assertTrue(store.editPhoto("1",saved.key(),"路线"));
        store.addPhoto("1","2",new PhotoPageAccess.Page(0,5,page.identity()),"作者","环岛");
        assertEquals(saved.key(),store.addPhoto("1","2",page,"作者","环岛").key());
        var reopened = new PlaybackBookmarkStore(dir);
        assertTrue(reopened.photos("3").isEmpty());
        assertEquals(2,reopened.photos("1").size());
        var row = reopened.photos("1").get(0);
        assertEquals(page,row.page());
        assertEquals("路线",row.note());
        assertTrue(reopened.removePhoto("1",saved.key()));
        assertEquals(1,reopened.photos("1").size());
        assertEquals(0,reopened.photos("1").get(0).page().index());
        assertArrayEquals(original,Files.readAllBytes(file.toPath()));
    }

    @Test public void missingIdentityKeepsOnlyAPageHintAndInvalidPagesCannotReplaceIt() throws Exception {
        File dir = temporary.newFolder();
        var store = new PlaybackBookmarkStore(dir);
        var hint = store.addPhoto("12","34",new PhotoPageAccess.Page(1,3,""),"","攻略");
        assertThrows(IOException.class, () -> store.addPhoto("12","34",new PhotoPageAccess.Page(3,3,""),"",""));
        assertThrows(IOException.class, () -> store.addPhoto("12","34",new PhotoPageAccess.Page(0,3,"raw-uri"),"",""));
        assertEquals(java.util.List.of(hint),store.photos("12"));
        assertThrows(IllegalArgumentException.class, () -> store.photos("../12"));
        assertTrue(store.list("12","").isEmpty());
    }
    /** Mirrors the shipped V1 reader, independent of the current storage implementation. */
    private static String oldReader(File file)throws IOException{
        try(var in=new DataInputStream(new FileInputStream(file))){
            assertEquals(0x44504231,in.readInt());int count=in.readInt();StringJoiner lines=new StringJoiner("|");
            for(int i=0;i<count;i++){in.readUTF();String aid=in.readUTF();long ms=in.readLong();String memo=in.readUTF();
                lines.add(aid+"/"+ms+"/"+memo+"/"+in.readLong());}
            assertEquals("legacy reader sees no appended metadata or trailing fields",-1,in.read());return lines.toString();
        }
    }
    @Test public void oldReleaseCanAlwaysReadBookmarksEvenWhenOptionalMetadataCannotBeSaved()throws Exception{
        File dir=temporary.newFolder();var store=new PlaybackBookmarkStore(dir);File primary=new File(dir,"3.bookmarks");
        var first=store.add("3","5",400,"笔记",31,"作者","描述");
        assertEquals("5/400/笔记/31",oldReader(primary));
        assertTrue(store.edit("3",first.id,"新备注"));assertEquals("5/400/新备注/31",oldReader(primary));
        File blocked=new File(dir,"3.bookmark-details");Files.deleteIfExists(blocked.toPath());assertTrue(blocked.mkdir());
        Files.writeString(new File(blocked,"sentinel").toPath(),"occupied");
        store.add("3","6",500,"另一个",33,"B","作品说明");
        assertEquals("6/500/另一个/33|5/400/新备注/31",oldReader(primary));
        assertTrue(store.list("3","另一个").get(0).description.isEmpty());
        assertTrue(store.remove("3",first.id));assertEquals("6/500/另一个/33",oldReader(primary));
    }
    @Test public void oldFileIsReadWithoutRewriteAndVerifiedVisitEnrichesAllMatchingRowsOnly()throws Exception{
        File dir=temporary.newFolder(),file=new File(dir,"55.bookmarks"); String key=UUID.randomUUID().toString();
        try(var out=new DataOutputStream(new FileOutputStream(file))){
            out.writeInt(0x44504231);out.writeInt(1);out.writeUTF(key);out.writeUTF("123");out.writeLong(3300);out.writeUTF("笔记");out.writeLong(12);
        }
        byte[] before=Files.readAllBytes(file.toPath());var store=new PlaybackBookmarkStore(dir);
        var old=store.list("55","笔记").get(0);
        assertEquals("",old.author);assertArrayEquals(before,Files.readAllBytes(file.toPath()));
        store.add("55","123",5500,"",13,"","");
        store.add("66","123",9000,"",14,"","");
        assertTrue(store.enrich("55","123","阿冬","关于调色的示例"));
        assertEquals(2,store.list("55","阿冬").size());assertEquals(2,store.list("55","调色").size());
        assertTrue(store.list("66","调色").isEmpty());
        var reopened=new PlaybackBookmarkStore(dir).list("55","笔记").get(0);
        assertEquals(key,reopened.id);assertEquals(12,reopened.created);assertEquals(3300,reopened.millis);
        assertFalse(store.enrich("55","123","覆盖现有昵称","覆盖现有文案"));
    }
    @Test public void unknownVersionCannotOverwriteOrRecreateOriginalAndNoLateThumbnailAfterLastDelete()throws Exception{
        File dir=temporary.newFolder();var store=new PlaybackBookmarkStore(dir);
        var first=store.add("55","9",1,"",1,"作者","说明");var second=store.add("55","9",2,"",2);
        byte[] jpg={1,2,3};
        assertTrue(store.saveCoverIfReferenced("55","9",jpg));File cover=store.cover("55","9");assertTrue(cover.isFile());
        assertFalse(store.cover("56","9").isFile());assertTrue(store.remove("55",first.id));assertTrue(cover.isFile());
        assertTrue(store.remove("55",second.id));assertFalse(cover.exists());
        assertFalse(new File(dir,"55.bookmark-details").exists());
        assertFalse(store.saveCoverIfReferenced("55","9",jpg));assertFalse(store.enrich("55","9","迟到","迟到"));
        assertFalse(cover.exists());assertTrue(store.list("55","").isEmpty());
        File file=new File(dir,"55.bookmarks");byte[] corrupt={13,12,11,10,0,0,0,0};Files.write(file.toPath(),corrupt);
        try{store.add("55","9",5,"",4);fail("unknown file format");}catch(IOException expected){}
        assertArrayEquals(corrupt,Files.readAllBytes(file.toPath()));
    }
    @Test public void multipleTimesSurviveRestartAndOtherAccountsCannotEdit() throws Exception {
        File dir=temporary.newFolder();
        PlaybackBookmarkStore store = new PlaybackBookmarkStore(dir);
        var a=store.add("55","99",11000,"调色",17);
        var b=store.add("55","99",24000,"调色参数",18);
        var reopen = new PlaybackBookmarkStore(dir);
        assertEquals(b.id,reopen.list("55","参数").get(0).id);
        assertTrue(reopen.list("56","").isEmpty());
        assertFalse(reopen.edit("56",a.id,"改名"));
        assertTrue(reopen.edit("55",a.id,"回听"));
        assertTrue(reopen.remove("55",b.id));
        assertEquals(11000,store.list("55","回听").get(0).millis);
        assertEquals(1,store.list("55","").size());
    }
    @Test public void pendingIsSingleUseAndOnlyNewestMayConsume() {
        BookmarkJump jump=new BookmarkJump();
        long a=jump.start("2","3",100,1000), b=jump.start("2","4",500,1001);
        assertEquals(-1,jump.consume(a,"2","3",1002));
        assertEquals(-1,jump.consume(b,"2","3",1002));
        assertEquals(500,jump.consume(b,"2","4",1003));
        assertEquals(-1,jump.consume(b,"2","4",1003));
        long c=jump.start("2","3",600,2000);
        assertEquals(-1,jump.consume(c,"5","3",2001));
        assertEquals(-1,jump.consume(c,"2","3",2002));
        long d=jump.start("5","3",600,3000);
        assertEquals(-1,jump.consume(d,"5","3",80000));
        long e=jump.start("2","3",650,4000);
        jump.cancel(e);
        assertEquals(-1,jump.consume(e,"2","3",4100));
    }
}
