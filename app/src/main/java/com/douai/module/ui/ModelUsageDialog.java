package com.douai.module.ui;

import android.app.AlertDialog;
import android.content.Context;
import android.view.ViewGroup;
import android.widget.Button;
import android.widget.EditText;
import android.widget.LinearLayout;
import android.widget.ScrollView;
import android.widget.TextView;
import android.widget.Toast;

import com.douai.module.feature.ModelUsageStore;
import com.douai.module.ui.miuix.MiuixDialogBuilder;
import com.douai.module.ui.miuix.MiuixFormControls;

import java.math.BigDecimal;

public final class ModelUsageDialog {
    private ModelUsageDialog() { }

    public static void show(Context source, boolean useMiuix) {
        Context context = ModuleTheme.themedContext(source);
        ModelUsageStore store = new ModelUsageStore(context);
        LinearLayout body = panel(context);
        ScrollView scroll = new ScrollView(context);
        scroll.addView(body);
        AlertDialog dialog = new MiuixDialogBuilder(context, useMiuix).setTitle("模型用量")
                .setView(scroll).setNegativeButton("关闭", null).create();
        Runnable render = () -> {
            body.removeAllViews();
            label(body, "按本机请求累计。用量取自模型回报，单价可按模型填写。");
            var rows = store.rows();
            if (rows.isEmpty()) label(body, "还没有模型调用");
            for (ModelUsageStore.Row row : rows) {
                label(body, displayName(row.feature()) + " · " + row.model());
                label(body, row.count() + " 次，失败 " + row.failures() + " 次，平均 "
                        + row.elapsedMillis() / row.count() + " ms");
                label(body, "输入 " + tokens(row.input(), row.inputReported(), row.count()) + " · 输出 "
                        + tokens(row.output(), row.outputReported(), row.count()));
                ModelUsageStore.Price price = store.price(row);
                if (price != null) {
                    BigDecimal cost = price.estimate(row);
                    label(body, cost == null ? "费用未知 · 部分请求没有完整用量"
                            : "估算费用 " + price.currency() + " " + cost.stripTrailingZeros().toPlainString());
                }
                button(body, "设置单价", useMiuix, () -> editPrice(context, useMiuix, store, row,
                        () -> refresh(source, useMiuix, dialog)));
            }
            if (!rows.isEmpty()) button(body, "清空用量", useMiuix, () ->
                    new MiuixDialogBuilder(context, useMiuix).setTitle("清空本机用量？")
                            .setNegativeButton("取消", null).setPositiveButton("清空", (ignored, which) -> {
                                store.clear();
                                refresh(source, useMiuix, dialog);
                            }).create().show());
        };
        render.run();
        dialog.show();
    }

    private static void refresh(Context context, boolean useMiuix, AlertDialog previous) {
        previous.dismiss();
        show(context, useMiuix);
    }

    private static void editPrice(Context context, boolean useMiuix, ModelUsageStore store,
                                  ModelUsageStore.Row row, Runnable saved) {
        ModelUsageStore.Price price = store.price(row);
        LinearLayout form = panel(context);
        label(form, "费用按两项单价估算。全部留空可移除该模型的单价。");
        EditText currency = input(form, useMiuix, "币种（如 CNY）", price == null ? "" : price.currency());
        EditText in = input(form, useMiuix, "每百万输入 Token 单价", price == null ? "" : price.inputPerMillion().toPlainString());
        EditText out = input(form, useMiuix, "每百万输出 Token 单价", price == null ? "" : price.outputPerMillion().toPlainString());
        new MiuixDialogBuilder(context, useMiuix).setTitle(row.model()).setView(form)
                .setNegativeButton("取消", null).setPositiveButton("保存", (dialog, which) -> {
                    try {
                        store.savePrice(row, currency.getText().toString().trim().toUpperCase(java.util.Locale.ROOT),
                                in.getText().toString().trim(), out.getText().toString().trim());
                        saved.run();
                    } catch (IllegalArgumentException invalid) {
                        Toast.makeText(context, "请填写有效的币种和两项单价", Toast.LENGTH_LONG).show();
                    }
                }).create().show();
    }

    private static String tokens(long total, long known, long count) {
        if (known == 0) return "未知";
        return known == count ? Long.toString(total) : total + "（" + (count - known) + " 次未知）";
    }

    private static String displayName(String feature) {
        return switch (feature) {
            case "comment_ai" -> "评论 AI";
            case "comment_ai_recommendations" -> "评论 AI 附加推荐";
            case "comment_reply" -> "评论回复";
            case "danmaku_reply" -> "弹幕回复";
            case "auto_reply" -> "自动回复";
            case "auto_comment" -> "自动评论";
            case "subtitle" -> "字幕";
            case "loaded_comments" -> "评论总结与提问";
            case "local_analytics" -> "浏览分析";
            case "voice_names" -> "音色名称翻译";
            case "message_contact" -> "消息联系人";
            case "model_test" -> "模型测试";
            case "extension" -> "AI 扩展";
            default -> "AI 对话";
        };
    }

    private static LinearLayout panel(Context context) {
        LinearLayout panel = new LinearLayout(context);
        panel.setOrientation(LinearLayout.VERTICAL);
        int inset = Math.round(18 * context.getResources().getDisplayMetrics().density);
        panel.setPadding(inset, inset / 2, inset, inset);
        return panel;
    }

    private static void label(LinearLayout body, String text) {
        TextView label = new TextView(body.getContext());
        label.setText(text);
        label.setTextSize(14);
        body.addView(label, ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT);
    }

    private static void button(LinearLayout body, String title, boolean useMiuix, Runnable action) {
        Button button = useMiuix ? MiuixFormControls.button(body.getContext()) : new Button(body.getContext());
        button.setText(title);
        button.setOnClickListener(ignored -> action.run());
        body.addView(MiuixFormControls.viewFor(button));
    }

    private static EditText input(LinearLayout body, boolean useMiuix, String title, String value) {
        EditText field = useMiuix ? MiuixFormControls.input(body.getContext(), title, value, false) : new EditText(body.getContext());
        if (!useMiuix) { field.setHint(title); field.setText(value); }
        field.setSingleLine(true);
        body.addView(MiuixFormControls.viewFor(field));
        return field;
    }
}
