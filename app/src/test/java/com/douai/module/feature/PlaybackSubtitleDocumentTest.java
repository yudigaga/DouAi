package com.douai.module.feature;
import org.junit.Test;
import java.util.*;
import static org.junit.Assert.*;
public class PlaybackSubtitleDocumentTest {
 @Test public void clipMayEndExactlyAtTheMediaBoundaryButCannotExtendPastIt() {
  var lines=PlaybackReadingText.webvtt("WEBVTT\n\n00:01.000 --> 00:02.000\n第一句\n\n00:02.000 --> 00:03.500\n第二句");
  var track=new PlaybackSubtitleDocument("1","2","中文",1,lines,3000);
  assertEquals(2000,track.clip(0,1).endMs);
  assertThrows(IllegalArgumentException.class,()->track.clip(0,2));
  assertThrows(IllegalArgumentException.class,()->track.clip(1,2));
  assertEquals(3500,new PlaybackSubtitleDocument("1","2","中文",1,lines,3500).clip(0,2).endMs);
  assertEquals(2,track.cues.size());
 }
 private PlaybackSubtitleDocument doc(int n) {
  List<PlaybackReadingText.Line> lines=new ArrayList<>();
  for(int i=0;i<n;i++)lines.add(new PlaybackReadingText.Line(1250,"中文 "+i+"\n第二行"));
  return new PlaybackSubtitleDocument("account","aid","track",7,lines);
 }
 @Test public void fullExportKeeps300CuesAndRepeatedTimes() {
  PlaybackSubtitleDocument d=doc(300); String md=PlaybackSubtitleExport.render(d,true);
  assertEquals(300,d.cues.size());assertTrue(md.contains("中文 299"));assertTrue(md.contains("00:00:01.250"));
  assertNotEquals(d.cues.get(0).id,d.cues.get(1).id);
  assertTrue(PlaybackSubtitleExport.render(d,false).contains("第二行"));
 }
 @Test public void overlongSelectionRequiresExplicitRange() {
  PlaybackSubtitleDocument d=doc(3000);
  try {PlaybackSubtitleAiSource.select(d,0,d.cues.size());fail();}catch(IllegalArgumentException expected){}
  PlaybackSubtitleAiSource s=PlaybackSubtitleAiSource.select(d,200,210);
  assertTrue(s.evidence.length()<=16000);assertFalse(s.evidence.contains("中文 0\n"));
 }
 @Test public void citationsNeedSentCueExactQuoteAndCurrentIdentity() {
  PlaybackSubtitleDocument d=doc(300);PlaybackSubtitleAiSource s=PlaybackSubtitleAiSource.select(d,0,2);
  String id=d.cues.get(0).id;
  assertNotNull(PlaybackSubtitleAnswerValidator.resolve(s,id,d.cues.get(0).text,"account","aid","track",7));
  assertNull(PlaybackSubtitleAnswerValidator.resolve(s,id,"伪造","account","aid","track",7));
  assertNull(PlaybackSubtitleAnswerValidator.resolve(s,d.cues.get(2).id,d.cues.get(2).text,"account","aid","track",7));
  assertNull(PlaybackSubtitleAnswerValidator.resolve(s,id,d.cues.get(0).text,"account","other","track",7));
  assertNull(PlaybackSubtitleAnswerValidator.resolve(s,id,d.cues.get(0).text,"account","aid","track",8));
  assertNull(PlaybackSubtitleAnswerValidator.resolve(s,id,d.cues.get(0).text,"other","aid","track",7));
  assertNull(PlaybackSubtitleAnswerValidator.resolve(s,id,d.cues.get(0).text,"account","aid","other",7));
  assertNull(PlaybackSubtitleAnswerValidator.resolve(s,"fake_at_99999",d.cues.get(0).text,"account","aid","track",7));
 }
 @Test public void clipsUseTheLastRealEndIncludingTheUnfilteredMiddleCue() {
  var track=new PlaybackSubtitleDocument("a","v","中文",2,PlaybackReadingText.webvtt(
          "WEBVTT\n\n00:02.250 --> 00:02.999\n第一处曝光\n\n00:03.110 --> 00:04.350\n调低快门\n\n00:04.200 --> 00:05.200\n第二处曝光\n\n00:07.500 --> 00:08.900\n下一句"));
  var phrase=track.clip(2,3);
  assertEquals(4200,phrase.startMs);assertEquals(5200,phrase.endMs);
  assertEquals("第二处曝光",phrase.excerpt());
  var clip=track.clip(0,3);
  assertSame(track,clip.document);
  assertEquals(2250,clip.startMs);assertEquals(5200,clip.endMs);
  assertEquals("第一处曝光\n调低快门\n第二处曝光",clip.excerpt());
  assertThrows(IllegalArgumentException.class,()->track.clip(0,1));
  assertThrows(IllegalArgumentException.class,()->track.clip(1,1));
  assertThrows(IllegalArgumentException.class,()->track.clip(0,5));
 }
 @Test public void clipsRequireAvailableAndOrderedTimesForEveryCue() {
  var track=new PlaybackSubtitleDocument("a","v","原声",5,List.of(
          new PlaybackReadingText.Line(1000,2000,"甲"),new PlaybackReadingText.Line(2400,"乙"),
          new PlaybackReadingText.Line(3000,4300,"丙"),new PlaybackReadingText.Line(2800,4500,"丁"),
          new PlaybackReadingText.Line(3500,4100,"戊")));
  assertThrows(IllegalArgumentException.class,()->track.clip(1,2));
  assertThrows(IllegalArgumentException.class,()->track.clip(0,3));
  assertThrows(IllegalArgumentException.class,()->track.clip(2,4));
  assertThrows(IllegalArgumentException.class,()->track.clip(3,5));
 }
 @Test public void longClipsKeepTheWholeTimeRangeAndOnlyShortenTheLocalExcerpt() {
  var rows=new ArrayList<PlaybackReadingText.Line>();
  for(int i=0;i<10;i++)rows.add(new PlaybackReadingText.Line(i*1500,i*1500+1050,"长句".repeat(1200)));
  var track=new PlaybackSubtitleDocument("a","v","原声",3,rows);
  var clip=track.clip(0,10);
  assertEquals(14550,clip.endMs);
  assertTrue(clip.excerpt().length()<=4000);
  assertTrue(clip.excerpt().endsWith("[摘录截断]"));
 }
 @Test public void parserMarksLongCueTruncation() {
  String body="WEBVTT\n\n00:01.000 --> 00:02.000\n"+"字".repeat(4100);
  assertTrue(PlaybackReadingText.webvtt(body).get(0).text.endsWith("[原句截断]"));
 }
 @Test public void snapshotCopiesRowsAndDoesNotAdmitUntimedReferences() {
  List<PlaybackReadingText.Line> rows=new ArrayList<>();rows.add(new PlaybackReadingText.Line(-1,"无时间句"));
  PlaybackSubtitleDocument d=new PlaybackSubtitleDocument("account","aid","a/b:轨",1,rows);rows.clear();
  assertEquals(1,d.cues.size());assertFalse(PlaybackSubtitleExport.filename(d,true).contains("/"));
  try{d.cues.clear();fail();}catch(UnsupportedOperationException expected){}
  PlaybackSubtitleAiSource source=PlaybackSubtitleAiSource.select(d,0,1);
  assertNull(PlaybackSubtitleAnswerValidator.resolve(source,d.cues.get(0).id,"无时间句","account","aid","a/b:轨",1));
 }
 @Test public void evidenceBudgetIncludesCueIdentifiersAndSeparators() {
  PlaybackSubtitleDocument d=new PlaybackSubtitleDocument("a","v","t",1,List.of(new PlaybackReadingText.Line(0,"字".repeat(15995))));
  try{PlaybackSubtitleAiSource.select(d,0,1);fail();}catch(IllegalArgumentException expected){}
 }
 @Test public void selectingFromASearchResultKeepsTheCueAndStaysWithinTheBudget() {
  List<PlaybackReadingText.Line> rows = new ArrayList<>();
  for (int i=0;i<50;i++) rows.add(new PlaybackReadingText.Line(i*1000,"字".repeat(3999)+i));
  PlaybackSubtitleDocument d = new PlaybackSubtitleDocument("a","v","t",1,rows);
  PlaybackSubtitleAiSource source = PlaybackSubtitleAiSource.around(d,20);
  assertEquals(19,source.from);
  assertEquals(22,source.to);
  assertSame(d.cues.get(20),source.cues.get(d.cues.get(20).id));
  assertTrue(source.evidence.length()<=PlaybackSubtitleAiSource.MAX_CHARS);
  assertTrue(source.preview().contains("第 20–22 / 50 句"));
  assertTrue(source.preview().contains("00:00:19.000 – 00:00:21.000"));
  assertTrue(source.coverage().contains("00:00:19.000 – 00:00:21.000"));
  assertEquals(0,PlaybackSubtitleAiSource.around(d,0).from);
  assertEquals(50,PlaybackSubtitleAiSource.around(d,49).to);
 }
}
