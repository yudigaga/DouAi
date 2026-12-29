package com.douai.module.feature;
import java.lang.ref.WeakReference;
import java.util.Objects;
/** Session-only A/B interval; a missing seek readback stops the interval instead of retrying. */
final class PlaybackLoopController {
 private String account,aid; private WeakReference<Object> player=new WeakReference<>(null);
 private long a,waitingUntil;private volatile long b=-1;private boolean boundaryArmed;
 private boolean subtitle, pendingStart;
 boolean markA(String account,PlaybackPositionAccess.Snapshot s){
  cancel(); if(!PlaybackBookmarkStore.id(account)||s==null||s.duration-s.millis<1000)return false;
  this.account=account;aid=s.aid;player=new WeakReference<>(s.player);a=s.millis;return true;
 }
 boolean markB(String account,PlaybackPositionAccess.Snapshot s){
  if(s==null||!owns(account,s.aid,s.player)||s.millis-a<1000||s.millis>s.duration)return false;
  waitingUntil=0;boundaryArmed=true;subtitle=false;pendingStart=false;b=s.millis;return true;
 }
 boolean subtitle(String uid,PlaybackPositionAccess.Snapshot s,long start,long end){
  if(s==null||s.player==null||!PlaybackBookmarkStore.id(uid)||!PlaybackBookmarkStore.id(s.aid)
          ||start<0||end<=start||end-start<1000||end>s.duration)return false;
  cancel();
  account=uid;aid=s.aid;player=new WeakReference<>(s.player);a=start;
  subtitle=true;pendingStart=true;b=end;
  return true;
 }
 boolean isSubtitleFor(String uid,String id,Object current){return subtitle&&isActiveFor(uid,id,current);}
 boolean awaitingSubtitle(String uid,String id){return subtitle&&configured()&&Objects.equals(account,uid)&&Objects.equals(aid,id);}
 private boolean owns(String account,String aid,Object player){return Objects.equals(this.account,account)&&Objects.equals(this.aid,aid)&&player!=null&&this.player.get()==player;}
 boolean isActiveFor(String account,String aid,Object player){return b>=0&&owns(account,aid,player);}
 boolean configured(){return b>=0;}
 long target(String account,PlaybackPositionAccess.Snapshot s,boolean paused,long now){return target(account,s,paused,now,false);}
 void suspend(){if(!subtitle)waitingUntil=0;}
 long target(String account,PlaybackPositionAccess.Snapshot s,boolean paused,long now,boolean completed){
  if(s==null)return -1;
  if(!owns(account,s.aid,s.player)){cancel();return -1;}
  if(subtitle&&b>s.duration){cancel();return -1;}
  if(b<0||paused)return -1;
  if(pendingStart){
   pendingStart=false;waitingUntil=now+2000;return a;
  }
  if(waitingUntil!=0){
   // Only real progress confirms the previous seek; duplicate completion never rearms it.
   if(!completed&&s.millis>=a&&s.millis<Math.min(b,a+1000)){waitingUntil=0;boundaryArmed=true;}
   else if(now>=waitingUntil)cancel();
   return -1;
  }
  if(!completed&&s.millis>=a&&s.millis<b)boundaryArmed=true;
  if((!completed&&s.millis<b)||!boundaryArmed)return -1;waitingUntil=now+2000;boundaryArmed=false;return a;
 }
 void onExplicitSeek(String account,String aid,long ms){
  if(!Objects.equals(this.account,account)||!Objects.equals(this.aid,aid))return;
  if(ms<a||ms>b||subtitle&&ms==b)cancel();
  else if(subtitle){pendingStart=false;waitingUntil=0;boundaryArmed=true;}
 }
 void cancel(){b=-1;account=null;aid=null;player.clear();waitingUntil=0;boundaryArmed=false;subtitle=false;pendingStart=false;}
}
