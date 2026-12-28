package com.douai.module.ui;

import android.app.Activity;
import android.app.AlertDialog;
import android.content.Context;
import android.content.ContextWrapper;
import android.os.Handler;
import android.os.Looper;
import android.view.View;
import android.widget.Button;
import android.widget.CheckBox;
import android.widget.LinearLayout;
import android.widget.ScrollView;
import android.widget.TextView;

import com.douai.module.analytics.AnalyticsHistory;
import com.douai.module.analytics.AnalyticsHistory.Entry;
import com.douai.module.analytics.AnalyticsHistory.Header;
import com.douai.module.ui.miuix.MiuixDialogBuilder;
import com.douai.module.ui.miuix.MiuixFormControls;

import java.text.SimpleDateFormat;
import java.util.ArrayList;
import java.util.Date;
import java.util.List;
import java.util.Locale;
import java.util.concurrent.Executor;
import java.util.function.Consumer;
import java.util.function.Supplier;

final class AnalyticsHistoryDialog implements AutoCloseable {
    interface FollowUp { void ask(Entry entry, String selectedFeedback); }

    private final Context context, app;
    private final boolean miuix;
    private final Executor worker;
    private final FollowUp followUp;
    private final Consumer<String> removed;
    private final Handler main = new Handler(Looper.getMainLooper());
    private final ScrollView scroll;
    private final LinearLayout content;
    private final AlertDialog dialog;
    private AlertDialog choice;
    private boolean closed;

    AnalyticsHistoryDialog(Context context, boolean miuix, Executor worker, FollowUp followUp, Consumer<String> removed) {
        this.context = context;
        this.app = context.getApplicationContext();
        this.miuix = miuix;
        this.worker = worker;
        this.followUp = followUp;
        this.removed = removed;
        scroll = new ScrollView(context);
        scroll.setTag("analytics.history.scroll");
        content = new LinearLayout(context);
        content.setOrientation(LinearLayout.VERTICAL);
        int padding = Math.round(context.getResources().getDisplayMetrics().density * 16);
        content.setPadding(padding, padding, padding, padding);
        scroll.addView(content);
        dialog = new MiuixDialogBuilder(context, miuix).setTitle("历史报告")
                .setView(scroll).setNegativeButton("关闭", null).create();
        dialog.setOnDismissListener(ignored -> close());
    }

    void show() {
        dialog.show();
        Context owner = context;
        while (!(owner instanceof Activity) && owner instanceof ContextWrapper) owner = ((ContextWrapper) owner).getBaseContext();
        if (!miuix && owner instanceof Activity) HostDialogBounds.install((Activity) owner, dialog, true);
        loadList();
    }

    private void loadList() {
        run(() -> AnalyticsHistory.list(app), this::reports);
    }

    private void reports(List<Header> reports) {
        if (reports.isEmpty()) {
            label("暂无历史报告");
            return;
        }
        for (Header row : reports)
            button("open." + row.id, heading(row), () -> run(() -> AnalyticsHistory.read(app, row.id), this::detail));
        button("clear", "清空历史报告", () -> confirm(null));
    }

    private static String heading(Header row) {
        return row.range + " · " + new SimpleDateFormat("yyyy-MM-dd HH:mm", Locale.getDefault()).format(new Date(row.generatedAt))
                + "\n" + row.modelLabel;
    }

    private void detail(Entry entry) {
        button("back", "返回历史列表", this::loadList);
        label(heading(entry));
        label(entry.text).setTextIsSelectable(true);
        TextView raw = new TextView(context);
        raw.setTextSize(13);
        raw.setTextIsSelectable(true);
        raw.setVisibility(View.GONE);
        Button snapshot = button("snapshot", "查看统计快照");
        snapshot.setOnClickListener(ignored -> {
            boolean reveal = raw.getVisibility() != View.VISIBLE;
            raw.setText(reveal ? entry.document : "");
            raw.setVisibility(reveal ? View.VISIBLE : View.GONE);
            snapshot.setText(reveal ? "收起统计快照" : "查看统计快照");
        });
        content.addView(raw);
        Button toggle = button("feedback", "逐条反馈 · 展开");
        LinearLayout feedback = new LinearLayout(context);
        feedback.setOrientation(LinearLayout.VERTICAL);
        feedback.setVisibility(View.GONE);
        content.addView(feedback, new LinearLayout.LayoutParams(-1, -2));
        List<CheckBox> include = new ArrayList<>();
        String[] ratings = new String[entry.titles.size()];
        Button ask = button("ask", "基于这份报告追问");
        toggle.setOnClickListener(ignored -> {
            boolean expand = feedback.getVisibility() != View.VISIBLE;
            if (expand && feedback.getChildCount() == 0) {
                addFeedback(feedback, entry, ratings, include, ask);
                ModuleTheme.bind(feedback);
            }
            feedback.setVisibility(expand ? View.VISIBLE : View.GONE);
            toggle.setText(expand ? "逐条反馈 · 收起" : "逐条反馈 · 展开");
        });
        ask.setOnClickListener(ignored -> {
            List<Integer> selected = new ArrayList<>();
            for (int i = 0; i < include.size(); i++) if (include.get(i).isChecked()) selected.add(i);
            run(() -> AnalyticsHistory.read(app, entry.id), saved -> {
                selected.removeIf(i -> !ratings[i].equals(saved.rating(i)));
                close();
                followUp.ask(saved, saved.selectedFeedback(selected));
            });
        });
        button("delete", "删除这份报告", () -> confirm(entry));
    }

    private void addFeedback(LinearLayout feedback, Entry entry, String[] ratings, List<CheckBox> include, Button ask) {
        for (int index = 0; index < entry.titles.size(); index++) {
            int item = index;
            ratings[index] = entry.rating(index);
            Button rating = button(feedback, "rate." + index, ratingLabel(entry, index, ratings[index]));
            CheckBox box = miuix ? MiuixFormControls.checkbox(context, "追问时引用这条反馈", false) : new CheckBox(context);
            box.setText("追问时引用这条反馈");
            box.setTag("analytics.history.include." + index);
            include.add(box);
            box.setOnCheckedChangeListener((view, checked) -> {
                int count = 0;
                for (CheckBox itemBox : include) if (itemBox.isChecked()) count++;
                ask.setText(count == 0 ? "基于这份报告追问" : "追问这份报告 · 引用 " + count + " 条反馈");
            });
            View control = MiuixFormControls.viewFor(box);
            control.setVisibility(ratings[index].isEmpty() ? View.GONE : View.VISIBLE);
            feedback.addView(control);
            rating.setOnClickListener(ignored -> rate(entry, item, ratings, rating, box));
        }
    }

    private static String ratingLabel(Entry entry, int index, String value) {
        return entry.titles.get(index) + " · " + (value.isEmpty() ? "添加反馈" : value);
    }

    private void rate(Entry entry, int index, String[] ratings, Button rating, CheckBox box) {
        String[] options = {"符合", "部分符合", "不符合", "清除反馈"};
        choice = new MiuixDialogBuilder(context, miuix).setTitle(entry.titles.get(index))
                .setItems(options, (shown, item) -> {
                    String next = item == 3 ? "" : options[item];
                    if (closed || next.equals(ratings[index])) return;
                    rating.setEnabled(false);
                    box.setChecked(false);
                    box.setEnabled(false);
                    worker.execute(() -> {
                        try {
                            AnalyticsHistory.rate(app, entry.id, index, next);
                        } catch (RuntimeException failure) {
                            main.post(() -> {
                                if (closed) return;
                                rating.setText(ratingLabel(entry, index, "反馈保存失败，点击重试"));
                                rating.setEnabled(true);
                                box.setEnabled(true);
                            });
                            return;
                        }
                        main.post(() -> {
                            if (closed) return;
                            ratings[index] = next;
                            rating.setText(ratingLabel(entry, index, next));
                            rating.setEnabled(true);
                            box.setEnabled(true);
                            MiuixFormControls.viewFor(box).setVisibility(next.isEmpty() ? View.GONE : View.VISIBLE);
                        });
                    });
                })
                .setNegativeButton("取消", null).show();
        choice.setOnDismissListener(ignored -> choice = null);
    }

    private void confirm(Entry entry) {
        choice = new MiuixDialogBuilder(context, miuix)
                .setTitle(entry == null ? "清空全部历史报告和反馈？" : "删除这份报告和反馈？")
                .setMessage("删除后无法恢复。当前浏览和功能统计会保留。")
                .setNegativeButton("取消", null)
                .setPositiveButton("确定", (shown, which) -> run(() -> {
                    if (entry == null) AnalyticsHistory.clear(app);
                    else AnalyticsHistory.delete(app, entry.id);
                    main.post(() -> removed.accept(entry == null ? null : entry.id));
                    return AnalyticsHistory.list(app);
                }, this::reports)).show();
        choice.setOnDismissListener(ignored -> choice = null);
    }

    private <T> void run(Supplier<T> io, Consumer<T> display) {
        if (closed) return;
        content.removeAllViews();
        scroll.scrollTo(0, 0);
        label("正在读取历史报告…");
        worker.execute(() -> {
            T result;
            try {
                result = io.get();
            } catch (RuntimeException failure) {
                main.post(() -> {
                    if (closed) return;
                    content.removeAllViews();
                    label("历史报告操作未完成，请重新读取列表核对。");
                    button("reload", "重新读取", this::loadList);
                    ModuleTheme.bind(content);
                });
                return;
            }
            main.post(() -> {
                if (closed) return;
                content.removeAllViews();
                display.accept(result);
                if (!closed) ModuleTheme.bind(content);
            });
        });
    }

    private TextView label(String text) {
        TextView view = new TextView(context);
        int pad = Math.round(context.getResources().getDisplayMetrics().density * 10);
        view.setPadding(0, pad, 0, pad);
        view.setText(text);
        view.setTextSize(15);
        content.addView(view);
        return view;
    }

    private void button(String key, String title, Runnable action) {
        button(key, title).setOnClickListener(ignored -> action.run());
    }

    private Button button(String key, String title) {
        return button(content, key, title);
    }

    private Button button(LinearLayout parent, String key, String title) {
        Button button = miuix ? MiuixFormControls.button(context) : new Button(context);
        button.setTag("analytics.history." + key);
        button.setText(title);
        button.setAllCaps(false);
        parent.addView(MiuixFormControls.viewFor(button), new LinearLayout.LayoutParams(-1, -2));
        return button;
    }

    @Override public void close() {
        if (closed) return;
        closed = true;
        if (choice != null) choice.dismiss();
        choice = null;
        content.removeAllViews();
        dialog.dismiss();
    }
}
