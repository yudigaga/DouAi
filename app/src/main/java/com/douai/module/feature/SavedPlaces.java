package com.douai.module.feature;

import android.app.Activity;
import android.app.AlertDialog;
import android.os.Handler;
import android.os.Looper;
import android.text.InputFilter;
import android.view.View;
import android.widget.EditText;
import android.widget.Toast;

import com.douai.module.diagnostics.DouAiLog;
import com.douai.module.ui.miuix.MiuixDialogBuilder;
import com.douai.module.ui.miuix.MiuixFormControls;
import com.douai.module.ui.miuix.MiuixSavedPlaces;

import org.json.JSONException;
import org.json.JSONObject;

import java.io.File;
import java.util.ArrayList;
import java.util.List;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;
import java.util.function.BooleanSupplier;
import java.util.function.Consumer;
import java.util.function.Function;

import static com.douai.module.feature.HostTargets.invoke;
import static com.douai.module.feature.HostTargets.read;

/** User-confirmed place anchors from the current work, with no location lookup. */
final class SavedPlaces {
    private static final ExecutorService IO = Executors.newSingleThreadExecutor(r -> {
        Thread thread = new Thread(r, "DouAi-places");
        thread.setDaemon(true);
        return thread;
    });

    record Place(String aid, String poiId, String name, String city, String district, String address, String title) { }

    private SavedPlaces() { }

    static Place from(Object work, String aid) {
        if (!PlaybackBookmarkStore.id(aid) || !aid.equals(invoke(work, "getAid"))) return null;
        Object first = read(work, "anchorInfo");
        Object second = read(read(work, "commonAnchor"), "basicInfo");
        if (first == null && second == null) return null;
        if (first != null && !isPlace(first) || second != null && !isPlace(second)) return null;
        Object legacy = first == null ? null : invoke(work, "getPoiStruct");
        Object modern = second == null ? null : invoke(work, "getPoiAnchorStructV2");
        if (first != null && legacy == null || second != null && modern == null) return null;
        Object primary = modern != null ? modern : legacy;
        String id = text(primary, "poiId");
        String name = text(primary, "poiName");
        if (id.isBlank() || id.equals("0") || id.equals("-1") || id.equalsIgnoreCase("null") || name.isBlank()) return null;
        String city = "", district = "", street = "";
        for (Object poi : new Object[]{primary, legacy, read(work, "poiStruct"),
                read(work, "poiAnchorStruct"), read(work, "poiAnchorStructV2")}) {
            if (poi == null) continue;
            if (!id.equals(text(poi, "poiId")) || Boolean.TRUE.equals(read(poi, "canJumpPoiListPage"))
                    || Boolean.TRUE.equals(read(poi, "isCandidate"))
                    || read(read(poi, "poiJsonStruct"), "b") instanceof List<?> other && !other.isEmpty()) return null;
            Object address = read(poi, "address");
            String c = text(address, "b"), d = text(address, "e"), s = text(address, "f");
            if (!city.isEmpty() && !c.isEmpty() && !city.equals(c)
                    || !district.isEmpty() && !d.isEmpty() && !district.equals(d)
                    || !street.isEmpty() && !s.isEmpty() && !street.equals(s)) return null;
            if (city.isEmpty()) city = c;
            if (district.isEmpty()) district = d;
            if (street.isEmpty()) street = s;
        }
        Place place = new Place(aid, id, name, city, district, street, PlaybackBookmarkStore.clip(text(work, "desc"), 128));
        // Both getters return a cached POI before reading the current anchor, even if its extra has changed.
        if (first != null && !matches(first, place, true) || second != null && !matches(second, place, true)) return null;
        Object nested = read(read(work, "anchor"), "anchorInfo");
        if (nested != null && !matches(nested, place, false)) return null;
        if (!single(read(work, "anchors"), place)
                || !single(read(read(work, "anchorList"), "anchorsInfo"), place)) return null;
        return place;
    }

    private static boolean isPlace(Object anchor) { return Integer.valueOf(2).equals(read(anchor, "type")); }

    private static boolean single(Object value, Place place) {
        if (value == null) return true;
        return value instanceof List<?> rows && (rows.isEmpty() || rows.size() == 1 && matches(rows.get(0), place, false));
    }

    private static boolean matches(Object anchor, Place place, boolean requireExtra) {
        if (!isPlace(anchor)) return false;
        String id = place.poiId();
        String anchorId = text(anchor, "id");
        if (!anchorId.isEmpty() && !id.equals(anchorId)) return false;
        String extra = text(anchor, "extra");
        if (extra.isEmpty()) return !requireExtra && id.equals(anchorId);
        try {
            JSONObject info = new JSONObject(extra);
            JSONObject ext = info.optJSONObject("ext_json");
            var indirect = ext == null ? null : ext.optJSONArray("indirect_poi_list");
            JSONObject address = info.optJSONObject("address_info");
            return id.equals(info.optString("poi_id")) && !info.optBoolean("can_jump_poi_list_page")
                    && !info.optBoolean("is_candidate")
                    && (indirect == null || indirect.length() == 0)
                    && agrees(info, "poi_name", place.name())
                    && (address == null || agrees(address, "city", place.city())
                        && agrees(address, "district", place.district()) && agrees(address, "address", place.address()));
        } catch (JSONException malformed) {
            return false;
        }
    }

    private static boolean agrees(JSONObject info, String key, String displayed) {
        if (info.isNull(key)) return true;
        String actual = info.optString(key).trim();
        return actual.isEmpty() || displayed.equals(actual);
    }

    private static String text(Object item, String field) {
        return read(item, field) instanceof String value ? value.trim() : "";
    }

    private record Account(String uid, long epoch) {
        boolean current() {
            FollowListSnapshot.State now = FollowListSnapshot.current();
            return epoch == now.accountEpoch && uid.equals(now.accountUid);
        }
        boolean valid(Activity owner) {
            return !owner.isFinishing() && !owner.isDestroyed() && uid.equals(PlaybackBookmarks.account()) && current();
        }
    }

    private static Account account(Activity owner) {
        if (owner == null || owner.isFinishing() || owner.isDestroyed()) return null;
        String uid = PlaybackBookmarks.account();
        if (PlaybackBookmarkStore.id(uid)) return new Account(uid, FollowListSnapshot.current().accountEpoch);
        notice(owner, "无法确认当前抖音账号");
        return null;
    }

    private static void notice(Activity owner, String message) {
        Toast.makeText(owner, message, Toast.LENGTH_SHORT).show();
    }

    private static <T> void submit(Activity owner, Account account, Function<SavedPlaceStore, T> action, Consumer<T> done) {
        if (!account.valid(owner)) return;
        File directory = new File(owner.getNoBackupFilesDir(), "douai-places");
        IO.execute(() -> {
            if (!account.current()) return;
            try (SavedPlaceStore store = new SavedPlaceStore(directory, account.uid)) {
                T result = action.apply(store);
                owner.runOnUiThread(() -> { if (account.valid(owner)) done.accept(result); });
            } catch (android.database.SQLException | IllegalStateException failure) {
                DouAiLog.failure("gesture", "place_storage", failure);
                owner.runOnUiThread(() -> { if (account.valid(owner)) notice(owner, "无法读写想去清单"); });
            }
        });
    }

    static void confirm(Activity owner, Place place, BooleanSupplier current) {
        Account account = account(owner);
        if (account == null || place == null) return;
        if (!current.getAsBoolean()) { notice(owner, "作品或地点已变化"); return; }
        String location = MiuixSavedPlaces.location(place.city(), place.district(), place.address());
        AlertDialog dialog = new MiuixDialogBuilder(owner, true).setTitle("加入想去清单？")
                .setMessage(place.name() + "\n" + location + "\n\n同一地点会合并关联作品，保留已有笔记。")
                .setNegativeButton("取消", null)
                .setPositiveButton("保存", (d, w) -> {
                    if (!account.valid(owner) || !current.getAsBoolean()) {
                        notice(owner, "作品、地点或账号已变化，请重新选择");
                        return;
                    }
                    submit(owner, account, store -> store.save(place, account::current), saved -> {
                        if (saved) notice(owner, "已加入想去清单");
                    });
                }).create();
        display(owner, account, dialog);
    }

    static void show(Activity owner) {
        Account account = account(owner);
        if (account == null) return;
        submit(owner, account, SavedPlaceStore::list, items -> {
            MiuixSavedPlaces list = new MiuixSavedPlaces(owner, rows(items));
            AlertDialog dialog = new MiuixDialogBuilder(owner, true).setTitle("想去清单")
                    .setView(list.getView()).setNegativeButton("关闭", null).create();
            list.setSelect(item -> {
                if (!dialog.isShowing() || !account.valid(owner)) return;
                submit(owner, account, store -> store.sources(item.getId()), sources -> {
                    if (dialog.isShowing()) detail(owner, account, item, sources,
                            () -> submit(owner, account, SavedPlaceStore::list, latest -> {
                                if (dialog.isShowing()) list.update(rows(latest));
                            }));
                });
            });
            display(owner, account, dialog);
        });
    }

    private static List<MiuixSavedPlaces.Item> rows(List<SavedPlaceStore.Item> items) {
        List<MiuixSavedPlaces.Item> result = new ArrayList<>(items.size());
        for (SavedPlaceStore.Item item : items) result.add(new MiuixSavedPlaces.Item(item.id(), item.name(), item.city(),
                item.district(), item.address(), item.note(), item.count()));
        return result;
    }

    private static void detail(Activity owner, Account account, MiuixSavedPlaces.Item item,
                               List<SavedPlaceStore.Source> sources, Runnable reload) {
        List<String> works = new ArrayList<>(sources.size());
        for (SavedPlaceStore.Source source : sources)
            works.add(source.title().isBlank() ? "作品 " + source.aid() : source.title());
        AlertDialog[] active = new AlertDialog[1];
        View detail = MiuixSavedPlaces.detail(owner, item, works, index -> {
            if (active[0] == null || !active[0].isShowing() || !account.valid(owner)) return;
            try {
                PlaybackBookmarks.route(owner, sources.get(index).aid());
                active[0].dismiss();
            } catch (ReflectiveOperationException | RuntimeException failure) {
                notice(owner, "暂时无法打开原作品");
            }
        });
        active[0] = new MiuixDialogBuilder(owner, true).setTitle(item.getName()).setView(detail)
                .setNegativeButton("返回", null)
                .setPositiveButton(item.getNote().isBlank() ? "写笔记" : "改笔记", (d, w) -> edit(owner, account, item, reload))
                .setNeutralButton("删除", (d, w) -> remove(owner, account, item, reload)).create();
        display(owner, account, active[0]);
    }

    private static void edit(Activity owner, Account account, MiuixSavedPlaces.Item item, Runnable reload) {
        if (!account.valid(owner)) return;
        EditText note = MiuixFormControls.input(owner, "地点笔记", item.getNote(), false);
        note.setFilters(new InputFilter[]{new InputFilter.LengthFilter(500)});
        AlertDialog dialog = new MiuixDialogBuilder(owner, true).setTitle(item.getName())
                .setView(MiuixFormControls.viewFor(note)).setNegativeButton("取消", null)
                .setPositiveButton("保存", (d, w) -> {
                    String text = note.getText().toString().trim();
                    submit(owner, account, store -> store.note(item.getId(), text, account::current), saved -> {
                        if (saved) reload.run();
                    });
                }).create();
        display(owner, account, dialog);
    }

    private static void remove(Activity owner, Account account, MiuixSavedPlaces.Item item, Runnable reload) {
        if (!account.valid(owner)) return;
        AlertDialog dialog = new MiuixDialogBuilder(owner, true).setTitle("删除这个地点？")
                .setMessage("同时移除「" + item.getName() + "」的本机笔记和关联作品记录。")
                .setNegativeButton("取消", null)
                .setPositiveButton("删除", (d, w) -> submit(owner, account,
                        store -> store.delete(item.getId(), account::current), deleted -> {
                            if (deleted) reload.run();
                        })).create();
        display(owner, account, dialog);
    }

    private static void display(Activity owner, Account account, AlertDialog dialog) {
        Handler main = new Handler(Looper.getMainLooper());
        Runnable guard = new Runnable() {
            @Override public void run() {
                if (!account.valid(owner)) dialog.dismiss();
                else main.postDelayed(this, 600);
            }
        };
        dialog.setOnDismissListener(d -> main.removeCallbacks(guard));
        dialog.show();
        main.postDelayed(guard, 600);
    }
}
