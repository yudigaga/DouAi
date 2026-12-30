package com.douai.module.feature;
import android.app.Activity;
import org.junit.*;
import org.junit.runner.RunWith;
import org.robolectric.*;
import org.robolectric.annotation.*;
import static org.junit.Assert.*;
@RunWith(RobolectricTestRunner.class) @Config(manifest=Config.NONE,sdk=35)
@LooperMode(LooperMode.Mode.PAUSED)
public class PlaybackExpansionRuntimeTest {
 NativeFollowLists accounts; PlaybackExpansionRuntime runtime; Fake host; Object holder=new Object();
 String accountId="1";
 @Before public void setup()throws Exception {
  accounts=new NativeFollowLists(()->new NativeFollowLists.Account(accountId,"sec"),(kind,q)->{throw new IllegalStateException();},null);
  HostTargets.field(NativeFollowLists.class,"active").set(null,accounts);host=new Fake();
  runtime=new PlaybackExpansionRuntime(host,new java.io.File(RuntimeEnvironment.getApplication().getCacheDir(),"resume-test"));
  runtime.enter("2",holder,host.owner);
 }
 @After public void close()throws Exception{runtime.close();accounts.close();HostTargets.field(NativeFollowLists.class,"active").set(null,null);}
 void loop(){host.position=30000;runtime.action("loop_a");host.position=60000;runtime.action("loop_b");}
 @Test public void countBudgetNeedsNoRecurringTickAndShutdownReleasesTimedWork() throws Exception {
  var main=(android.os.Handler)HostTargets.field(PlaybackExpansionRuntime.class,"main").get(runtime);
  var tick=(Runnable)HostTargets.field(PlaybackExpansionRuntime.class,"tick").get(runtime);
  for(int i=0;i<20;i++){
   accountId=String.valueOf(i+1);
   runtime.enter("2",new Object(),host.owner);
   runtime.budget.startCount(accountId,2);
   org.robolectric.shadows.ShadowLooper.idleMainLooper();
   assertFalse(main.hasCallbacks(tick));
   assertTrue(runtime.budget.isActive());
   assertFalse(runtime.completion("2",i));
   assertEquals("剩余 1 条",runtime.budget.status(0));
   runtime.suspend();
   runtime.configurationReplaced();
   assertFalse(runtime.budget.isActive());
   assertFalse(main.hasCallbacks(tick));
  }
  runtime.enter("2",new Object(),host.owner);
  runtime.budget.startTimer(accountId,15,android.os.SystemClock.elapsedRealtime());
  org.robolectric.shadows.ShadowLooper.idleMainLooper();
  assertTrue(main.hasCallbacks(tick));
  runtime.close();
  assertFalse(main.hasCallbacks(tick));
 }
 @Test public void stablePlaybackUsesOneFreshSnapshotPerProgressWithoutPollingPause(){
  host.mode="auto";
  for(int i=0;i<1000;i++){
   host.position=10000+i;
   runtime.progress();
  }
  assertEquals(1000,host.snapshots);
  assertEquals(0,host.pauseReads);
  assertEquals(0,host.seeks);
  runtime.suspend();
  assertEquals(1001,host.snapshots);
 }
 @Test public void replacingPlayerStillCancelsLoopWithoutQueryingItsPauseState(){
  loop();
  host.player=new Object();
  int before=host.pauseReads;
  runtime.progress();
  assertFalse(runtime.loop.configured());
  assertEquals(before,host.pauseReads);
  assertEquals(0,host.seeks);
 }
 @Test public void subtitleUsesExactCueBoundariesAndDoesNotAdvanceOrConsumeTheBudget(){
  runtime.budget.startCount("1",1);
  assertTrue(runtime.repeatSubtitle(host.owner,"1","2",12075,13555));
  assertEquals(1,host.seeks);assertEquals(12075,host.target);assertTrue(runtime.blocks("2"));
  assertTrue(runtime.hasSubtitleLoop(host.owner,"1","2"));
  assertFalse(runtime.hasSubtitleLoop(host.owner,"1","3"));
  host.position=12080;runtime.progress();
  host.position=13554;runtime.progress();assertEquals(1,host.seeks);
  host.position=13555;runtime.progress();assertEquals(2,host.seeks);assertEquals(12075,host.target);
  assertTrue(runtime.completion("2",2));assertEquals(2,host.seeks);
  assertEquals("剩余 1 条",runtime.budget.status(0));
  runtime.explicit("2",13555);assertFalse(runtime.blocks("2"));
 }
 @Test public void pausedSubtitleWaitsForPlaybackAndManualSeekingSupersedesTheStart(){
  host.paused=true;host.position=42000;
  assertTrue(runtime.repeatSubtitle(host.owner,"1","2",7000,8500));
  runtime.progress();assertEquals(0,host.seeks);assertTrue(host.paused);
  host.paused=false;runtime.progress();
  assertEquals(1,host.seeks);assertEquals(7000,host.target);
  host.position=7000;runtime.progress();
  runtime.explicit("2",22000);runtime.progress();assertEquals(1,host.seeks);
  assertFalse(runtime.hasSubtitleLoop(host.owner,"1","2"));
  host.paused=true;
  assertTrue(runtime.repeatSubtitle(host.owner,"1","2",7000,8500));
  runtime.explicit("2",7500);host.position=7500;host.paused=false;runtime.progress();
  assertEquals(1,host.seeks);host.position=8500;runtime.progress();assertEquals(2,host.seeks);
 }
 @Test public void invalidOrStaleSubtitleCannotTakeOverAnExistingLoop(){
  loop();
  assertFalse(runtime.hasSubtitleLoop(host.owner,"1","2"));
  assertFalse(runtime.repeatSubtitle(host.owner,"1","2",10,1009));
  assertFalse(runtime.repeatSubtitle(host.owner,"1","2",-1,5000));
  assertFalse(runtime.repeatSubtitle(host.owner,"1","2",12000,60001));
  assertFalse(runtime.repeatSubtitle(host.owner,"1","3",100,1200));
  assertFalse(runtime.repeatSubtitle(host.owner,"9","2",100,1200));
  assertTrue(runtime.blocks("2"));assertEquals(0,host.seeks);
  runtime.suspend();assertFalse(runtime.repeatSubtitle(host.owner,"1","2",0,1500));
  runtime.enter("2",holder,host.owner);assertTrue(runtime.repeatSubtitle(host.owner,"1","2",0,1500));
  accountId="9";runtime.progress();assertFalse(runtime.blocks("2"));
  assertEquals(1,host.seeks);
 }
 @Test public void subtitleRepeatsLastCueOnlyOncePerConfirmedPass(){
  assertTrue(runtime.repeatSubtitle(host.owner,"1","2",58000,60000));
  host.position=58000;runtime.progress();host.ended=true;
  assertTrue(runtime.completion("2",1));assertTrue(runtime.completion("2",1));assertEquals(2,host.seeks);
  host.player=new Object();host.position=0;host.ended=false;runtime.progress();
  assertFalse(runtime.blocks("2"));assertEquals(2,host.seeks);
 }
 @Test public void lostTerminalPositionDoesNotAdvanceOrGuessASeek(){
  assertTrue(runtime.repeatSubtitle(host.owner,"1","2",57000,60000));
  host.missingPosition=true;
  assertTrue(runtime.completion("2",1));assertTrue(runtime.blocks("2"));
  assertTrue(runtime.hasSubtitleLoop(host.owner,"1","2"));
  assertEquals(1,host.seeks);assertFalse(runtime.completion("3",1));assertFalse(runtime.blocks("3"));
  accountId="3";assertFalse(runtime.blocks("2"));assertFalse(runtime.completion("2",1));
 }
 @Test public void terminalCompletionLoopsOnceEvenWithoutFinalProgress(){
  loop();runtime.budget.startCount("1",1);host.position=59900;runtime.progress();
  assertEquals(0,host.seeks);host.ended=true;assertTrue(runtime.completion("2",1));assertEquals(1,host.seeks);assertEquals(30000,host.target);
  host.position=60000;runtime.progress();runtime.completion("2",1);assertEquals(1,host.seeks);assertEquals("剩余 1 条",runtime.budget.status(0));
 }
 @Test public void minimumOneSecondLoopRepeatsAfterReadbackWithoutDuplicateTerminalSeeks(){
  host.position=30000;runtime.action("loop_a");host.position=31000;runtime.action("loop_b");
  runtime.progress();assertEquals(1,host.seeks);assertEquals(30000,host.target);
  runtime.completion("2",1);runtime.progress();assertEquals(1,host.seeks);
  host.position=30000;runtime.progress();
  host.position=30500;runtime.progress();
  host.paused=true;host.position=31000;runtime.progress();runtime.completion("2",1);assertEquals(1,host.seeks);
  host.paused=false;runtime.progress();assertEquals(2,host.seeks);assertEquals(30000,host.target);
  runtime.completion("2",1);runtime.progress();assertEquals(2,host.seeks);
  host.position=30000;runtime.progress();host.position=30500;runtime.progress();
  host.position=31000;runtime.completion("2",1);assertEquals(3,host.seeks);
  runtime.completion("2",1);runtime.progress();assertEquals(3,host.seeks);
 }
 @Test public void confirmedReadbackRearmsEvenWhenNextProgressIsAlreadyAtB(){
  host.position=30000;runtime.action("loop_a");host.position=31000;runtime.action("loop_b");
  runtime.progress();assertEquals(1,host.seeks);
  host.position=30000;runtime.progress();host.position=31000;runtime.progress();assertEquals(2,host.seeks);
  runtime.completion("2",1);assertEquals(2,host.seeks);
 }
 @Test public void explicitPausedTerminalDoesNotSeek(){loop();host.paused=true;assertTrue(runtime.completion("2",1));assertEquals(0,host.seeks);}
 @Test public void terminalWithUnknownPauseStatePreservesTheLoopWithoutSeeking(){
  loop();host.pauseStateKnown=false;host.ended=true;host.position=60000;
  assertTrue(runtime.completion("2",1));assertEquals(0,host.seeks);
  assertTrue(runtime.blocks("2"));
 }
 @Test public void stalePlayingDoesNotReleaseStoppedBudget(){
  runtime.budget.startCount("1",1);long old=runtime.stopGeneration();runtime.completion("2",1);
  host.paused=false;runtime.playing(old);assertTrue(runtime.blocks("2"));
  long current=runtime.stopGeneration();runtime.playing(current);assertTrue(runtime.blocks("2"));
  host.paused=true;runtime.paused(current);host.paused=false;runtime.playing(current);assertFalse(runtime.blocks("2"));
 }
 @Test public void sameCardReturnPreservesLoopButNewHolderOfSameAidCancels(){
  loop();runtime.suspend();runtime.enter("2",holder,host.owner);assertTrue(runtime.loop.isActiveFor("1","2",host.player));
  runtime.enter("2",new Object(),host.owner);assertFalse(runtime.loop.isActiveFor("1","2",host.player));
 }
 @Test public void configurationReplacementCancelsTransientSessionsWithoutPlayingOrDeletingData(){
  loop();runtime.budget.startCount("1",5);runtime.resume.reset();runtime.resume.enter("1","2",0);
  runtime.configurationReplaced();
  assertFalse(runtime.loop.isActiveFor("1","2",host.player));assertFalse(runtime.budget.isActive());
  assertFalse(runtime.resume.pending("1","2",1));assertEquals(0,host.seeks);assertFalse(host.paused);
 }
 private void awaitResumeIo() throws Exception {
  java.util.concurrent.ExecutorService io=(java.util.concurrent.ExecutorService)HostTargets.field(PlaybackExpansionRuntime.class,"io").get(runtime);
  io.submit(()->{}).get(5,java.util.concurrent.TimeUnit.SECONDS);
 }
 private ResumeProgressStore resumeStore() throws Exception {return (ResumeProgressStore)HostTargets.field(PlaybackExpansionRuntime.class,"store").get(runtime);}
 @Test public void bookmarkTargetKeepsPriorityWhenItsSavedProgressArrivesBeforeTheJump() throws Exception {
  long now=System.currentTimeMillis();
  ResumeProgressStore store=resumeStore();
  store.save("1",new ResumeProgressStore.Entry("8",40000,60000,now),store.epoch("1"),now);
  host.mode="auto";
  host.aid="8";host.bookmarkAid="8";host.position=0;
  runtime.enter("8",new Object(),host.owner);awaitResumeIo();
  org.robolectric.shadows.ShadowLooper.idleMainLooper();
  assertEquals(0,host.seeks);
  host.bookmarkAid=null;
  runtime.explicit("8",17000);runtime.progress();
  assertEquals(0,host.seeks);
 }
 @Test public void observedAccountRoundTripInvalidatesResumeWithoutAnotherSelection() throws Exception {
  long now=System.currentTimeMillis();
  ResumeProgressStore store=resumeStore();
  store.save("1",new ResumeProgressStore.Entry("2",40000,60000,now),store.epoch("1"),now);
  host.mode="auto";host.position=0;
  Object target=new Object();
  runtime.enter("2",target,host.owner);awaitResumeIo();
  accountId="3";assertEquals("3",PlaybackBookmarks.account());
  accountId="1";assertEquals("1",PlaybackBookmarks.account());
  org.robolectric.shadows.ShadowLooper.idleMainLooper();
  assertEquals(0,host.seeks);
  runtime.enter("2",target,host.owner);awaitResumeIo();
  org.robolectric.shadows.ShadowLooper.idleMainLooper();
  assertEquals(1,host.seeks);assertEquals(40000,host.target);
 }
 @Test public void switchAwayAndBackDiscardsQueuedSavesForThePreviousSession() throws Exception {
  host.mode="auto";
  ResumeProgressStore store=resumeStore();
  long now=System.currentTimeMillis();
  store.save("1",new ResumeProgressStore.Entry("2",15000,60000,now),store.epoch("1"),now);
  java.util.concurrent.CountDownLatch release=new java.util.concurrent.CountDownLatch(1);
  java.util.concurrent.ExecutorService io=(java.util.concurrent.ExecutorService)HostTargets.field(PlaybackExpansionRuntime.class,"io").get(runtime);
  io.submit(()->{release.await();return null;});
  try{
   host.position=40000;
   runtime.progress();
   accountId="3";runtime.enter("2",holder,host.owner);
   accountId="1";runtime.enter("2",holder,host.owner);
  }finally{release.countDown();}
  awaitResumeIo();
  assertEquals(15000,store.get("1","2",System.currentTimeMillis()).positionMs);
 }
 @Test public void sameAidNewHolderFlushesOldVerifiedPositionBeforeReadingResume() throws Exception {
  host.mode="auto";host.position=40000;runtime.progress();awaitResumeIo();
  assertEquals(40000,resumeStore().get("1","2",System.currentTimeMillis()).positionMs);
  host.player=new Object();host.position=0;runtime.enter("2",new Object(),host.owner);awaitResumeIo();
  assertEquals(40000,resumeStore().get("1","2",System.currentTimeMillis()).positionMs);
  org.robolectric.shadows.ShadowLooper.idleMainLooper();assertEquals(1,host.seeks);assertEquals(40000,host.target);
 }
 @Test public void sameAidNewHolderWithoutOldSnapshotPreservesExistingResumeFile() throws Exception {
  long now=System.currentTimeMillis();resumeStore().save("1",new ResumeProgressStore.Entry("2",40000,60000,now),resumeStore().epoch("1"),now);
  host.mode="auto";host.player=new Object();host.position=0;runtime.enter("2",new Object(),host.owner);awaitResumeIo();
  assertEquals(40000,resumeStore().get("1","2",System.currentTimeMillis()).positionMs);
  org.robolectric.shadows.ShadowLooper.idleMainLooper();assertEquals(1,host.seeks);assertEquals(40000,host.target);
 }
 private void startTimer(){runtime.budget.startTimer("1",15,android.os.SystemClock.elapsedRealtime());}
 private void elapseSixteenMinutes(){org.robolectric.shadows.ShadowSystemClock.advanceBy(java.time.Duration.ofMinutes(16));}
 @Test public void delayedBackgroundTimerDoesNotPauseSameCardOnReturn(){
  startTimer();runtime.suspend();host.foreground=false;elapseSixteenMinutes();
  host.foreground=true;runtime.enter("2",holder,host.owner);runtime.progress();
  org.robolectric.shadows.ShadowLooper.idleMainLooper();
  assertEquals(0,host.pauseCalls);assertFalse(runtime.budget.isActive());assertFalse(runtime.blocks("2"));
 }
 @Test public void delayedBackgroundTimerDoesNotPauseNewHolderOnReturn(){
  startTimer();runtime.suspend();host.foreground=false;elapseSixteenMinutes();
  host.foreground=true;host.player=new Object();runtime.enter("2",new Object(),host.owner);runtime.progress();
  org.robolectric.shadows.ShadowLooper.idleMainLooper();
  assertEquals(0,host.pauseCalls);assertFalse(runtime.budget.isActive());assertFalse(runtime.blocks("2"));
 }
 @Test public void backgroundDeliveredExpirationDoesNotCreateStopLatch(){
  startTimer();runtime.suspend();host.foreground=false;elapseSixteenMinutes();
  org.robolectric.shadows.ShadowLooper.idleMainLooper();assertFalse(runtime.budget.isActive());
  host.foreground=true;runtime.enter("2",holder,host.owner);runtime.progress();
  assertEquals(0,host.pauseCalls);assertFalse(runtime.blocks("2"));
 }
 @Test public void existingForegroundStopLatchSurvivesBackgroundReturn(){
  runtime.budget.startCount("1",1);long before=runtime.stopGeneration();runtime.completion("2",1);
  assertEquals(1,host.pauseCalls);runtime.suspend();host.foreground=false;elapseSixteenMinutes();
  org.robolectric.shadows.ShadowLooper.idleMainLooper();
  host.foreground=true;runtime.enter("2",holder,host.owner);host.paused=false;runtime.playing(before);assertTrue(runtime.blocks("2"));
  host.paused=true;runtime.paused(runtime.stopGeneration());host.paused=false;runtime.playing(runtime.stopGeneration());assertFalse(runtime.blocks("2"));
 }
 @Test public void alreadyPausedTimerStopAllowsFreshVerifiedPlayWithoutDuplicatePauseNotification(){
  host.paused=true;startTimer();long before=runtime.stopGeneration();elapseSixteenMinutes();runtime.progress();
  assertTrue(runtime.blocks("2"));host.paused=false;runtime.playing(before);assertTrue(runtime.blocks("2"));
  runtime.playing(runtime.stopGeneration());assertFalse(runtime.blocks("2"));
 }
 static class Fake implements PlaybackExpansionRuntime.Host {
  Activity owner=Robolectric.buildActivity(Activity.class).setup().get();Object player=new Object();long position=10000,target;int seeks,pauseCalls;boolean paused,ended;boolean foreground=true,pauseStateKnown=true;String mode="off",aid="2",bookmarkAid;
  boolean missingPosition;
  int snapshots,pauseReads;
  public PlaybackPositionAccess.Snapshot snapshot(){snapshots++;return foreground&&!missingPosition?new PlaybackPositionAccess.Snapshot(aid,position,60000,player):null;}
  public Activity owner(){return foreground?owner:null;}public String mode(){return mode;}public boolean paused(PlaybackPositionAccess.Snapshot s){pauseReads++;return paused||ended;}
  public boolean explicitlyPaused(PlaybackPositionAccess.Snapshot s){return paused||!pauseStateKnown;}
  public boolean pendingBookmark(Activity owner,String account,String aid){return this.owner==owner&&"1".equals(account)&&aid.equals(bookmarkAid);}
  public boolean seek(PlaybackPositionAccess.Snapshot s,long ms){seeks++;target=ms;return true;}
  public void pause(PlaybackPositionAccess.Snapshot s){pauseCalls++;paused=true;}public void stopped(){} public void notice(String text){} public void mode(String mode){this.mode=mode;}
 }
}
