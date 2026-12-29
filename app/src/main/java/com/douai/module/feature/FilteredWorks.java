package com.douai.module.feature;

import android.app.Activity;
import android.app.AlertDialog;
import android.os.Handler;
import android.os.Looper;
import android.widget.Toast;

import com.douai.module.diagnostics.DouAiLog;
import com.douai.module.ui.miuix.MiuixDialogBuilder;
import com.douai.module.ui.miuix.MiuixFilteredWorks;

import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.function.Function;

/** Only confirmed main-list removals. No host models, response URLs, or filter keywords are retained. */
public final class FilteredWorks {
    private static final int LIMIT = 20;
    private static final ArrayList<Entry> recent = new ArrayList<>();
    private static AutoCloseable listener;
    private static long epoch = -1, generation;

    private FilteredWorks() { }

    record Entry(String aid, String author, String description, FeedFilterPolicy.Reason reason) {}

    static synchronized void configure(boolean enabled) {
        if (enabled == (listener != null)) return;
        if (enabled) {
            listener = NativeFollowLists.listen(FilteredWorks::syncAccount);
            syncAccount();
        } else {
            try { listener.close(); }
            catch (Exception failure) { DouAiLog.failure("feed_filter", "recovery_close", failure); }
            listener = null;
            clear();
        }
    }

    private static synchronized void syncAccount() {
        long current = FollowListSnapshot.current().accountEpoch;
        if (epoch != current) {
            epoch = current;
            clear();
        }
    }

    static synchronized void clear() {
        recent.clear();
        generation++;
    }

    private static synchronized long session() {
        if (listener == null) return -1;
        String uid;
        try { uid = PlaybackBookmarks.account(); }
        catch (RuntimeException | LinkageError failure) {
            DouAiLog.failure("feed_filter", "recovery_account", failure);
            return -1;
        }
        syncAccount();
        return PlaybackBookmarkStore.id(uid) && uid.equals(FollowListSnapshot.current().accountUid) ? generation : -1;
    }

    static synchronized List<Entry> snapshot() {
        return session() < 0 ? List.of() : List.copyOf(recent);
    }

    static Batch begin() {
        long token = session();
        return token < 0 ? null : new Batch(token);
    }

    static final class Batch {
        private final long token;
        private final LinkedHashMap<String, Entry> candidates = new LinkedHashMap<>();

        Batch(long token) { this.token = token; }

        void match(Object work, FeedFilterPolicy.Reason reason) {
            try { capture(work, reason); }
            catch (RuntimeException | LinkageError failure) {
                DouAiLog.failure("feed_filter", "recovery_snapshot", failure);
            }
        }

        private void capture(Object work, FeedFilterPolicy.Reason reason) {
            if (!reason.hides()
                    || !Integer.valueOf(0).equals(HostTargets.invoke(work, "getAwemeType"))
                    || !Boolean.FALSE.equals(HostTargets.invoke(work, "getIsAdAweme"))
                    || !Boolean.FALSE.equals(HostTargets.invoke(work, "isAdNearbyCard"))
                    || !Boolean.FALSE.equals(HostTargets.invoke(work, "isLive"))
                    || !Boolean.FALSE.equals(HostTargets.invoke(work, "isImage"))
                    || Boolean.TRUE.equals(HostTargets.invoke(work, "getAd"))
                    || Boolean.TRUE.equals(HostTargets.read(work, "isAd"))
                    || HostTargets.read(work, "isLivePhoto") instanceof Number livePhoto && livePhoto.intValue() != 0
                    || HostTargets.read(work, "images") instanceof List<?> images && !images.isEmpty()) return;
            Object author = AnalyticsAwemeReader.value(work, "getAuthor", "author");
            if (Boolean.TRUE.equals(HostTargets.read(author, "isAdFake"))) return;
            if (!(HostTargets.invoke(work, "getAid") instanceof String id) || !PlaybackBookmarkStore.id(id)
                    || candidates.containsKey(id)) return;
            Object name = AnalyticsAwemeReader.value(author, "getNickname", "nickname");
            Object text = HostTargets.read(work, "desc");
            candidates.put(id, new Entry(id,
                    name instanceof String s ? PlaybackBookmarkStore.clip(s, 64) : "",
                    text instanceof String s ? PlaybackBookmarkStore.clip(s, 160) : "", reason));
        }

        void delivered(List<?> result) {
            if (candidates.isEmpty()) return;
            // A duplicate may have survived the filter or been put back by the host in the same list.
            try {
                for (Object item : result) {
                    if (HostTargets.invoke(item, "getAid") instanceof String id) candidates.remove(id);
                }
            } catch (RuntimeException | LinkageError failure) {
                DouAiLog.failure("feed_filter", "recovery_readback", failure);
                return;
            }
            synchronized (FilteredWorks.class) {
                if (token != session()) return;
                recent.removeIf(e -> candidates.containsKey(e.aid));
                int at = 0;
                for (Entry entry : candidates.values()) {
                    recent.add(at++, entry);
                    if (at == LIMIT) break;
                }
                if (recent.size() > LIMIT) recent.subList(LIMIT, recent.size()).clear();
            }
        }
    }

    public static void show(Activity owner, Function<FeedFilterPolicy.Reason, String> reasonLabel) {
        if (owner == null || owner.isFinishing() || owner.isDestroyed()) return;
        long token = session();
        if (token < 0) {
            Toast.makeText(owner, "请先登录并开启过滤总开关和误筛找回", Toast.LENGTH_SHORT).show();
            return;
        }
        List<MiuixFilteredWorks.Row> rows = new ArrayList<>();
        for (Entry entry : snapshot()) {
            rows.add(new MiuixFilteredWorks.Row(entry.aid, entry.author, entry.description, reasonLabel.apply(entry.reason)));
        }
        AlertDialog[] active = new AlertDialog[1];
        MiuixFilteredWorks body = new MiuixFilteredWorks(owner, rows, aid -> {
            if (active[0] == null || !active[0].isShowing() || owner.isFinishing() || owner.isDestroyed()
                    || token != session()) return;
            active[0].dismiss();
            try { PlaybackBookmarks.route(owner, aid); }
            catch (ReflectiveOperationException | RuntimeException | LinkageError failure) {
                Toast.makeText(owner, "暂时无法打开这条作品", Toast.LENGTH_SHORT).show();
            }
        }, aid -> {
            synchronized (FilteredWorks.class) {
                if (token == session()) recent.removeIf(e -> e.aid.equals(aid));
            }
        });
        AlertDialog.Builder builder = new MiuixDialogBuilder(owner, true).setTitle("最近被筛掉")
                .setView(body.getView()).setNegativeButton("关闭", null);
        if (!rows.isEmpty()) builder.setNeutralButton("清空", (d, which) -> {
            synchronized (FilteredWorks.class) { if (token == session()) clear(); }
        });
        AlertDialog dialog = active[0] = builder.create();
        Handler main = new Handler(Looper.getMainLooper());
        Runnable guard = new Runnable() {
            @Override public void run() {
                if (owner.isFinishing() || owner.isDestroyed() || token != session()) dialog.dismiss();
                else main.postDelayed(this, 600);
            }
        };
        dialog.setOnDismissListener(d -> {
            main.removeCallbacks(guard);
            active[0] = null;
        });
        dialog.show();
        main.postDelayed(guard, 600);
    }
}
