package com.douai.module.ui;

import android.app.AlertDialog;
import android.app.Dialog;
import android.content.Context;
import android.widget.LinearLayout;
import android.widget.ScrollView;
import android.widget.Switch;
import android.widget.TextView;
import android.widget.Toast;

import com.douai.module.config.HotUpdatePolicy;
import com.douai.module.config.SettingsStore;
import com.douai.module.feature.HotUpdateHook;
import com.douai.module.feature.HotUpdateItem;
import com.douai.module.ui.miuix.MiuixDialogBuilder;
import com.douai.module.ui.miuix.MiuixSettingsViews;

import java.util.ArrayList;
import java.util.HashMap;
import java.util.LinkedHashMap;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.function.Consumer;

import static com.douai.module.config.HotUpdatePolicy.*;

public final class HotUpdateSettingsDialog {
    private static final List<String> MODES = List.of(FOLLOW, SELECTED, BLOCK, EXCEPT);
    private static final String[] LABELS = {"跟随抖音", "只接收选中项", "全部屏蔽", "只屏蔽选中项"};
    private final Context context;
    private final SettingsStore store;
    private final boolean miuix;
    private final Consumer<Dialog> present;
    private final Consumer<String> changed;
    private final String original;
    private final boolean hadTabRules;
    private final Map<String, String> observed = new LinkedHashMap<>();
    private final Map<String, HotUpdateItem> entries = new LinkedHashMap<>();
    private final Set<String> denied;
    private final Set<String> allowed;
    private final LinearLayout panel;
    private final AlertDialog dialog;
    private String mode;
    private boolean live;
    private int request;

    public static String summary(SettingsStore store) {
        return label(HotUpdatePolicy.read(store.getString(KEY, FOLLOW)));
    }

    private static String label(HotUpdatePolicy policy) {
        if (EXCEPT.equals(policy.mode)) return "只屏蔽选中项 · " + policy.denied.size() + " 项";
        if (!SELECTED.equals(policy.mode)) return LABELS[MODES.indexOf(policy.mode)];
        int kinds = 0, items = 0;
        for (String key : policy.allowed) {
            if (!HotUpdatePolicy.isItem(key) && !isSeries(key)) kinds++;
            else if (!unverifiedPatch(key) && !policy.allowed.contains(key.startsWith("patch") ? PATCH : RESOURCE)) items++;
        }
        if (kinds + items == 0) return policy.denied.isEmpty() ? "只接收选中项 · 未选中"
                : "只接收选中项 · 暂不接收更新，另有 " + policy.denied.size() + " 项规则";
        if (!policy.denied.isEmpty()) return "只接收选中项 · 另有 " + policy.denied.size() + " 项屏蔽";
        return "只接收选中项 · " + (kinds > 0 ? kinds + " 类" : "")
                + (kinds > 0 && items > 0 ? "、" : "") + (items > 0 ? items + " 项" : "");
    }

    public static void show(Context context, SettingsStore store, boolean miuix, Consumer<Dialog> show,
                            Consumer<String> changed) {
        HotUpdateSettingsDialog editor = new HotUpdateSettingsDialog(context, store, miuix, show, changed, List.of());
        editor.live = true;
        editor.open();
        editor.reload(false);
    }

    HotUpdateSettingsDialog(Context base, SettingsStore store, boolean miuix, Consumer<Dialog> show,
                            Consumer<String> changed, Map<String, String> observed) {
        this(base, store, miuix, show, changed, history(observed));
    }

    private static List<HotUpdateItem> history(Map<String, String> observed) {
        List<HotUpdateItem> items = new ArrayList<>();
        for (Map.Entry<String, String> row : observed.entrySet()) {
            if (isItem(row.getKey())) items.add(new HotUpdateItem(row.getKey(), "", row.getValue(), 0, false, "", 0));
        }
        return items;
    }

    HotUpdateSettingsDialog(Context base, SettingsStore store, boolean miuix, Consumer<Dialog> show,
                            Consumer<String> changed, List<HotUpdateItem> items) {
        context = ModuleTheme.themedContext(base);
        this.store = store;
        this.miuix = miuix;
        present = show;
        this.changed = changed;
        replaceItems(items);
        original = store.getString(KEY, FOLLOW);
        HotUpdatePolicy policy = HotUpdatePolicy.read(original);
        hadTabRules = policy.denied.stream().anyMatch(HotUpdatePolicy::isTab);
        mode = policy.mode;
        allowed = new LinkedHashSet<>(policy.allowed);
        denied = new LinkedHashSet<>(policy.denied);
        panel = new LinearLayout(context);
        panel.setOrientation(LinearLayout.VERTICAL);
        panel.setPadding(dp(16), 0, dp(16), dp(8));
        ScrollView scroll = new ScrollView(context);
        scroll.addView(panel);
        dialog = builder("热更新").setView(scroll).setNegativeButton("取消", null)
                .setPositiveButton("保存", null).create();
    }

    void open() {
        render();
        present.accept(dialog);
        if (dialog.isShowing()) dialog.getButton(AlertDialog.BUTTON_POSITIVE).setOnClickListener(v -> save());
    }

    private void render() {
        panel.removeAllViews();
        option("接收方式", LABELS[MODES.indexOf(mode)], true, this::chooseMode);
        option("推送明细", overview(), true, this::browse);
        if (SELECTED.equals(mode)) {
            note("勾选整类包含后续更新。在推送明细可单独设置特定功能或版本，单项规则优先。");
            category(PATCH, "代码补丁");
            category(RESOURCE, "资源更新");
            toggle(HOME, "接收首页栏目同步", "控制栏目列表同步。可在推送明细中单独隐藏已识别的可选栏目。");
            if (allowed.stream().anyMatch(HotUpdatePolicy::unverifiedPatch)) note("旧的单版本补丁规则缺少文件标识，请从推送明细重新选择要接收的文件。");
            if (allowed.stream().allMatch(HotUpdatePolicy::unverifiedPatch))
                note("尚未选择可接收的项目，保存后将屏蔽已接入的新更新。");
        } else if (EXCEPT.equals(mode)) {
            note("在推送明细里关闭不想接收的项目。其余更新跟随抖音。已设置 " + denied.size() + " 项屏蔽。");
        } else if (BLOCK.equals(mode)) {
            note("屏蔽已接入的代码补丁、资源更新和首页栏目同步。单项规则暂停。部分页面可能无法加载。");
        } else {
            note("打开推送明细，查看用途、版本和处理记录。默认跟随抖音，单项规则暂停。");
        }
        if (hadTabRules || denied.stream().anyMatch(HotUpdatePolicy::isTab))
            note("首页栏目显隐在重启抖音后生效。跟随抖音或全部屏蔽时暂停显隐规则。");
        if (!FOLLOW.equals(mode)) {
            List<String> missing = new ArrayList<>();
            if (!HotUpdateHook.available(PATCH)) missing.add("代码补丁");
            if (!HotUpdateHook.available(RESOURCE)) missing.add("资源更新");
            if (!HotUpdateHook.available(HOME)) missing.add("首页栏目同步");
            if (!HotUpdateHook.tabsAvailable() && denied.stream().anyMatch(HotUpdatePolicy::isTab))
                missing.add("栏目显隐");
            if (!missing.isEmpty()) note("当前未完整接入" + String.join("、", missing) + "，未接入部分仍由抖音处理。");
        }
        note("保存后从下次检查起生效。已安装的补丁和已下载的缓存会保留，服务端实验仍可能改变界面。");
    }

    private String overview() {
        int patches = 0, resources = 0, tabs = 0;
        for (HotUpdateItem item : entries.values()) {
            if (unverifiedPatch(item.id())) continue;
            if (item.tab()) tabs++;
            else if (item.kind().equals(PATCH)) patches++;
            else resources++;
        }
        if (patches + resources + tabs == 0) return allowed.isEmpty() && denied.isEmpty() ? "等待抖音检查更新" : "查看已保存的规则";
        return patches + " 个补丁 · " + resources + " 个资源版本 · " + tabs + " 个栏目";
    }

    private void replaceItems(List<HotUpdateItem> items) {
        entries.clear();
        observed.clear();
        for (HotUpdateItem item : items) {
            entries.put(item.id(), item);
            observed.put(item.id(), item.label());
        }
    }

    private void reload(boolean browse) {
        int revision = ++request;
        HotUpdateHook.loadEntries(items -> new android.os.Handler(android.os.Looper.getMainLooper()).post(() -> {
            if (request != revision || !dialog.isShowing()) return;
            replaceItems(items);
            render();
            if (browse) openBrowser();
        }));
    }

    private void browse() {
        if (!dialog.isShowing()) return;
        if (live) reload(true);
        else openBrowser();
    }

    private void openBrowser() {
        new HotUpdateBrowser(context, miuix, present, dialog, new ArrayList<>(entries.values()),
                new HotUpdatePolicy(mode, allowed, denied), next -> {
                    mode = next.mode;
                    allowed.clear();
                    allowed.addAll(next.allowed);
                    denied.clear();
                    denied.addAll(next.denied);
                    render();
                }).open();
    }

    private void chooseMode() {
        if (!dialog.isShowing()) return;
        present.accept(builder("接收方式").setSingleChoiceItems(LABELS, MODES.indexOf(mode), (child, index) -> {
            if (!dialog.isShowing() || !((Dialog) child).isShowing()) return;
            mode = MODES.get(index);
            child.dismiss();
            render();
        }).setNegativeButton("取消", null).create());
    }

    private void category(String kind, String name) {
        String prefix = kind + ":";
        List<String> keys = new ArrayList<>();
        for (String key : observed.keySet())
            if (key.startsWith(prefix) && !unverifiedPatch(key)) keys.add(key);
        int discovered = keys.size();
        for (String key : allowed) if (key.startsWith(prefix) && !unverifiedPatch(key)) {
            if (!observed.containsKey(key)) keys.add(key);
        }
        HotUpdatePolicy draft = new HotUpdatePolicy(mode, allowed, denied);
        int selected = 0;
        for (String key : keys) {
            HotUpdateItem item = entries.get(key);
            if (item == null || item.accepted(draft)) selected++;
        }
        toggle(kind, "接收全部" + name, null);
        boolean all = allowed.contains(kind);
        String value = all ? "整类接收，推送明细中的单项屏蔽优先" : keys.isEmpty() ? "暂无记录，稍后重新打开查看"
                : "已选 " + selected + " 项，已发现 " + discovered + " 项";
        option("选择" + name, value, !all && !keys.isEmpty(), () -> chooseItems(name, keys));
    }

    private void chooseItems(String name, List<String> keys) {
        if (!dialog.isShowing()) return;
        String[] labels = new String[keys.size()];
        boolean[] checked = new boolean[keys.size()];
        HotUpdatePolicy draft = new HotUpdatePolicy(mode, allowed, denied);
        Map<String, Integer> counts = new HashMap<>();
        for (String key : keys) counts.merge(observed.get(key), 1, Integer::sum);
        for (int i = 0; i < keys.size(); i++) {
            String key = keys.get(i);
            String title = observed.get(key);
            if (title == null || title.trim().isEmpty() || title.contains("://") || title.contains("?")) {
                String fallback = observed.containsKey(key) ? "未命名项目" : "之前已选，本次未发现";
                labels[i] = fallback + " · " + key.substring(key.length() - 8);
            } else {
                HotUpdateItem item = entries.get(key);
                String info = item.detail().title();
                labels[i] = info + "\n" + title + (counts.get(title) == 1 ? "" : " · " + key.substring(key.length() - 8));
            }
            HotUpdateItem item = entries.get(key);
            checked[i] = item == null ? allowed.contains(key) : item.accepted(draft);
        }
        boolean[] initial = checked.clone();
        present.accept(builder("选择" + name).setMultiChoiceItems(labels, checked, (child, i, check) ->
                checked[i] = check).setNegativeButton("取消", null).setPositiveButton("确定", (child, which) -> {
            if (!dialog.isShowing() || !((Dialog) child).isShowing()) return;
            LinkedHashSet<String> next = new LinkedHashSet<>(allowed);
            LinkedHashSet<String> blocked = new LinkedHashSet<>(denied);
            for (int i = 0; i < keys.size(); i++) {
                if (checked[i] == initial[i]) continue;
                String key = keys.get(i);
                if (checked[i]) {
                    next.add(key);
                    blocked.remove(key);
                } else {
                    next.remove(key);
                    HotUpdateItem item = entries.get(key);
                    if (item != null && allowed.contains(item.series())) blocked.add(key);
                }
            }
            if (next.size() + blocked.size() > MAX_SELECTIONS) {
                notice("最多保留 " + MAX_SELECTIONS + " 项，请减少选择");
                return;
            }
            allowed.clear();
            allowed.addAll(next);
            denied.clear();
            denied.addAll(blocked);
            render();
        }).create());
    }

    private void save() {
        if (!dialog.isShowing()) return;
        if (allowed.size() + denied.size() > MAX_SELECTIONS) {
            notice("最多保留 " + MAX_SELECTIONS + " 项，请减少选择");
            return;
        }
        HotUpdatePolicy policy = new HotUpdatePolicy(mode, allowed, denied);
        String encoded = policy.encode();
        try {
            if (!original.equals(store.getString(KEY, FOLLOW))) {
                notice("设置已变化，请重新打开热更新");
                return;
            }
            if (!original.equals(encoded)) store.putString(KEY, encoded);
        } catch (RuntimeException failure) {
            notice("保存失败，请重试");
            return;
        }
        changed.accept(label(policy));
        dialog.dismiss();
    }

    private void option(String title, String value, boolean enabled, Runnable open) {
        if (miuix) {
            panel.addView(new MiuixSettingsViews.Option(context, title, "", value, enabled, open).getView());
            return;
        }
        TextView row = text(title + "\n" + value, 15);
        row.setTag("settings.option." + title);
        row.setEnabled(enabled);
        if (enabled) row.setOnClickListener(v -> open.run());
        panel.addView(row);
    }

    private void toggle(String key, String title, String detail) {
        Consumer<Boolean> update = value -> {
            if (!dialog.isShowing()) return;
            if (value && allowed.size() + denied.size() >= MAX_SELECTIONS) {
                notice("最多保留 " + MAX_SELECTIONS + " 项，请减少选择");
            } else if (value) allowed.add(key); else allowed.remove(key);
            render();
        };
        if (miuix) {
            panel.addView(new MiuixSettingsViews.Toggle(context, title, detail, allowed.contains(key), true, update).getView());
            return;
        }
        Switch toggle = new Switch(context);
        toggle.setText(title);
        toggle.setTag("settings.toggle." + title);
        toggle.setChecked(allowed.contains(key));
        toggle.setMinHeight(dp(48));
        toggle.setOnCheckedChangeListener((button, value) -> update.accept(value));
        panel.addView(toggle);
        if (detail != null) note(detail);
    }

    private TextView text(String value, int size) {
        TextView text = new TextView(context);
        text.setTextSize(size);
        text.setText(value);
        text.setPadding(dp(5), dp(9), dp(5), dp(9));
        return text;
    }

    private void note(String message) { panel.addView(text(message, 13)); }
    private int dp(int value) { return Math.round(value * context.getResources().getDisplayMetrics().density); }
    private void notice(String message) { Toast.makeText(context, message, Toast.LENGTH_SHORT).show(); }
    private MiuixDialogBuilder builder(String title) {
        MiuixDialogBuilder builder = new MiuixDialogBuilder(context, miuix);
        builder.setTitle(title);
        return builder;
    }
}
