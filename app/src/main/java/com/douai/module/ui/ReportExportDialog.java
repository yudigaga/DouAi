package com.douai.module.ui;

import android.app.Activity;
import android.app.AlertDialog;
import android.content.Context;
import android.content.ContextWrapper;
import android.graphics.Canvas;
import android.graphics.Typeface;
import android.os.Build;
import android.view.Gravity;
import android.view.View;
import android.widget.Button;
import android.widget.LinearLayout;
import android.widget.ScrollView;
import android.widget.TextView;

import com.douai.module.analytics.AnalyticsAiAnalysis;
import com.douai.module.analytics.AnalyticsSnapshot;
import com.douai.module.ui.ReportImageExport.Document;
import com.douai.module.ui.ReportImageExport.Format;
import com.douai.module.ui.ReportPresentation.Kind;
import com.douai.module.ui.miuix.MiuixDialogBuilder;
import com.douai.module.ui.miuix.MiuixFormControls;

/** All screens refer to the same snapshot. Only confirmation hands the frozen drawing to storage. */
final class ReportExportDialog implements AutoCloseable {
    interface Host {
        void switchRange(int days);
        void export(Format format, Document document);
    }

    private final Context context;
    private final boolean miuix;
    private final AnalyticsSnapshot data;
    private final int days;
    private final AnalyticsAiAnalysis.Result ai;
    private final String model;
    private final long analyzedAt, generatedAt;
    private final Host host;
    private final AlertDialog dialog;
    private final ScrollView scroll;
    private final LinearLayout content;
    private boolean periodsExpanded;
    private boolean closed;

    ReportExportDialog(Context context, boolean miuix, AnalyticsSnapshot snapshot, int days,
                       AnalyticsAiAnalysis.Result ai, String model, long analyzedAt, Host host) {
        this.context = context;
        this.miuix = miuix;
        this.data = snapshot;
        this.days = days;
        this.ai = ai;
        this.model = model;
        this.analyzedAt = analyzedAt;
        this.generatedAt = System.currentTimeMillis();
        this.host = host;
        scroll = new ScrollView(context);
        scroll.setTag("analytics.export.scroll");
        content = new LinearLayout(context);
        content.setOrientation(LinearLayout.VERTICAL);
        content.setPadding(dp(18), dp(6), dp(18), dp(12));
        scroll.addView(content);
        dialog = new MiuixDialogBuilder(context, miuix).setTitle("选择报告内容").setView(scroll)
                .setNegativeButton("取消", null).create();
        dialog.setOnDismissListener(ignored -> close());
    }

    void show() { show(false); }
    void showPeriod() { show(true); }

    private void show(boolean period) {
        if (closed) return;
        if (period && (days == 7 || days == 30)) formats(days == 7 ? Kind.WEEK : Kind.MONTH);
        else contents();
        dialog.show();
        Context owner = context;
        while (owner instanceof ContextWrapper && !(owner instanceof Activity)) owner = ((ContextWrapper) owner).getBaseContext();
        if (!miuix && owner instanceof Activity activity) HostDialogBounds.install(activity, dialog, true);
    }

    private void contents() {
        reset("选择报告内容");
        label(ReportPresentation.period(data, days, generatedAt), true);
        button("content.full", "完整报告", () -> formats(Kind.FULL));
        String analysis = ai != null && ai.hasAiText() ? "含 AI 解读" : "未含 AI 解读";
        label("PDF 或长图 · " + analysis, false)
                .setTag("analytics.export.full.info");
        button("content.card", "精简分享卡", () -> formats(Kind.CARD));
        Button toggle = control("content.periods", "展开周报与月报");
        content.addView(MiuixFormControls.viewFor(toggle), new LinearLayout.LayoutParams(-1, -2));
        TextView hint = ai == null ? null : label("切换日期会清除当前临时解读。", false);
        Button week = button("content.week", "个人周报 · 近 7 天", () -> period(7));
        Button month = button("content.month", "个人月报 · 近 30 天", () -> period(30));
        Runnable update = () -> {
            toggle.setText(periodsExpanded ? "收起周报与月报" : "展开周报与月报");
            int visibility = periodsExpanded ? View.VISIBLE : View.GONE;
            if (hint != null) hint.setVisibility(visibility);
            week.setVisibility(visibility);
            month.setVisibility(visibility);
        };
        toggle.setOnClickListener(view -> {
            periodsExpanded = !periodsExpanded;
            update.run();
        });
        update.run();
        ModuleTheme.bind(content);
    }

    private void period(int requested) {
        if (days == requested) {
            formats(days == 7 ? Kind.WEEK : Kind.MONTH);
            return;
        }
        close();
        host.switchRange(requested);
    }

    private void formats(Kind kind) {
        reset(kind.title);
        label(ReportPresentation.period(data, days, generatedAt), true);
        if (kind == Kind.CARD) {
            button("format.png", "分享卡 PNG · 1080 × 1440", () -> preview(Kind.CARD, Format.LONG_PNG));
            button("format.summary_png", "仅汇总图表 · 长图 PNG", () -> preview(Kind.SUMMARY, Format.LONG_PNG));
            button("format.summary_pdf", "仅汇总图表 · PDF", () -> preview(Kind.SUMMARY, Format.PDF));
        } else {
            button("format.pdf", "PDF 文档 · A4 分页", () -> preview(kind, Format.PDF));
            button("format.png", "长图 PNG", () -> preview(kind, Format.LONG_PNG));
        }
        button("back", "返回选择内容", this::contents);
        ModuleTheme.bind(content);
    }

    private void preview(Kind kind, Format format) {
        reset("预览 · " + kind.title);
        Kind selection = kind == Kind.SUMMARY ? Kind.CARD : kind;
        try {
            Document document = ReportPresentation.capture(context, kind, data, days, generatedAt, ai, model, analyzedAt);
            document.requireFormat(format);
            String details = ReportPresentation.period(data, days, generatedAt) + "　·　"
                    + (format == Format.PDF ? "PDF 共 " + document.pdfPageCount() + " 页"
                    : document.width(format) + " × " + document.height(format) + " PNG");
            label(details + "\n" + disclosure(kind) + "\n" + destination(format), false).setTag("analytics.export.preview");
            Preview image = new Preview(context, document, format);
            content.addView(image, new LinearLayout.LayoutParams(-1, -2));
            if (format == Format.PDF && document.pdfPageCount() > 1) pageControls(image);
            button("confirm", "确认保存并分享", () -> {
                close();
                host.export(format, document);
            });
        } catch (ReportImageExport.LongPngLimitException tooLong) {
            label("报告超过长图尺寸上限，改用 PDF 可保留全部内容。", false);
            button("format.pdf", "预览 PDF", () -> preview(kind, Format.PDF));
        } catch (ReportImageExport.PageLimitException tooLong) {
            label("报告超过 64 页，请缩小统计范围后重试。", false);
        } catch (RuntimeException | OutOfMemoryError failure) {
            label("报告排版未完成。请缩小统计范围后重试。", false);
        }
        button("back", "返回选择格式", () -> formats(selection));
        ModuleTheme.bind(content);
    }

    private String disclosure(Kind kind) {
        if (kind == Kind.CARD || kind == Kind.SUMMARY)
            return "只含汇总数据，不含作者、话题、互动、自述、最近记录或 AI 解读。";
        boolean full = kind == Kind.FULL;
        boolean hasAi = full ? ai != null && ai.hasAiText() : !ReportPresentation.excerpt(ai).isEmpty();
        var comparison = data.portrait.comparison;
        boolean authors = !data.authors.isEmpty() || data.portrait.authorCount > 0
                || (full && comparison != null && !comparison.previousAuthors.isEmpty());
        boolean topics = !data.topics.isEmpty() || data.portrait.topicCount > 0
                || (full && comparison != null && !comparison.previousTopics.isEmpty());
        String report = "作者" + included(authors)
                + "　话题" + included(topics)
                + "　互动" + included(!data.portrait.evidence.interactions.startDate.isEmpty()
                        || data.portrait.evidence.behavior.actionVisits > 0)
                + "\n最近记录" + included(full && !data.recent.isEmpty()) + "　AI 解读" + included(hasAi);
        return hasAi ? report + "。解读可能引用自述和个人信息。" : report;
    }

    private static String included(boolean show) { return show ? " ✓ 包含" : " — 不含"; }

    private static String destination(Format format) {
        String position = Build.VERSION.SDK_INT < 29 ? "确认后选择保存位置"
                : "保存到 " + (format == Format.PDF ? "Download/DouAi" : "Pictures/DouAi");
        return position + "。打开系统分享面板后取消分享，文件仍会保留。";
    }

    private void pageControls(Preview image) {
        LinearLayout actions = new LinearLayout(context);
        actions.setGravity(Gravity.CENTER_VERTICAL);
        TextView index = new TextView(context);
        index.setGravity(Gravity.CENTER);
        Button back = control("previous", "上一页"), next = control("next", "下一页");
        Runnable update = () -> {
            int total = image.document.pdfPageCount();
            back.setEnabled(image.page > 0);
            next.setEnabled(image.page < total - 1);
            index.setText(String.format(java.util.Locale.CHINA, "%d / %d", image.page + 1, total));
            index.setAccessibilityLiveRegion(View.ACCESSIBILITY_LIVE_REGION_POLITE);
            image.setContentDescription(image.document.title + "，第 " + (image.page + 1) + " 页");
            image.invalidate();
        };
        back.setOnClickListener(view -> { if (image.page > 0) { image.page--; update.run(); } });
        next.setOnClickListener(view -> { if (image.page + 1 < image.document.pdfPageCount()) { image.page++; update.run(); } });
        actions.addView(MiuixFormControls.viewFor(back), new LinearLayout.LayoutParams(0, -2, 1));
        actions.addView(index, new LinearLayout.LayoutParams(0, -2, .72f));
        actions.addView(MiuixFormControls.viewFor(next), new LinearLayout.LayoutParams(0, -2, 1));
        content.addView(actions);
        update.run();
    }

    private static final class Preview extends View {
        final Document document;
        final Format format;
        int page;
        Preview(Context context, Document document, Format format) {
            super(context);
            this.document = document;
            this.format = format;
            setTag("analytics.export.image");
            setContentDescription(document.title + "预览");
            ModuleTheme.preserveColors(this);
        }
        @Override protected void onMeasure(int width, int height) {
            int pixels = MeasureSpec.getSize(width);
            setMeasuredDimension(pixels, Math.round((float) pixels * document.height(format) / document.width(format)));
        }
        @Override protected void onDraw(Canvas canvas) {
            document.drawPreview(canvas, format, page, getWidth());
        }
    }

    private void reset(String title) {
        content.removeAllViews();
        scroll.scrollTo(0, 0);
        dialog.setTitle(title);
    }

    private TextView label(String text, boolean bold) {
        TextView label = new TextView(context);
        label.setTextSize(bold ? 16 : 14);
        if (bold) label.setTypeface(Typeface.DEFAULT_BOLD);
        label.setText(text);
        label.setPadding(0, dp(6), 0, dp(10));
        label.setLineSpacing(dp(2), 1);
        content.addView(label);
        return label;
    }

    private Button control(String key, String title) {
        Button button = miuix ? MiuixFormControls.button(context) : new Button(context);
        button.setText(title);
        button.setTag("analytics.export." + key);
        button.setMinHeight(dp(48));
        button.setAllCaps(false);
        return button;
    }

    private Button button(String key, String title, Runnable action) {
        Button button = control(key, title);
        View visible = MiuixFormControls.viewFor(button);
        button.setOnClickListener(ignored -> {
            if (!closed && visible.getParent() == content && visible.getVisibility() == View.VISIBLE) action.run();
        });
        content.addView(visible, new LinearLayout.LayoutParams(-1, -2));
        return button;
    }

    private int dp(int value) { return Math.round(value * context.getResources().getDisplayMetrics().density); }

    @Override public void close() {
        if (closed) return;
        closed = true;
        content.removeAllViews();
        dialog.dismiss();
    }
}
