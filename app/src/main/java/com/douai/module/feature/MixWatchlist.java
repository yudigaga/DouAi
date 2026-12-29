package com.douai.module.feature;

import android.app.Activity;
import android.app.AlertDialog;
import android.os.Handler;
import android.os.Looper;
import android.os.SystemClock;
import android.widget.Toast;

import com.douai.module.diagnostics.DouAiLog;
import com.douai.module.ui.miuix.MiuixDialogBuilder;
import com.douai.module.ui.miuix.MiuixMixList;

import java.io.File;
import java.util.ArrayList;
import java.util.List;
import java.util.concurrent.ExecutorService;
import java.util.function.Consumer;
import java.util.function.Supplier;

/** Only explicit additions can create records. Global resume settings are independent. */
final class MixWatchlist implements AutoCloseable {
    private final PlaybackExpansionRuntime.Host host;
    private final MixProgressStore store;
    private final Handler main = new Handler(Looper.getMainLooper());
    private final ExecutorService io;
    private volatile boolean tracking;
    private boolean closed;
    private MixEpisode current;
    private User owner;
    private MixProgressStore.Entry pending, written;
    private long lastSave;
    private long selection;

    private record User(String uid, long epoch) {
        boolean current() {
            FollowListSnapshot.State state = FollowListSnapshot.current();
            return epoch == state.accountEpoch && uid.equals(state.accountUid);
        }
    }

    MixWatchlist(PlaybackExpansionRuntime.Host host, File dir, ExecutorService io) {
        this.host = host;
        this.io = io;
        store = new MixProgressStore(dir);
    }

    boolean tracking() { return tracking; }

    void enter(String uid, long accountEpoch, String aid) {
        reset();
        if (!PlaybackBookmarkStore.id(uid) || !PlaybackBookmarkStore.id(aid)) return;
        MixEpisode episode = host.mixEpisode(aid);
        if (episode == null) return;
        User user = new User(uid, accountEpoch);
        long token = selection;
        submit(user, null, () -> store.contains(uid, episode.mixId()), found -> {
            if (selection == token && found) {
                owner = user;
                current = episode;
                tracking = true;
            }
        });
    }

    private void reset() {
        selection++;
        tracking = false;
        owner = null;
        current = null;
        pending = written = null;
        lastSave = -5000;
    }

    void sample(PlaybackPositionAccess.Snapshot snapshot, boolean leaving) {
        if (!tracking || !current.aid().equals(snapshot.aid) || snapshot.millis < 1000
                || host.pendingBookmark(host.owner(), owner.uid, snapshot.aid)) return;
        if (leaving && pending != null && pending.position() == pending.duration()) return;
        pending = MixProgressStore.Entry.capture(current, snapshot);
    }

    void completed(PlaybackPositionAccess.Snapshot snapshot) {
        if (!tracking || !current.aid().equals(snapshot.aid) || snapshot.duration <= 0
                || host.pendingBookmark(host.owner(), owner.uid, snapshot.aid)) return;
        // Completion can arrive after the player has already reset its position to zero.
        pending = new MixProgressStore.Entry(current, snapshot.duration, snapshot.duration);
        flush(true);
    }

    void flush(boolean force) {
        if (!tracking || pending == null || pending.equals(written)) return;
        long now = SystemClock.elapsedRealtime();
        if (!force && now - lastSave < 5000) return;
        User user = owner;
        MixProgressStore.Entry entry = pending;
        written = entry;
        lastSave = now;
        submit(user, null, () -> store.save(user.uid, entry, false, user::current), saved -> {
            if (!saved && written == entry) reset();
        });
    }

    private static User account(Activity activity) {
        String uid = PlaybackBookmarks.account();
        if (PlaybackBookmarkStore.id(uid)) return new User(uid, FollowListSnapshot.current().accountEpoch);
        notice(activity, "无法确认当前抖音账号");
        return null;
    }

    private static void notice(Activity activity, String text) {
        Toast.makeText(activity, text, Toast.LENGTH_SHORT).show();
    }

    private boolean valid(Activity activity, User user) {
        return !closed && user.current() && (activity == null || !activity.isFinishing() && !activity.isDestroyed()
                && user.uid.equals(PlaybackBookmarks.account()) && user.current());
    }

    private <T> void submit(User user, Activity activity, Supplier<T> task, Consumer<T> done) {
        if (closed || !user.current()) return;
        io.execute(() -> {
            if (!user.current()) return;
            try {
                T result = task.get();
                main.post(() -> { if (valid(activity, user)) done.accept(result); });
            } catch (android.database.SQLException | IllegalStateException failure) {
                DouAiLog.failure("gesture", "mix_storage", failure);
                if (activity != null) main.post(() -> {
                    if (valid(activity, user)) notice(activity, "无法读写本地合集记录");
                });
            }
        });
    }

    void manage(Activity activity, MixEpisode episode) {
        if (activity == null || episode == null) return;
        User user = account(activity);
        if (user == null) return;
        long token = selection;
        submit(user, activity, () -> store.contains(user.uid, episode.mixId()), follows -> {
            if (token != selection || !episode.equals(host.mixEpisode(episode.aid()))) return;
            if (follows) {
                confirmRemove(activity, user, episode);
                return;
            }
            AlertDialog dialog = new MiuixDialogBuilder(activity, true).setTitle("加入在看的合集？")
                    .setMessage(episode.name() + " · 第 " + episode.number() + " 集\n仅在本机记录这个合集看过的集数和播放位置。")
                    .setNegativeButton("取消", null).setPositiveButton("加入", (d, w) -> {
                        if (!valid(activity, user) || token != selection
                                || !episode.equals(host.mixEpisode(episode.aid()))) {
                            notice(activity, "作品或账号已切换");
                            return;
                        }
                        MixProgressStore.Entry entry = MixProgressStore.Entry.capture(episode, host.snapshot());
                        submit(user, activity, () -> store.save(user.uid, entry, true, user::current), saved -> {
                            if (token == selection) {
                                current = episode;
                                owner = user;
                                tracking = true;
                                written = entry;
                            }
                            notice(activity, saved ? "已加入在看的合集" : "已在合集列表中");
                        });
                    }).create();
            display(activity, user, dialog);
        });
    }

    void show(Activity activity) {
        if (activity == null) return;
        User user = account(activity);
        if (user == null) return;
        flush(true);
        submit(user, activity, () -> store.list(user.uid, null), rows -> {
            if (rows.isEmpty()) {
                new MiuixDialogBuilder(activity, true).setTitle("在看的合集")
                        .setMessage("在合集视频的快捷菜单中选择「合集续看」，即可加入。")
                        .setNegativeButton("关闭", null).show();
                return;
            }
            List<MiuixMixList.Item> items = new ArrayList<>();
            for (MixProgressStore.Entry row : rows) {
                MixEpisode episode = row.episode();
                items.add(new MiuixMixList.Item(episode.mixId(), episode.name(), row.label(), episode.updatedTo()));
            }
            AlertDialog[] active = new AlertDialog[1];
            MiuixMixList body = new MiuixMixList(activity, items, (index, choose) -> {
                if (active[0] == null || !active[0].isShowing() || !valid(activity, user)) return;
                active[0].dismiss();
                MixProgressStore.Entry row = rows.get(index);
                if (choose) episodes(activity, user, row.episode());
                else open(activity, user, row);
            });
            AlertDialog dialog = active[0] = new MiuixDialogBuilder(activity, true).setTitle("在看的合集")
                    .setView(body.getView()).setNegativeButton("关闭", null).create();
            display(activity, user, dialog);
        });
    }

    private void episodes(Activity activity, User user, MixEpisode mix) {
        submit(user, activity, () -> store.list(user.uid, mix.mixId()), rows -> {
            String[] choices = new String[rows.size()];
            for (int i = 0; i < rows.size(); i++) choices[i] = rows.get(i).label();
            AlertDialog dialog = new MiuixDialogBuilder(activity, true).setTitle(mix.name() + " · 本机看过")
                    .setItems(choices, (d, i) -> open(activity, user, rows.get(i)))
                    .setNeutralButton("移出合集", (d, w) -> confirmRemove(activity, user, mix))
                    .setNegativeButton("返回", (d, w) -> { if (valid(activity, user)) show(activity); }).create();
            display(activity, user, dialog);
        });
    }

    private void open(Activity activity, User user, MixProgressStore.Entry row) {
        if (valid(activity, user) && !FeedGestureToolsHook.openKnownEpisode(
                activity, user.uid, row.episode().aid(), row.resumeAt())) notice(activity, "暂时无法打开这一集");
    }

    private void confirmRemove(Activity activity, User user, MixEpisode episode) {
        if (!valid(activity, user)) return;
        AlertDialog dialog = new MiuixDialogBuilder(activity, true).setTitle("移出在看的合集？")
                .setMessage("同时删除《" + episode.name() + "》在合集列表中的全部本机进度。")
                .setNegativeButton("取消", null).setPositiveButton("移出", (d, w) -> {
                    if (!valid(activity, user)) return;
                    submit(user, activity, () -> {
                        store.remove(user.uid, episode.mixId(), user::current);
                        return true;
                    }, removed -> {
                        if (current != null && current.mixId().equals(episode.mixId())) reset();
                        notice(activity, "已移出在看的合集");
                    });
                }).create();
        display(activity, user, dialog);
    }

    private void display(Activity activity, User user, AlertDialog dialog) {
        Runnable guard = new Runnable() {
            @Override public void run() {
                if (!valid(activity, user)) dialog.dismiss();
                else main.postDelayed(this, 600);
            }
        };
        dialog.setOnDismissListener(d -> main.removeCallbacks(guard));
        dialog.show();
        main.postDelayed(guard, 600);
    }

    @Override public void close() {
        closed = true;
        reset();
        io.execute(store::close);
    }
}
