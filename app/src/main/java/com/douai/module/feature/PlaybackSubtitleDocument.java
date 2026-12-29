package com.douai.module.feature;
import java.util.*;
/** Detached, immutable selected subtitle track; chapters are never mixed into this document. */
public final class PlaybackSubtitleDocument {
 public static final class Cue {
  public final String id,text; public final long startMs,endMs;
  Cue(String id,long startMs,long endMs,String text){this.id=id;this.startMs=startMs;this.endMs=endMs;this.text=text;}
 }
 public final String account,aid,track; public final long generation; public final List<Cue> cues;
 private final long durationMs;
 PlaybackSubtitleDocument(String account,String aid,String track,long generation,List<PlaybackReadingText.Line> rows){
  this(account,aid,track,generation,rows,0);
 }
 PlaybackSubtitleDocument(String account,String aid,String track,long generation,List<PlaybackReadingText.Line> rows,long durationMs){
  this.durationMs=durationMs;
  if(account==null||account.isEmpty()||aid==null||aid.isEmpty()||track==null||track.isEmpty())throw new IllegalArgumentException("无法确认字幕所属账号或作品");
  if(rows.size()>PlaybackReadingText.MAX_LINES)throw new IllegalArgumentException("字幕超过5000句");
  this.account=account;this.aid=aid;this.track=track;this.generation=generation;
  List<Cue> copy=new ArrayList<>(rows.size());int size=0;
  for(PlaybackReadingText.Line row:rows){size+=row.text.length();if(size>PlaybackReadingText.MAX_CHARS)throw new IllegalArgumentException("字幕大小超限");
   copy.add(new Cue("g"+generation+"c"+(copy.size()+1),row.millis,row.endMs,row.text));}
  this.cues=Collections.unmodifiableList(copy);
 }
 public boolean matches(String account,String aid,String track,long generation){return this.account.equals(account)&&this.aid.equals(aid)&&this.track.equals(track)&&this.generation==generation;}

 /** Indices refer to the source track, with an exclusive upper bound, even for filtered search results. */
 public Clip clip(int from,int to) {
  if(from<0||to>cues.size()||from>=to)throw new IllegalArgumentException("请输入有效的起止句序号");
  long start=cues.get(from).startMs,end=-1,previous=-1;
  for(int i=from;i<to;i++) {
   Cue cue=cues.get(i);
   if(cue.startMs<0)throw new IllegalArgumentException("第 "+(i+1)+" 句没有有效时间码");
   if(cue.endMs<=cue.startMs)throw new IllegalArgumentException("第 "+(i+1)+" 句缺少有效结束时间，只能定位");
   if(!fits(cue.endMs))throw new IllegalArgumentException("第 "+(i+1)+" 句超出作品时长，请重新选择");
   if(cue.startMs<previous||cue.endMs<end)throw new IllegalArgumentException("所选字幕时间顺序异常，请重新选择");
   previous=cue.startMs;
   end=cue.endMs;
  }
  if(end-start<1000)throw new IllegalArgumentException("复听片段至少需要 1 秒，可多选几句");
  return new Clip(this,from,to,start,end);
 }
 boolean fits(long endMs){return durationMs<=0 || endMs<=durationMs;}

 public static final class Clip {
  public final PlaybackSubtitleDocument document;
  public final int from,to;
  public final long startMs,endMs;
  private Clip(PlaybackSubtitleDocument document,int from,int to,long startMs,long endMs) {
   this.document=document;this.from=from;this.to=to;this.startMs=startMs;this.endMs=endMs;
  }
  public String excerpt() {
   StringBuilder text=new StringBuilder();
   for(int i=from;i<to;i++) {
    if(i>from)text.append('\n');
    text.append(document.cues.get(i).text);
    if(text.length()>4000) {
     String suffix="… [摘录截断]";
     int at=4000-suffix.length();
     if(Character.isHighSurrogate(text.charAt(at-1)))at--;
     return text.substring(0,at)+suffix;
    }
   }
   return text.toString();
  }
 }
 public static String clock(long millis){if(millis<0)return "无时间码";return String.format(Locale.ROOT,"%02d:%02d:%02d.%03d",millis/3600000,millis/60000%60,millis/1000%60,millis%1000);}
}
