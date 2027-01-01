package com.douai.module.ui;

import android.app.AlertDialog;
import android.app.Dialog;
import android.content.Context;
import android.graphics.Typeface;
import android.text.Editable;
import android.text.TextWatcher;
import android.view.Gravity;
import android.view.View;
import android.view.ViewGroup;
import android.widget.BaseAdapter;
import android.widget.EditText;
import android.widget.LinearLayout;
import android.widget.ListView;
import android.widget.RadioButton;
import android.widget.RadioGroup;
import android.widget.ScrollView;
import android.widget.TextView;
import android.widget.Toast;

import com.douai.module.config.HotUpdatePolicy;
import com.douai.module.feature.HotUpdateDescriptions.Detail;
import com.douai.module.feature.HotUpdateHook;
import com.douai.module.feature.HotUpdateItem;
import com.douai.module.ui.miuix.MiuixDialogBuilder;

import java.text.DateFormat;
import java.util.ArrayList;
import java.util.Date;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Locale;
import java.util.Set;
import java.util.function.Consumer;

import static com.douai.module.config.HotUpdatePolicy.*;

/** The whole browser edits a draft. Only the owning settings dialog writes preferences. */
final class HotUpdateBrowser {
    private record Row(HotUpdateItem item, Detail detail, String search, boolean history) {}
    private final Context context;
    private final boolean miuix;
    private final Consumer<Dialog> present;
    private final AlertDialog parent, browser;
    private final EditText query;
    private final ListView results;
    private final TextView count, filter;
    private final ArrayList<Row> rows = new ArrayList<>(), visible = new ArrayList<>();
    private final List<String> groups = new ArrayList<>(List.of("全部", "已设规则", "用途待确认"));
    private HotUpdatePolicy draft;
    private int groupIndex;

    HotUpdateBrowser(Context context, boolean miuix, Consumer<Dialog> present, AlertDialog parent,
                     List<HotUpdateItem> items, HotUpdatePolicy initial, Consumer<HotUpdatePolicy> apply) {
        this.context = context;
        this.miuix = miuix;
        this.present = present;
        this.parent = parent;
        draft = initial;
        Set<String> unseen = new LinkedHashSet<>(initial.denied);
        unseen.addAll(initial.allowed);
        unseen.removeAll(List.of(PATCH, HOME, RESOURCE));
        for (HotUpdateItem item : items) {
            unseen.remove(item.id());
            if (unverifiedPatch(item.id())) {
                add(item, new Detail("历史规则", "旧版补丁记录",
                        "旧记录没有文件标识。重新检查后可选择具体文件。旧的放行不会授权新文件，旧的屏蔽仍适用于同版本。", false), true);
            } else {
                unseen.remove(item.series());
                add(item, item.detail(), false);
            }
        }
        for (String id : unseen) {
            String tail = id.substring(id.length() - 8);
            String kind = isTab(id) ? "栏目" : id.startsWith("patch") ? "补丁" : "资源";
            String label = kind + (isSeries(id) ? " · 持续规则" : "") + " · " + tail;
            String detail = unverifiedPatch(id) ? "旧规则没有文件标识，只保留屏蔽效果。重新检查后可选具体文件。"
                    : "这条规则没有对应的本地推送记录，可在这里清除。";
            add(new HotUpdateItem(id, "", label, 0, false, "", 0),
                    new Detail("历史规则", "本次未发现", detail, false), true);
        }
        LinearLayout body = box();
        body.setPadding(dp(18), 0, dp(18), 0);
        LinearLayout tools = new LinearLayout(context);
        tools.setGravity(Gravity.CENTER_VERTICAL);
        query = new EditText(context);
        query.setSingleLine(true);
        query.setTextSize(15);
        query.setHint("搜功能、频道或版本");
        query.setTag("hot_update.query");
        tools.addView(query, new LinearLayout.LayoutParams(0, -2, 1f));
        filter = text("", 14);
        filter.setTag("hot_update.filter");
        filter.setMinHeight(dp(48));
        filter.setGravity(Gravity.CENTER);
        filter.setPadding(dp(8), 0, dp(4), 0);
        filter.setOnClickListener(v -> chooseGroup());
        tools.addView(filter);
        body.addView(tools);
        count = text("", 13);
        count.setPadding(0, dp(6), 0, dp(6));
        body.addView(count);
        results = new ListView(context);
        results.setTag("hot_update.results");
        results.setAdapter(new Rows());
        results.setOnItemClickListener((list, view, i, id) -> detail(visible.get(i)));
        body.addView(results, new LinearLayout.LayoutParams(-1, rows.isEmpty() ? 0 : dp(332), 1f));
        query.addTextChangedListener(new TextWatcher() {
            @Override public void beforeTextChanged(CharSequence s, int start, int count, int after) {}
            @Override public void onTextChanged(CharSequence s, int start, int before, int count) {}
            @Override public void afterTextChanged(Editable editable) { refresh(true); }
        });
        browser = builder("推送明细").setView(body).setNegativeButton("取消", null)
                .setPositiveButton("完成", (dialog, which) -> {
                    if (parent.isShowing() && ((Dialog) dialog).isShowing()) apply.accept(draft);
                }).create();
    }

    void open() {
        refresh(true);
        present.accept(browser);
    }

    private void add(HotUpdateItem item, Detail d, boolean history) {
        if (!groups.contains(d.group())) groups.add(d.group());
        String content = d.group() + " " + d.title() + " " + d.description() + " " + item.label();
        rows.add(new Row(item, d, content.toLowerCase(Locale.ROOT), history));
    }

    private void chooseGroup() {
        if (!browser.isShowing() || !parent.isShowing()) return;
        present.accept(builder("筛选功能").setSingleChoiceItems(groups.toArray(new String[0]), groupIndex, (child, i) -> {
            if (!browser.isShowing() || !parent.isShowing() || !((Dialog) child).isShowing()) return;
            groupIndex = i;
            child.dismiss();
            refresh(true);
        }).setNegativeButton("取消", null).create());
    }

    private boolean configured(String key) {
        return !key.isEmpty() && (draft.allowed.contains(key) || draft.denied.contains(key));
    }

    private void refresh(boolean reset) {
        String term = query.getText().toString().trim().toLowerCase(Locale.ROOT);
        String group = groups.get(groupIndex);
        filter.setText(String.format(Locale.ROOT, "%s ▾", group));
        visible.clear();
        for (Row row : rows) {
            if (row.history() && !configured(row.item().id())) continue;
            if (!term.isEmpty() && !row.search().contains(term)) continue;
            boolean include = switch (groupIndex) {
                case 0 -> true;
                case 1 -> configured(row.item().id()) || configured(row.item().series())
                        || draft.deniedByPatchVersion(row.item().id());
                case 2 -> "用途待确认".equals(row.detail().title()) || row.item().kind().equals(RESOURCE)
                        && !row.detail().verified() && !row.history();
                default -> group.equals(row.detail().group());
            };
            if (include) visible.add(row);
        }
        if (rows.isEmpty()) count.setText("还没有更新记录。等抖音检查更新后重新打开，已安装的内容不会自动列入。");
        else if (visible.isEmpty()) count.setText("没有匹配项目，可更换关键词或筛选条件。");
        else count.setText(String.format(Locale.ROOT, "%d 项 · 点开查看用途和接收规则，返回后点「保存」", visible.size()));
        ((Rows) results.getAdapter()).notifyDataSetChanged();
        if (reset) results.setSelection(0);
    }

    private final class Rows extends BaseAdapter {
        @Override public int getCount() { return visible.size(); }
        @Override public Row getItem(int i) { return visible.get(i); }
        @Override public long getItemId(int i) { return i; }
        @Override public View getView(int i, View convert, ViewGroup owner) {
            LinearLayout cell;
            if (convert instanceof LinearLayout old) cell = old;
            else {
                cell = box();
                cell.setPadding(0, dp(11), 0, dp(11));
                TextView title = text("", 16);
                title.setTypeface(Typeface.DEFAULT_BOLD);
                cell.addView(title);
                cell.addView(text("", 13));
                cell.addView(text("", 12));
            }
            Row row = getItem(i);
            HotUpdateItem item = row.item();
            boolean accept = item.accepted(draft);
            if (row.history()) {
                ((TextView) cell.getChildAt(0)).setText(row.detail().title());
                ((TextView) cell.getChildAt(1)).setText(item.label());
                TextView rule = (TextView) cell.getChildAt(2);
                rule.setText(draft.denied.contains(item.id()) ? "已保存屏蔽规则"
                        : unverifiedPatch(item.id()) ? "需重新选择具体文件" : "已保存接收规则");
                rule.setTextColor(0xff69737a);
                return cell;
            }
            boolean versionBlock = draft.deniedByPatchVersion(item.id());
            boolean explicit = configured(item.id()) || configured(item.series()) || versionBlock;
            String action = item.tab() ? accept ? "保留栏目" : "隐藏栏目" : accept ? "允许更新" : "屏蔽更新";
            String summary = row.detail().title();
            if (!summary.equals(row.detail().group())) summary = row.detail().group() + " · " + summary;
            ((TextView) cell.getChildAt(0)).setText(summary);
            ((TextView) cell.getChildAt(1)).setText(item.label());
            TextView state = (TextView) cell.getChildAt(2);
            boolean available = item.tab() ? HotUpdateHook.tabsAvailable() : HotUpdateHook.available(item.kind());
            String suffix = explicit && (FOLLOW.equals(draft.mode) || BLOCK.equals(draft.mode)) ? " · 规则暂停"
                    : configured(item.id()) ? " · 单项规则" : versionBlock ? " · 旧版屏蔽规则"
                    : configured(item.series()) ? " · 持续规则" : "";
            if (!available) suffix += " · 未完整接入";
            else if (item.tab() && accept != item.allowed()) suffix += " · 重启后生效";
            state.setText(String.format(Locale.ROOT, "%s%s   %s", action, suffix, item.status()));
            state.setTextColor(accept ? 0xff00776c : 0xffb3261e);
            return cell;
        }
    }

    private void detail(Row row) {
        if (!parent.isShowing() || !browser.isShowing()) return;
        HotUpdateItem item = row.item();
        boolean stale = row.history();
        boolean tab = item.tab();
        boolean locked = BLOCK.equals(draft.mode) && !stale;
        LinearLayout form = box();
        form.setPadding(dp(22), 0, dp(22), dp(8));
        form.addView(text(row.detail().description(), 16));
        StringBuilder meta = new StringBuilder(item.label());
        if (row.detail().verified() && !tab) meta.append("\n用途依据为抖音原包中的频道引用");
        if (item.local() > 0) meta.append("\n检查时本地版本 v").append(item.local());
        if (item.seen() > 0) {
            meta.append("\n").append(DateFormat.getDateTimeInstance(DateFormat.SHORT, DateFormat.MEDIUM)
                    .format(new Date(item.seen()))).append(" · ").append(item.status());
        }
        TextView subtitle = text(meta.toString(), 13);
        subtitle.setPadding(0, dp(8), 0, dp(10));
        form.addView(subtitle);
        RadioGroup choices = new RadioGroup(context);
        choices.setTag("hot_update.rule");
        boolean series = !item.series().isEmpty();
        if (locked) {
            form.addView(text("当前全部屏蔽。要单独设置，请先将接收方式改为「只接收选中项」或「只屏蔽选中项」。", 14));
        } else if (stale) {
            choice(choices, "保留规则");
            choice(choices, "清除规则");
            choices.check(choices.getChildAt(0).getId());
        } else if (tab) {
            choice(choices, "跟随抖音显示");
            choice(choices, "隐藏该栏目");
            choices.check(choices.getChildAt(draft.denied.contains(item.id()) ? 1 : 0).getId());
            form.addView(text(HotUpdateHook.tabsAvailable() ? "重启抖音后生效。固定栏目不受影响。"
                    : "本次未接入栏目控制。规则保留到支持时生效。", 14));
        } else {
            boolean inherited = configured(item.series());
            boolean own = configured(item.id());
            String reset = inherited && own ? "清除本版本规则，沿用持续规则"
                    : inherited ? "清除持续规则，沿用接收方式" : "沿用接收方式";
            choice(choices, reset);
            boolean patch = item.kind().equals(PATCH);
            choice(choices, patch ? "接收这个补丁文件" : "接收这个版本");
            choice(choices, patch ? "屏蔽这个补丁文件" : "屏蔽这个版本");
            if (series) {
                String target = item.kind().equals(PATCH) ? "同编号补丁" : "此资源频道";
                choice(choices, "持续接收" + target);
                choice(choices, "持续屏蔽" + target);
            }
            int current = draft.allowed.contains(item.id()) ? 1 : draft.denied.contains(item.id()) ? 2
                    : draft.allowed.contains(item.series()) ? 3 : draft.denied.contains(item.series()) ? 4 : 0;
            choices.check(choices.getChildAt(current).getId());
            if (draft.deniedByPatchVersion(item.id()))
                form.addView(text("此版本有旧的屏蔽规则。可以单独接收这个文件，或在历史规则中清除旧规则。", 13));
            if (inherited && own) form.addView(text(draft.denied.contains(item.series())
                    ? "其他版本持续屏蔽，单独设置的版本除外。" : "其他版本持续接收，单独设置的版本除外。", 13));
            form.addView(text("只控制后续更新。放行不保证已下载或功能已开放。"
                    + (series ? "持续规则适用于当前抖音版本下的此项更新，单独指定的版本优先。" : ""), 13));
        }
        if (!locked) {
            form.addView(choices);
            if (FOLLOW.equals(draft.mode) && !stale)
                form.addView(text(tab ? "隐藏后会切换到「只屏蔽选中项」，恢复已有单项规则。"
                        : "选择接收会切换到「只接收选中项」，其他未选更新将被屏蔽。选择屏蔽会切换到「只屏蔽选中项」。两种方式都会恢复已保存的规则。", 13));
        }
        int originalChoice = choices.getCheckedRadioButtonId();
        ScrollView scroll = new ScrollView(context);
        scroll.addView(form);
        AlertDialog.Builder builder = builder(row.detail().title()).setView(scroll)
                .setNegativeButton(locked ? "返回" : "取消", null);
        if (!locked) builder.setPositiveButton("确定", (child, which) -> {
            if (!parent.isShowing() || !browser.isShowing() || !((Dialog) child).isShowing()) return;
            if (choices.getCheckedRadioButtonId() == originalChoice) return;
            int index = choices.indexOfChild(choices.findViewById(choices.getCheckedRadioButtonId()));
            if (index >= 0) update(item, index, stale);
        });
        present.accept(builder.create());
    }

    private void update(HotUpdateItem item, int action, boolean stale) {
        Set<String> allow = new LinkedHashSet<>(draft.allowed), deny = new LinkedHashSet<>(draft.denied);
        allow.remove(item.id());
        deny.remove(item.id());
        if (!item.series().isEmpty() && (action >= 3 || action == 0 && !configured(item.id()))) {
            allow.remove(item.series());
            deny.remove(item.series());
        }
        if (!stale) {
            if (item.tab()) {
                if (action == 1) deny.add(item.id());
            } else switch (action) {
                case 1 -> allow.add(item.id());
                case 2 -> deny.add(item.id());
                case 3 -> allow.add(item.series());
                case 4 -> deny.add(item.series());
            }
        }
        if (allow.size() + deny.size() > MAX_SELECTIONS) {
            Toast.makeText(context, "最多保留 " + MAX_SELECTIONS + " 项，请减少选择", Toast.LENGTH_SHORT).show();
            return;
        }
        String mode = draft.mode;
        if (FOLLOW.equals(mode) && !stale && action != 0)
            mode = !item.tab() && (action == 1 || action == 3) ? SELECTED : EXCEPT;
        draft = new HotUpdatePolicy(mode, allow, deny);
        refresh(false);
    }

    private void choice(RadioGroup group, String name) {
        RadioButton button = new RadioButton(context);
        button.setId(View.generateViewId());
        button.setText(name);
        button.setTextSize(15);
        button.setMinHeight(dp(44));
        group.addView(button);
    }

    private LinearLayout box() {
        LinearLayout box = new LinearLayout(context);
        box.setOrientation(LinearLayout.VERTICAL);
        return box;
    }

    private TextView text(String label, int sp) {
        TextView text = new TextView(context);
        text.setText(label);
        text.setTextSize(sp);
        text.setPadding(0, dp(3), 0, dp(3));
        return text;
    }

    private int dp(int value) { return Math.round(value * context.getResources().getDisplayMetrics().density); }
    private MiuixDialogBuilder builder(String title) {
        MiuixDialogBuilder builder = new MiuixDialogBuilder(context, miuix);
        builder.setTitle(title);
        return builder;
    }
}
