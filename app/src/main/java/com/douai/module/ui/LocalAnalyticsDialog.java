package com.douai.module.ui;

import com.douai.module.diagnostics.DouAiLog;

import android.app.Activity;
import android.app.AlertDialog;
import android.app.Dialog;
import android.content.Context;
import android.content.ContextWrapper;
import android.content.Intent;
import android.net.Uri;
import android.os.Build;
import android.content.res.Configuration;
import android.graphics.Canvas;
import android.graphics.Color;
import android.graphics.Paint;
import android.graphics.Path;
import android.graphics.RectF;
import android.graphics.Typeface;
import android.graphics.drawable.GradientDrawable;
import android.os.Handler;
import android.os.Looper;
import android.view.Gravity;
import android.view.MotionEvent;
import android.view.View;
import android.view.ViewGroup;
import android.widget.Button;
import android.widget.CompoundButton;
import android.widget.EditText;
import android.widget.LinearLayout;
import android.widget.ScrollView;
import android.widget.Switch;
import android.widget.TextView;

import com.douai.module.analytics.AnalyticsHistory;
import com.douai.module.analytics.AnalyticsSnapshot;
import com.douai.module.analytics.AnalyticsSnapshot.Bucket;
import com.douai.module.analytics.AnalyticsSnapshot.Rank;
import com.douai.module.analytics.AnalyticsSnapshot.Recent;
import com.douai.module.analytics.LocalAnalytics;
import com.douai.module.analytics.AnalyticsAiAnalysis;
import com.douai.module.analytics.LocalPortraitContext;
import com.douai.module.config.AiModelConfig;
import com.douai.module.config.AiModelSettings;
import com.douai.module.config.AnalyticsAiSettings;
import com.douai.module.config.SettingsStore;
import com.douai.module.ui.miuix.MiuixDialogBuilder;
import com.douai.module.ui.miuix.MiuixFormControls;

import java.lang.ref.WeakReference;
import java.text.SimpleDateFormat;
import java.util.ArrayList;
import java.util.Date;
import java.util.List;
import java.util.LinkedHashMap;
import java.util.Locale;
import java.util.Map;
import java.util.concurrent.Executor;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;
import java.util.function.IntConsumer;
import java.util.function.Consumer;

/** Shared settings controls for the local report. Workers never retain the host Activity. */
public final class LocalAnalyticsDialog implements AutoCloseable {
    private static final int TEXT = 0xFF1F272D, MUTED = 0xFF69737A, LINE = 0xFFE2E7E8;
    private static final int ACCENT = 0xFF008579;
    private static final int[] RANGES = {1, 7, 30, 90, 0};
    private static final String[] RANGE_LABELS = {"今天", "7 天", "30 天", "90 天", "全部"};
    private static final int[] PALETTE = {0xFF1683EE, 0xFF54B76A, 0xFF9869D8,
            0xFFF5A33C, 0xFFE66C9B, 0xFF89959F};

    interface Source {
        boolean isEnabled();
        void setEnabled(boolean enabled);
        AnalyticsSnapshot snapshot(int days);
        void clear();
        default LocalPortraitContext.State portraitContext() { return null; }
        default void purpose(String value) { }
        default void feedback(String value) { }
    }

    interface AnalysisService {
        boolean isConfigured();
        String modelLabel();
        Request prepare(AnalyticsSnapshot snapshot, int days);
        default Request prepare(AnalyticsSnapshot snapshot, int days, String purpose) { return prepare(snapshot, days); }
        interface Request extends AnalyticsAiAnalysis.AnalysisRequest {
            default String document() { return ""; }
            default int timeoutSeconds() { return 0; }
            default int maxWaitSeconds() { return timeoutSeconds(); }
            default int remainingSeconds() { return timeoutSeconds(); }
            default long elapsedSeconds() { return 0; }
            default String estimateLabel() { return ""; }
            default String progressLabel() { return "正在请求 AI 分析…"; }
            @Override default Request retryRemaining() { return null; }
        }
    }

    private static final AnalysisService NO_ANALYSIS = new AnalysisService() {
        @Override public boolean isConfigured() { return false; }
        @Override public String modelLabel() { return "未配置模型"; }
        @Override public Request prepare(AnalyticsSnapshot snapshot, int days) {
            throw new IllegalStateException("未配置模型");
        }
    };

    private final Context context;
    private final Activity activity;
    private final boolean miuix;
    private final Dialog dialog;
    private final LinearLayout root;
    private final LinearLayout report;
    private final LinearLayout management, analysisControls, navigationBar;
    private final ScrollView scroll;
    private final Button scope;
    private final Map<String, Button> tabs = new LinkedHashMap<>();
    private final Map<String, LinearLayout> pages = new LinkedHashMap<>();
    private final Map<String, Position> positions = new LinkedHashMap<>();
    private String page = "overview";
    private Dialog menu;
    private boolean resumePeriod;
    private int navigation;
    private record Position(String key, int offset) { }
    private final Button manage;
    private final Map<String, ReportSection> analysisOwners = new LinkedHashMap<>();
    private boolean managementOpen;
    private final Source source;
    private final Executor worker;
    private final AnalysisService analysisService;
    private final Executor analysisWorker;
    private final SettingsStore analysisSettings;
    private final Consumer<String> diagnostics;
    private final Handler main = new Handler(Looper.getMainLooper());
    private final CompoundButton recording;
    private final TextView status;
    private final Button clear;
    private final Button purposeButton;
    private final Button feedbackButton;
    private LocalPortraitContext.State currentContext;
    private AlertDialog contextDialog;
    private AlertDialog clearConfirmation;
    private volatile boolean closed;
    private int generation;
    private PendingRead pendingRead;
    private int days = 7;
    private boolean binding;
    private boolean enabled;
    private AnalyticsSnapshot currentSnapshot;
    private LinearLayout analysisBody;
    private AnalysisOperation analysisOperation;
    private AnalysisService.Request resumableAnalysis;
    private Runnable analysisProgress;
    private int analysisGeneration;
    private AnalyticsAiAnalysis.Result analysisResult;
    private final Map<String, LinearLayout> chartAnalysisSlots = new LinkedHashMap<>();
    private final Map<String, Boolean> expandedSections = new LinkedHashMap<>();
    private final Map<String, ReportSection> reportSections = new LinkedHashMap<>();
    private String analysisError;
    private String analyzedModel;
    private long analyzedAt;
    private int analyzedDays;
    private final TextView notice;
    private ImageOperation imageOperation;
    private ReportExportDialog exportChoiceDialog;
    private Dialog analysisSettingsDialog;
    private String analyzedDocument;
    private boolean savingReport;
    private String savedReportId;
    private AnalyticsHistoryDialog historyDialog;
    private AnalyticsFollowUpDialog followUp;
    private AlertDialog previewDialog;

    public LocalAnalyticsDialog(Context context) {
        this(context, source(context), executor("DouAi-analytics-report"));
    }

    public LocalAnalyticsDialog(Context context, SettingsStore settings) {
        this(context, settings, false);
    }

    public LocalAnalyticsDialog(Context context, SettingsStore settings, boolean miuix) {
        this(context, settings, miuix, null);
    }

    public LocalAnalyticsDialog(Context context, SettingsStore settings, boolean miuix,
                                Consumer<String> diagnostics) {
        this(context, source(context), executor("DouAi-analytics-report"),
                analysisService(settings, diagnostics), executor("DouAi-analytics-analysis"), miuix, diagnostics, settings);
    }

    private static ExecutorService executor(String name) {
        return Executors.newSingleThreadExecutor(task -> {
            Thread thread = new Thread(task, name);
            thread.setDaemon(true);
            return thread;
        });
    }

    static AnalysisService analysisService(SettingsStore settings, Consumer<String> diagnostics) {
        Consumer<String> sink = diagnosticSink(diagnostics);
        return new AnalysisService() {
            @Override public boolean isConfigured() { return AnalyticsAiAnalysis.isConfigured(settings); }
            @Override public String modelLabel() { return AnalyticsAiAnalysis.modelLabel(settings); }
            @Override public Request prepare(AnalyticsSnapshot snapshot, int days) {
                return prepare(snapshot, days, "");
            }
            @Override public Request prepare(AnalyticsSnapshot snapshot, int days, String purpose) {
                return adapt(AnalyticsAiAnalysis.prepareAuto(settings, snapshot, days, purpose, sink));
            }
            private Request adapt(AnalyticsAiAnalysis.AnalysisRequest request) {
                return new Request() {
                    @Override public String modelLabel() { return request.modelLabel(); }
                    @Override public String document() { return request.document(); }
                    @Override public int partCount() { return request.partCount(); }
                    @Override public int partIndex() { return request.partIndex(); }
                    @Override public String partTitle(int index) { return request.partTitle(index); }
                    @Override public String partDocument(int index) { return request.partDocument(index); }
                    @Override public String previewDocument(int index) { return request.previewDocument(index); }
                    @Override public Request retryRemaining() {
                        var retry = request.retryRemaining();
                        return retry == null ? null : adapt(retry);
                    }
                    @Override public int timeoutSeconds() { return request.timeoutSeconds(); }
                    @Override public int maxWaitSeconds() { return request.maxWaitSeconds(); }
                    @Override public int remainingSeconds() { return request.remainingSeconds(); }
                    @Override public long elapsedSeconds() { return request.elapsedSeconds(); }
                    @Override public String estimateLabel() { return request.estimateLabel(); }
                    @Override public String progressLabel() { return request.progressLabel(); }
                    @Override public String run() throws Exception { return request.run(); }
                    @Override public void cancel() { request.cancel(); }
                };
            }
        };
    }

    private static Source source(Context context) {
        Context app = context.getApplicationContext();
        return new Source() {
            private LocalAnalytics store() { return LocalAnalytics.get(app); }
            @Override public boolean isEnabled() { return store().isEnabled(); }
            @Override public void setEnabled(boolean value) { store().setEnabled(value); }
            @Override public AnalyticsSnapshot snapshot(int days) { return store().snapshot(days); }
            @Override public void clear() { store().clear(); LocalPortraitContext.clear(app); AnalyticsHistory.clear(app); }
            @Override public LocalPortraitContext.State portraitContext() { return LocalPortraitContext.current(app); }
            @Override public void purpose(String value) { LocalPortraitContext.setPurpose(app, value); }
            @Override public void feedback(String value) { LocalPortraitContext.setFeedback(app, value); }
        };
    }

    LocalAnalyticsDialog(Context base, Source source, Executor worker) {
        this(base, source, worker, NO_ANALYSIS, executor("DouAi-analytics-analysis"));
    }

    LocalAnalyticsDialog(Context base, Source source, Executor worker,
                         AnalysisService analysisService, Executor analysisWorker) {
        this(base, source, worker, analysisService, analysisWorker, false);
    }

    LocalAnalyticsDialog(Context base, Source source, Executor worker,
                         AnalysisService analysisService, Executor analysisWorker, boolean miuix) {
        this(base, source, worker, analysisService, analysisWorker, miuix, null);
    }

    LocalAnalyticsDialog(Context base, Source source, Executor worker,
                         AnalysisService analysisService, Executor analysisWorker, boolean miuix,
                         Consumer<String> diagnostics) {
        this(base, source, worker, analysisService, analysisWorker, miuix, diagnostics, null);
    }

    LocalAnalyticsDialog(Context base, Source source, Executor worker,
                         AnalysisService analysisService, Executor analysisWorker, boolean miuix,
                         Consumer<String> diagnostics, SettingsStore analysisSettings) {
        this.context = ModuleTheme.themedContext(base);
        this.activity = activity(base);
        this.miuix = miuix && activity != null;
        this.source = source;
        this.worker = worker;
        this.analysisService = analysisService;
        this.analysisWorker = analysisWorker;
        this.analysisSettings = analysisSettings;
        this.diagnostics = diagnosticSink(diagnostics);
        root = column();
        root.setTag("analytics.root");

        LinearLayout toolbar = new LinearLayout(context);
        toolbar.setTag("analytics.toolbar");
        toolbar.setPadding(dp(8), 0, dp(8), 0);
        scope = navButton("7 天 ⌄", "analytics.range.selector", this::chooseRange);
        scope.setContentDescription("统计范围，最近 7 天");
        manage = navButton("记录设置", "analytics.manage", this::toggleManagement);
        Button more = navButton("更多", "analytics.more", this::openMenu);
        more.setContentDescription("更多报告操作");
        toolbar.addView(scope, new LinearLayout.LayoutParams(0, dp(48), 1));
        toolbar.addView(manage, new LinearLayout.LayoutParams(0, dp(48), 1.35f));
        toolbar.addView(more, new LinearLayout.LayoutParams(0, dp(48), 1));
        navigationBar = new LinearLayout(context);
        navigationBar.setTag("analytics.tabs");
        navigationBar.setPadding(dp(6), 0, dp(6), dp(6));
        navigationBar.setVisibility(View.GONE);
        addTab(navigationBar, "overview", "概览");
        addTab(navigationBar, "interest", "兴趣");
        addTab(navigationBar, "rhythm", "节奏");
        addTab(navigationBar, "actions", "互动");
        addTab(navigationBar, "changes", "变化");
        scroll = new ScrollView(context);
        scroll.setTag("analytics.scroll");
        scroll.setFillViewport(false);
        scroll.setClipToPadding(false);
        LinearLayout body = column();
        body.setTag("analytics.body");
        body.setPadding(dp(16), 0, dp(16), dp(16));
        scroll.addView(body, new ScrollView.LayoutParams(-1, -2));
        root.addView(scroll, new LinearLayout.LayoutParams(-1, 0, 1));
        status = text("正在读取本地记录…", 13, MUTED, false);
        status.setTag("analytics.status");
        status.setAccessibilityLiveRegion(View.ACCESSIBILITY_LIVE_REGION_POLITE);
        status.setPadding(0, dp(8), 0, dp(8));
        body.addView(status, matchWrap());
        notice = text("", 14, ACCENT, true);
        notice.setTag("analytics.report.share.note");
        notice.setVisibility(View.GONE);
        notice.setAccessibilityLiveRegion(View.ACCESSIBILITY_LIVE_REGION_POLITE);
        notice.setPadding(dp(6), dp(8), dp(6), dp(12));
        body.addView(notice, matchWrap());
        management = column();
        LinearLayout privacy = card(management);
        recording = this.miuix ? MiuixFormControls.checkbox(context, "开启本地记录", false) : new Switch(context);
        recording.setTag("analytics.recording");
        recording.setText("开启本地记录");
        recording.setTextSize(16);
        recording.setTextColor(TEXT);
        recording.setMinHeight(dp(48));
        recording.setEnabled(false);
        recording.setContentDescription("开启本地记录");
        privacy.addView(controlView(recording), matchWrap());
        ReportSection details = new ReportSection("自述与反馈", "settings", false);
        privacy.addView(details, matchWrap());
        purposeButton = button("我的使用目的 · 可选", "analytics.purpose", this::editPurpose);
        details.addView(controlView(purposeButton), matchWrap());
        feedbackButton = button("最近一次侧写反馈 · 尚未填写", "analytics.feedback", this::editFeedback);
        details.addView(controlView(feedbackButton), matchWrap());
        recording.setOnCheckedChangeListener((view, checked) -> {
            if (!binding) load(checked, false);
        });

        management.setTag("analytics.management");
        analysisControls = column();
        privacy.addView(analysisControls, matchWrap());
        clear = button("清空记录", "analytics.clear", this::confirmClear);
        privacy.addView(controlView(clear), matchWrap());
        body.addView(management, matchWrap());
        management.setVisibility(View.GONE);
        report = column();
        report.setTag("analytics.report");
        body.addView(report, matchWrap());
        dialog = new MiuixDialogBuilder(context, this.miuix).setTitle("本地数据分析")
                .setView(root).setNegativeButton("关闭", null).create();
        // MIUIX styles the initial form controls. Navigation uses the same compact layout in both hosts.
        root.addView(toolbar, 0, matchWrap());
        root.addView(navigationBar, 1, matchWrap());
        updateTabs();
        if (activity != null) dialog.setOwnerActivity(activity);
        dialog.setOnShowListener(ignored -> {
            diagnostic("ui_open", null, 0);
            if (!this.miuix && activity != null) HostDialogBounds.install(activity, dialog, true);
            load(null, false);
        });
        dialog.setOnDismissListener(ignored -> close());
        root.addOnAttachStateChangeListener(new View.OnAttachStateChangeListener() {
            @Override public void onViewAttachedToWindow(View view) { }
            @Override public void onViewDetachedFromWindow(View view) { close(); }
        });
        ModuleTheme.bind(root);
    }

    public Dialog dialog() { return dialog; }

    private static Consumer<String> diagnosticSink(Consumer<String> sink) {
        return message -> {
            try {
                String safe = "[analytics] " + message;
                if (sink == null) DouAiLog.legacy(4, "DouAi.Analytics", safe, null);
                else sink.accept(safe);
            } catch (RuntimeException ignored) { /* Diagnostics must not affect host UI or requests. */ }
        };
    }

    private void diagnostic(String stage, AnalyticsAiAnalysis.AnalysisFailure.Kind kind, int status) {
        diagnostics.accept("stage=" + stage + " kind=" + (kind == null ? "NONE" : kind.name())
                + " status=" + status + " chars=0");
    }

    private Button navButton(String title, String tag, Runnable action) {
        Button button = new Button(context, null, android.R.attr.borderlessButtonStyle);
        button.setTag(tag);
        button.setText(title);
        button.setBackgroundTintList(null);
        button.setTextColor(TEXT);
        button.setTextSize(15);
        button.setPadding(0, 0, 0, 0);
        button.setMinWidth(0);
        button.setMinimumWidth(0);
        button.setAllCaps(false);
        button.setSingleLine();
        int maxSp = Math.max(11, Math.min(16, (int) (22 / context.getResources().getConfiguration().fontScale)));
        button.setAutoSizeTextTypeUniformWithConfiguration(10, maxSp, 1, android.util.TypedValue.COMPLEX_UNIT_SP);
        button.setOnClickListener(v -> action.run());
        return button;
    }

    private void addTab(LinearLayout bar, String key, String title) {
        Button tab = navButton(title, "analytics.tab." + key, () -> selectPage(key));
        tabs.put(key, tab);
        bar.addView(tab, new LinearLayout.LayoutParams(0, dp(48), 1));
    }

    private void updateTabs() {
        for (var entry : tabs.entrySet()) {
            Button tab = entry.getValue();
            boolean active = page.equals(entry.getKey());
            tab.setSelected(active);
            tab.setTypeface(Typeface.DEFAULT, active ? Typeface.BOLD : Typeface.NORMAL);
            tab.setTextColor(active ? 0xFF005EA6 : TEXT);
            tab.setPaintFlags(active ? tab.getPaintFlags() | Paint.UNDERLINE_TEXT_FLAG
                    : tab.getPaintFlags() & ~Paint.UNDERLINE_TEXT_FLAG);
            tab.setContentDescription(tab.getText() + (active ? "，当前分区" : "，查看分区"));
            tab.setBackground(new android.graphics.drawable.RippleDrawable(
                    android.content.res.ColorStateList.valueOf(0x260070DB),
                    rounded(active ? 0xFFE0EFFF : Color.TRANSPARENT, 16), null));
        }
    }

    private String period() {
        if (currentSnapshot == null || currentSnapshot.portrait.startDate.isEmpty()) return rangeLabel(days);
        var portrait = currentSnapshot.portrait;
        return portrait.startDate.equals(portrait.endDate) ? portrait.endDate : portrait.startDate + " 至 " + portrait.endDate;
    }

    private void chooseRange() {
        int selected = 0;
        for (int i = 0; i < RANGES.length; i++) if (days == RANGES[i]) selected = i;
        showMenu(new MiuixDialogBuilder(context, miuix).setTitle("统计范围 · " + period())
                .setSingleChoiceItems(RANGE_LABELS, selected, (shown, index) -> {
                    shown.dismiss();
                    selectRange(RANGES[index]);
                }).setNegativeButton("取消", null).create());
    }

    private void selectRange(int range) {
        if (closed || days == range) return;
        days = range;
        positions.clear();
        expandedSections.keySet().removeIf(key -> !"settings".equals(key));
        scope.setText(android.text.TextUtils.concat(range == 1 ? "今天" : range == 0 ? "全部" : range + " 天", " ⌄"));
        scope.setContentDescription("统计范围，" + rangeLabel(days));
        load(null, false);
    }

    private void showMenu(Dialog shown) {
        if (closed || menu != null) return;
        menu = shown;
        shown.setOnDismissListener(ignored -> { if (menu == shown) menu = null; });
        shown.show();
        if (!miuix && activity != null) HostDialogBounds.install(activity, shown, true);
    }

    private void openMenu() {
        List<String> labels = new ArrayList<>();
        List<Runnable> actions = new ArrayList<>();
        if (hasAnalysisData(currentSnapshot)) {
            if (analysisOperation != null || managementOpen || !page.equals("overview")) {
                labels.add(analysisOperation == null ? "AI 解读" : "AI 解读进度");
                actions.add(this::jumpToAnalysis);
            }
            if (analysisOperation == null && imageOperation == null) {
                labels.add("导出与分享");
                actions.add(this::shareReportImage);
            }
            if (analysisOperation == null && !savingReport && savedReportId == null) {
                labels.add("保存到历史报告");
                actions.add(this::saveReport);
            }
            if (analysisOperation == null && analysisSettings != null && analysisService.isConfigured()) {
                labels.add("追问当前报告");
                actions.add(this::askCurrentReport);
            }
        }
        labels.add("历史报告");
        actions.add(this::openHistory);
        if (recording.isEnabled()) {
            labels.add("刷新数据");
            actions.add(this::refreshReport);
        }
        labels.add("帮助");
        actions.add(() -> showMenu(new HelpDialog(context, miuix, "analytics").dialog()));
        showMenu(new MiuixDialogBuilder(context, miuix).setTitle("报告操作")
                .setItems(labels.toArray(new String[0]), (shown, index) -> {
                    if (closed || menu != shown) return;
                    menu = null;
                    shown.dismiss();
                    actions.get(index).run();
                })
                .setNegativeButton("取消", null).create());
    }

    private void jumpToAnalysis() {
        selectPage("overview");
        restore(reportSections.get("analysis"), 0);
    }

    private void refreshReport() {
        if (!managementOpen) rememberPosition();
        load(null, false);
    }

    /** Work captures only application-backed storage and a weak view reference. */
    private void load(Boolean nextEnabled, boolean erase) {
        load(nextEnabled, erase, null);
    }

    private void load(Boolean nextEnabled, boolean erase, Consumer<Source> contextChange) {
        if (closed) return;
        cancelImageExport();
        resumePeriod = false;
        if (erase) positions.clear();
        // A new snapshot must never be paired with an interpretation of older chart values.
        resetAnalysis();
        int request = ++generation;
        int range = days;
        recording.setEnabled(false);
        clear.setEnabled(false);
        purposeButton.setEnabled(false);
        feedbackButton.setEnabled(false);
        status.setVisibility(View.VISIBLE);
        status.setText(erase ? "正在清空本地记录…" : "正在读取本地记录…");
        currentSnapshot = null;
        analysisBody = null;
        chartAnalysisSlots.clear();
        reportSections.clear();
        analysisOwners.clear();
        pages.clear();
        navigation++;
        report.removeAllViews();
        Source data = source;
        Handler dispatcher = main;
        WeakReference<LocalAnalyticsDialog> target = new WeakReference<>(this);
        Runnable read = () -> {
            AnalyticsSnapshot snapshot = null;
            boolean recordingEnabled = false;
            boolean failed = false;
            LocalPortraitContext.State localContext = null;
            try {
                if (contextChange != null) contextChange.accept(data);
                if (nextEnabled != null) data.setEnabled(nextEnabled);
                if (erase) data.clear();
                snapshot = data.snapshot(range);
                localContext = data.portraitContext();
            } catch (RuntimeException failure) {
                failed = true;
            }
            try {
                // Storage may disable collection after a write/read failure.
                recordingEnabled = data.isEnabled();
            } catch (RuntimeException failure) {
                failed = true;
            }
            AnalyticsSnapshot result = snapshot;
            boolean state = recordingEnabled;
            boolean error = failed;
            LocalPortraitContext.State resultContext = localContext;
            dispatcher.post(() -> {
                LocalAnalyticsDialog page = target.get();
                if (page != null && !page.closed && request == page.generation) {
                    page.loaded(result, state, error, resultContext);
                }
            });
        };
        if (nextEnabled != null || erase || contextChange != null) {
            cancelPendingRead();
            worker.execute(read);
        } else if (pendingRead == null || !pendingRead.replace(read)) {
            // A feedback boundary keeps its earlier read, until a newer range supersedes it.
            cancelPendingRead();
            pendingRead = new PendingRead(read);
            worker.execute(pendingRead);
        }
    }

    private void cancelPendingRead() {
        if (pendingRead != null) pendingRead.cancel();
        pendingRead = null;
    }

    /** Only unstarted reads are replaceable; confirmed mutations remain on the worker's FIFO. */
    private static final class PendingRead implements Runnable {
        private Runnable read;
        private boolean started;
        private boolean sealed;
        PendingRead(Runnable read) { this.read = read; }
        synchronized boolean replace(Runnable next) {
            if (started || sealed) return false;
            read = next;
            return true;
        }
        synchronized void cancel() { if (!started) read = null; }
        synchronized void seal() { sealed = true; }
        @Override public void run() {
            Runnable action;
            synchronized (this) {
                started = true;
                action = read;
                read = null;
            }
            if (action != null) action.run();
        }
    }

    private void loaded(AnalyticsSnapshot snapshot, boolean state, boolean error,
                        LocalPortraitContext.State localContext) {
        recording.setEnabled(true);
        clear.setEnabled(true);
        currentContext = localContext;
        purposeButton.setEnabled(true);
        feedbackButton.setEnabled(true);
        purposeButton.setText(localContext == null || localContext.purpose.isEmpty() ? "我的使用目的 · 可选" : "我的使用目的 · 已填写");
        feedbackButton.setText("最近一次侧写反馈 · " + (localContext == null || localContext.feedback.isEmpty() ? "尚未填写" : localContext.feedback));
        binding = true;
        enabled = state;
        recording.setChecked(enabled);
        binding = false;
        if (error || snapshot == null) {
            showManagement();
            renderAnalysisSettings();
            status.setText("本地记录读取失败。");
            return;
        }
        status.setText((enabled ? "正在本地记录" : "记录已关闭") + " · " + rangeLabel(days));
        render(focused(snapshot));
        scope.setContentDescription("统计范围，" + rangeLabel(days) + "，" + period());
        if (resumePeriod) {
            resumePeriod = false;
            showExport(true);
        }
    }

    private void confirmClear() {
        if (closed || clearConfirmation != null) return;
        clearConfirmation = new MiuixDialogBuilder(context, miuix)
                .setTitle("清空全部本地分析记录？")
                .setMessage("将删除所有时间范围的浏览记录、功能使用记录、使用目的、历史报告和反馈，无法撤销。记录开关保持当前状态。")
                .setNegativeButton("取消", null)
                .setPositiveButton("清空全部", (ignored, which) -> load(null, true))
                .create();
        clearConfirmation.setOnDismissListener(ignored -> clearConfirmation = null);
        clearConfirmation.setOnShowListener(ignored -> {
            if (!miuix && activity != null) HostDialogBounds.install(activity, clearConfirmation, true);
        });
        clearConfirmation.show();
    }

    private void editPurpose() {
        if (closed || contextDialog != null) return;
        EditText input = miuix ? MiuixFormControls.input(context, "我的使用目的",
                currentContext == null ? "" : currentContext.purpose, false) : new EditText(context);
        input.setTag("analytics.purpose.input");
        input.setMinLines(3); input.setMaxLines(6); input.setTextSize(14);
        input.setHint("例如：放松、学习摄影、找做饭灵感。可以留空。");
        input.setText(currentContext == null ? "" : currentContext.purpose);
        input.setFilters(new android.text.InputFilter[] {new android.text.InputFilter.LengthFilter(240)});
        contextDialog = new MiuixDialogBuilder(context, miuix)
                .setTitle("我的使用目的")
                .setView(controlView(input)).setNegativeButton("取消", null)
                .setPositiveButton("保存", (dialog, which) -> {
                    String value = input.getText().toString().trim();
                    load(null, false, data -> data.purpose(value));
                }).create();
        showContextDialog();
    }

    private void editFeedback() {
        if (closed || contextDialog != null) return;
        String[] values = {"符合", "部分符合", "不符合", "清除反馈"};
        contextDialog = new MiuixDialogBuilder(context, miuix)
                .setTitle("当前侧写与你的感受符合吗？")
                .setItems(values, (dialog, index) -> {
                    String value = index == 3 ? "" : values[index];
                    saveFeedback(value);
                }).setNegativeButton("取消", null).create();
        showContextDialog();
    }

    /** Rating describes the already displayed result; it must not invalidate that result. */
    private void saveFeedback(String value) {
        if (closed) return;
        // Retain an outstanding range read, but never replace it across this mutation.
        if (pendingRead != null) pendingRead.seal();
        int request = generation;
        feedbackButton.setEnabled(false);
        Source data = source;
        Handler dispatcher = main;
        WeakReference<LocalAnalyticsDialog> target = new WeakReference<>(this);
        worker.execute(() -> {
            LocalPortraitContext.State savedContext = null;
            boolean failed = false;
            try {
                data.feedback(value);
                savedContext = data.portraitContext();
            } catch (RuntimeException failure) {
                failed = true;
            }
            LocalPortraitContext.State result = savedContext;
            boolean error = failed;
            dispatcher.post(() -> {
                LocalAnalyticsDialog page = target.get();
                if (page == null || page.closed || page.generation != request) return;
                page.feedbackButton.setEnabled(true);
                if (error) {
                    page.feedbackButton.setText("反馈保存未确认 · 点击重试");
                } else {
                    if (result != null) page.currentContext = result;
                    page.feedbackButton.setText("最近一次侧写反馈 · " + (value.isEmpty() ? "尚未填写" : value));
                }
            });
        });
    }

    private void showContextDialog() {
        AlertDialog shown = contextDialog;
        if (shown == null) return;
        shown.setOnDismissListener(ignored -> { if (contextDialog == shown) contextDialog = null; });
        shown.setOnShowListener(ignored -> {
            if (!miuix && activity != null) HostDialogBounds.install(activity, shown, true);
            if (shown.getWindow() != null) ModuleTheme.bind(shown.getWindow().getDecorView());
        });
        shown.show();
    }

    private void showManagement() {
        management.setVisibility(managementOpen ? View.VISIBLE : View.GONE);
        report.setVisibility(managementOpen ? View.GONE : View.VISIBLE);
        boolean hasData = hasAnalysisData(currentSnapshot);
        navigationBar.setVisibility(!managementOpen && hasData ? View.VISIBLE : View.GONE);
        if (currentSnapshot != null) status.setVisibility(!managementOpen && !enabled && hasData ? View.VISIBLE : View.GONE);
        manage.setText(managementOpen ? "返回报告" : "记录设置");
        manage.setContentDescription((enabled ? "正在本地记录" : "记录已关闭") + (managementOpen ? "，收起设置" : "，打开记录与分析设置"));
        manage.setSelected(managementOpen);
    }

    private void toggleManagement() {
        if (!managementOpen) rememberPosition();
        managementOpen = !managementOpen;
        showManagement();
        if (managementOpen) restore(null, 0);
        else restorePosition();
    }

    private AnalyticsSnapshot focused(AnalyticsSnapshot data) {
        return analysisSettings == null ? data : data.focused(AnalyticsAiSettings.secondaryPrompt(analysisSettings));
    }

    private void render(AnalyticsSnapshot data) {
        currentSnapshot = data;
        if (!hasAnalysisData(data)) {
            page = "overview";
            positions.clear();
            updateTabs();
        }
        report.removeAllViews();
        pages.clear();
        chartAnalysisSlots.clear();
        reportSections.clear();
        analysisOwners.clear();
        showManagement();
        // Keep the report actions available even while another section is open.
        mount("overview");
        if (!page.equals("overview")) mount(page);
        if (analysisBody == null) renderAnalysisSettings();
        else renderAnalysis();
        restorePosition();
    }

    private void selectPage(String next) {
        if (closed) return;
        if (!managementOpen && page.equals(next)) return;
        if (!managementOpen) rememberPosition();
        managementOpen = false;
        showManagement();
        page = next;
        updateTabs();
        if (currentSnapshot != null) {
            mount(page);
            for (var entry : pages.entrySet())
                entry.getValue().setVisibility(page.equals(entry.getKey()) ? View.VISIBLE : View.GONE);
            restorePosition();
        }
        ModuleTheme.bind(root);
    }

    private void rememberPosition() {
        LinearLayout content = pages.get(page);
        if (content == null) return;
        for (int i = 0; i < content.getChildCount(); i++) {
            ReportSection section = (ReportSection) content.getChildAt(i);
            int offset = scroll.getScrollY() - top(section);
            if (offset < section.getHeight()) {
                positions.put(page, new Position(section.key, offset));
                return;
            }
        }
    }

    private int top(View anchor) {
        android.graphics.Rect bounds = new android.graphics.Rect();
        anchor.getDrawingRect(bounds);
        scroll.offsetDescendantRectToMyCoords(anchor, bounds);
        return bounds.top;
    }

    private void restorePosition() {
        Position saved = managementOpen ? null : positions.get(page);
        restore(saved == null ? null : reportSections.get(saved.key()), saved == null ? 0 : saved.offset());
    }

    private void restore(View anchor, int offset) {
        int token = ++navigation;
        if (anchor == null) {
            scroll.scrollTo(0, 0);
            return;
        }
        Runnable apply = () -> {
            if (!closed && token == navigation && anchor.isShown())
                scroll.scrollTo(0, Math.max(0, top(anchor) + Math.min(offset, anchor.getHeight() - 1)));
        };
        if (!scroll.isLayoutRequested()) apply.run();
        else androidx.core.view.OneShotPreDrawListener.add(scroll, apply);
    }

    private void mount(String key) {
        if (pages.containsKey(key)) return;
        AnalyticsSnapshot data = currentSnapshot;
        LinearLayout parent = column();
        parent.setTag("analytics.page." + key);
        parent.setVisibility(key.equals(page) ? View.VISIBLE : View.GONE);
        report.addView(parent, matchWrap());
        pages.put(key, parent);
        if ("overview".equals(key)) {
            overview(data, parent);
        } else if (!data.portrait.days.isEmpty() || data.portrait.evidence.hasStories()) {
            portraitViews(data, parent).page(key);
        } else if (hasAnalysisData(data)) {
            switch (key) {
                case "interest" -> typesDetails(data, parent);
                case "rhythm" -> hoursDetails(data, parent);
                case "changes" -> trendDetails(data, parent);
                case "actions" -> attachAnalysis(ranking(parent, "features", "模块功能排行 Top 10",
                        data.features, "暂无模块功能使用记录"), "features");
            }
        }
        if (parent.getChildCount() == 0) {
            caption(section(parent, key + ".empty", tabs.get(key).getText().toString()), "本期暂无相关记录");
        }
        updateSectionSummaries(data);
    }

    private void overview(AnalyticsSnapshot data, LinearLayout parent) {
        if (!hasAnalysisData(data)) {
            LinearLayout start = section(parent, "overview", enabled ? "本期暂无记录" : "本地记录已关闭");
            start.setTag("analytics.empty");
            Button action = enabled ? primaryButton("刷新数据", "analytics.empty.refresh", ignored -> refreshReport())
                    : primaryButton("开启本地记录", "analytics.empty.enable", ignored -> load(true, false));
            start.addView(controlView(action), matchWrap());
            return;
        }
        boolean stories = data.portrait.evidence.hasStories();
        LinearLayout overview = section(parent, "overview", "浏览概览");
        if (stories) {
            LinearLayout counts = new LinearLayout(context);
            if (context.getResources().getConfiguration().fontScale >= 1.5f || data.totalViews > 99999)
                counts.setOrientation(LinearLayout.VERTICAL);
            figure(counts, "浏览次数", data.totalViews);
            figure(counts, "不同作品", data.uniqueWorks);
            figure(counts, "浏览日", data.portrait.browseDays);
            overview.addView(counts, matchWrap());
        } else {
            caption(overview, period());
            metric(overview, "刷到次数", data.totalViews);
            metric(overview, "不同作品", data.uniqueWorks);
            metric(overview, "模块功能使用", data.totalFeatureUses);
        }
        if (data.advertisementViews > 0) metric(overview, "其中广告作品", data.advertisementViews);
        if (!stories) attachAnalysis(overview, "overview");
        ReportSection analysis = section(parent, "analysis", "AI 解读");
        analysis.header.setVisibility(View.GONE);
        analysis.details.setPadding(0, 0, 0, 0);
        if (stories) attachAnalysis(analysis, "portrait");
        analysis.setTag("analytics.analysis.card");
        analysisBody = column();
        analysis.addView(analysisBody, matchWrap());
        if (stories) {
            portraitViews(data, parent).page("overview");
            attachAnalysis(reportSections.get("story"), "overview");
        } else if (!data.portrait.days.isEmpty()) portraitViews(data, parent).overview();
        if (!data.portrait.days.isEmpty() && !data.features.isEmpty())
            ranking(parent, "ranking", "模块功能排行 Top 10", data.features, "暂无模块功能使用记录");
        recentDetails(data, parent);
    }

    private void figure(LinearLayout row, String name, long count) {
        if (row.getOrientation() == LinearLayout.VERTICAL) {
            metric(row, name, count);
            return;
        }
        LinearLayout cell = column();
        cell.setContentDescription(name + "，" + number(count));
        cell.setGravity(Gravity.CENTER_HORIZONTAL);
        TextView value = text(number(count), 29, TEXT, true);
        value.setFontFeatureSettings("tnum");
        value.setGravity(Gravity.CENTER);
        value.setSingleLine();
        value.setAutoSizeTextTypeUniformWithConfiguration(15, 29, 1, android.util.TypedValue.COMPLEX_UNIT_SP);
        value.setMinHeight(dp(42));
        cell.addView(value, matchWrap());
        TextView label = text(name, 13, MUTED, false);
        label.setGravity(Gravity.CENTER);
        label.setPadding(0, 0, 0, dp(8));
        cell.addView(label, matchWrap());
        row.addView(cell, new LinearLayout.LayoutParams(0, -2, 1));
    }

    private PortraitReportViews portraitViews(AnalyticsSnapshot data, LinearLayout parent) {
        PortraitReportViews.Host portraitHost = new PortraitReportViews.Host() {
            @Override public LinearLayout section(String title) { return section("portrait", title); }
            @Override public LinearLayout section(String key, String title) {
                return LocalAnalyticsDialog.this.section(parent, key, title);
            }
            @Override public String explanation(String evidenceId) {
                return analysisResult == null ? "" : analysisResult.explanation(evidenceId);
            }
            @Override public void question(LinearLayout target, String title, String fact) {
                if (analysisSettings == null || !analysisService.isConfigured()) return;
                Button ask = navButton("追问这条  ›", "analytics.question", () -> askFinding(title, fact));
                ask.setContentDescription("追问这条，" + title);
                ask.setTextColor(ACCENT);
                target.addView(ask, new LinearLayout.LayoutParams(-1, dp(48)));
            }
            @Override public void analysis(LinearLayout section, String key) { attachAnalysis(section, key); }
            @Override public Button button(Context ignored) {
                return miuix ? MiuixFormControls.button(context) : new Button(context);
            }
            @Override public View controlView(View control) { return LocalAnalyticsDialog.this.controlView(control); }
        };
        return new PortraitReportViews(context, data.portrait, portraitHost);
    }

    private void trendDetails(AnalyticsSnapshot data, LinearLayout parent) {
        LinearLayout trend = section(parent, "trend", "浏览趋势");
        TextView trendValue = text("点击折线上的位置查看具体次数", 13, ACCENT, true);
        trendValue.setTag("analytics.trend.selection");
        trend.addView(trendValue, matchWrap());
        if (data.trend.isEmpty()) caption(trend, "暂无趋势数据");
        else {
            TrendChart chart = new TrendChart(context, data.trend, index -> {
                Bucket point = data.trend.get(index);
                trendValue.setText(point.label + " · " + number(point.count) + " 次");
                trendValue.announceForAccessibility(trendValue.getText());
            });
            chart.setTag("analytics.trend.chart");
            trend.addView(chart, new LinearLayout.LayoutParams(-1, dp(180)));
            long max = 0;
            String label = "";
            for (Bucket item : data.trend) if (item.count >= max) { max = item.count; label = item.label; }
            caption(trend, "共 " + number(data.totalViews) + " 次 · 最高 " + label + "：" + number(max) + " 次");
        }
        attachAnalysis(trend, "trend");
    }

    private void typesDetails(AnalyticsSnapshot data, LinearLayout parent) {
        LinearLayout types = section(parent, "types", "作品类型占比");
        long typeTotal = total(data.types);
        if (typeTotal > 0) {
            DonutChart donut = new DonutChart(context, data.types);
            donut.setTag("analytics.types.chart");
            types.addView(donut, new LinearLayout.LayoutParams(-1, dp(210)));
            int index = 0;
            for (Rank type : data.types) {
                LinearLayout row = new LinearLayout(context);
                row.setGravity(Gravity.CENTER_VERTICAL);
                View swatch = new View(context);
                swatch.setBackground(rounded(PALETTE[index++ % PALETTE.length], 3));
                row.addView(swatch, new LinearLayout.LayoutParams(dp(9), dp(9)));
                TextView label = text(type.label, 13, TEXT, false);
                label.setPadding(dp(8), dp(7), dp(4), dp(7));
                row.addView(label, new LinearLayout.LayoutParams(0, -2, 1));
                TextView value = text(number(type.count) + " · " + percent(type.count, typeTotal), 13, MUTED, false);
                row.addView(value, new LinearLayout.LayoutParams(-2, -2));
                row.setContentDescription(type.label + "，" + number(type.count) + " 次，占 " + percent(type.count, typeTotal));
                types.addView(row, matchWrap());
            }
        } else caption(types, "暂无作品类型数据");
        attachAnalysis(types, "types");
        attachAnalysis(ranking(parent, "authors", "作者排行 Top 10", data.authors, "暂无作者记录"), "authors");
        attachAnalysis(ranking(parent, "topics", "话题排行 Top 10", data.topics, "暂无话题记录"), "topics");
    }

    private void hoursDetails(AnalyticsSnapshot data, LinearLayout parent) {
        LinearLayout hours = section(parent, "hours", "浏览时段分布");
        HourChart histogram = new HourChart(context, data.hours);
        histogram.setTag("analytics.hours.chart");
        hours.addView(histogram, new LinearLayout.LayoutParams(-1, dp(180)));
        int peakHour = 0;
        for (int index = 1; index < data.hours.length; index++) if (data.hours[index] > data.hours[peakHour]) peakHour = index;
        caption(hours, data.totalViews == 0 ? "暂无浏览时段数据" : "按记录时的本地时间统计 · 最活跃 "
                + String.format(Locale.ROOT, "%02d:00", peakHour) + "，" + number(data.hours[peakHour]) + " 次");
        attachAnalysis(hours, "hours");
    }

    private void recentDetails(AnalyticsSnapshot data, LinearLayout parent) {
        ReportSection recent = section(parent, "recent", "最近记录");
        recent.buildOnOpen(() -> recentRows(data, recent));
        ReportSection history = section(parent, "history", "使用历程");
        history.buildOnOpen(() -> historyRows(data, history));
    }

    private void recentRows(AnalyticsSnapshot data, LinearLayout recent) {
        if (data.recent.isEmpty()) caption(recent, "暂无最近记录");
        for (Recent event : data.recent) {
            TextView label = text(event.label, 14, TEXT, false);
            label.setPadding(0, dp(8), 0, dp(2));
            recent.addView(label, matchWrap());
            caption(recent, formatDate(event.timestamp, "MM-dd HH:mm") + " · "
                    + ("feature".equals(event.kind) ? "模块功能" : "浏览作品"));
            View divider = new View(context);
            divider.setBackgroundColor(LINE);
            recent.addView(divider, new LinearLayout.LayoutParams(-1, dp(1)));
        }

    }

    private void historyRows(AnalyticsSnapshot data, LinearLayout history) {
        metric(history, "活跃天数", data.activeDays);
        metric(history, "连续活跃天数", data.currentStreak);
        TextView first = text("首次记录  " + (data.firstSeen == 0 ? "暂无" : formatDate(data.firstSeen, "yyyy/MM/dd")), 14, TEXT, true);
        history.addView(first, matchWrap());
    }

    private static String sectionPage(String key) {
        return switch (key) {
            case "topics", "types", "authors" -> "interest";
            case "hours", "associations" -> "rhythm";
            case "features" -> "actions";
            case "changes", "trend" -> "changes";
            default -> "overview";
        };
    }

    private static String resultKey(String key) {
        return switch (key) {
            case "changes" -> "contrasts";
            case "associations" -> "questions";
            default -> key;
        };
    }

    private void expandAnalyses() {
        List<String> labels = new ArrayList<>();
        List<String> keys = new ArrayList<>();
        String[] candidates = {"overview", "portrait", "topics", "types", "authors", "hours", "associations",
                "features", "changes", "trend"};
        String[] names = {"综合", "侧写", "话题", "类型", "作者", "时段", "关联问题", "行为与功能", "前后对照", "趋势"};
        for (int i = 0; i < candidates.length; i++) {
            String key = candidates[i];
            if (!analysisResult.hasSection(resultKey(key))) continue;
            keys.add(key);
            labels.add(tabs.get(sectionPage(key)).getText() + " · " + names[i]);
        }
        if (keys.isEmpty()) return;
        showMenu(new MiuixDialogBuilder(context, miuix).setTitle("查看分项解读")
                .setItems(labels.toArray(new String[0]), (ignored, index) -> {
                    String key = keys.get(index);
                    selectPage(sectionPage(key));
                    ReportSection owner = analysisOwners.get(key);
                    if (owner == null) { jumpToAnalysis(); return; }
                    owner.setExpanded(true);
                    restore(chartAnalysisSlots.get(key), -dp(12));
                }).setNegativeButton("取消", null).create());
    }

    private String reportDocument() {
        if (analysisResult != null && analyzedDocument != null && !analyzedDocument.isEmpty()) return analyzedDocument;
        return AnalyticsAiAnalysis.document(currentSnapshot, days, currentContext == null ? "" : currentContext.purpose);
    }

    private void requestAnalysis() {
        if (closed || analysisOperation != null || currentSnapshot == null || previewDialog != null
                || !hasAnalysisData(currentSnapshot)) return;
        int token = analysisGeneration;
        boolean resume = resumableAnalysis != null;
        AnalysisService.Request request;
        try {
            if (!analysisService.isConfigured()) throw new AnalyticsAiAnalysis.AnalysisFailure(
                    AnalyticsAiAnalysis.AnalysisFailure.Kind.PREPARE);
            String purpose = currentContext == null ? "" : currentContext.purpose;
            request = resume ? resumableAnalysis : analysisService.prepare(currentSnapshot, days, purpose);
        } catch (RuntimeException failure) {
            var safe = failure instanceof AnalyticsAiAnalysis.AnalysisFailure known ? known
                    : new AnalyticsAiAnalysis.AnalysisFailure(AnalyticsAiAnalysis.AnalysisFailure.Kind.PREPARE);
            analysisError = safe.safeMessage();
            diagnostic("ui_failed", safe.kind(), safe.httpStatus());
            renderAnalysis();
            return;
        }
        ScrollView scroll = new ScrollView(context);
        LinearLayout content = column();
        content.setPadding(dp(18), dp(8), dp(18), dp(12));
        scroll.addView(content);
        int first = request.partIndex();
        int count = request.partCount() - first;
        boolean staged = request.partCount() > 1;
        String title = resume ? "继续分步分析" : staged ? "分步分析" : "单次分析";
        String range = rangeLabel(days);
        if (!range.equals(period())) range += " · " + period();
        caption(content, range);
        caption(content, (resume ? "沿用原模型 · " : "模型 · ") + request.modelLabel());
        String charge = count == 1 ? "将发送 1 次请求，可能产生费用。"
                : "将依次发送 " + count + " 次请求，每次请求都可能单独计费。";
        TextView cost = text(charge, 15, TEXT, true);
        cost.setTag("analytics.preview.cost");
        content.addView(cost, matchWrap());
        caption(content, "发送内容包括本期统计、排行、已填写的使用目的和模型提示词。");
        if (staged) {
            TextView contextHint = text("最后一步会附上前两步已校验的结论和对应证据编号，结合趋势进行综合分析。",
                    14, TEXT, false);
            contextHint.setTag("analytics.preview.context");
            content.addView(contextHint, matchWrap());
        }
        for (int i = first; i < request.partCount(); i++) addStepPreview(content, request, i);
        reportTimeoutHint(content, request);
        AlertDialog shown = new MiuixDialogBuilder(context, miuix).setTitle(title)
                .setView(scroll).setNegativeButton("取消", null)
                .setPositiveButton("确认发送 " + count + " 次", (source, which) -> {
                    if (previewDialog != source || closed || token != analysisGeneration) return;
                    previewDialog = null;
                    AnalysisService.Request next = resume ? request.retryRemaining() : request;
                    if (next == null || next.partIndex() != first) {
                        if (next != null) next.cancel();
                        resumableAnalysis = null;
                        analysisError = "分步结果已失效，请重新分析。";
                        renderAnalysis();
                        return;
                    }
                    if (analysisResult != null) {
                        resetAnalysis();
                        showChartAnalyses();
                    }
                    beginAnalysis(next);
                }).create();
        previewDialog = shown;
        shown.setOnDismissListener(ignored -> {
            if (previewDialog == shown) {
                previewDialog = null;
                if (!resume) request.cancel();
            }
        });
        shown.show();
        if (!miuix && activity != null) HostDialogBounds.install(activity, shown, true);
        ModuleTheme.bind(scroll);
    }

    private TextView previewDocument(String document, String tag) {
        TextView payload = text(document, 13, TEXT, false);
        payload.setTag(tag);
        payload.setTextIsSelectable(true);
        return payload;
    }

    private void addStepPreview(LinearLayout content, AnalysisService.Request request, int index) {
        boolean single = request.partCount() == 1;
        String title = single ? "查看统计附件" : "第 " + (index + 1) + " 步 · " + request.partTitle(index);
        String tag = single ? "analytics.preview.document" : "analytics.preview.document." + index;
        TextView payload = previewDocument(request.previewDocument(index), tag);
        payload.setVisibility(View.GONE);
        TextView toggle = text(title + "   ›", 15, ACCENT, true);
        toggle.setTag("analytics.preview.step." + index);
        toggle.setContentDescription(title + "，已收起");
        toggle.setFocusable(true);
        toggle.setMinHeight(dp(48));
        toggle.setGravity(Gravity.CENTER_VERTICAL);
        toggle.setOnClickListener(view -> {
            boolean expand = payload.getVisibility() == View.GONE;
            payload.setVisibility(expand ? View.VISIBLE : View.GONE);
            toggle.setText(title + (expand ? "   ⌄" : "   ›"));
            toggle.setContentDescription(title + (expand ? "，已展开" : "，已收起"));
        });
        content.addView(toggle, matchWrap());
        content.addView(payload, matchWrap());
    }

    private void askCurrentReport() {
        if (closed || !hasAnalysisData(currentSnapshot) || analysisOperation != null) return;
        try { askReport(reportDocument(), rangeLabel(days), ""); }
        catch (AnalyticsAiAnalysis.AnalysisFailure failure) {
            jumpToAnalysis();
            reportNotice(failure.safeMessage());
        }
    }

    private void reportNotice(String message) {
        notice.setText(message);
        notice.setVisibility(message.isEmpty() ? View.GONE : View.VISIBLE);
        if (!message.isEmpty() && scroll.getScrollY() > dp(48))
            android.widget.Toast.makeText(context, message, android.widget.Toast.LENGTH_SHORT).show();
    }

    private void openHistory() {
        if (closed) return;
        historyDialog = new AnalyticsHistoryDialog(context, miuix, worker, (entry, feedback) ->
                askReport(entry.document, entry.range + " · " + formatDate(entry.generatedAt, "yyyy-MM-dd HH:mm"), feedback),
                removed -> {
                    if (savedReportId != null && (removed == null || savedReportId.equals(removed))) {
                        savedReportId = null;
                        reportNotice("");
                    }
                });
        historyDialog.show();
    }

    private void askReport(String document, String period, String feedback) {
        if (closed || analysisOperation != null) return;
        if (followUp != null) followUp.close();
        followUp = new AnalyticsFollowUpDialog(context, miuix, analysisSettings, analysisWorker, document, period, feedback);
        followUp.show();
    }

    private void askFinding(String title, String fact) {
        if (closed || currentSnapshot == null) return;
        if (analysisOperation != null) {
            android.widget.Toast.makeText(context, "请等待当前分析完成后再追问。", android.widget.Toast.LENGTH_SHORT).show();
            return;
        }
        try {
            String document = AnalyticsAiAnalysis.focusDocument(reportDocument(), title, fact);
            if (followUp != null) followUp.close();
            followUp = new AnalyticsFollowUpDialog(context, miuix, analysisSettings, analysisWorker, document,
                    period(), "", title, fact);
            followUp.show();
        } catch (AnalyticsAiAnalysis.AnalysisFailure failure) {
            android.widget.Toast.makeText(context, failure.safeMessage(), android.widget.Toast.LENGTH_LONG).show();
        }
    }

    private void saveReport() {
        if (closed || !hasAnalysisData(currentSnapshot) || analysisOperation != null || savingReport || savedReportId != null) return;
        String document;
        try { document = reportDocument(); }
        catch (AnalyticsAiAnalysis.AnalysisFailure failure) { reportNotice(failure.safeMessage()); return; }
        savingReport = true;
        reportNotice("正在保存到历史报告…");
        int token = analysisGeneration;
        Context app = context.getApplicationContext();
        AnalyticsAiAnalysis.Result result = analysisResult;
        long timestamp = result == null ? System.currentTimeMillis() : analyzedAt;
        String model = result == null ? "本地统计" : analyzedModel;
        String period = rangeLabel(days);
        Handler dispatcher = main;
        WeakReference<LocalAnalyticsDialog> target = new WeakReference<>(this);
        worker.execute(() -> {
            String saved = null;
            try { saved = AnalyticsHistory.save(app, document, period, timestamp, model, result).id; }
            catch (RuntimeException failure) { DouAiLog.failure("analytics_history", "save", failure); }
            String id = saved;
            dispatcher.post(() -> {
                LocalAnalyticsDialog page = target.get();
                if (page == null || page.closed || token != page.analysisGeneration) return;
                page.savingReport = false;
                page.savedReportId = id;
                page.reportNotice(id == null ? "保存失败，请在「更多」中重试。" : "已保存到历史报告");
            });
        });
    }

    private void reportTimeoutHint(LinearLayout parent, AnalysisService.Request request) {
        if (request.timeoutSeconds() <= 0) return;
        String policy = String.format(Locale.CHINA,
                request.partCount() > 1 ? "首次响应 %d 秒 · 每步上限 %d 秒" : "首次响应 %d 秒 · 总时限 %d 秒",
                request.timeoutSeconds(), request.maxWaitSeconds());
        TextView hint = text(policy, 13, MUTED, false);
        hint.setTag("analytics.analysis.timeout");
        hint.setLineSpacing(dp(3), 1);
        hint.setPadding(0, dp(6), 0, dp(6));
        parent.addView(hint, matchWrap());
    }

    private void showAnalysisProgress(AnalysisOperation operation) {
        AnalysisService.Request request = operation.request;
        boolean staged = request.partCount() > 1;
        TextView stage = text(request.progressLabel(), 15, ACCENT, true);
        stage.setTag("analytics.analysis.progress");
        analysisBody.addView(stage, matchWrap());
        if (request.timeoutSeconds() <= 0) return;
        TextView estimate = text("", 15, TEXT, true);
        estimate.setPadding(0, dp(8), 0, dp(3));
        estimate.setTag("analytics.analysis.estimate");
        analysisBody.addView(estimate, matchWrap());
        TextView timing = text("", 14, TEXT, false);
        timing.setTag("analytics.analysis.timing");
        timing.setFontFeatureSettings("tnum");
        analysisBody.addView(timing, matchWrap());
        reportTimeoutHint(analysisBody, request);
        // The character count and timers change every second. Keep them readable on demand.
        analysisProgress = new Runnable() {
            @Override public void run() {
                if (closed || analysisProgress != this || operation != analysisOperation || operation.cancelled
                        || stage.getParent() != analysisBody) return;
                String label = request.progressLabel();
                if (!label.contentEquals(stage.getText())) stage.setText(label);
                int left = request.remainingSeconds();
                long elapsed = request.elapsedSeconds();
                String clock = String.format(Locale.CHINA, staged ? "累计已用 %d 秒 · 本步最多再等 %d 秒"
                        : "已用 %d 秒 · 当前最多再等 %d 秒", elapsed, left);
                if (!clock.contentEquals(timing.getText())) timing.setText(clock);
                String eta = request.estimateLabel();
                if (eta.isEmpty()) eta = "暂时无法估计完成时间";
                if (!eta.contentEquals(estimate.getText())) estimate.setText(eta);
                if (staged || (left > 0 && elapsed < request.maxWaitSeconds())) main.postDelayed(this, 1000);
            }
        };
        analysisProgress.run();
    }

    private void stopAnalysisProgress() {
        if (analysisProgress != null) main.removeCallbacks(analysisProgress);
        analysisProgress = null;
    }

    private void renderAnalysis() {
        if (closed || analysisBody == null) return;
        stopAnalysisProgress();
        analysisBody.removeAllViews();
        renderAnalysisSettings();
        if (analysisResult != null) {
            caption(analysisBody, analysisResult.statusLabel() + " · " + analyzedModel + " · " + formatDate(analyzedAt, "MM-dd HH:mm"));
            if (analysisResult.hasAiText()) {
                LinearLayout reading = column();
                reading.setVisibility(View.GONE);
                TextView result = text(analysisResult.shareText(), 14, TEXT, false);
                result.setTag("analytics.analysis.result");
                result.setTextIsSelectable(true);
                result.setLineSpacing(dp(4), 1);
                result.setAccessibilityLiveRegion(View.ACCESSIBILITY_LIVE_REGION_POLITE);
                Button full = primaryButton("阅读完整解读", "analytics.analysis.full", view -> {
                    boolean open = reading.getVisibility() != View.VISIBLE;
                    reading.setVisibility(open ? View.VISIBLE : View.GONE);
                    ((Button) view).setText(open ? "收起完整解读" : "阅读完整解读");
                });
                analysisBody.addView(controlView(full), matchWrap());
                Button expand = button("查看分项解读", "analytics.analysis.expand", this::expandAnalyses);
                Button share = button("分享分析文字", "analytics.analysis.share", this::shareAnalysis);
                reading.addView(controlView(expand), matchWrap());
                result.setPadding(0, dp(10), 0, dp(12));
                reading.addView(result, matchWrap());
                reading.addView(controlView(share), matchWrap());
                analysisBody.addView(reading, matchWrap());
            }
            if (!analysisResult.hasAiText() || analysisResult.partial()) {
                caption(analysisBody, analysisResult.partial() ? "已保留可核对的内容。" : "模型没有提供可核对的解读，图表和本地发现仍可查看。");
                Button retry = button("重新请求 AI 分析", "analytics.analysis.retry", this::requestAnalysis);
                analysisBody.addView(controlView(retry), matchWrap());
            }
        } else {
            if (analysisOperation != null) {
                AnalysisOperation active = analysisOperation;
                showAnalysisProgress(active);
                analysisBody.addView(controlView(button("取消分析", "analytics.analysis.cancel", () -> {
                    if (active != analysisOperation) return;
                    resetAnalysis();
                    if (active.request.partCount() > 1 && (active.started || active.request.partIndex() > 0))
                        resumableAnalysis = active.request;
                    analysisError = resumableAnalysis == null ? "已取消分析，可重新请求。"
                            : "已取消分析，后续步骤已停止。已发送的请求无法撤回。";
                    renderAnalysis();
                })), new LinearLayout.LayoutParams(-1, dp(52)));
            } else {
                if (analysisError != null) {
                    TextView error = text(analysisError, 13, MUTED, false);
                    error.setTag("analytics.analysis.error");
                    error.setAccessibilityLiveRegion(View.ACCESSIBILITY_LIVE_REGION_POLITE);
                    analysisBody.addView(error, matchWrap());
                }
                if (analysisService.isConfigured()) {
                    boolean resume = resumableAnalysis != null;
                    String label = resume ? "从第 " + (resumableAnalysis.partIndex() + 1) + " 步继续"
                            : analysisError == null ? "请求 AI 分析" : "重新请求 AI 分析";
                    Button request = primaryButton(label, resume ? "analytics.analysis.resume" : "analytics.analysis.request",
                            ignored -> requestAnalysis());
                    analysisBody.addView(controlView(request), matchWrap());
                } else {
                    showModelSetup();
                }
            }
        }
        ModuleTheme.bind(root);
    }

    private void showModelSetup() {
        try {
            if (analysisSettings != null && !AiModelSettings.read(analysisSettings).configs.isEmpty()) {
                Button choose = primaryButton("选择分析模型", "analytics.analysis.choose", ignored -> chooseAnalysisModel());
                analysisBody.addView(controlView(choose), matchWrap());
                return;
            }
        } catch (IllegalArgumentException invalid) {
            caption(analysisBody, "模型配置读取失败");
            return;
        }
        caption(analysisBody, "未配置 AI 模型");
    }

    private boolean canEditAnalysisSettings() {
        return !closed && analysisSettings != null && analysisOperation == null;
    }

    private void renderAnalysisSettings() {
        analysisControls.removeAllViews();
        if (analysisSettings == null) return;
        Button model = button("模型配置 · " + analysisModelPreview(), "analytics.analysis.model", this::chooseAnalysisModel);
        model.setEnabled(canEditAnalysisSettings());
        analysisControls.addView(controlView(model), matchWrap());
        String savedPrompt = analysisSettings.getString(AnalyticsAiSettings.SECONDARY_PROMPT, "");
        boolean custom = savedPrompt != null && !savedPrompt.trim().isEmpty();
        Button prompt = button("二级提示词 · " + (custom ? "已自定义" : "默认"),
                "analytics.analysis.prompt", this::editAnalysisPrompt);
        prompt.setEnabled(canEditAnalysisSettings());
        analysisControls.addView(controlView(prompt), matchWrap());
        if (!custom) return;
        Button reset = button("恢复默认二级提示词", "analytics.analysis.prompt.reset", () -> {
            if (!canEditAnalysisSettings()) return;
            analysisSettings.putString(AnalyticsAiSettings.SECONDARY_PROMPT, "");
            analysisSettingsChanged();
        });
        reset.setEnabled(canEditAnalysisSettings());
        analysisControls.addView(controlView(reset), matchWrap());
    }

    private String analysisModelPreview() {
        String selected = analysisSettings.getString(AnalyticsAiSettings.MODEL_ID, "");
        try {
            AiModelConfig config = AnalyticsAiSettings.models(analysisSettings).selected();
            return (selected == null || selected.isEmpty() ? "跟随全局 · " : "") + analysisModelLabel(config);
        } catch (RuntimeException ignored) {
            return selected == null || selected.isEmpty() ? "跟随全局（未选择模型）" : "所选配置不可用";
        }
    }

    private static String analysisModelLabel(AiModelConfig config) {
        return config.name + " · " + config.modelName + " · " + (config.streaming() ? "流式" : "非流式");
    }

    private void chooseAnalysisModel() {
        if (!canEditAnalysisSettings() || analysisSettingsDialog != null) return;
        AiModelSettings settings;
        try { settings = AiModelSettings.read(analysisSettings); }
        catch (RuntimeException ignored) {
            analysisError = "模型配置无法读取，请在 AI 模型设置中检查。";
            renderAnalysis();
            return;
        }
        List<String> ids = new ArrayList<>(), labels = new ArrayList<>();
        ids.add(""); labels.add("跟随全局模型");
        for (AiModelConfig config : settings.configs) {
            ids.add(config.id); labels.add(analysisModelLabel(config));
        }
        int selected = ids.indexOf(analysisSettings.getString(AnalyticsAiSettings.MODEL_ID, ""));
        Dialog chooser = new MiuixDialogBuilder(context, miuix).setTitle("本地数据分析使用的模型")
                .setSingleChoiceItems(labels.toArray(new String[0]), selected, (shown, which) -> {
                    if (canEditAnalysisSettings()) {
                        analysisSettings.putString(AnalyticsAiSettings.MODEL_ID, ids.get(which));
                        analysisSettingsChanged();
                    }
                    shown.dismiss();
                }).setNegativeButton("取消", null).create();
        showAnalysisSettingsDialog(chooser);
    }

    private void editAnalysisPrompt() {
        if (!canEditAnalysisSettings() || analysisSettingsDialog != null) return;
        PromptEditorDialog editor = new PromptEditorDialog(context, "本地数据分析二级提示词",
                AnalyticsAiSettings.secondaryPrompt(analysisSettings), value -> {
                    if (!canEditAnalysisSettings()) return;
                    analysisSettings.putString(AnalyticsAiSettings.SECONDARY_PROMPT, value);
                    analysisSettingsChanged();
                }, miuix);
        showAnalysisSettingsDialog(editor);
    }

    private void showAnalysisSettingsDialog(Dialog shown) {
        analysisSettingsDialog = shown;
        shown.setOnDismissListener(ignored -> {
            if (analysisSettingsDialog == shown) analysisSettingsDialog = null;
        });
        if (shown instanceof AlertDialog) shown.setOnShowListener(ignored -> {
            if (!miuix && activity != null) HostDialogBounds.install(activity, shown, true);
            if (shown.getWindow() != null) ModuleTheme.bind(shown.getWindow().getDecorView());
        });
        shown.show();
    }

    private void analysisSettingsChanged() {
        cancelImageExport();
        resetAnalysis();
        if (currentSnapshot != null) render(focused(currentSnapshot));
    }

    private void attachAnalysis(LinearLayout chartCard, String key) {
        if (chartAnalysisSlots.containsKey(key)) return;
        chartCard.setTag("analytics.chartcard." + key);
        LinearLayout slot = column();
        slot.setTag("analytics.analysis.section." + key);
        chartCard.addView(slot, matchWrap());
        chartAnalysisSlots.put(key, slot);
        if (chartCard instanceof ReportSection) analysisOwners.put(key, (ReportSection) chartCard);
        renderChartAnalysis(key, slot);
    }

    private void renderChartAnalysis(String key, LinearLayout slot) {
        slot.removeAllViews();
        ReportSection owner = analysisOwners.get(key);
        String resultKey = resultKey(key);
        if (analysisResult == null || !analysisResult.hasSection(resultKey)) return;
        if (owner != reportSections.get("analysis")) {
            TextView heading = text("AI 解读", 13, ACCENT, true);
            heading.setPadding(0, dp(16), 0, dp(4));
            slot.addView(heading, matchWrap());
            caption(slot, "基于 " + formatDate(analyzedAt, "MM-dd HH:mm") + " 请求时的图表统计");
        }
        String content;
        switch (key) {
            case "overview": content = analysisResult.overview; break;
            case "trend": content = analysisResult.trend; break;
            case "types": content = analysisResult.types; break;
            case "authors": content = analysisResult.authors; break;
            case "topics": content = analysisResult.topics; break;
            case "features": content = analysisResult.features; break;
            case "hours": content = analysisResult.hours; break;
            case "portrait": content = analysisResult.portraitTitle + "\n\n" + analysisResult.portrait; break;
            case "changes": content = analysisResult.contrasts; break;
            case "associations": content = analysisResult.questions; break;
            default: return;
        }
        TextView result = text(content, 14, TEXT, false);
        result.setTag("analytics.analysis.text." + key);
        result.setTextIsSelectable(true);
        result.setLineSpacing(dp(4), 1);
        slot.addView(result, matchWrap());
        if (owner != null) owner.setHasAnalysis(true);
    }

    private void showChartAnalyses() {
        if (!managementOpen) rememberPosition();
        List<com.douai.module.analytics.PortraitEvidence.Observation> findings = currentSnapshot.portrait.evidence.observations;
        for (int i = 0; i < findings.size(); i++) {
            String prose = analysisResult == null ? "" : analysisResult.explanation(findings.get(i).id);
            for (String key : List.of("story", "interaction", "exposure")) {
                TextView explanation = root.findViewWithTag("analytics." + key + ".explanation." + i);
                if (explanation == null) continue;
                String label = "story".equals(key) ? "AI 解读 · " : "关联发现的 AI 解读 · ";
                explanation.setText(prose.isEmpty() ? "" : label + prose);
                explanation.setVisibility(prose.isEmpty() ? View.GONE : View.VISIBLE);
            }
        }
        // Update each existing chart in place: its selection and accessibility focus survive.
        for (ReportSection owner : analysisOwners.values()) owner.setHasAnalysis(false);
        for (Map.Entry<String, LinearLayout> entry : chartAnalysisSlots.entrySet()) {
            renderChartAnalysis(entry.getKey(), entry.getValue());
        }
        renderAnalysis();
        if (!managementOpen) restorePosition();
    }

    private static boolean hasAnalysisData(AnalyticsSnapshot snapshot) {
        return snapshot != null && (snapshot.totalViews > 0 || snapshot.totalFeatureUses > 0
                || !snapshot.portrait.evidence.observations.isEmpty());
    }

    private void beginAnalysis(AnalysisService.Request request) {
        if (closed || analysisOperation != null || currentSnapshot == null) return;
        cancelImageExport();
        resumableAnalysis = null;
        analyzedModel = request.modelLabel();
        analyzedDocument = request.document();
        savingReport = false;
        savedReportId = null;
        reportNotice("");
        int token = ++analysisGeneration;
        int range = days;
        analyzedDays = range;
        analyzedAt = System.currentTimeMillis();
        analysisError = null;
        AnalysisOperation operation = new AnalysisOperation(request);
        analysisOperation = operation;
        diagnostic("ui_request", null, 0);
        renderAnalysis();
        Handler dispatcher = main;
        WeakReference<LocalAnalyticsDialog> target = new WeakReference<>(this);
        analysisWorker.execute(() -> {
            if (operation.cancelled) return;
            AnalyticsAiAnalysis.Result response = null;
            String safeError = null;
            AnalyticsAiAnalysis.AnalysisFailure.Kind failureKind = null;
            int failureStatus = 0;
            try {
                operation.started = true;
                String answer = operation.request.run();
                try {
                    response = AnalyticsAiAnalysis.parseResult(answer);
                } catch (RuntimeException malformed) {
                    // A response was received; parsing failure is not a network/configuration error.
                    throw new AnalyticsAiAnalysis.AnalysisFailure(AnalyticsAiAnalysis.AnalysisFailure.Kind.FORMAT);
                }
            } catch (AnalyticsAiAnalysis.AnalysisFailure failure) {
                safeError = failure.safeMessage();
                failureKind = failure.kind();
                failureStatus = failure.httpStatus();
            } catch (Exception ignored) {
                // Provider errors can contain request bodies or credentials; never display them.
                safeError = "本次分析未完成，请稍后重试。";
                failureKind = AnalyticsAiAnalysis.AnalysisFailure.Kind.TRANSPORT;
            }
            if (operation.cancelled) return;
            AnalyticsAiAnalysis.Result result = response;
            String error = safeError;
            AnalyticsAiAnalysis.AnalysisFailure.Kind kind = failureKind;
            int httpStatus = failureStatus;
            dispatcher.post(() -> {
                LocalAnalyticsDialog page = target.get();
                if (page == null || page.closed || page.analysisGeneration != token || page.days != range
                        || page.analysisOperation != operation || operation.cancelled) return;
                page.analysisOperation = null;
                if (result == null && operation.request.partCount() > 1) page.resumableAnalysis = operation.request;
                page.analysisResult = result;
                page.analysisError = result == null ? error : null;
                page.diagnostic(result == null ? "ui_failed" : "ui_complete", kind, httpStatus);
                page.showChartAnalyses();
            });
        });
    }

    private void shareAnalysis() {
        if (closed || analysisResult == null) return;
        String interval = currentSnapshot.portrait.startDate.isEmpty() ? "" :
                " · " + currentSnapshot.portrait.startDate + " 至 " + currentSnapshot.portrait.endDate;
        Intent send = new Intent(Intent.ACTION_SEND).setType("text/plain")
                .putExtra(Intent.EXTRA_SUBJECT, "DouAi · 人物侧写与图表分析")
                .putExtra(Intent.EXTRA_TEXT, "DouAi · 人物侧写与图表分析\n" + rangeLabel(analyzedDays) + interval
                        + " · " + formatDate(analyzedAt, "yyyy-MM-dd HH:mm") + "\n\n" + analysisResult.shareText());
        Intent chooser = Intent.createChooser(send, "分享 AI 图表分析");
        if (activity == null) chooser.addFlags(Intent.FLAG_ACTIVITY_NEW_TASK);
        try {
            context.startActivity(chooser);
            LocalAnalytics.feature("analytics_share", "打开分析分享");
        }
        catch (RuntimeException failure) {
            if (analysisBody != null) caption(analysisBody, "无法打开系统分享面板，可长按分析文字复制。");
        }
    }

    /** Builds a separate paper report without mutating or measuring the live dialog. */
    ReportImageExport.Document captureReportImage(int width, int pageHeight) {
        return captureReportImage(width, pageHeight, false);
    }

    private ReportImageExport.Document captureReportImage(int width, int pageHeight, boolean summary) {
        if (currentSnapshot == null) throw new IllegalStateException("请先读取本地报告");
        long generatedAt = System.currentTimeMillis();
        View paper = summary ? ReportPresentation.buildSummary(context.getApplicationContext(), currentSnapshot, rangeLabel(days), generatedAt)
                : ReportPresentation.build(context.getApplicationContext(), currentSnapshot, rangeLabel(days), generatedAt,
                analysisResult, analyzedModel, rangeLabel(analyzedDays), analyzedAt);
        return ReportImageExport.capture(paper, rangeLabel(days) + " · 报告生成 "
                + formatDate(generatedAt, "yyyy-MM-dd HH:mm"), false, width, pageHeight, ReportPresentation.LOGICAL_WIDTH);
    }

    private void shareReportImage() { showExport(false); }

    private void showExport(boolean period) {
        if (closed || currentSnapshot == null || analysisOperation != null || imageOperation != null) return;
        if (exportChoiceDialog != null) exportChoiceDialog.close();
        exportChoiceDialog = new ReportExportDialog(context, miuix, currentSnapshot, days,
                analysisResult, analyzedModel, analyzedAt, new ReportExportDialog.Host() {
            @Override public void switchRange(int requested) {
                selectRange(requested);
                resumePeriod = true;
            }
            @Override public void export(ReportImageExport.Format format, ReportImageExport.Document document) {
                exportChoiceDialog = null;
                exportReport(format, document);
            }
        });
        if (period) exportChoiceDialog.showPeriod();
        else exportChoiceDialog.show();
    }

    private void exportReport(ReportImageExport.Format format, ReportImageExport.Document document) {
        if (closed || currentSnapshot == null || analysisOperation != null || imageOperation != null) return;
        ImageOperation operation = new ImageOperation(format);
        imageOperation = operation;
        reportNotice(String.format(Locale.CHINA, "正在保存%s…", document.title));
        if (Build.VERSION.SDK_INT >= 29) saveReportImages(operation, document, null);
        else {
            reportNotice("请选择" + (format == ReportImageExport.Format.PDF ? " PDF 文档" : "长图 PNG") + "的保存位置。");
            operation.picker = HostConfigFilePicker.launch(activity, ReportImageShare.destination(format), uri -> {
                operation.picker = null;
                if (closed || imageOperation != operation || operation.cancelled) return;
                if (uri == null) {
                    imageOperation = null;
                    reportNotice("已取消，未生成报告文件。");
                } else saveReportImages(operation, document, uri);
            });
            if (operation.picker == null && imageOperation == operation) imageFailed(operation);
        }
    }

    private void saveReportImages(ImageOperation operation, ReportImageExport.Document document, Uri destination) {
        Context application = context.getApplicationContext();
        WeakReference<LocalAnalyticsDialog> target = new WeakReference<>(this);
        Handler dispatcher = main;
        try { worker.execute(() -> {
            ReportImageShare.Saved saved = null;
            try {
                saved = ReportImageShare.save(application, document, operation.format, destination, () -> !operation.cancelled);
                operation.saved = saved;
                if (operation.cancelled) { saved.delete(); return; }
            } catch (Exception | OutOfMemoryError failure) {
                boolean tooLong = failure instanceof ReportImageExport.LongPngLimitException;
                dispatcher.post(() -> { LocalAnalyticsDialog page = target.get(); if (page != null) page.imageFailed(operation, tooLong); });
                return;
            }
            ReportImageShare.Saved ready = saved;
            dispatcher.post(() -> {
                LocalAnalyticsDialog page = target.get();
                if (page == null || page.closed || page.imageOperation != operation || operation.cancelled) { ReportImageShare.cleanup(ready); return; }
                page.imageOperation = null; operation.saved = null;
                ready.handOff(); // Host onPause may close the report as soon as the chooser is launched.
                try {
                    Intent chooser = ready.chooser();
                    if (page.activity == null) chooser.addFlags(Intent.FLAG_ACTIVITY_NEW_TASK);
                    page.context.startActivity(chooser);
                    LocalAnalytics.feature("analytics_share", "打开分析分享");
                    if (!page.closed) {
                        String detail = operation.format == ReportImageExport.Format.PDF
                                ? "PDF（" + document.pdfPageCount() + " 页）" : "PNG";
                        page.reportNotice(String.format(Locale.CHINA, "已生成%s %s，请选择分享目标。", document.title, detail));
                    }
                } catch (RuntimeException failure) {
                    ready.failedHandOff();
                    if (!page.closed) page.reportNotice("无法打开分享面板，报告文件未分享，可重试。");
                }
            });
        }); } catch (RuntimeException unavailable) { imageFailed(operation); }
    }

    private void imageFailed(ImageOperation operation) {
        imageFailed(operation, false);
    }

    private void imageFailed(ImageOperation operation, boolean tooLong) {
        if (closed || imageOperation != operation || operation.cancelled) return;
        imageOperation = null;
        reportNotice(tooLong ? "内容较长，请选择 PDF 导出完整报告。"
                : "报告生成或保存失败。长图过长时请选择 PDF；也可检查保存位置或缩小范围后重试。报告内容未更改。");
    }

    private void cancelImageExport() {
        if (exportChoiceDialog != null) exportChoiceDialog.close();
        exportChoiceDialog = null;
        ImageOperation operation = imageOperation; imageOperation = null;
        if (operation == null) return;
        operation.cancelled = true;
        if (operation.picker != null) try { operation.picker.close(); } catch (Exception ignored) { }
        ReportImageShare.Saved saved = operation.saved;
        if (saved != null) ReportImageShare.cleanup(saved);
    }

    private static final class ImageOperation {
        final ReportImageExport.Format format;
        ImageOperation(ReportImageExport.Format format) { this.format = format; }
        volatile boolean cancelled;
        volatile ReportImageShare.Saved saved;
        AutoCloseable picker;
    }

    private void resetAnalysis() {
        stopAnalysisProgress();
        reportNotice("");
        resumableAnalysis = null;
        analysisGeneration++;
        savingReport = false;
        savedReportId = null;
        analyzedDocument = null;
        if (previewDialog != null) previewDialog.dismiss();
        if (historyDialog != null) historyDialog.close();
        if (followUp != null) followUp.close();
        historyDialog = null;
        followUp = null;
        AnalysisOperation operation = analysisOperation;
        analysisOperation = null;
        if (operation != null) operation.cancel();
        analysisResult = null;
        analysisError = null;
        analyzedModel = null;
        analyzedAt = 0;
    }

    private static String rangeLabel(int days) {
        return days == 0 ? "全部（最近 365 天）" : days == 1 ? "今天" : "最近 " + days + " 天";
    }

    private static final class AnalysisOperation {
        final AnalysisService.Request request;
        volatile boolean started;
        volatile boolean cancelled;
        AnalysisOperation(AnalysisService.Request request) { this.request = request; }
        void cancel() {
            cancelled = true;
            try { request.cancel(); } catch (RuntimeException ignored) { }
        }
    }

    private LinearLayout ranking(LinearLayout parent, String key, String title, List<Rank> entries, String empty) {
        LinearLayout card = section(parent, key, title);
        if (entries.isEmpty()) { caption(card, empty); return card; }
        long max = 1;
        for (Rank item : entries) max = Math.max(max, item.count);
        for (int index = 0; index < Math.min(10, entries.size()); index++) {
            Rank item = entries.get(index);
            LinearLayout line = new LinearLayout(context);
            line.setGravity(Gravity.TOP);
            TextView label = text((index + 1) + "  " + item.label, 13, TEXT, false);
            label.setPadding(0, dp(7), dp(10), dp(5));
            line.addView(label, new LinearLayout.LayoutParams(0, -2, 1));
            TextView count = text(number(item.count), 13, MUTED, true);
            count.setPadding(0, dp(7), 0, dp(5));
            line.addView(count, new LinearLayout.LayoutParams(-2, -2));
            card.addView(line, matchWrap());
            Bar bar = new Bar(context, item.count / (float) max, PALETTE[index % PALETTE.length]);
            bar.setContentDescription(item.label + "，" + number(item.count) + " 次");
            card.addView(bar, new LinearLayout.LayoutParams(-1, dp(7)));
        }
        return card;
    }

    private void metric(LinearLayout parent, String label, long count) {
        LinearLayout row = new LinearLayout(context);
        row.setGravity(Gravity.CENTER_VERTICAL);
        TextView name = text(label, 14, MUTED, false);
        row.addView(name, new LinearLayout.LayoutParams(0, -2, 1));
        TextView value = text(number(count), 22, TEXT, true);
        value.setPadding(dp(8), dp(4), 0, dp(4));
        row.addView(value, new LinearLayout.LayoutParams(-2, -2));
        row.setContentDescription(label + "，" + number(count));
        parent.addView(row, matchWrap());
    }

    private ReportSection section(LinearLayout parent, String key, String title) {
        ReportSection section = new ReportSection(title, key, "overview".equals(key) || "analysis".equals(key) || "story".equals(key));
        if (!"story".equals(key)) decorateCard(section);
        reportSections.put(key, section);
        if ("features".equals(key) && !currentSnapshot.portrait.evidence.interactions.startDate.isEmpty()) {
            section.header.setVisibility(View.GONE);
            section.setExpanded(true);
            section.details.setPadding(0, 0, 0, 0);
        }
        if ("story".equals(key) || ("overview".equals(key) && currentSnapshot.portrait.evidence.hasStories())) {
            section.header.setVisibility(View.GONE);
            section.details.setPadding(0, 0, 0, 0);
        }
        parent.addView(section, cardParams());
        return section;
    }

    private LinearLayout card(LinearLayout parent) {
        LinearLayout card = column();
        decorateCard(card);
        parent.addView(card, cardParams());
        return card;
    }

    private void decorateCard(LinearLayout card) {
        card.setBackground(rounded(Color.WHITE, 16));
        card.setPadding(dp(14), dp(12), dp(14), dp(12));
    }

    private LinearLayout.LayoutParams cardParams() {
        LinearLayout.LayoutParams params = matchWrap();
        params.bottomMargin = dp(12);
        return params;
    }

    private void updateSectionSummaries(AnalyticsSnapshot data) {
        for (Map.Entry<String, ReportSection> item : reportSections.entrySet()) {
            String summary;
            switch (item.getKey()) {
                case "ranking": summary = number(data.totalFeatureUses) + " 次功能触发"; break;
                case "portrait": summary = data.portrait.evidenceLevel + " · " + number(data.portrait.authorCount)
                        + " 位作者 · " + number(data.portrait.topicCount) + " 个话题"; break;
                case "trend": summary = number(data.totalViews) + " 次浏览 · " + number(data.activeDays) + " 天有记录"; break;
                case "types": summary = data.types.isEmpty() ? "暂无作品类型记录" : data.types.get(0).label
                        + " · " + percent(data.types.get(0).count, total(data.types)); break;
                case "authors": summary = leading(data.authors, "最常遇见：", "暂无作者记录"); break;
                case "topics": summary = leading(data.topics, "主要话题：", "暂无话题记录"); break;
                case "features": summary = !data.portrait.days.isEmpty() || data.portrait.evidence.hasStories()
                        ? "" : number(data.totalFeatureUses) + " 次功能触发"
                        + (data.features.isEmpty() ? "" : " · " + data.features.get(0).label); break;
                case "hours": {
                    int peak = 0;
                    for (int index = 1; index < data.hours.length; index++) if (data.hours[index] > data.hours[peak]) peak = index;
                    summary = data.totalViews == 0 ? "暂无时段记录" : "记录最多：" + String.format(Locale.ROOT, "%02d:00", peak)
                            + " · " + number(data.hours[peak]) + " 次";
                    break;
                }
                case "changes": summary = data.portrait.comparison == null ? "暂无前期对照"
                        : !data.portrait.comparison.currentComplete || !data.portrait.comparison.previousComplete
                        ? "前后期对照 · 记录覆盖尚不完整" : "查看前后期次数与话题变化"; break;
                case "associations": summary = number(data.portrait.capturedVisits) + " 段可见片段 · "
                        + number(data.portrait.finishedVisits) + " 段已结束"; break;
                case "recent": summary = data.recent.isEmpty() ? "暂无最近记录" : "最近：" + data.recent.get(0).label; break;
                case "history": summary = number(data.activeDays) + " 天活跃 · 连续 " + number(data.currentStreak) + " 天"; break;
                default: summary = "";
            }
            item.getValue().setSummary(summary);
        }
    }

    private static String leading(List<Rank> ranks, String prefix, String empty) {
        return ranks.isEmpty() ? empty : prefix + ranks.get(0).label + " · " + number(ranks.get(0).count) + " 次";
    }

    /** Only the details collapse; the card heading and evidence-backed short summary stay visible. */
    private final class ReportSection extends LinearLayout {
        private final String key;
        private final String title;
        private final boolean alwaysOpen;
        private final LinearLayout details;
        private final LinearLayout header;
        private final TextView heading;
        private final TextView summary;
        private final Button toggle;
        private boolean expanded;
        private boolean hasAnalysis;
        private Runnable buildDetails;
        private String shortSummary = "";

        ReportSection(String title, String key, boolean alwaysOpen) {
            super(LocalAnalyticsDialog.this.context);
            this.key = key;
            this.title = title;
            this.alwaysOpen = alwaysOpen;
            setOrientation(VERTICAL);
            header = new LinearLayout(context);
            header.setGravity(Gravity.CENTER_VERTICAL);
            heading = text(title, 16, TEXT, true);
            heading.setTag("analytics.section.heading." + key);
            heading.setAccessibilityHeading(true);
            heading.setPadding(0, dp(6), dp(4), dp(6));
            header.addView(heading, new LinearLayout.LayoutParams(0, -2, 1));
            if (alwaysOpen) {
                toggle = null;
            } else {
                toggle = navButton("展开", "analytics.section.toggle." + key, () -> setExpanded(!expanded));
                header.addView(controlView(toggle), new LinearLayout.LayoutParams(dp(76), dp(52)));
                header.setOnClickListener(ignored -> setExpanded(!expanded));
            }
            summary = text("", 13, MUTED, false);
            summary.setTag("analytics.section.summary." + key);
            summary.setMaxLines(2);
            summary.setEllipsize(android.text.TextUtils.TruncateAt.END);
            summary.setLineSpacing(dp(2), 1);
            summary.setPadding(0, 0, 0, dp(4));
            details = column();
            details.setTag("analytics.section.body." + key);
            details.setPadding(0, dp(6), 0, 0);
            super.addView(header, -1, matchWrap());
            super.addView(summary, -1, matchWrap());
            super.addView(details, -1, matchWrap());
            setExpanded(alwaysOpen || expandedSections.getOrDefault(key,
                    !List.of("settings", "recent", "history", "ranking", "authors", "associations", "portrait").contains(key)));
        }

        @Override public void addView(View child, int index, ViewGroup.LayoutParams params) {
            // Existing chart factories keep attaching to their own card; only the detail body is hidden.
            if (details == null) super.addView(child, index, params);
            else details.addView(child, index, params);
        }

        void buildOnOpen(Runnable populate) {
            if (expanded) populate.run();
            else buildDetails = populate;
        }

        void setExpanded(boolean value) {
            expanded = alwaysOpen || value;
            if (!alwaysOpen) expandedSections.put(key, expanded);
            if (expanded && buildDetails != null) {
                buildDetails.run();
                buildDetails = null;
                ModuleTheme.bind(root);
            }
            details.setVisibility(expanded ? View.VISIBLE : View.GONE);
            refreshSummary();
            if (toggle != null) {
                toggle.setText(expanded ? "收起" : "展开");
                toggle.setSelected(expanded);
                toggle.setContentDescription(title + "，" + (expanded ? "已展开，点击收起" : "已收起，点击展开"));
                heading.setContentDescription(title + "，" + (expanded ? "已展开" : "已收起"));
                header.setContentDescription(toggle.getContentDescription());
            }
        }

        void setSummary(String value) { shortSummary = value; refreshSummary(); }
        void setHasAnalysis(boolean value) { hasAnalysis = value; refreshSummary(); }
        private void refreshSummary() {
            if (alwaysOpen) { summary.setVisibility(View.GONE); return; }
            summary.setText(shortSummary + (hasAnalysis ? (shortSummary.isEmpty() ? "" : " · ") + "含 AI 解读" : ""));
            summary.setContentDescription(summary.getText());
            summary.setVisibility(expanded || summary.length() == 0 ? View.GONE : View.VISIBLE);
        }
    }

    private void caption(LinearLayout parent, String value) {
        TextView text = text(value, 13, MUTED, false);
        text.setLineSpacing(dp(3), 1);
        text.setPadding(0, dp(6), 0, dp(6));
        parent.addView(text, matchWrap());
    }

    private TextView text(String value, int size, int color, boolean bold) {
        TextView text = new TextView(context);
        text.setText(value);
        text.setTextSize(size);
        text.setTextColor(color);
        if (bold) text.setTypeface(Typeface.DEFAULT, Typeface.BOLD);
        return text;
    }

    private Button button(String label, String tag, Runnable action) {
        return button(label, tag, view -> action.run());
    }

    private Button primaryButton(String label, String tag, View.OnClickListener action) {
        if (miuix) {
            Button control = MiuixFormControls.primaryButton(context);
            control.setText(label);
            control.setTag(tag);
            control.setOnClickListener(action);
            return control;
        }
        Button control = button(label, tag, action);
        control.setBackground(new android.graphics.drawable.RippleDrawable(
                android.content.res.ColorStateList.valueOf(0x30FFFFFF), rounded(0xFF006E65, 12), null));
        control.setTextColor(Color.WHITE);
        control.setTextSize(15);
        control.setTypeface(Typeface.DEFAULT, Typeface.BOLD);
        ModuleTheme.preserveColors(control);
        return control;
    }

    private Button button(String label, String tag, View.OnClickListener action) {
        Button button = miuix ? MiuixFormControls.button(context) : new Button(context);
        button.setTag(tag);
        button.setText(label);
        button.setAllCaps(false);
        button.setTextSize(14);
        button.setTextColor(ACCENT);
        button.setMinHeight(dp(48));
        button.setMinimumHeight(dp(48));
        button.setMinimumWidth(0);
        button.setMinWidth(0);
        button.setPadding(dp(8), 0, dp(8), 0);
        GradientDrawable surface = rounded(0xFFE7F5F2, 12);
        surface.setStroke(dp(1), 0xFFC9E5DF);
        button.setBackground(surface);
        button.setOnClickListener(action);
        return button;
    }

    private View controlView(View control) { return MiuixFormControls.viewFor(control); }

    private LinearLayout column() {
        LinearLayout column = new LinearLayout(context);
        column.setOrientation(LinearLayout.VERTICAL);
        return column;
    }

    private GradientDrawable rounded(int color, int radius) {
        GradientDrawable shape = new GradientDrawable();
        shape.setColor(color);
        shape.setCornerRadius(dp(radius));
        return shape;
    }

    private static long total(List<Rank> ranks) {
        long result = 0;
        for (Rank item : ranks) result += item.count;
        return result;
    }
    private static String percent(long count, long total) {
        return String.format(Locale.ROOT, "%.2f%%", total == 0 ? 0 : count * 100.0 / total);
    }
    private static String number(long count) { return String.format(Locale.US, "%,d", count); }
    private static String formatDate(long timestamp, String pattern) {
        return new SimpleDateFormat(pattern, Locale.CHINA).format(new Date(timestamp));
    }
    private int dp(float value) { return Math.round(value * context.getResources().getDisplayMetrics().density); }
    private static LinearLayout.LayoutParams matchWrap() { return new LinearLayout.LayoutParams(-1, -2); }

    private static Activity activity(Context context) {
        while (context instanceof ContextWrapper) {
            if (context instanceof Activity) return (Activity) context;
            Context next = ((ContextWrapper) context).getBaseContext();
            if (next == context) break;
            context = next;
        }
        return context instanceof Activity ? (Activity) context : null;
    }

    @Override public void close() {
        if (closed) return;
        closed = true;
        cancelPendingRead();
        cancelImageExport();
        resetAnalysis();
        generation++;
        main.removeCallbacksAndMessages(null);
        if (menu != null) menu.dismiss();
        pages.clear();
        positions.clear();
        reportSections.clear();
        analysisOwners.clear();
        chartAnalysisSlots.clear();
        currentSnapshot = null;
        analysisBody = null;
        // A confirmed clear or opt-out must finish even if the report closes immediately.
        if (worker instanceof ExecutorService) ((ExecutorService) worker).shutdown();
        if (analysisWorker instanceof ExecutorService) ((ExecutorService) analysisWorker).shutdownNow();
        if (clearConfirmation != null) clearConfirmation.dismiss();
        clearConfirmation = null;
        if (contextDialog != null) contextDialog.dismiss();
        contextDialog = null;
        if (analysisSettingsDialog != null) analysisSettingsDialog.dismiss();
        analysisSettingsDialog = null;
    }

    private abstract static class Chart extends View {
        final Paint paint = new Paint(Paint.ANTI_ALIAS_FLAG);
        final float density;
        Chart(Context context) {
            super(context);
            density = getResources().getDisplayMetrics().density;
            setImportantForAccessibility(IMPORTANT_FOR_ACCESSIBILITY_YES);
        }
        float d(float value) { return value * density; }
        int color(int light) { return ModuleTheme.color(getContext(), light); }
        void label(Canvas canvas, String value, float x, float y, Paint.Align align) {
            paint.setStyle(Paint.Style.FILL);
            paint.setColor(color(MUTED));
            paint.setTextSize(11 * getResources().getDisplayMetrics().scaledDensity);
            paint.setTypeface(Typeface.DEFAULT);
            paint.setTextAlign(align);
            canvas.drawText(value, x, y, paint);
        }
        void line(Canvas canvas, float x1, float y1, float x2, float y2) {
            paint.setColor(color(LINE));
            paint.setStrokeWidth(d(1));
            canvas.drawLine(x1, y1, x2, y2, paint);
        }
        @Override protected void onConfigurationChanged(Configuration config) {
            super.onConfigurationChanged(config);
            invalidate();
        }
    }

    private static final class Bar extends Chart {
        private final float fraction;
        private final int barColor;
        Bar(Context context, float fraction, int barColor) {
            super(context);
            this.fraction = Math.max(0, Math.min(1, fraction));
            this.barColor = barColor;
        }
        @Override protected void onDraw(Canvas canvas) {
            paint.setColor(color(0xFFEEEFF3));
            canvas.drawRoundRect(0, 0, getWidth(), getHeight(), d(4), d(4), paint);
            paint.setColor(barColor);
            canvas.drawRoundRect(0, 0, getWidth() * fraction, getHeight(), d(4), d(4), paint);
        }
    }

    private static final class TrendChart extends Chart {
        private final List<Bucket> values;
        private final IntConsumer selection;
        private final Path linePath = new Path();
        private int selected = -1;
        private float downX, downY;
        TrendChart(Context context, List<Bucket> values, IntConsumer selection) {
            super(context);
            this.values = values;
            this.selection = selection;
            setClickable(true);
            setFocusable(true);
            StringBuilder summary = new StringBuilder("浏览趋势。点击图表选择日期；辅助功能点击可依次查看。");
            for (Bucket value : values) summary.append(value.label).append(' ').append(number(value.count)).append(" 次；");
            setContentDescription(summary.toString());
        }
        @Override protected void onDraw(Canvas canvas) {
            if (values.isEmpty()) return;
            long max = 1;
            for (Bucket value : values) max = Math.max(max, value.count);
            paint.setTextSize(11 * getResources().getDisplayMetrics().scaledDensity);
            float left = Math.min(getWidth() * .38f, Math.max(d(32), paint.measureText(number(max)) + d(8)));
            float right = getWidth() - d(9), top = d(18), bottom = getHeight() - d(30);
            float width = Math.max(1, right - left);
            for (int row = 0; row <= 2; row++) {
                float y = top + (bottom - top) * row / 2;
                line(canvas, left, y, right, y);
                label(canvas, number(Math.round(max * (2 - row) / 2.0)), left - d(6), y + d(4), Paint.Align.RIGHT);
            }
            linePath.reset();
            for (int index = 0; index < values.size(); index++) {
                float x = values.size() == 1 ? left + width / 2 : left + width * index / (values.size() - 1);
                float y = bottom - (bottom - top) * values.get(index).count / max;
                if (index == 0) linePath.moveTo(x, y); else linePath.lineTo(x, y);
            }
            paint.setColor(color(ACCENT));
            paint.setStrokeWidth(d(2.5f));
            paint.setStyle(Paint.Style.STROKE);
            canvas.drawPath(linePath, paint);
            paint.setStyle(Paint.Style.FILL);
            for (int index = 0; index < values.size(); index++) {
                if (values.size() > 31 && index != selected) continue;
                float x = values.size() == 1 ? left + width / 2 : left + width * index / (values.size() - 1);
                float y = bottom - (bottom - top) * values.get(index).count / max;
                canvas.drawCircle(x, y, d(index == selected ? 5 : 2.5f), paint);
            }
            label(canvas, values.get(0).label, left, getHeight() - d(8), Paint.Align.LEFT);
            if (values.size() > 1) label(canvas, values.get(values.size() - 1).label, right, getHeight() - d(8), Paint.Align.RIGHT);
        }
        @Override public boolean onTouchEvent(MotionEvent event) {
            if (event.getActionMasked() == MotionEvent.ACTION_DOWN) {
                downX = event.getX(); downY = event.getY(); return true;
            }
            if (event.getActionMasked() == MotionEvent.ACTION_UP) {
                if (Math.abs(event.getX() - downX) + Math.abs(event.getY() - downY) < d(20)) {
                    float fraction = (event.getX() - d(42)) / Math.max(1, getWidth() - d(51));
                    selected = Math.max(0, Math.min(values.size() - 1, Math.round(fraction * (values.size() - 1))));
                    if (selected >= 0) { selection.accept(selected); invalidate(); }
                    // Accessibility services invoke performClick directly to cycle through points.
                    super.performClick();
                }
                return true;
            }
            return event.getActionMasked() != MotionEvent.ACTION_CANCEL;
        }
        @Override public boolean performClick() {
            super.performClick();
            if (values.isEmpty()) return false;
            selected = (selected + 1) % values.size();
            selection.accept(selected);
            invalidate();
            return true;
        }
    }

    private static final class DonutChart extends Chart {
        private final List<Rank> values;
        private final RectF bounds = new RectF();
        DonutChart(Context context, List<Rank> values) {
            super(context);
            this.values = values;
            StringBuilder summary = new StringBuilder("作品类型占比：");
            long total = total(values);
            for (Rank item : values) summary.append(item.label).append(' ').append(number(item.count))
                    .append(" 次，").append(percent(item.count, total)).append("；");
            setContentDescription(summary.toString());
        }
        @Override protected void onDraw(Canvas canvas) {
            float cx = getWidth() / 2f, cy = getHeight() / 2f;
            float radius = Math.min(getWidth(), getHeight()) * .39f;
            bounds.set(cx - radius, cy - radius, cx + radius, cy + radius);
            long total = total(values);
            float angle = -90;
            paint.setStyle(Paint.Style.STROKE);
            paint.setStrokeWidth(radius * .32f);
            for (int index = 0; index < values.size(); index++) {
                float sweep = total == 0 ? 0 : 360f * values.get(index).count / total;
                paint.setColor(PALETTE[index % PALETTE.length]);
                // Do not discard a small nonzero category by imposing a minimum slice gap.
                canvas.drawArc(bounds, angle, sweep, false, paint);
                angle += sweep;
            }
            paint.setStyle(Paint.Style.FILL);
            paint.setTextSize(25 * getResources().getDisplayMetrics().scaledDensity);
            paint.setTextAlign(Paint.Align.CENTER);
            paint.setTypeface(Typeface.DEFAULT_BOLD);
            paint.setColor(color(TEXT));
            String count = number(total);
            if (paint.measureText(count) > radius * 1.4f) paint.setTextSize(paint.getTextSize() * radius * 1.4f / paint.measureText(count));
            canvas.drawText(count, cx, cy + d(2), paint);
            label(canvas, "刷到次数", cx, cy + d(24), Paint.Align.CENTER);
        }
    }

    private static final class HourChart extends Chart {
        private final long[] counts;
        HourChart(Context context, long[] counts) {
            super(context);
            this.counts = counts;
            StringBuilder summary = new StringBuilder("浏览时段分布：");
            for (int hour = 0; hour < counts.length; hour++) summary.append(hour).append(" 时 ")
                    .append(number(counts[hour])).append(" 次；");
            setContentDescription(summary.toString());
        }
        @Override protected void onDraw(Canvas canvas) {
            long max = 1;
            for (long count : counts) max = Math.max(max, count);
            paint.setTextSize(11 * getResources().getDisplayMetrics().scaledDensity);
            float left = Math.min(getWidth() * .38f, Math.max(d(32), paint.measureText(number(max)) + d(8)));
            float top = d(16), bottom = getHeight() - d(28), right = getWidth() - d(4);
            for (int row = 0; row <= 2; row++) {
                float y = top + (bottom - top) * row / 2;
                line(canvas, left, y, right, y);
                label(canvas, number(Math.round(max * (2 - row) / 2.0)), left - d(5), y + d(4), Paint.Align.RIGHT);
            }
            float unit = (right - left) / 24;
            for (int hour = 0; hour < Math.min(24, counts.length); hour++) {
                paint.setColor(PALETTE[1]);
                float height = (bottom - top) * counts[hour] / max;
                canvas.drawRoundRect(left + unit * hour + d(1), bottom - height,
                        left + unit * (hour + 1) - d(1), bottom, d(2), d(2), paint);
                if (hour % 6 == 0) label(canvas, String.valueOf(hour), left + unit * (hour + .5f),
                        getHeight() - d(7), Paint.Align.CENTER);
                if (hour == 23) label(canvas, "23", right, getHeight() - d(7), Paint.Align.RIGHT);
            }
        }
    }
}
