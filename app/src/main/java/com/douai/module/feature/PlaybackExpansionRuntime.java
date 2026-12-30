package com.douai.module.feature;

import android.app.Activity;
import android.os.Handler;
import android.os.Looper;
import android.os.SystemClock;
import com.douai.module.config.HostSettingsStore;
import com.douai.module.ui.miuix.MiuixDialogBuilder;
import java.io.File;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;

/** The feed hook supplies fresh ownership checks for every player operation. */
final class PlaybackExpansionRuntime implements AutoCloseable {
 interface Host {
  PlaybackPositionAccess.Snapshot snapshot(); Activity owner(); String mode();
  boolean paused(PlaybackPositionAccess.Snapshot s); boolean seek(PlaybackPositionAccess.Snapshot s,long ms);
  default boolean explicitlyPaused(PlaybackPositionAccess.Snapshot s){return paused(s);}
  default boolean pendingBookmark(Activity owner,String account,String aid){return false;}
  default MixEpisode mixEpisode(String aid){return null;}
  void pause(PlaybackPositionAccess.Snapshot s); void stopped(); void notice(String text); void mode(String mode);
 }
 final PlaybackLoopController loop=new PlaybackLoopController();
 final PlaybackStopBudget budget=new PlaybackStopBudget();
 final ResumePlaybackController resume=new ResumePlaybackController();
 final MixWatchlist mixes;
 private final Host host;private final ResumeProgressStore store;
 private final Handler main=new Handler(Looper.getMainLooper());
 private final ExecutorService io=Executors.newSingleThreadExecutor(r->{Thread t=new Thread(r,"DouAi-resume");t.setDaemon(true);return t;});
 private String account,aid;private long epoch,accountEpoch,lastSave=-5000;private boolean closed,loading,blocked;
 private ResumeProgressStore.Entry saved,lastVerified;private android.app.AlertDialog prompt;
 private final Runnable tick=new Runnable(){public void run(){
  if(closed)return;
  checkTimer();checkResume();
  // A count budget advances only on a verified completion.
  if(budget.timed()||resume.pending(account,aid,SystemClock.elapsedRealtime()))main.postDelayed(this,200);
 }};
 PlaybackExpansionRuntime(Host host,File dir){this.host=host;store=new ResumeProgressStore(dir);mixes=new MixWatchlist(host,dir,io);main.post(tick);}
 private volatile long stopVersion;
 private boolean pauseObserved,suspended;
 private java.lang.ref.WeakReference<Object> entryHolder=new java.lang.ref.WeakReference<>(null),entryOwner=new java.lang.ref.WeakReference<>(null);
 long stopGeneration(){return stopVersion;}
 void paused(long token){PlaybackPositionAccess.Snapshot s=host.snapshot();if(blocked&&token==stopVersion&&owns(s)&&host.paused(s))pauseObserved=true;}
 void playing(long token){PlaybackPositionAccess.Snapshot s=host.snapshot();if(blocked&&token==stopVersion&&pauseObserved&&owns(s)&&!host.paused(s)){blocked=false;pauseObserved=false;}}
 void suspend(){sample(null,true);resume.cancel();dismissPrompt();loop.suspend();epoch++;suspended=true;}
 void enter(String id){enter(id,null,null);}
 void enter(String id,Object holder,Object owner){
  // Consume an elapsed background deadline before this entry becomes eligible for pause.
  if(suspended)checkTimer();
  String uid=PlaybackBookmarks.account();
  long currentAccountEpoch=FollowListSnapshot.current().accountEpoch;
  boolean sameAccount=java.util.Objects.equals(uid,account)&&currentAccountEpoch==accountEpoch;
  if(sameAccount&&java.util.Objects.equals(id,aid)&&entryHolder.get()==holder&&entryOwner.get()==owner){suspended=false;return;}
  leave(false);
  if(!sameAccount){
   if(PlaybackBookmarkStore.id(account))store.invalidate(account);
   budget.cancel();
  }
  entryHolder=new java.lang.ref.WeakReference<>(holder);entryOwner=new java.lang.ref.WeakReference<>(owner);suspended=false;resume.reset();
  account=uid;accountEpoch=currentAccountEpoch;aid=id;lastVerified=null;blocked=false;epoch++;resume.enter(uid,id,SystemClock.elapsedRealtime());saved=null;loading=false;main.removeCallbacks(tick);main.post(tick);
  mixes.enter(uid,currentAccountEpoch,id);
  if(!PlaybackBookmarkStore.id(uid)||!PlaybackBookmarkStore.id(id)||"off".equals(host.mode())){resume.cancel();return;}
  long token=epoch;loading=true;
  io.execute(()->{ResumeProgressStore.Entry result=null;try{result=store.get(uid,id,System.currentTimeMillis());}catch(Exception ignored){}
   ResumeProgressStore.Entry value=result;main.post(()->{if(!closed&&token==epoch&&ownsAccount()){saved=value;loading=false;checkResume();}});
  });
 }
 void explicit(String id,long ms){epoch++;resume.cancel();dismissPrompt();loop.onExplicitSeek(PlaybackBookmarks.account(),id,ms);}
 void leave(){leave(true);}
 private void leave(boolean captureCurrent){if(captureCurrent)sample(null,true);else flush(true);resume.cancel();dismissPrompt();loop.cancel();epoch++;}
 void optionsChanged(){if("off".equals(host.mode())){resume.cancel();dismissPrompt();}}
 void configurationReplaced(){
  epoch++;loading=false;saved=null;resume.cancel();dismissPrompt();loop.cancel();budget.cancel();main.removeCallbacks(tick);
 }
 private boolean ownsAccount(){
  return java.util.Objects.equals(account,PlaybackBookmarks.account())&&FollowListSnapshot.current().accountEpoch==accountEpoch;
 }
 private boolean owns(PlaybackPositionAccess.Snapshot s){return s!=null&&ownsAccount()&&java.util.Objects.equals(aid,s.aid);}
 private void dismissPrompt(){if(prompt!=null){prompt.dismiss();prompt=null;}}
 boolean repeatSubtitle(Activity owner,String uid,String work,long start,long end){
  if(closed||blocked||suspended||owner==null||host.owner()!=owner||!java.util.Objects.equals(account,uid)
          ||!java.util.Objects.equals(aid,work))return false;
  PlaybackPositionAccess.Snapshot s=host.snapshot();
  if(!owns(s)||!loop.subtitle(uid,s,start,end))return false;
  epoch++;resume.cancel();dismissPrompt();host.stopped();
  boolean paused=host.paused(s);
  long target=loop.target(uid,s,paused,SystemClock.elapsedRealtime());
  if(target>=0&&!host.seek(s,target)){loop.cancel();return false;}
  host.notice(paused?"已设置复听，继续播放后从起点循环":"已开启按句复听");
  return true;
 }
 boolean hasSubtitleLoop(Activity owner,String uid,String work){
  if(closed||suspended||owner==null||host.owner()!=owner||!java.util.Objects.equals(account,uid)
          ||!java.util.Objects.equals(aid,work))return false;
  PlaybackPositionAccess.Snapshot s=host.snapshot();
  return s==null?awaitingSubtitle(work):owns(s)&&loop.isSubtitleFor(uid,work,s.player);
 }
 private void checkResume(){
  if(closed||suspended||loading||blocked||"off".equals(host.mode())||!resume.pending(account,aid,SystemClock.elapsedRealtime()))return;
  if(!ResumePlaybackController.eligible(saved)){resume.cancel();return;}
  PlaybackPositionAccess.Snapshot s=host.snapshot();Activity owner=host.owner();if(!owns(s)||owner==null)return;
  if(host.pendingBookmark(owner,account,aid)||loop.isActiveFor(account,aid,s.player)){resume.cancel();return;}
  // Automatic restore waits for a playing player; the explicit prompt button may seek while paused.
  if("auto".equals(host.mode())&&host.paused(s))return;
  resume.cancel();long token=epoch;long position=saved.positionMs;String uid=account;
  java.lang.ref.WeakReference<Object> player=new java.lang.ref.WeakReference<>(s.player);
  if("auto".equals(host.mode())){host.seek(s,position);return;}
  prompt=new MiuixDialogBuilder(owner,true).setTitle("恢复上次进度？")
   .setMessage("上次看到 "+PlaybackBookmarkStore.time(position)).setNegativeButton("从头观看",null)
   .setPositiveButton("恢复",(d,w)->{PlaybackPositionAccess.Snapshot current=host.snapshot();
    if(!closed&&token==epoch&&uid.equals(PlaybackBookmarks.account())&&owns(current)&&current.player==player.get()&&!blocked)host.seek(current,position);
   }).show();
 }
 void progress(){
  if(closed||suspended)return;checkTimer();PlaybackPositionAccess.Snapshot s=host.snapshot();if(!owns(s))return;
  sample(s,false);if(blocked)return;
  boolean active=loop.isActiveFor(account,aid,s.player);
  long target=loop.target(account,s,active&&host.paused(s),SystemClock.elapsedRealtime());
  if(target>=0&&!host.seek(s,target)){loop.cancel();host.notice("循环定位失败，已取消 A-B");}
  else if(active&&!loop.isActiveFor(account,aid,s.player))host.notice("未确认循环定位，已取消 A-B");
  checkResume();
 }
 private void sample(PlaybackPositionAccess.Snapshot s,boolean force){
  boolean global=!"off".equals(host.mode());
  if((!global&&!mixes.tracking())||!PlaybackBookmarkStore.id(account))return;
  if(s==null){
   s=host.snapshot();
   if(!owns(s)){flush(force);return;}
  }
  if(global)lastVerified=new ResumeProgressStore.Entry(s.aid,s.millis,s.duration,System.currentTimeMillis(),epoch);
  mixes.sample(s,force);
  flush(force);
 }
 private void flush(boolean force){
  mixes.flush(force);
  if("off".equals(host.mode())||!PlaybackBookmarkStore.id(account))return;
  long now=SystemClock.elapsedRealtime();if(lastVerified==null||(!force&&now-lastSave<5000))return;
  // A departing holder may already be rebound: flush the last verified primitive snapshot.
  if(!ownsAccount())return;
  lastSave=now;String uid=account;long generation=store.epoch(uid), expectedAccountEpoch=accountEpoch;ResumeProgressStore.Entry e=lastVerified;
  io.execute(()->{if(FollowListSnapshot.current().accountEpoch!=expectedAccountEpoch)return;
   try{store.save(uid,e,generation,System.currentTimeMillis());}catch(Exception ignored){}});
 }
 private void checkTimer(){
  if(!ownsAccount()){budget.cancel();resume.cancel();dismissPrompt();loop.cancel();return;}
  if(budget.expire(account,SystemClock.elapsedRealtime()))stop();
 }
 private void stop(){
  stopVersion++;host.stopped();resume.cancel();dismissPrompt();loop.cancel();
  PlaybackPositionAccess.Snapshot s=host.snapshot();
  // Background expiry cancels automatic work but must not create a latch on the returning page.
  if(suspended||!owns(s)||host.owner()==null)return;
  blocked=true;pauseObserved=host.explicitlyPaused(s);
  host.pause(s);
 }
 private boolean awaitingSubtitle(String id){
  // A terminal callback may lose the position before the foreground holder changes.
  return !suspended&&host.owner()!=null&&java.util.Objects.equals(id,aid)&&ownsAccount()&&loop.awaitingSubtitle(account,id);
 }
 boolean completion(String id,long session){
  checkTimer();PlaybackPositionAccess.Snapshot s=host.snapshot();
  if(s==null)return awaitingSubtitle(id);
  if(suspended||!owns(s)||!s.aid.equals(id))return false;
  if(blocked)return true;
  if(loop.isActiveFor(account,id,s.player)){
   long target=loop.target(account,s,host.explicitlyPaused(s),SystemClock.elapsedRealtime(),true);
   if(target>=0&&!host.seek(s,target)){loop.cancel();host.notice("循环定位失败，已取消 A-B");}
   return true;
  }
  mixes.completed(s);
  if(budget.onVerifiedCompletion(account,id,session)){stop();return true;}return false;
 }
 boolean blocks(String id){
  checkTimer();PlaybackPositionAccess.Snapshot s=host.snapshot();
  return s==null?awaitingSubtitle(id):owns(s)&&s.aid.equals(id)&&(blocked||loop.isActiveFor(account,id,s.player));
 }

 void action(String action){
  Activity owner=host.owner();if(owner==null)return;PlaybackPositionAccess.Snapshot s=host.snapshot();
  switch(action){
   case "loop_a":resume.cancel();dismissPrompt();host.notice(loop.markA(PlaybackBookmarks.account(),s)?"已设 A 点":"当前位置不能设 A 点");break;
   case "loop_b":resume.cancel();dismissPrompt();host.notice(loop.markB(PlaybackBookmarks.account(),s)?"A-B 循环已开启":"请先设 A，B 须至少晚 1 秒");break;
   case "loop_cancel":loop.cancel();host.notice("已取消 A-B 循环");break;
   case "resume_settings":new MiuixDialogBuilder(owner,true).setTitle("断点续播")
    .setItems(new String[]{"关闭","提示恢复","自动恢复","清空当前账号进度"},(d,i)->{
     if(i<3){host.mode(new String[]{"off","prompt","auto"}[i]);optionsChanged();}
     else {
      String uid=PlaybackBookmarks.account();epoch++;resume.cancel();dismissPrompt();saved=null;lastVerified=null;
      if(PlaybackBookmarkStore.id(uid)){
       store.invalidate(uid);
       io.execute(()->{try{store.clearRecords(uid);}catch(Exception ignored){}});
      }
     }
    }).setNegativeButton("关闭",null).show();break;
   case "stop_budget":new MiuixDialogBuilder(owner,true).setTitle("观看暂停 · "+budget.status(SystemClock.elapsedRealtime()))
    .setItems(new String[]{"15 分钟后暂停","30 分钟后暂停","60 分钟后暂停","看完 5 条暂停","看完 10 条暂停","看完 20 条暂停","取消"},(d,i)->{
     String uid=PlaybackBookmarks.account();blocked=false;
     if(i<3)budget.startTimer(uid,new int[]{15,30,60}[i],SystemClock.elapsedRealtime());else if(i<6)budget.startCount(uid,new int[]{5,10,20}[i-3]);else budget.cancel();
     main.removeCallbacks(tick);main.post(tick);host.notice(budget.status(SystemClock.elapsedRealtime()));
    }).setNegativeButton("关闭",null).show();break;
   default:break;
  }
 }
 @Override public void close(){if(closed)return;leave();closed=true;main.removeCallbacks(tick);budget.cancel();mixes.close();io.shutdown();}
}
