package com.douai.module.feature;

import android.app.Activity;
import android.app.AlertDialog;
import android.graphics.Bitmap;
import android.graphics.Canvas;
import android.graphics.Paint;
import android.graphics.Rect;
import android.graphics.drawable.BitmapDrawable;
import android.os.Handler;
import android.os.Looper;
import android.os.SystemClock;
import android.view.View;
import android.widget.Toast;

import com.douai.module.diagnostics.DouAiLog;
import com.douai.module.ui.miuix.MiuixDialogBuilder;
import com.douai.module.ui.miuix.MiuixRecentFeed;

import java.util.ArrayList;
import java.util.List;

/** Keeps only displayed home videos, without retaining a holder, a host model or a media URL. */
final class RecentFeed {
    private static final int LIMIT = 20;
    private final ArrayList<Entry> rows = new ArrayList<>();
    private volatile AutoCloseable accountObserver;
    private long accountEpoch = -1;
    private long generation;

    static final class Entry {
        final String aid, author, description;
        final long seenAt;
        final Bitmap cover;

        Entry(String aid, String author, String description, long seenAt, Bitmap cover) {
            this.aid = aid;
            this.author = author;
            this.description = description;
            this.seenAt = seenAt;
            this.cover = cover;
        }
    }

    synchronized void setEnabled(boolean enabled) {
        if (enabled == (accountObserver != null)) return;
        if (enabled) {
            accountObserver = NativeFollowLists.listen(this::checkAccount);
        } else {
            try { accountObserver.close(); }
            catch (Exception failure) { DouAiLog.failure("gesture", "recent_feed_close", failure); }
            accountObserver = null;
            clear();
        }
    }

    private synchronized void checkAccount() {
        long epoch = FollowListSnapshot.current().accountEpoch;
        if (epoch != accountEpoch) {
            accountEpoch = epoch;
            clear();
        }
    }

    synchronized long session() {
        if (accountObserver == null) return -1;
        String account = PlaybackBookmarks.account();
        checkAccount();
        return PlaybackBookmarkStore.id(account) && account.equals(FollowListSnapshot.current().accountUid)
                ? generation : -1;
    }

    synchronized void clear() {
        rows.clear();
        // Invalidate selection callbacks already queued on the main thread, including after re-enabling.
        generation++;
    }

    private static boolean homeVideo(Activity owner, Object panel, Object work) {
        return owner != null && !FeedGestureToolsHook.isDetail(owner)
                && "homepage_hot".equals(HostTargets.invoke(panel, "getEventType"))
                && Integer.valueOf(0).equals(HostTargets.invoke(work, "getAwemeType"))
                && Boolean.FALSE.equals(HostTargets.invoke(work, "getAd"))
                && Boolean.FALSE.equals(HostTargets.invoke(work, "isLive"))
                && Boolean.FALSE.equals(HostTargets.invoke(work, "isImage"))
                && !Boolean.TRUE.equals(HostTargets.read(work, "isAd"))
                && Boolean.FALSE.equals(HostTargets.invoke(work, "isAdNearbyCard"))
                && !Boolean.TRUE.equals(HostTargets.read(HostTargets.read(work, "author"), "isAdFake"))
                && !(HostTargets.read(work, "isLivePhoto") instanceof Number photo && photo.intValue() != 0)
                && !(HostTargets.read(work, "images") instanceof List<?> images && !images.isEmpty());
    }

    private static Bitmap cover(View root, Object work) {
        FeedVideoFraming.GlassFeed selected = FeedVideoFraming.glassFeed(root.getRootView());
        if (selected == null || selected.work() != work || selected.card() != root
                || !(FeedVideoFraming.glassPosterDrawable(selected.render()) instanceof BitmapDrawable poster)) return null;
        Bitmap bitmap = poster.getBitmap();
        if (bitmap.isRecycled() || bitmap.getConfig() == Bitmap.Config.HARDWARE) return null;
        // Copy only a small centre crop. The host may recycle its original on the next swipe.
        int size = Math.min(bitmap.getWidth(), bitmap.getHeight());
        int x = (bitmap.getWidth() - size) / 2;
        int y = (bitmap.getHeight() - size) / 2;
        Bitmap thumbnail = Bitmap.createBitmap(84, 84, Bitmap.Config.ARGB_8888);
        new Canvas(thumbnail).drawBitmap(bitmap, new Rect(x, y, x + size, y + size),
                new Rect(0, 0, 84, 84), new Paint(Paint.FILTER_BITMAP_FLAG));
        return thumbnail;
    }

    synchronized void record(long token, Activity owner, Object panel, Object work, String aid, View root) {
        if (token < 0 || token != session() || !PlaybackBookmarkStore.id(aid)
                || !homeVideo(owner, panel, work) || !rows.isEmpty() && rows.get(0).aid.equals(aid)) return;
        Object user = AnalyticsAwemeReader.value(work, "getAuthor", "author");
        Object author = AnalyticsAwemeReader.value(user, "getNickname", "nickname");
        Object text = AnalyticsAwemeReader.value(work, "getDesc", "desc");
        Bitmap thumbnail = cover(root, work);
        rows.removeIf(row -> row.aid.equals(aid));
        rows.add(0, new Entry(aid, author instanceof String name ? PlaybackBookmarkStore.clip(name, 64) : "",
                text instanceof String desc ? PlaybackBookmarkStore.clip(desc, 160) : "", SystemClock.elapsedRealtime(), thumbnail));
        if (rows.size() > LIMIT) rows.remove(LIMIT);
    }

    synchronized List<Entry> snapshot(long token) {
        return token >= 0 && token == session() ? List.copyOf(rows) : List.of();
    }

    synchronized String previousId(long token, String current) {
        if (token < 0 || token != session() || rows.size() < 2 || !rows.get(0).aid.equals(current)) return null;
        return rows.get(1).aid;
    }

    void previous(Activity owner, Object holder, Object panel, Object work, View root) {
        if (owner == null) return;
        long token = session();
        if (token < 0 || !LocalAnalyticsHook.visible(root, owner) || !homeVideo(owner, panel, work)
                || HostTargets.invoke(panel, "getCurrentViewHolderP") != holder) {
            notice(owner, "请在主推荐页的普通视频上使用");
            return;
        }
        Object id = AnalyticsAwemeReader.value(work, "getAid", "aid");
        String target = id instanceof String aid ? previousId(token, aid) : null;
        if (target == null) notice(owner, "暂无可打开的上一条");
        else open(owner, token, target);
    }

    private void open(Activity owner, long token, String aid) {
        if (owner.isFinishing() || owner.isDestroyed() || token != session()) return;
        try { PlaybackBookmarks.route(owner, aid); }
        catch (ReflectiveOperationException | RuntimeException failure) {
            notice(owner, "暂时无法打开这条视频");
        }
    }

    private static void notice(Activity owner, String text) {
        Toast.makeText(owner, text, Toast.LENGTH_SHORT).show();
    }

    void show(Activity owner) {
        long token = session();
        if (token < 0) {
            notice(owner, accountObserver == null ? "请先在「界面相关」开启「刚刚刷过」" : "无法确认当前抖音账号");
            return;
        }
        List<MiuixRecentFeed.Row> items = new ArrayList<>();
        for (Entry entry : snapshot(token)) {
            items.add(new MiuixRecentFeed.Row(entry.aid, entry.author, entry.description, entry.seenAt, entry.cover));
        }
        AlertDialog[] active = new AlertDialog[1];
        MiuixRecentFeed body = new MiuixRecentFeed(owner, items, aid -> {
            if (active[0] == null || !active[0].isShowing()) return;
            active[0].dismiss();
            open(owner, token, aid);
        }, aid -> remove(token, aid));
        AlertDialog.Builder builder = new MiuixDialogBuilder(owner, true).setTitle("刚刚刷过")
                .setView(body.getView()).setNegativeButton("关闭", null);
        if (!items.isEmpty()) builder.setNeutralButton("清空", (d, w) -> {
            if (token == session()) clear();
        });
        AlertDialog dialog = active[0] = builder.create();
        Handler main = new Handler(Looper.getMainLooper());
        Runnable guard = new Runnable() {
            public void run() {
                if (owner.isFinishing() || owner.isDestroyed() || token != session()) dialog.dismiss();
                else main.postDelayed(this, 600);
            }
        };
        dialog.setOnDismissListener(d -> {
            main.removeCallbacks(guard);
            active[0] = null;
            body.close();
        });
        dialog.show();
        main.postDelayed(guard, 600);
    }

    synchronized void remove(long token, String aid) {
        if (token >= 0 && token == session()) rows.removeIf(row -> row.aid.equals(aid));
    }
}
