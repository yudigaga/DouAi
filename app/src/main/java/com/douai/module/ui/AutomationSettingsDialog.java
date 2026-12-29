package com.douai.module.ui;

import android.app.AlertDialog;
import android.content.Context;
import android.graphics.Color;
import android.view.Gravity;
import android.view.View;
import android.view.ViewGroup;
import android.widget.ArrayAdapter;
import android.widget.Button;
import android.widget.CheckBox;
import android.widget.EditText;
import android.widget.LinearLayout;
import android.widget.ScrollView;
import android.widget.Spinner;
import android.widget.Switch;
import android.widget.TextView;
import com.douai.module.config.AutomationHistoryStore;
import com.douai.module.config.AutomationMessageSettings;
import com.douai.module.config.FeatureSettings;
import com.douai.module.config.LocalOptions;
import com.douai.module.config.SettingsStore;
import com.douai.module.diagnostics.DouAiLog;
import com.douai.module.feature.AutomationDispatcher;
import com.douai.module.feature.AutomationRateLimiter;
import com.douai.module.feature.AutomationRulePreview;
import com.douai.module.feature.FollowListSnapshot;
import com.douai.module.feature.NativeMessagingHooks;
import com.douai.module.ui.miuix.MiuixDialogBuilder;
import com.douai.module.ui.miuix.MiuixFormControls;
import com.douai.module.ui.miuix.MiuixSettingsViews;
import java.util.function.Consumer;

/** Owns interaction automation controls and preserves other settings on each edit. */
final class AutomationSettingsDialog implements AutoCloseable {
    private static final int TEXT = Color.rgb(31, 39, 45);
    private static final int MUTED = Color.rgb(105, 115, 122);
    private static final int LINE = Color.rgb(226, 231, 232);
    private final Context context;
    private final SettingsStore repository;
    private final boolean useMiuix;
    private final Runnable onChanged;
    private final AlertDialog dialog;
    private final Toggle[] controls = new Toggle[3];
    private final TextView overview;
    private AlertDialog rulePreview;
    private boolean changing;
    private boolean closed;

    AutomationSettingsDialog(Context context, SettingsStore repository, boolean useMiuix) {
        this(context, repository, useMiuix, () -> { });
    }

    AutomationSettingsDialog(Context baseContext, SettingsStore repository, boolean useMiuix, Runnable onChanged) {
        Context context = ModuleTheme.themedContext(baseContext);
        this.context = context;
        this.repository = repository;
        this.useMiuix = useMiuix;
        this.onChanged = onChanged;
        FeatureSettings settings = repository.load();
        LinearLayout panel = new LinearLayout(context);
        panel.setOrientation(LinearLayout.VERTICAL);
        panel.setPadding(dp(16), dp(8), dp(16), dp(8));
        controls[0] = addToggle(panel, "自动化总开关", "",
                settings.automationEnabled, true, value -> change(Field.MASTER, value));
        panel.addView(text("管理点赞、关注和续火花。评论与自动回复由各自开关控制。", 12, MUTED), matchWrap());
        controls[1] = addToggle(panel, "自动点赞", "",
                settings.autoLikeEnabled, settings.automationEnabled, value -> change(Field.LIKE, value));
        controls[2] = addToggle(panel, "自动关注", "",
                settings.autoFollowEnabled, settings.automationEnabled, value -> change(Field.FOLLOW, value));
        overview = text("", 13, TEXT);
        overview.setTag("automation.overview");
        overview.setPadding(0, dp(12), 0, dp(8));
        panel.addView(overview, matchWrap());
        refreshOverview();
        addButton(panel, "刷新状态", this::refreshOverview);
        addButton(panel, "规则试运行", this::showRulePreview);
        Button stop = useMiuix ? MiuixFormControls.button(context) : new Button(context);
        stop.setText("立即停止");
        stop.setTag("automation.stop");
        stop.setOnClickListener(ignored -> {
            if (closed) return;
            repository.putBoolean("native_auto_reply", false);
            repository.putBoolean(LocalOptions.COMMENT_REPLY_ENABLED, false);
            repository.putBoolean(LocalOptions.DANMAKU_REPLY_ENABLED, false);
            repository.putBoolean("native_auto_comment", false);
            repository.putBoolean("streak_enabled", false);
            change(Field.STOP, false);
        });
        panel.addView(MiuixFormControls.viewFor(stop), matchWrap());
        ScrollView scroll = new ScrollView(context);
        scroll.addView(panel);
        dialog = new MiuixDialogBuilder(context, useMiuix).setTitle("互动自动化")
                .setView(scroll).setNegativeButton("返回", null).create();
        dialog.setOnDismissListener(ignored -> close());
    }

    AlertDialog dialog() { return dialog; }

    @Override public void close() {
        if (closed) return;
        closed = true;
        if (rulePreview != null) rulePreview.dismiss();
        if (dialog.isShowing()) dialog.dismiss();
    }

    private void change(Field field, boolean value) {
        if (changing || closed) return;
        FeatureSettings current = repository.load();
        boolean stop = field == Field.STOP;
        FeatureSettings next = new FeatureSettings(current.downloadEnabled, current.removeWatermark,
                current.feedFilterEnabled, current.hideAds, current.hideLives, current.hideImagePosts,
                current.hideRecommendationCards, current.hideRecommendationMerchants,
                current.keywordFilterEnabled, current.keyword, current.minimumDurationEnabled,
                current.minimumDurationSeconds, current.minimumLikesEnabled, current.minimumLikeCount,
                stop ? false : field == Field.MASTER ? value : current.automationEnabled,
                stop ? false : field == Field.LIKE ? value : current.autoLikeEnabled,
                stop ? false : field == Field.FOLLOW ? value : current.autoFollowEnabled,
                stop ? false : current.autoCommentEnabled, stop ? false : current.autoMessageEnabled);
        repository.save(next);
        onChanged.run();
        changing = true;
        try {
            controls[0].checked.accept(next.automationEnabled);
            controls[1].checked.accept(next.autoLikeEnabled);
            controls[2].checked.accept(next.autoFollowEnabled);
            controls[1].enabled.accept(next.automationEnabled);
            controls[2].enabled.accept(next.automationEnabled);
        } finally { changing = false; }
        refreshOverview();
    }

    private void refreshOverview() {
        FeatureSettings settings = repository.load();
        boolean reply = repository.getBoolean("native_auto_reply", false);
        String account = FollowListSnapshot.current().accountUid;
        AutomationDispatcher.Overview waiting = AutomationDispatcher.overview(context, account);
        long accountId = AutomationRulePreview.numericUid(account);
        NativeMessagingHooks.StreakOverview streak = NativeMessagingHooks.streakOverview(context, accountId);
        StringBuilder summary = new StringBuilder();
        appendStatus(summary, "自动点赞", "auto_like", settings.automationEnabled && settings.autoLikeEnabled, null);
        appendStatus(summary, "自动关注", "auto_follow", settings.automationEnabled && settings.autoFollowEnabled, null);
        appendStatus(summary, "续火花", "native_auto_reply",
                settings.automationEnabled && repository.getBoolean("streak_enabled", false),
                streak == null ? null : streak.pending());
        appendStatus(summary, "自动评论", "auto_comment", repository.getBoolean("native_auto_comment", false),
                waiting == null ? null : waiting.comments());
        appendStatus(summary, "私聊回复", "native_auto_reply", reply && repository.getBoolean("reply_private_chats", true),
                waiting == null ? null : waiting.privateReplies());
        appendStatus(summary, "群聊回复", "native_auto_reply", reply && repository.getBoolean("reply_group_chats", false),
                waiting == null ? null : waiting.groupReplies());
        appendStatus(summary, "评论回复", "comment_reply", reply && repository.getBoolean(LocalOptions.COMMENT_REPLY_ENABLED, false),
                waiting == null ? null : waiting.commentReplies());
        if (AutomationMessageSettings.canConfigureDanmakuReplies()) {
            appendStatus(summary, "弹幕回复", "danmaku_reply", reply && repository.getBoolean(LocalOptions.DANMAKU_REPLY_ENABLED, false),
                    waiting == null ? null : waiting.danmakuReplies());
        }
        AutomationRateLimiter.Usage usage = accountId <= 0 ? null : new AutomationRateLimiter(context).today(accountId);
        if (usage == null) summary.append("\n今日用量待确认");
        else {
            summary.append("\n今日用量 · 评论 ").append(usage.commentsToday()).append(limit("comment"))
                    .append("，回复 ").append(usage.repliesToday()).append(limit("reply"));
        }
        if (waiting != null && waiting.awaitingResult() > 0)
            summary.append("\n发送结果待核对 · ").append(waiting.awaitingResult()).append(" 项正在等待宿主回报");
        if (streak != null && streak.unconfirmed() > 0)
            summary.append("\n续火花有 ").append(streak.unconfirmed()).append(" 项等待结果");
        if (!account.isEmpty()) {
            AutomationHistoryStore history = new AutomationHistoryStore(context);
            long unknown = java.util.stream.Stream.concat(history.read(AutomationHistoryStore.COMMENT).stream(),
                    history.read(AutomationHistoryStore.REPLY).stream())
                    .filter(entry -> account.equals(entry.location.accountId) && "submitted".equals(entry.status)).count();
            if (unknown > 0) summary.append("\n历史中有 ").append(unknown).append(" 项已提交，结果待核对");
        }
        overview.setText(summary);
    }

    private String limit(String kind) {
        String limit = repository.getString(kind + "_daily_limit", "0");
        return limit.isEmpty() || "0".equals(limit) ? "（不限）" : " / " + limit;
    }

    private static void appendStatus(StringBuilder summary, String name, String feature, boolean enabled, Integer queue) {
        if (summary.length() > 0) summary.append('\n');
        summary.append(name).append(" · ");
        switch (enabled ? DouAiLog.hookState(feature) : "off") {
            case "off": summary.append("已停用"); break;
            case "installed": summary.append("已接入"); break;
            case "installation_failed": summary.append("接入失败"); break;
            default: summary.append("已开启，等待接入状态"); break;
        }
        if (queue != null && (enabled || queue > 0)) summary.append(" · 等待 ").append(queue).append(" 项");
    }

    private void showRulePreview() {
        if (rulePreview != null) return;
        LinearLayout form = new LinearLayout(context);
        form.setPadding(dp(20), dp(8), dp(20), dp(16));
        form.setOrientation(LinearLayout.VERTICAL);
        form.addView(text("使用示例数据判断规则。真实发送还取决于抖音事件、去重及目标状态。", 13, MUTED), matchWrap());
        Spinner channel = previewSpinner(form, "自动化类型", AutomationRulePreview.Channel.values());
        Spinner relationship = previewSpinner(form, "作者或发送者关系", AutomationRulePreview.Relationship.values());
        EditText uid = previewInput(form, "作者或发送者 UID");
        EditText name = previewInput(form, "作者或发送者昵称");
        EditText content = previewInput(form, "消息或作品文案");
        EditText title = previewInput(form, "标题（可选）");
        EditText conversation = previewInput(form, "群会话 ID（仅群聊）");
        CheckBox mentioned = useMiuix ? MiuixFormControls.checkbox(context, "模拟 @当前账号（仅群聊）", false) : new CheckBox(context);
        if (!useMiuix) mentioned.setText("模拟 @当前账号（仅群聊）");
        form.addView(MiuixFormControls.viewFor(mentioned), matchWrap());
        TextView result = text("", 14, TEXT);
        result.setTag("automation.rule_preview.result");
        addButton(form, "检查规则", () -> {
            LocalOptions options = new LocalOptions(repository.snapshot());
            long account = AutomationRulePreview.numericUid(FollowListSnapshot.current().accountUid);
            Object selectedType = channel.getSelectedItem();
            Object selectedRelationship = relationship.getSelectedItem();
            if (selectedType == null || selectedRelationship == null) return;
            String message = AutomationRulePreview.evaluate(options, new AutomationRateLimiter(context), account,
                    (AutomationRulePreview.Channel) selectedType,
                    uid.getText().toString().trim(), name.getText().toString().trim(),
                    content.getText().toString().trim(), title.getText().toString().trim(),
                    conversation.getText().toString().trim(), mentioned.isChecked(),
                    (AutomationRulePreview.Relationship) selectedRelationship);
            result.setText(message);
        });
        form.addView(result, matchWrap());
        ScrollView scroll = new ScrollView(context);
        scroll.addView(form);
        rulePreview = new MiuixDialogBuilder(context, useMiuix).setTitle("规则试运行").setView(scroll)
                .setNegativeButton("返回", null).create();
        rulePreview.setOnDismissListener(ignored -> rulePreview = null);
        rulePreview.show();
    }

    private Spinner previewSpinner(LinearLayout form, String title, Object[] values) {
        Spinner spinner = useMiuix ? MiuixFormControls.spinner(context) : new Spinner(context);
        spinner.setContentDescription(title);
        ArrayAdapter<Object> choices = new ArrayAdapter<>(context, android.R.layout.simple_spinner_item, values);
        choices.setDropDownViewResource(android.R.layout.simple_spinner_dropdown_item);
        spinner.setAdapter(choices);
        form.addView(MiuixFormControls.viewFor(spinner), matchWrap());
        return spinner;
    }

    private EditText previewInput(LinearLayout form, String title) {
        EditText input = useMiuix ? MiuixFormControls.input(context, title, "", false) : new EditText(context);
        input.setContentDescription(title);
        if (!useMiuix) input.setHint(title);
        input.setFilters(new android.text.InputFilter[]{new android.text.InputFilter.LengthFilter(2000)});
        form.addView(MiuixFormControls.viewFor(input), matchWrap());
        return input;
    }

    private void addButton(LinearLayout panel, String label, Runnable action) {
        Button button = useMiuix ? MiuixFormControls.button(context) : new Button(context);
        button.setText(label);
        button.setOnClickListener(ignored -> { if (!closed) action.run(); });
        panel.addView(MiuixFormControls.viewFor(button), matchWrap());
    }

    private Toggle addToggle(LinearLayout panel, String title, String summary, boolean checked,
                             boolean enabled, Consumer<Boolean> listener) {
        if (useMiuix) {
            MiuixSettingsViews.Toggle toggle = new MiuixSettingsViews.Toggle(
                    context, title, summary, checked, enabled, listener);
            panel.addView(toggle.getView(), matchWrap());
            return new Toggle(toggle::setChecked, toggle::setEnabled);
        }
        LinearLayout row = new LinearLayout(context);
        row.setOrientation(LinearLayout.HORIZONTAL);
        row.setGravity(Gravity.CENTER_VERTICAL);
        row.setPadding(0, dp(10), 0, dp(10));
        LinearLayout labels = new LinearLayout(context);
        labels.setOrientation(LinearLayout.VERTICAL);
        labels.addView(text(title, 15, TEXT), matchWrap());
        TextView description = text(summary, 12, MUTED);
        description.setVisibility(summary == null || summary.isEmpty() ? View.GONE : View.VISIBLE);
        LinearLayout.LayoutParams descriptionParams = matchWrap();
        descriptionParams.topMargin = dp(3);
        labels.addView(description, descriptionParams);
        row.addView(labels, new LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1));
        Switch toggle = new Switch(context);
        toggle.setChecked(checked);
        toggle.setEnabled(enabled);
        toggle.setTag("settings.toggle." + title);
        toggle.setContentDescription(title);
        toggle.setOnCheckedChangeListener((button, value) -> listener.accept(value));
        row.addView(toggle, new LinearLayout.LayoutParams(ViewGroup.LayoutParams.WRAP_CONTENT,
                ViewGroup.LayoutParams.WRAP_CONTENT));
        panel.addView(row, matchWrap());
        View divider = new View(context);
        divider.setBackgroundColor(LINE);
        panel.addView(divider, new LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, dp(1)));
        return new Toggle(toggle::setChecked, toggle::setEnabled);
    }

    private TextView text(String value, int size, int color) {
        TextView view = new TextView(context);
        view.setText(value);
        view.setTextSize(size);
        view.setTextColor(color);
        return view;
    }

    private LinearLayout.LayoutParams matchWrap() {
        return new LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT);
    }
    private int dp(int value) { return Math.round(value * context.getResources().getDisplayMetrics().density); }
    private enum Field { MASTER, LIKE, FOLLOW, STOP }
    private static final class Toggle {
        final Consumer<Boolean> checked;
        final Consumer<Boolean> enabled;
        Toggle(Consumer<Boolean> checked, Consumer<Boolean> enabled) {
            this.checked = checked;
            this.enabled = enabled;
        }
    }
}
