package com.douai.module.feature;

import android.app.Activity;
import android.app.AlertDialog;
import android.content.Context;
import android.os.Handler;
import android.os.Looper;
import android.text.InputFilter;
import android.widget.*;
import com.douai.module.scan.HostAdaptation;
import com.douai.module.ui.miuix.MiuixDialogBuilder;
import com.douai.module.ui.miuix.MiuixFormControls;
import com.douai.module.ui.miuix.MiuixPlaybackBookmarks;
import com.douai.module.ui.miuix.MiuixReadingNote;
import java.io.File;
import java.util.ArrayList;
import java.util.List;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;
import java.util.function.BooleanSupplier;
import java.util.function.Consumer;

/** Host-side UI. No cross-process reads, playback history or automatic bookmark collection. */
public final class PlaybackBookmarks {
    private enum Kind { TIME, PHOTO, READING }
    interface Navigator { boolean open(Activity owner,String account,PlaybackBookmarkStore.Entry entry); }
    private static volatile Navigator navigation;
    private static final Handler MAIN=new Handler(Looper.getMainLooper());
    private static String visibleAccount;
    private static java.lang.ref.WeakReference<MiuixPlaybackBookmarks> visibleBody=new java.lang.ref.WeakReference<>(null);
    private static final ExecutorService IO=Executors.newSingleThreadExecutor(r->{
        Thread t=new Thread(r,"DouAi-bookmarks");t.setDaemon(true);return t;});
    static void attach(Navigator value){navigation=value;}
    static void detach(Navigator value){if(navigation==value)navigation=null;}
    static boolean supports(HostAdaptation.Profile profile) {
        return profile == HostAdaptation.PROFILE_410 || HostAdaptation.is413Or417(profile);
    }
    static boolean enabled(){return supports(HostAdaptation.currentProfile());}
    static String account(){return NativeFollowLists.currentAccountUid();}
    private static boolean alive(Activity owner){return owner!=null&&!owner.isFinishing()&&!owner.isDestroyed();}
    private static void notice(Context owner,String text){Toast.makeText(owner,text,Toast.LENGTH_SHORT).show();}
    private static String checkedAccount(Activity owner){
        if(!alive(owner)||!enabled())return null;
        String uid=account(); if(PlaybackBookmarkStore.id(uid))return uid;
        notice(owner,"无法确认当前抖音账号");return null;
    }
    private interface Task<T>{T run(PlaybackBookmarkStore store)throws Exception;}
    private static boolean sameAccount(String uid,long epoch) {
        return uid.equals(account()) && FollowListSnapshot.current().accountEpoch == epoch;
    }
    private static <T> void submit(Activity owner,String uid,Task<T> task,Consumer<T> done){
        if(!alive(owner)||!uid.equals(account())){if(alive(owner))notice(owner,"账号已更换，请重新打开书签");return;}
        File dir=dir(owner);
        long epoch=FollowListSnapshot.current().accountEpoch;
        IO.execute(()->{
            if(epoch!=FollowListSnapshot.current().accountEpoch)return;
            try{
                T result=task.run(new PlaybackBookmarkStore(dir));
                owner.runOnUiThread(()->{if(alive(owner)&&sameAccount(uid,epoch))done.accept(result);});
            }catch(Exception failure){
                owner.runOnUiThread(()->{if(alive(owner)&&sameAccount(uid,epoch))
                    notice(owner,"书签读写失败，请检查存储空间或书签数量");});
            }
        });
    }
    private static File dir(Context owner){return new File(owner.getApplicationContext().getNoBackupFilesDir(),"douai-playback-bookmarks");}
    private static void cache(BookmarkWorkDetails details,File directory,String uid,String aid){
        details.cache(directory,uid,aid,IO,()->MAIN.post(()->{
            MiuixPlaybackBookmarks body=visibleBody.get();
            if(body!=null && uid.equals(visibleAccount) && uid.equals(account()))body.thumbnailReady(aid);
        }));
    }
    static void enrichVerified(Activity owner,String uid,String aid,Object aweme){
        if(!alive(owner)||!PlaybackBookmarkStore.id(uid)||!uid.equals(account()))return;
        BookmarkWorkDetails details=BookmarkWorkDetails.current(aweme,aid);
        if(details==null)return;
        File directory=dir(owner);
        IO.execute(()->{try{
            new PlaybackBookmarkStore(directory).enrich(uid,aid,details.author,details.description);
            cache(details,directory,uid,aid);
        }catch(Exception ignored){}});
    }
    static void add(Activity owner,PlaybackPositionAccess.Snapshot capture,Object aweme,BooleanSupplier current){
        if(capture==null){if(alive(owner))notice(owner,"当前视频没有可记录的播放位置");return;}
        String uid=checkedAccount(owner);if(uid==null)return;
        BookmarkWorkDetails details=BookmarkWorkDetails.current(aweme,capture.aid);
        if(details==null){notice(owner,"作品已切换，未保存");return;}
        editBox(owner,uid,"记下 "+PlaybackBookmarkStore.time(capture.millis),"",memo->{
            if(!current.getAsBoolean()){notice(owner,"作品已切换，未保存");return;}
            submit(owner,uid,s->{var saved=s.add(uid,capture.aid,capture.millis,memo,System.currentTimeMillis(),details.author,details.description);
                        cache(details,s.directory,uid,capture.aid);return saved;},
                    entry->notice(owner,"已保存到本机书签"));
        });
    }
    static void addPhoto(Activity owner, Object aweme, String aid, PhotoPageAccess.Page page) {
        String uid = checkedAccount(owner);
        if (uid == null) return;
        BookmarkWorkDetails details = BookmarkWorkDetails.current(aweme, aid);
        if (details == null || page == null) {
            notice(owner, "当前图片位置尚未确认，请停稳后重试");
            return;
        }
        submit(owner, uid, store -> store.addPhoto(uid, aid, page, details.author, details.description),
                row -> notice(owner, "已保存" + row.label() + (page.identity().isEmpty() ? "，回看时仅提示页码" : "")));
    }

    private static void showPhotos(Activity owner, String uid) {
        submit(owner, uid, store -> store.photos(uid), rows -> {
            List<MiuixPlaybackBookmarks.Row> items = new ArrayList<>(rows.size());
            for (var photo : rows) {
                items.add(new MiuixPlaybackBookmarks.Row(photo.key(), photo.aid(), photo.label(), photo.note(),
                        photo.author(), photo.description(), null));
            }
            showList(owner, uid, Kind.PHOTO, items, key -> {
                for (var photo : rows) if (photo.key().equals(key)) {
                    if (!FeedGestureToolsHook.openPhotoBookmark(owner, uid, photo))
                        notice(owner, "暂时无法打开这条图集");
                    break;
                }
            }, key -> {
                for (var photo : rows) if (photo.key().equals(key)) {
                    managePhoto(owner, uid, photo);
                    break;
                }
            });
        });
    }

    private static void managePhoto(Activity owner, String uid, PlaybackBookmarkStore.Photo photo) {
        long epoch=FollowListSnapshot.current().accountEpoch;
        AlertDialog menu = new MiuixDialogBuilder(owner, true).setTitle(photo.label())
                .setItems(new String[]{"修改备注", "删除"}, (dialog, which) -> {
                    if (!sameAccount(uid,epoch)) { notice(owner, "账号已更换"); return; }
                    if (which == 0) {
                        editBox(owner, uid, "修改备注", photo.note(), text -> submit(owner, uid,
                                store -> store.editPhoto(uid, photo.key(), text), ok -> showPhotos(owner, uid)));
                    } else {
                        AlertDialog remove = new MiuixDialogBuilder(owner, true).setTitle("删除这条图集书签？")
                                .setMessage(photo.label() + "  " + photo.note()).setNegativeButton("取消", null)
                                .setPositiveButton("删除", (d, w) -> {
                                    if (sameAccount(uid,epoch)) submit(owner, uid,
                                            store -> store.removePhoto(uid, photo.key()), ok -> showPhotos(owner, uid));
                                }).create();
                        showAccountDialog(owner,uid,remove,()->true);
                    }
                }).setNegativeButton("返回", (d, w) -> {if(sameAccount(uid,epoch)) showPhotos(owner, uid);}).create();
        showAccountDialog(owner,uid,menu,()->true);
    }
    static void saveClip(Activity owner, String uid, String aid, long start, long end, String excerpt,
                         BooleanSupplier current) {
        if (start < 0 || end <= start || end - start < 1000) {
            notice(owner, "保存片段需要至少一秒的有效字幕区间");
            return;
        }
        saveReading(owner, uid, aid, start, end, "字幕片段", excerpt, current);
    }

    static void saveChapter(Activity owner, String uid, String aid, long start, String title, String excerpt,
                            BooleanSupplier current) {
        saveReading(owner, uid, aid, start, -1, title, excerpt, current);
    }

    private static void saveReading(Activity owner, String uid, String aid, long start, long end, String title,
                                    String excerpt, BooleanSupplier current) {
        if (!HostAdaptation.is413Or417() || !alive(owner) || !current.getAsBoolean()) return;
        if (!PlaybackBookmarkStore.id(uid) || !uid.equals(account()) || !PlaybackBookmarkStore.id(aid)) {
            notice(owner, "无法确认账号或作品");
            return;
        }
        String text = excerpt.trim();
        String suffix = "…（摘录已截断）";
        if (text.length() > PlaybackBookmarkStore.MAX_EXCERPT)
            text = PlaybackBookmarkStore.clip(text, PlaybackBookmarkStore.MAX_EXCERPT - suffix.length()) + suffix;
        var draft = new PlaybackBookmarkStore.Reading("", aid, start, end,
                PlaybackBookmarkStore.clip(title, PlaybackBookmarkStore.MAX_DESCRIPTION), text, "");
        editReading(owner, uid, draft, current);
    }

    private static void editReading(Activity owner, String uid, PlaybackBookmarkStore.Reading item,
                                    BooleanSupplier current) {
        boolean creating = item.key().isEmpty();
        long epoch = FollowListSnapshot.current().accountEpoch;
        var form = new MiuixReadingNote(owner, item.title(), item.position(), item.excerpt(), item.note(),
                true, PlaybackBookmarkStore.MAX_NOTE);
        AlertDialog dialog = new MiuixDialogBuilder(owner, true)
                .setTitle(!creating ? "修改备注" : item.clip() ? "保存字幕片段" : "保存章节笔记")
                .setView(form.getView()).setNegativeButton("取消", null)
                .setPositiveButton("保存", (d, w) -> {
                    if (!current.getAsBoolean() || !uid.equals(account()) || epoch != FollowListSnapshot.current().accountEpoch) {
                        notice(owner, "内容或账号已变化，未保存");
                        return;
                    }
                    String memo = form.note();
                    if (creating) {
                        submit(owner, uid, store -> store.addReading(uid, item.aid(), item.start(), item.end(),
                                        item.title(), item.excerpt(), memo),
                                saved -> notice(owner, "已保存到「我的书签 → 片段与笔记」"));
                    } else {
                        submit(owner, uid, store -> store.editReading(uid, item.key(), memo), ok -> showReadings(owner, uid));
                    }
                }).create();
        showAccountDialog(owner, uid, dialog, current);
    }

    private static void showAccountDialog(Activity owner, String uid, AlertDialog dialog, BooleanSupplier current) {
        long epoch = FollowListSnapshot.current().accountEpoch;
        Runnable guard = new Runnable() {
            @Override public void run() {
                if (!dialog.isShowing()) return;
                if (!alive(owner) || !sameAccount(uid,epoch)
                        || !current.getAsBoolean()) dialog.dismiss();
                else MAIN.postDelayed(this, 500);
            }
        };
        dialog.setOnDismissListener(d -> MAIN.removeCallbacks(guard));
        dialog.show();
        MAIN.postDelayed(guard, 500);
    }

    private static void showReadings(Activity owner, String uid) {
        submit(owner, uid, store -> store.readings(uid), rows -> {
            List<MiuixPlaybackBookmarks.Row> items = new ArrayList<>(rows.size());
            for (var row : rows) {
                String position = row.clip() ? "字幕片段 · " + row.position() : row.title();
                String detail = row.clip() ? row.excerpt() : row.position() + " · " + row.excerpt();
                items.add(new MiuixPlaybackBookmarks.Row(row.key(), row.aid(), position, row.note(), "", detail, null));
            }
            showList(owner, uid, Kind.READING, items, key -> {
                for (var row : rows) if (row.key().equals(key)) {
                    showReading(owner, uid, row);
                    break;
                }
            }, key -> {
                for (var row : rows) if (row.key().equals(key)) {
                    manageReading(owner, uid, row);
                    break;
                }
            });
        });
    }

    private static void showReading(Activity owner, String uid, PlaybackBookmarkStore.Reading item) {
        long epoch=FollowListSnapshot.current().accountEpoch;
        var content = new MiuixReadingNote(owner, item.title(), item.position(), item.excerpt(), item.note(),
                false, PlaybackBookmarkStore.MAX_NOTE);
        AlertDialog.Builder builder = new MiuixDialogBuilder(owner, true).compactActions()
                .setTitle(item.clip() ? "片段详情" : "章节笔记").setView(content.getView())
                .setNegativeButton("返回", (d, which) -> showReadings(owner, uid));
        if (item.start() >= 0) {
            builder.setPositiveButton(item.clip() ? "复听片段" : "跳到本章", (d, w) -> {
                if (!sameAccount(uid,epoch) || !FeedGestureToolsHook.openReadingMark(owner, uid, item.aid(), item.start(), item.end()))
                    notice(owner, "暂时无法定位，摘录仍保存在本机");
            });
            if (item.clip()) builder.setNeutralButton("仅定位", (d, w) -> {
                if (!sameAccount(uid,epoch) || !FeedGestureToolsHook.openReadingMark(owner, uid, item.aid(), item.start(), -1))
                    notice(owner, "暂时无法定位此片段");
            });
        }
        showAccountDialog(owner, uid, builder.create(), () -> true);
    }

    private static void manageReading(Activity owner, String uid, PlaybackBookmarkStore.Reading item) {
        long epoch=FollowListSnapshot.current().accountEpoch;
        AlertDialog menu = new MiuixDialogBuilder(owner, true).setTitle("片段与笔记")
                .setItems(new String[]{"修改备注", "删除"}, (d, which) -> {
                    if (!sameAccount(uid,epoch)) return;
                    if (which == 0) editReading(owner, uid, item, () -> true);
                    else {
                        AlertDialog remove = new MiuixDialogBuilder(owner, true).setTitle("删除这条书签？")
                                .setNegativeButton("取消", null).setPositiveButton("删除", (child, w) -> {
                                    if (sameAccount(uid,epoch)) submit(owner, uid,
                                            store -> store.removeReading(uid, item.key()), ok -> showReadings(owner, uid));
                                }).create();
                        showAccountDialog(owner,uid,remove,()->true);
                    }
                }).setNegativeButton("返回", (d, w) -> showReadings(owner, uid)).create();
        showAccountDialog(owner, uid, menu, () -> true);
    }
    public static void show(Activity owner){
        String uid=checkedAccount(owner);if(uid==null)return;
        submit(owner,uid,s->s.list(uid,""),rows->list(owner,uid,rows));
    }
    private static void editBox(Activity a,String uid,String title,String initial,Consumer<String> save){
        long epoch=FollowListSnapshot.current().accountEpoch;
        EditText input=MiuixFormControls.input(a,"备注（可留空）",initial,false);input.setSingleLine();
        input.setFilters(new InputFilter[]{new InputFilter.LengthFilter(PlaybackBookmarkStore.MAX_NOTE)});
        input.setText(initial);input.setSelection(input.length());
        AlertDialog editor = new MiuixDialogBuilder(a,true).setTitle(title).setView(MiuixFormControls.viewFor(input)).setNegativeButton("取消",null)
                .setPositiveButton("保存",(d,w)->{if(sameAccount(uid,epoch))save.accept(input.getText().toString());}).create();
        showAccountDialog(a,uid,editor,()->true);
    }
    private static void list(Activity a,String uid,List<PlaybackBookmarkStore.Entry> rows){
        List<MiuixPlaybackBookmarks.Row> items=new ArrayList<>(rows.size());
        PlaybackBookmarkStore store=new PlaybackBookmarkStore(dir(a));
        for(PlaybackBookmarkStore.Entry e:rows)items.add(new MiuixPlaybackBookmarks.Row(e.id,e.aid,PlaybackBookmarkStore.time(e.millis),
                e.note,e.author,e.description,store.cover(uid,e.aid)));
        showList(a, uid, Kind.TIME, items, id -> {
            for(PlaybackBookmarkStore.Entry e:rows)if(e.id.equals(id)){actions(a,uid,e);break;}
        }, null);
    }
    private static void showList(Activity a, String uid, Kind kind, List<MiuixPlaybackBookmarks.Row> items,
                                 Consumer<String> open, Consumer<String> manage) {
        long epoch=FollowListSnapshot.current().accountEpoch;
        AlertDialog[] active=new AlertDialog[1];
        java.util.function.BiConsumer<Consumer<String>,String> select = (action,id) -> {
            if(active[0]==null || !active[0].isShowing())return;
            active[0].dismiss();
            if(!sameAccount(uid,epoch)){notice(a,"账号已更换");return;}
            action.accept(id);
        };
        MiuixPlaybackBookmarks body = new MiuixPlaybackBookmarks(a,items,id -> select.accept(open,id));
        if (kind == Kind.PHOTO) body.setPhotoActions(id -> select.accept(manage,id));
        if (kind == Kind.READING) body.setReadingActions(id -> select.accept(manage,id));
        var dialogs = new MiuixDialogBuilder(a,true);
        if (HostAdaptation.is413Or417()) dialogs.compactActions();
        AlertDialog.Builder builder = dialogs
                .setTitle(switch (kind) { case TIME -> "我的时间点书签"; case PHOTO -> "图集书签"; case READING -> "片段与笔记"; })
                .setView(body.getView()).setNegativeButton("关闭",null);
        if (HostAdaptation.is413Or417()) {
            builder.setNeutralButton(kind == Kind.TIME ? "图集" : "时间点", (d, w) -> {
                if (!sameAccount(uid,epoch)) return;
                if (kind == Kind.TIME) showPhotos(a, uid); else show(a);
            });
            builder.setPositiveButton(kind == Kind.READING ? "图集" : "片段与笔记", (d, w) -> {
                if (!sameAccount(uid,epoch)) return;
                if (kind == Kind.READING) showPhotos(a, uid); else showReadings(a, uid);
            });
        }
        AlertDialog dialog=builder.create();
        active[0]=dialog;visibleAccount=uid;visibleBody=new java.lang.ref.WeakReference<>(body);
        // A delayed account switch must not leave another account's notes visible indefinitely.
        Handler main=new Handler(Looper.getMainLooper());
        Runnable guard=new Runnable(){public void run(){
            if(!alive(a)||!sameAccount(uid,epoch)){dialog.dismiss();return;} main.postDelayed(this,800);}};
        dialog.setOnDismissListener(d->{main.removeCallbacks(guard);body.close();active[0]=null;
            if(visibleBody.get()==body){visibleBody.clear();visibleAccount=null;}});
        dialog.show();main.postDelayed(guard,800);
    }
    private static void actions(Activity a,String uid,PlaybackBookmarkStore.Entry e){
        new MiuixDialogBuilder(a,true).setTitle(e.label()).setItems(new String[]{"打开并回到这一刻","修改备注","删除"},(dialog,i)->{
            if(!uid.equals(account())){notice(a,"账号已更换");return;}
            if(i==0){
                Navigator nav=navigation;
                if(nav==null||!nav.open(a,uid,e))notice(a,"暂时无法定位，请稍后从书签重试");
            }else if(i==1)editBox(a,uid,"修改备注",e.note,memo->submit(a,uid,s->s.edit(uid,e.id,memo),ok->show(a)));
            else new MiuixDialogBuilder(a,true).setTitle("删除此书签？").setMessage(e.label())
                    .setNegativeButton("取消",null).setPositiveButton("删除",(d,w)->submit(a,uid,s->s.remove(uid,e.id),ok->show(a))).show();
        }).setNegativeButton("返回",(d,w)->{if(uid.equals(account()))show(a);}).show();
    }
    static void route(Activity a,String aid)throws ReflectiveOperationException{
        if(!PlaybackBookmarkStore.id(aid))throw new IllegalArgumentException("aid");
        Class<?> router=Class.forName("com.bytedance.router.SmartRouter",false,a.getApplicationContext().getClassLoader());
        Object route=router.getMethod("buildRoute",Context.class,String.class).invoke(null,a,"aweme://aweme/detail/"+aid);
        route.getClass().getMethod("open").invoke(route);
    }
}
