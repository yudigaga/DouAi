package com.douai.module.ui;

import android.app.Activity;
import android.app.AlertDialog;
import android.app.Dialog;
import android.view.View;
import android.widget.EditText;
import android.widget.TextView;

import com.douai.module.analytics.AnalyticsSnapshot;
import com.douai.module.config.AiModelConfig;
import com.douai.module.config.AiModelSettings;
import com.douai.module.config.AnalyticsAiSettings;
import com.douai.module.config.FeatureSettings;
import com.douai.module.config.SettingsStore;

import org.json.JSONObject;
import org.junit.After;
import org.junit.Before;
import org.junit.Test;
import org.junit.runner.RunWith;
import org.robolectric.Robolectric;
import org.robolectric.RobolectricTestRunner;
import org.robolectric.annotation.Config;
import org.robolectric.annotation.GraphicsMode;
import org.robolectric.shadows.ShadowDialog;
import org.robolectric.shadows.ShadowLooper;

import java.util.concurrent.TimeUnit;
import java.util.ArrayDeque;
import java.util.ArrayList;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.concurrent.Executor;

import static com.douai.module.ui.LocalAnalyticsDialogTest.chooseMore;
import static com.douai.module.ui.LocalAnalyticsDialogTest.moreOptions;
import static org.junit.Assert.*;

@RunWith(RobolectricTestRunner.class)
@Config(manifest = Config.NONE, sdk = 35)
@GraphicsMode(GraphicsMode.Mode.NATIVE)
public final class LocalAnalyticsAiSettingsTest {
    private Activity activity;
    private MemoryStore store;
    private LocalAnalyticsDialog page;
    private ManualExecutor reader;
    private ManualExecutor worker;
    private AnalysisService analysis;
    private String savedProfiles;
    private AnalyticsSnapshot reportData = data();

    @Before public void showReport() throws Exception {
        activity = Robolectric.buildActivity(Activity.class).setup().get();
        store = new MemoryStore();
        new AiModelSettings(List.of(profile("first", false), profile("second", true), profile("global", false)),
                "global").save(store);
        savedProfiles = store.getString(AiModelSettings.KEY, "");
        store.putString(AiModelSettings.REPLY_MODEL_ID, "first");
        store.putString(AiModelSettings.COMMENT_MODEL_ID, "second");
        store.putString("reply_prompt", "原回复提示"); store.putString("comment_prompt", "原评论提示");
        reader = new ManualExecutor(); worker = new ManualExecutor(); analysis = new AnalysisService();
        LocalAnalyticsDialog.Source source = new LocalAnalyticsDialog.Source() {
            @Override public boolean isEnabled() { return false; }
            @Override public void setEnabled(boolean enabled) { }
            @Override public AnalyticsSnapshot snapshot(int days) { return reportData; }
            @Override public void clear() { }
        };
        page = new LocalAnalyticsDialog(activity, source, reader, analysis, worker, false, null, store);
        page.dialog().show(); ShadowLooper.idleMainLooper(); reader.runAll(); ShadowLooper.idleMainLooper();
    }

    @After public void closeReport() {
        page.close(); page.dialog().dismiss(); activity.finish(); ShadowLooper.idleMainLooper();
    }

    @Test public void previewDoesNotRunTheModelAndConfirmationReusesThePreparedRequest() {
        find("analytics.analysis.request").performClick();
        AlertDialog preview = (AlertDialog) ShadowDialog.getLatestDialog();
        assertEquals("确认发送 1 次", preview.getButton(AlertDialog.BUTTON_POSITIVE).getText().toString());
        TextView document = preview.getWindow().getDecorView().findViewWithTag("analytics.preview.document");
        assertEquals(View.GONE, document.getVisibility());
        preview.getWindow().getDecorView().findViewWithTag("analytics.preview.step.0").performClick();
        assertEquals(View.VISIBLE, document.getVisibility());
        assertEquals(analysis.requests.get(0).document(), document.getText().toString());
        assertNull(preview.getWindow().getDecorView().findViewWithTag("analytics.preview.context"));
        TextView hint = preview.getWindow().getDecorView().findViewWithTag("analytics.analysis.timeout");
        assertEquals("首次响应 120 秒 · 总时限 600 秒", hint.getText().toString());
        assertEquals(1, analysis.requests.size());
        assertTrue(worker.pending.isEmpty());
        preview.getButton(AlertDialog.BUTTON_NEGATIVE).performClick();
        ShadowLooper.idleMainLooper();
        assertTrue(worker.pending.isEmpty());
        find("analytics.analysis.request").performClick();
        preview = (AlertDialog) ShadowDialog.getLatestDialog();
        preview.getButton(AlertDialog.BUTTON_POSITIVE).performClick();
        ShadowLooper.idleMainLooper();
        assertEquals(2, analysis.requests.size());
        assertEquals(1, worker.pending.size());
        worker.runAll();
        ShadowLooper.idleMainLooper();
        assertNotNull(find("analytics.analysis.result"));
    }

    @Test public void productionServiceExposesThePreparedPartsAndTheWholeReportWithoutSending() throws Exception {
        var data = com.douai.module.analytics.JournalExample.twoWeeks(java.nio.file.Files.createTempDirectory(
                activity.getCacheDir().toPath(), "staged").toFile());
        var service = LocalAnalyticsDialog.analysisService(store, null);
        var single = service.prepare(data, 1, "关注浏览时段");
        assertEquals(1, single.partCount());
        assertEquals(single.document(), single.previewDocument(0));
        var sparse = service.prepare(data(), 7);
        assertEquals(1, sparse.partCount());
        sparse.cancel();
        for (int days : new int[]{30, 90, 0}) {
            var longer = service.prepare(data, days);
            assertEquals(3, longer.partCount());
            longer.cancel();
        }
        var request = service.prepare(data, 7, "关注浏览时段");
        assertEquals(com.douai.module.analytics.AnalyticsAiAnalysis.document(
                        data.focused(AnalyticsAiSettings.secondaryPrompt(store)), 7, "关注浏览时段"),
                request.document());
        assertEquals(3, request.partCount());
        assertEquals(0, request.partIndex());
        for (int i = 0; i < request.partCount(); i++) {
            assertFalse(request.partTitle(i).isEmpty());
            assertNotEquals(request.document(), request.partDocument(i));
            assertEquals(request.partDocument(i), request.previewDocument(i));
            assertTrue(new JSONObject(request.partDocument(i)).length() > 0);
        }
        assertTrue(request.progressLabel().contains("第 1/3 步"));
        assertNull(request.retryRemaining());
        request.cancel();
        single.cancel();
    }

    @Test public void stagedPreviewDisclosesTheCostAndCompleteAttachmentsBeforeConfirmation() {
        enableStaging();
        assertEquals("请求 AI 分析", text("analytics.analysis.request"));
        assertNull(find("analytics.analysis.staged"));
        assertNull(find("analytics.analysis.preview"));
        AlertDialog preview = openPreview("analytics.analysis.request");
        View content = preview.getWindow().getDecorView();
        StagedRequest request = (StagedRequest) analysis.requests.get(0);
        TextView cost = content.findViewWithTag("analytics.preview.cost");
        assertTrue(cost.getText().toString().contains("3 次请求"));
        assertTrue(cost.getText().toString().contains("计费"));
        TextView context = content.findViewWithTag("analytics.preview.context");
        assertTrue(context.getText().toString().contains("前两步已校验的结论和对应证据编号"));
        assertEquals("确认发送 3 次", preview.getButton(AlertDialog.BUTTON_POSITIVE).getText().toString());
        for (int i = 0; i < 3; i++) {
            TextView toggle = content.findViewWithTag("analytics.preview.step." + i);
            TextView document = content.findViewWithTag("analytics.preview.document." + i);
            assertTrue(toggle.getText().toString().contains(request.partTitle(i)));
            assertEquals(View.GONE, document.getVisibility());
            toggle.performClick();
            assertEquals(View.VISIBLE, document.getVisibility());
            assertEquals(request.partDocument(i), document.getText().toString());
            toggle.performClick();
            assertEquals(View.GONE, document.getVisibility());
        }
        assertTrue(worker.pending.isEmpty());
        preview.getButton(AlertDialog.BUTTON_NEGATIVE).performClick();
        ShadowLooper.idleMainLooper();
        assertTrue(request.cancelled);
        assertTrue(worker.pending.isEmpty());
        assertNull(find("analytics.analysis.resume"));
    }

    @Test public void stepDeadlinesKeepUpdatingAndOnlyTheConfirmedRemainderIsRetried() {
        enableStaging();
        StagedRequest request = startStagedAnalysis();
        request.index = 1;
        request.elapsed = 605;
        request.left = 0;
        ShadowLooper.idleMainLooper(1, TimeUnit.SECONDS);
        assertTrue(text("analytics.analysis.timeout").contains("每步上限 600 秒"));
        request.elapsed++;
        request.left = 118;
        ShadowLooper.idleMainLooper(1, TimeUnit.SECONDS);
        assertEquals("累计已用 606 秒 · 本步最多再等 118 秒", text("analytics.analysis.timing"));
        assertEquals(request.progressLabel(), text("analytics.analysis.progress"));
        find("analytics.tab.rhythm").performClick();
        request.fail = true;
        worker.runAll();
        ShadowLooper.idleMainLooper();
        assertTrue(find("analytics.tab.rhythm").isSelected());
        find("analytics.tab.overview").performClick();
        assertEquals("从第 2 步继续", text("analytics.analysis.resume"));
        assertNull(find("analytics.analysis.request"));
        AlertDialog preview = openPreview("analytics.analysis.resume");
        assertEquals("确认发送 2 次", preview.getButton(AlertDialog.BUTTON_POSITIVE).getText().toString());
        View content = preview.getWindow().getDecorView();
        assertNull(content.findViewWithTag("analytics.preview.step.0"));
        assertNotNull(content.findViewWithTag("analytics.preview.step.1"));
        assertNotNull(content.findViewWithTag("analytics.preview.step.2"));
        preview.getButton(AlertDialog.BUTTON_NEGATIVE).performClick();
        ShadowLooper.idleMainLooper();
        assertEquals(1, analysis.requests.size());
        assertTrue(worker.pending.isEmpty());
        preview = openPreview("analytics.analysis.resume");
        preview.getButton(AlertDialog.BUTTON_POSITIVE).performClick();
        ShadowLooper.idleMainLooper();
        assertEquals(2, analysis.requests.size());
        assertEquals(1, analysis.requests.get(1).partIndex());
        worker.runAll();
        ShadowLooper.idleMainLooper();
        assertEquals(1, request.runs);
        assertEquals(1, analysis.requests.get(1).runs);
        assertNotNull(find("analytics.analysis.result"));
        assertNull(find("analytics.analysis.resume"));
    }

    @Test public void cancellationStopsQueuedWorkAndTheLastStepCanResumeOnlyOnTheSameSnapshot() {
        enableStaging();
        StagedRequest queued = startStagedAnalysis();
        find("analytics.analysis.cancel").performClick();
        worker.runAll();
        assertTrue(queued.cancelled);
        assertEquals(0, queued.runs);
        assertNull(find("analytics.analysis.resume"));
        StagedRequest active = startStagedAnalysis();
        active.index = 2;
        active.cancelDuringRun = true;
        worker.runAll();
        ShadowLooper.idleMainLooper();
        assertTrue(active.cancelled);
        assertNull(find("analytics.analysis.result"));
        assertEquals("从第 3 步继续", text("analytics.analysis.resume"));
        AlertDialog preview = openPreview("analytics.analysis.resume");
        assertEquals("确认发送 1 次", preview.getButton(AlertDialog.BUTTON_POSITIVE).getText().toString());
        TextView last = preview.getWindow().getDecorView().findViewWithTag("analytics.preview.document.2");
        assertEquals(active.previewDocument(2), last.getText().toString());
        assertTrue(last.getText().toString().contains("前两步结论"));
        preview.getButton(AlertDialog.BUTTON_POSITIVE).performClick();
        ShadowLooper.idleMainLooper();
        find("analytics.analysis.cancel").performClick();
        worker.runAll();
        assertEquals("从第 3 步继续", text("analytics.analysis.resume"));
        preview = openPreview("analytics.analysis.resume");
        chooseMore(page, "刷新数据");
        reader.runAll();
        ShadowLooper.idleMainLooper();
        assertFalse(preview.isShowing());
        preview.getButton(AlertDialog.BUTTON_POSITIVE).performClick();
        ShadowLooper.idleMainLooper();
        assertTrue(worker.pending.isEmpty());
        assertNull(find("analytics.analysis.resume"));
        assertNotNull(find("analytics.analysis.request"));
    }

    @Test public void changingTheSelectedModelOrRangeDiscardsPartialSteps() {
        enableStaging();
        StagedRequest failed = startStagedAnalysis();
        failed.index = 1;
        failed.fail = true;
        worker.runAll();
        ShadowLooper.idleMainLooper();
        assertNotNull(find("analytics.analysis.resume"));
        find("analytics.manage").performClick();
        assertTrue(find("analytics.analysis.model").isShown());
        find("analytics.analysis.model").performClick();
        ((AlertDialog) ShadowDialog.getLatestDialog()).getListView().performItemClick(null, 1, 1);
        ShadowLooper.idleMainLooper();
        find("analytics.manage").performClick();
        assertNull(find("analytics.analysis.resume"));
        StagedRequest current = startStagedAnalysis();
        find("analytics.range.selector").performClick();
        ((AlertDialog) ShadowDialog.getLatestDialog()).getListView().performItemClick(null, 0, 0);
        reader.runAll();
        worker.runAll();
        ShadowLooper.idleMainLooper();
        assertTrue(current.cancelled);
        assertEquals(0, current.runs);
        assertNull(find("analytics.analysis.resume"));
        assertNull(find("analytics.analysis.staged"));
        assertNotNull(find("analytics.analysis.request"));
    }

    private void enableStaging() {
        analysis.staged = true;
        chooseMore(page, "刷新数据");
        reader.runAll();
        ShadowLooper.idleMainLooper();
    }

    private AlertDialog openPreview(String action) {
        find(action).performClick();
        return (AlertDialog) ShadowDialog.getLatestDialog();
    }

    private void startAnalysis() {
        find("analytics.analysis.request").performClick();
        AlertDialog preview = (AlertDialog) ShadowDialog.getLatestDialog();
        preview.getButton(AlertDialog.BUTTON_POSITIVE).performClick();
        ShadowLooper.idleMainLooper();
    }

    private StagedRequest startStagedAnalysis() {
        AlertDialog preview = openPreview("analytics.analysis.request");
        preview.getButton(AlertDialog.BUTTON_POSITIVE).performClick();
        ShadowLooper.idleMainLooper();
        assertEquals(1, worker.pending.size());
        return (StagedRequest) analysis.requests.get(analysis.requests.size() - 1);
    }

    @Test public void progressSeparatesTheStageAndEstimateFromTheCurrentDeadline() {
        startAnalysis();
        FakeRequest request = analysis.requests.get(0);
        assertEquals("正在连接模型服务…", text("analytics.analysis.progress"));
        assertEquals("暂时无法估计完成时间", text("analytics.analysis.estimate"));
        assertEquals("已用 0 秒 · 当前最多再等 120 秒", text("analytics.analysis.timing"));
        for (String field : List.of("progress", "estimate", "timing"))
            assertEquals(View.ACCESSIBILITY_LIVE_REGION_NONE, find("analytics.analysis." + field).getAccessibilityLiveRegion());
        request.phase = "模型正在生成分析…";
        request.elapsed = 14;
        request.left = 586;
        request.estimate = "预计还需约 29 秒";
        ShadowLooper.idleMainLooper(1, TimeUnit.SECONDS);
        assertEquals(request.phase, text("analytics.analysis.progress"));
        assertEquals(request.estimate, text("analytics.analysis.estimate"));
        assertEquals("已用 14 秒 · 当前最多再等 586 秒", text("analytics.analysis.timing"));

        find("analytics.tab.rhythm").performClick();
        request.phase = "正在接收分析，已收到 768 个字符";
        request.estimate = "已超过上次用时，仍在等待";
        request.elapsed = 49;
        request.left = 551;
        ShadowLooper.idleMainLooper(1, TimeUnit.SECONDS);
        assertTrue(find("analytics.tab.rhythm").isSelected());
        find("analytics.more").performClick();
        AlertDialog menu = (AlertDialog) ShadowDialog.getLatestDialog();
        assertEquals("AI 解读进度", menu.getListView().getItemAtPosition(0));
        menu.getListView().performItemClick(null, 0, 0);
        ShadowLooper.idleMainLooper();
        assertTrue(find("analytics.tab.overview").isSelected());
        assertEquals(request.phase, text("analytics.analysis.progress"));
        assertEquals(request.estimate, text("analytics.analysis.estimate"));
        assertEquals("已用 49 秒 · 当前最多再等 551 秒", text("analytics.analysis.timing"));
        assertEquals(1, analysis.requests.size());
        worker.runAll();
        ShadowLooper.idleMainLooper();
        assertNull(find("analytics.analysis.progress"));
        assertNotNull(find("analytics.analysis.result"));
        int reads = request.timeReads;
        ShadowLooper.idleMainLooper(2, TimeUnit.SECONDS);
        assertEquals(reads, request.timeReads);
    }

    @Test public void cancellationAndRangeChangesRetireOnlyTheirOwnProgressUpdates() {
        startAnalysis();
        FakeRequest cancelled = analysis.requests.get(0);
        find("analytics.analysis.cancel").performClick();
        assertTrue(cancelled.cancelled);
        assertNull(find("analytics.analysis.timing"));
        assertTrue(text("analytics.analysis.error").contains("已取消"));
        int reads = cancelled.timeReads;
        for (int range : new int[]{2, 3, 4, 1}) {
            startAnalysis();
            FakeRequest previous = analysis.requests.get(analysis.requests.size() - 1);
            previous.phase = "旧报告的进度";
            int previousReads = previous.timeReads;
            find("analytics.range.selector").performClick();
            AlertDialog menu = (AlertDialog) ShadowDialog.getLatestDialog();
            menu.getListView().performItemClick(null, range, range);
            ShadowLooper.idleMainLooper();
            reader.runAll();
            ShadowLooper.idleMainLooper(2, TimeUnit.SECONDS);
            assertTrue(previous.cancelled);
            assertEquals(previousReads, previous.timeReads);
            assertNull(find("analytics.analysis.progress"));
        }
        assertEquals(reads, cancelled.timeReads);
        assertEquals(List.of(7, 7, 30, 90, 0), analysis.ranges);
        startAnalysis();
        worker.runAll();
        ShadowLooper.idleMainLooper();
        assertEquals(1, analysis.requests.stream().mapToInt(request -> request.runs).sum());
        assertNotNull(find("analytics.analysis.result"));
    }

    @Test public void waitingLimitUsesTheSelectedProtocolAndPollingStopsAtZero() {
        analysis.maximum = 240;
        startAnalysis();
        FakeRequest request = analysis.requests.get(0);
        assertTrue(text("analytics.analysis.timeout").contains("总时限 240 秒"));
        request.elapsed = 120;
        request.left = 0;
        ShadowLooper.idleMainLooper(1, TimeUnit.SECONDS);
        assertEquals("已用 120 秒 · 当前最多再等 0 秒", text("analytics.analysis.timing"));
        int reads = request.timeReads;
        ShadowLooper.idleMainLooper(2, TimeUnit.SECONDS);
        assertEquals(reads, request.timeReads);
        assertTrue(find("analytics.analysis.cancel").isEnabled());
        page.close();
        assertTrue(request.cancelled);
    }

    @Test public void selectedFindingUsesOneConfirmedRequestAndLeavesNoQuestionInTheReport() throws Exception {
        reportData = com.douai.module.analytics.JournalExample.twoWeeks(java.nio.file.Files.createTempDirectory(
                activity.getCacheDir().toPath(), "followup").toFile());
        chooseMore(page, "刷新数据");
        reader.runAll();
        ShadowLooper.idleMainLooper();
        assertFalse(find("analytics.question").isShown());
        find("analytics.story.toggle.0").performClick();
        assertTrue(find("analytics.question").isShown());
        find("analytics.question").performClick();
        Dialog dialog = ShadowDialog.getLatestDialog();
        View sheet = dialog.getWindow().getDecorView();
        TextView selected = sheet.findViewWithTag("analytics.followup.focus");
        EditText question = sheet.findViewWithTag("analytics.followup.input");
        assertTrue(question.getText().length() > 0);
        question.setText("这个话题有哪些采集缺口？");
        sheet.findViewWithTag("analytics.followup.preview").performClick();
        String attachment = ((TextView) sheet.findViewWithTag("analytics.followup.payload")).getText().toString();
        JSONObject json = new JSONObject(attachment);
        assertTrue(selected.getText().toString().contains(json.getJSONObject("questionFocus").getString("observation")));
        assertTrue(json.has("selectedEvidence"));
        assertFalse(attachment.contains("采集缺口？"));
        assertTrue(worker.pending.isEmpty());
        sheet.findViewWithTag("analytics.followup.send").performClick();
        assertEquals(1, worker.pending.size());
        dialog.dismiss();
        ShadowLooper.idleMainLooper();
        worker.pending.clear();
        chooseMore(page, "追问当前报告");
        View ordinary = ShadowDialog.getLatestDialog().getWindow().getDecorView();
        ordinary.findViewWithTag("analytics.followup.preview").performClick();
        String plain = ((TextView) ordinary.findViewWithTag("analytics.followup.payload")).getText().toString();
        assertFalse(new JSONObject(plain).has("questionFocus"));
        assertFalse(plain.contains("采集缺口？"));
    }

    @Test public void focusKeepsTheWholeEvidenceInsideBothAttachmentLimits() throws Exception {
        for (String fill : List.of("字".repeat(10800), "a".repeat(15940))) {
            String full = new JSONObject().put("range", new JSONObject().put("days", 7)).put("summary", fill).toString();
            String observation = "在 70 段中手动收藏 7 段。".repeat(10);
            String compact = com.douai.module.analytics.AnalyticsAiAnalysis.focusDocument(full, "收藏", observation);
            assertTrue(compact.length() <= 16000);
            assertTrue(compact.getBytes(java.nio.charset.StandardCharsets.UTF_8).length <= 32768);
            assertEquals(7, new JSONObject(compact).getJSONObject("range").getInt("days"));
            assertEquals(observation, new JSONObject(compact).getJSONObject("questionFocus").getString("observation"));
        }
    }

    @Test public void localReportCanBeSavedAndQuestionDismissedWithoutNetwork() {
        android.content.Context app = activity.getApplicationContext();
        com.douai.module.analytics.AnalyticsHistory.clear(app);
        try {
            chooseMore(page, "保存到历史报告");
            assertFalse(moreOptions(page).contains("保存到历史报告"));
            reader.runAll();
            ShadowLooper.idleMainLooper();
            assertEquals(1, com.douai.module.analytics.AnalyticsHistory.list(app).size());
            assertEquals("已保存到历史报告", text("analytics.report.share.note"));
            assertFalse(moreOptions(page).contains("保存到历史报告"));
            chooseMore(page, "历史报告");
            reader.runAll();
            ShadowLooper.idleMainLooper();
            ShadowDialog.getLatestDialog().dismiss();
            ShadowLooper.idleMainLooper();
            assertFalse(moreOptions(page).contains("保存到历史报告"));
            chooseMore(page, "追问当前报告");
            AlertDialog ask = (AlertDialog) ShadowDialog.getLatestDialog();
            assertNotNull(ask.getWindow().getDecorView().findViewWithTag("analytics.followup.input"));
            ask.dismiss();
            ShadowLooper.idleMainLooper();
            assertTrue(worker.pending.isEmpty());
            assertTrue(analysis.requests.isEmpty());
        } finally { com.douai.module.analytics.AnalyticsHistory.clear(app); }
    }

    @Test public void choosingAnExistingSupplierIsIndependentAndDoesNotRequestAnalysis() {
        find("analytics.manage").performClick();
        assertTrue(find("analytics.analysis.model").isShown());
        assertFalse(find("analytics.report").isShown());
        assertFalse(find("analytics.tabs").isShown());
        assertTrue(text("analytics.analysis.model").contains("跟随全局 · global供应商"));
        find("analytics.analysis.model").performClick();
        AlertDialog chooser = (AlertDialog) ShadowDialog.getLatestDialog();
        assertEquals(4, chooser.getListView().getCount());
        assertEquals("跟随全局模型", chooser.getListView().getAdapter().getItem(0));
        assertTrue(chooser.getListView().getAdapter().getItem(2).toString().endsWith("流式"));
        chooser.getListView().performItemClick(null, 2, 2);
        assertEquals("second", store.getString(AnalyticsAiSettings.MODEL_ID, ""));
        assertTrue(text("analytics.analysis.model").contains("second供应商"));
        assertEquals(savedProfiles, store.getString(AiModelSettings.KEY, ""));
        assertEquals("first", store.getString(AiModelSettings.REPLY_MODEL_ID, ""));
        assertEquals("second", store.getString(AiModelSettings.COMMENT_MODEL_ID, ""));
        assertTrue(analysis.requests.isEmpty());
        find("analytics.analysis.model").performClick();
        ((AlertDialog) ShadowDialog.getLatestDialog()).getListView().performItemClick(null, 0, 0);
        assertEquals("", store.getString(AnalyticsAiSettings.MODEL_ID, "missing"));
        assertTrue(text("analytics.analysis.model").contains("跟随全局"));
    }

    @Test public void anUnselectedGlobalDefaultStillAllowsAnIndependentAnalysisModel() {
        new AiModelSettings(AiModelSettings.read(store).configs, "").save(store);
        chooseMore(page, "刷新数据"); reader.runAll(); ShadowLooper.idleMainLooper();
        assertTrue(text("analytics.analysis.model").contains("跟随全局（未选择模型）"));
        assertNull(find("analytics.analysis.request"));
        assertTrue(find("analytics.analysis.choose").isShown());
        find("analytics.analysis.choose").performClick();
        AlertDialog chooser = (AlertDialog) ShadowDialog.getLatestDialog();
        chooser.getListView().performItemClick(null, 2, 2);
        assertEquals("second", store.getString(AnalyticsAiSettings.MODEL_ID, ""));
        assertEquals("", AiModelSettings.read(store).activeId);
        assertTrue(find("analytics.analysis.request").isEnabled());
        assertEquals("first", store.getString(AiModelSettings.REPLY_MODEL_ID, ""));
        assertEquals("second", store.getString(AiModelSettings.COMMENT_MODEL_ID, ""));
        assertTrue(analysis.requests.isEmpty());
    }

    @Test public void secondaryPromptSavesOnlyOnSaveAndCanBeRestoredToItsDefault() {
        String customPrompt = "只关注浏览时段的变化，保持简洁。".repeat(400);
        find("analytics.manage").performClick();
        assertNull(find("analytics.analysis.prompt.reset"));
        find("analytics.analysis.prompt").performClick();
        PromptEditorDialog editor = (PromptEditorDialog) ShadowDialog.getLatestDialog();
        EditText input = editor.getWindow().getDecorView().findViewWithTag("settings.input.本地数据分析二级提示词");
        assertEquals(AnalyticsAiSettings.DEFAULT_SECONDARY_PROMPT, input.getText().toString());
        input.setText(customPrompt);
        editor.getButton(Dialog.BUTTON_NEGATIVE).performClick();
        assertFalse(store.values.containsKey(AnalyticsAiSettings.SECONDARY_PROMPT));
        find("analytics.analysis.prompt").performClick();
        editor = (PromptEditorDialog) ShadowDialog.getLatestDialog();
        input = editor.getWindow().getDecorView().findViewWithTag("settings.input.本地数据分析二级提示词");
        input.setText(customPrompt);
        editor.getButton(Dialog.BUTTON_POSITIVE).performClick();
        assertEquals(customPrompt, store.getString(AnalyticsAiSettings.SECONDARY_PROMPT, ""));
        assertTrue(text("analytics.analysis.prompt").contains("已自定义"));
        assertTrue(analysis.requests.isEmpty());
        find("analytics.analysis.prompt.reset").performClick();
        assertEquals("", store.getString(AnalyticsAiSettings.SECONDARY_PROMPT, "missing"));
        assertTrue(text("analytics.analysis.prompt").endsWith("默认"));
        assertNull(find("analytics.analysis.prompt.reset"));
        assertEquals("原回复提示", store.getString("reply_prompt", ""));
        assertEquals("原评论提示", store.getString("comment_prompt", ""));
        assertEquals(savedProfiles, store.getString(AiModelSettings.KEY, ""));
    }

    @Test public void settingsStayDisabledDuringARequestAndChangesDiscardTheOldResult() {
        startAnalysis();
        find("analytics.manage").performClick();
        assertFalse(find("analytics.analysis.model").isEnabled());
        assertFalse(find("analytics.analysis.prompt").isEnabled());
        assertEquals(1, analysis.requests.size());
        worker.runAll(); ShadowLooper.idleMainLooper();
        assertNotNull(find("analytics.analysis.result"));
        find("analytics.analysis.model").performClick();
        ((AlertDialog) ShadowDialog.getLatestDialog()).getListView().performItemClick(null, 1, 1);
        assertNull(find("analytics.analysis.result"));
        assertEquals(1, analysis.requests.size());
        assertNotNull(find("analytics.analysis.request"));
        assertNull(find("analytics.analysis.text.overview"));
    }

    @Test public void aDeletedSelectionIsVisibleAndChoosingGlobalRepairsIt() {
        store.putString(AnalyticsAiSettings.MODEL_ID, "deleted");
        chooseMore(page, "刷新数据"); reader.runAll(); ShadowLooper.idleMainLooper();
        assertTrue(text("analytics.analysis.model").contains("所选配置不可用"));
        assertNull(find("analytics.analysis.request"));
        assertTrue(find("analytics.analysis.choose").isShown());
        find("analytics.analysis.choose").performClick();
        AlertDialog chooser = (AlertDialog) ShadowDialog.getLatestDialog();
        assertEquals(-1, chooser.getListView().getCheckedItemPosition());
        chooser.getListView().performItemClick(null, 0, 0);
        assertTrue(find("analytics.analysis.request").isEnabled());
        assertTrue(analysis.requests.isEmpty());
    }

    @Test public void closingTheReportRejectsLateModelAndPromptChanges() {
        find("analytics.manage").performClick();
        find("analytics.analysis.model").performClick();
        AlertDialog chooser = (AlertDialog) ShadowDialog.getLatestDialog();
        chooser.dismiss();
        ShadowLooper.idleMainLooper();
        find("analytics.analysis.prompt").performClick();
        PromptEditorDialog editor = (PromptEditorDialog) ShadowDialog.getLatestDialog();
        EditText input = editor.getWindow().getDecorView().findViewWithTag("settings.input.本地数据分析二级提示词");
        input.setText("页面关闭后不可保存");
        page.close();
        assertFalse(editor.isShowing());
        chooser.getListView().performItemClick(null, 1, 1);
        editor.getButton(Dialog.BUTTON_POSITIVE).performClick();
        assertFalse(store.values.containsKey(AnalyticsAiSettings.MODEL_ID));
        assertFalse(store.values.containsKey(AnalyticsAiSettings.SECONDARY_PROMPT));
        assertEquals(savedProfiles, store.getString(AiModelSettings.KEY, ""));
    }

    private <T extends View> T find(String tag) { return page.dialog().getWindow().getDecorView().findViewWithTag(tag); }
    private String text(String tag) { return ((TextView) find(tag)).getText().toString(); }

    private static AiModelConfig profile(String id, boolean streaming) throws Exception {
        return AiModelConfig.fromJson(new JSONObject().put("id", id).put("name", id + "供应商")
                .put("apiEndpoint", "https://" + id + ".example.test/v1").put("modelName", id + "-model")
                .put("responseMode", streaming ? AiModelConfig.RESPONSE_STREAM : AiModelConfig.RESPONSE_SYNC));
    }

    private static AnalyticsSnapshot data() {
        return new AnalyticsSnapshot(2, 1, 1, 0, 1, 1, 1,
                List.of(), List.of(), List.of(), List.of(), List.of(), new long[24], List.of());
    }

    private final class AnalysisService implements LocalAnalyticsDialog.AnalysisService {
        final List<FakeRequest> requests = new ArrayList<>();
        final List<Integer> ranges = new ArrayList<>();
        boolean staged;
        int maximum = 600;
        @Override public boolean isConfigured() {
            try { AnalyticsAiSettings.models(store).selected(); return true; }
            catch (RuntimeException ignored) { return false; }
        }
        @Override public String modelLabel() { return AnalyticsAiSettings.models(store).selected().name; }
        @Override public Request prepare(AnalyticsSnapshot snapshot, int days) {
            ranges.add(days);
            if (staged && days != 1) return new StagedRequest(modelLabel(), 0);
            FakeRequest request = new FakeRequest(modelLabel(), maximum);
            requests.add(request); return request;
        }
    }

    private final class StagedRequest extends FakeRequest {
        int index;
        boolean fail, cancelDuringRun;

        StagedRequest(String label, int index) {
            super(label, 600);
            this.index = index;
            analysis.requests.add(this);
        }

        @Override public int partCount() { return 3; }
        @Override public int partIndex() { return index; }
        @Override public String partTitle(int i) { return List.of("内容与来源", "节奏与互动", "趋势与综合观察").get(i); }
        @Override public String partDocument(int i) { return "{\"part\":" + i + "}"; }
        @Override public String previewDocument(int i) {
            return index == 2 && i == 2 ? "{\"summary\":\"前两步结论\"}" : partDocument(i);
        }
        @Override public String progressLabel() { return "第 " + (index + 1) + "/3 步 · " + partTitle(index) + "\n" + phase; }
        @Override public StagedRequest retryRemaining() { return new StagedRequest(label, index); }
        @Override public String run() throws Exception {
            if (cancelDuringRun) find("analytics.analysis.cancel").performClick();
            String response = super.run();
            if (fail) throw new IllegalStateException();
            return response;
        }
    }

    private static class FakeRequest implements LocalAnalyticsDialog.AnalysisService.Request {
        final String label;
        final int maximum;
        String phase = "正在连接模型服务…";
        String estimate = "";
        long elapsed;
        int left = 120, timeReads, runs;
        boolean cancelled;

        FakeRequest(String label, int maximum) {
            this.label = label;
            this.maximum = maximum;
        }

        @Override public String modelLabel() { return label; }
        @Override public int timeoutSeconds() { return 120; }
        @Override public int maxWaitSeconds() { return maximum; }
        @Override public int remainingSeconds() { timeReads++; return left; }
        @Override public long elapsedSeconds() { return elapsed; }
        @Override public String estimateLabel() { return estimate; }
        @Override public String progressLabel() { return phase; }
        @Override public String run() throws Exception {
            runs++;
            JSONObject response = new JSONObject();
            for (String key : new String[]{"overview", "trend", "types", "authors", "topics", "features", "hours"})
                response.put(key, "已完成图表分析");
            return response.toString();
        }
        @Override public void cancel() { cancelled = true; }
    }

    private static final class ManualExecutor implements Executor {
        final ArrayDeque<Runnable> pending = new ArrayDeque<>();
        @Override public void execute(Runnable command) { pending.add(command); }
        void runAll() { while (!pending.isEmpty()) pending.remove().run(); }
    }

    private static final class MemoryStore implements SettingsStore {
        final Map<String, Object> values = new HashMap<>();
        @Override public FeatureSettings load() { return FeatureSettings.defaults(); }
        @Override public void save(FeatureSettings settings) { }
        @Override public String getString(String key, String fallback) { return (String) values.getOrDefault(key, fallback); }
        @Override public boolean getBoolean(String key, boolean fallback) { return (Boolean) values.getOrDefault(key, fallback); }
        @Override public void putString(String key, String value) { values.put(key, value); }
        @Override public void putBoolean(String key, boolean value) { values.put(key, value); }
    }
}
