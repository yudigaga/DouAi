package com.douai.module.ui;

import android.app.AlertDialog;
import android.content.Context;
import android.os.Handler;
import android.os.Looper;
import android.text.InputFilter;
import android.view.View;
import android.widget.Button;
import android.widget.EditText;
import android.widget.LinearLayout;
import android.widget.ScrollView;
import android.widget.TextView;

import com.douai.module.analytics.AnalyticsAiAnalysis;
import com.douai.module.config.SettingsStore;
import com.douai.module.ui.miuix.MiuixDialogBuilder;
import com.douai.module.ui.miuix.MiuixFormControls;

import java.lang.ref.WeakReference;
import java.util.concurrent.Executor;

/** Every question is scoped to the single report shown in this dialog. */
final class AnalyticsFollowUpDialog implements AutoCloseable {
    private final AlertDialog dialog;
    private final SettingsStore settings;
    private final String document, feedback;
    private final Executor worker;
    private final Handler main = new Handler(Looper.getMainLooper());
    private final LinearLayout body;
    private final EditText input;
    private final Button send;
    private final TextView status, answers;
    private AnalyticsAiAnalysis.AnalysisRequest active;
    private boolean closed;

    AnalyticsFollowUpDialog(Context context, boolean miuix, SettingsStore settings, Executor worker,
                            String document, String period, String feedback) {
        this(context, miuix, settings, worker, document, period, feedback, "", "");
    }

    AnalyticsFollowUpDialog(Context context, boolean miuix, SettingsStore settings, Executor worker,
                            String document, String period, String feedback, String title, String fact) {
        this.settings = settings;
        this.worker = worker;
        this.document = document;
        this.feedback = feedback;
        ScrollView scroll = new ScrollView(context);
        body = new LinearLayout(context);
        body.setOrientation(LinearLayout.VERTICAL);
        int pad = Math.round(context.getResources().getDisplayMetrics().density * 16);
        body.setPadding(pad, pad / 2, pad, pad);
        scroll.addView(body);
        label(period + " · " + AnalyticsAiAnalysis.modelLabel(settings));
        if (!title.isEmpty()) {
            label(title + "\n" + fact).setTag("analytics.followup.focus");
            label("确认发送后，统计附件会包含上面这条汇总。已有解读未专门分析这个选择。");
        }
        label("仅发送下方可预览的统计附件、本次问题和已勾选的反馈。此前的问答只在这里显示。");
        if (!feedback.isEmpty()) label("本次引用的反馈\n" + feedback);
        Button preview = button(context, miuix, "查看将发送的统计快照", "preview");
        TextView payload = label("");
        payload.setTag("analytics.followup.payload");
        payload.setVisibility(View.GONE);
        preview.setOnClickListener(v -> {
            boolean show = payload.getVisibility() == View.GONE;
            payload.setText(show ? document : "");
            payload.setVisibility(show ? View.VISIBLE : View.GONE);
            preview.setText(show ? "收起统计快照" : "查看将发送的统计快照");
        });
        answers = label("");
        answers.setTag("analytics.followup.answers");
        input = new EditText(context);
        input.setHint("例如：哪些内容更常伴随主动保存？");
        input.setTag("analytics.followup.input");
        input.setMaxLines(4);
        input.setFilters(new InputFilter[]{new InputFilter.LengthFilter(500)});
        if (!title.isEmpty()) input.setText(String.format(java.util.Locale.CHINA, "结合统计范围和样本量，如何理解「%s」？", title));
        body.addView(input);
        status = label("");
        send = button(context, miuix, title.isEmpty() ? "发送问题" : "确认发送问题", "send");
        send.setOnClickListener(v -> {
            if (active != null) {
                active.cancel();
                active = null;
                idle("已取消，可重新提问。");
            } else ask();
        });
        if (!AnalyticsAiAnalysis.isConfigured(settings)) {
            send.setEnabled(false);
            status.setText("请先配置本地分析模型。");
        }
        dialog = new MiuixDialogBuilder(context, miuix).setTitle("追问这份报告")
                .setView(scroll).setNegativeButton("关闭", null).create();
        dialog.setOnDismissListener(v -> close());
    }

    private TextView label(String value) {
        TextView view = new TextView(body.getContext());
        view.setText(value);
        view.setTextSize(14);
        view.setTextIsSelectable(true);
        view.setPadding(0, 8, 0, 8);
        body.addView(view);
        return view;
    }

    private Button button(Context context, boolean miuix, String title, String tag) {
        Button button = miuix ? MiuixFormControls.button(context) : new Button(context);
        button.setText(title);
        button.setTag("analytics.followup." + tag);
        body.addView(MiuixFormControls.viewFor(button));
        return button;
    }

    void show() {
        dialog.show();
        ModuleTheme.bind(body);
    }

    private void ask() {
        if (closed) return;
        String question = input.getText().toString().trim();
        if (question.isEmpty()) { input.setError("请填写问题"); return; }
        try { active = AnalyticsAiAnalysis.followUp(settings, document, question, feedback); }
        catch (RuntimeException failure) {
            idle(failure instanceof AnalyticsAiAnalysis.AnalysisFailure
                    ? ((AnalyticsAiAnalysis.AnalysisFailure) failure).safeMessage() : "请检查分析模型配置。");
            return;
        }
        input.setEnabled(false);
        send.setText("取消追问");
        status.setText("正在等待模型回答…");
        AnalyticsAiAnalysis.AnalysisRequest request = active;
        WeakReference<AnalyticsFollowUpDialog> target = new WeakReference<>(this);
        Handler handler = main;
        worker.execute(() -> {
            String answer = null, error = "";
            try { answer = request.run(); }
            catch (AnalyticsAiAnalysis.AnalysisFailure failure) { error = failure.safeMessage(); }
            catch (Exception failure) { error = "追问未完成，请重试。"; }
            String result = answer, message = error;
            handler.post(() -> {
                AnalyticsFollowUpDialog page = target.get();
                if (page == null || page.closed || page.active != request) return;
                page.active = null;
                page.idle(message);
                if (result != null) {
                    page.answers.append("你问\n" + question + "\n\nAI 回答\n" + result + "\n\n");
                    page.input.setText("");
                }
            });
        });
    }

    private void idle(String message) {
        input.setEnabled(true);
        send.setText("发送问题");
        status.setText(message);
    }

    @Override public void close() {
        if (closed) return;
        closed = true;
        if (active != null) active.cancel();
        active = null;
        dialog.dismiss();
    }
}
