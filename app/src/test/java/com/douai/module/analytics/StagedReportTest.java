package com.douai.module.analytics;

import com.douai.module.config.AiModelConfig;
import com.douai.module.config.AiModelSettings;
import com.douai.module.config.AnalyticsAiSettings;
import com.douai.module.config.SettingsRepository;
import com.douai.module.analytics.AnalyticsAiAnalysis.AnalysisRequest;
import com.douai.module.analytics.AnalyticsAiAnalysis.AnalysisFailure;

import okhttp3.mockwebserver.MockResponse;
import okhttp3.mockwebserver.MockWebServer;
import okhttp3.mockwebserver.RecordedRequest;
import okhttp3.mockwebserver.SocketPolicy;

import org.json.JSONArray;
import org.json.JSONObject;
import org.junit.Test;
import org.junit.runner.RunWith;
import org.robolectric.RobolectricTestRunner;
import org.robolectric.RuntimeEnvironment;
import org.robolectric.annotation.Config;

import java.nio.file.Files;
import java.util.ArrayList;
import java.util.List;
import java.util.UUID;
import java.util.concurrent.CancellationException;
import java.util.concurrent.ExecutionException;
import java.util.concurrent.Executors;
import java.util.concurrent.TimeUnit;

import static org.junit.Assert.*;

@RunWith(RobolectricTestRunner.class)
@Config(manifest = Config.NONE, sdk = 35)
public final class StagedReportTest {
    private final List<String> diagnostics = new ArrayList<>();

    private static SettingsRepository settings(MockWebServer server) throws Exception {
        SettingsRepository store = new SettingsRepository(RuntimeEnvironment.getApplication()
                .getSharedPreferences("staged-" + UUID.randomUUID(), 0));
        AiModelConfig config = AiModelConfig.fromJson(new JSONObject().put("id", "local-test")
                .put("name", "测试分析").put("modelName", "synthetic").put("apiEndpoint", server.url("/v1").toString())
                .put("allowInsecureHttp", true).put("apiKey", "PRIVATE_SECRET")
                .put("protocol", AiModelConfig.RESPONSES).put("responseMode", AiModelConfig.RESPONSE_STREAM)
                .put("timeoutSeconds", 120).put("systemPrompt", "PRIVATE_PRIMARY"));
        new AiModelSettings(List.of(config), config.id).save(store);
        store.putString(AnalyticsAiSettings.SECONDARY_PROMPT, "PRIVATE_SECONDARY");
        return store;
    }

    private AnalysisRequest prepare(SettingsRepository store) throws Exception {
        var data = JournalExample.withInteractions(Files.createTempDirectory(
                RuntimeEnvironment.getApplication().getCacheDir().toPath(), "staged").toFile());
        assertFalse(AnalyticsAiAnalysis.canStage(data, 1));
        for (int days : new int[]{7, 30, 90, 0}) assertTrue(AnalyticsAiAnalysis.canStage(data, days));
        var request = AnalyticsAiAnalysis.prepareAuto(store, data, 7, "PRIVATE_PURPOSE", diagnostics::add);
        assertEquals(3, request.partCount());
        assertEquals(0, request.partIndex());
        assertEquals(120, request.timeoutSeconds());
        assertEquals(600, request.maxWaitSeconds());
        assertTrue(request.progressLabel(), request.progressLabel().contains("1/3"));
        assertEquals(AnalyticsAiAnalysis.document(data.focused("PRIVATE_SECONDARY"), 7, "PRIVATE_PURPOSE"), request.document());
        assertNull(request.retryRemaining());
        return request;
    }

    private static MockResponse response(AnalysisRequest request, int index) throws Exception {
        JSONObject part = new JSONObject(request.partDocument(index));
        JSONArray facts = part.getJSONArray("selectedEvidence");
        JSONArray discoveries = new JSONArray();
        for (int i = 0; i < facts.length(); i++) {
            discoveries.put(new JSONObject().put("evidenceId", facts.getJSONObject(i).getString("id"))
                    .put("explanation", "分布具有差异。").put("alternative", "也可能与推荐有关。")
                    .put("question", "会主动搜寻这类作品吗？"));
        }
        JSONArray sources = part.getJSONArray("chartSources");
        JSONObject charts = new JSONObject();
        for (int i = 0; i < sources.length(); i++) charts.put(sources.getString(i), "结合记录范围理解。" + request.partTitle(index));
        JSONObject answer = new JSONObject().put("version", 2).put("discoveries", discoveries).put("charts", charts);
        if (index == 2) answer.put("summary", "内容分布与浏览节奏各有变化，尚缺少直接关联。");
        String body = "data: {\"type\":\"response.created\"}\n\n"
                + "data: " + new JSONObject().put("type", "response.output_text.done").put("text", answer.toString())
                + "\n\ndata: {\"type\":\"response.completed\",\"response\":{\"status\":\"completed\"}}\n\n";
        return new MockResponse().setHeader("Content-Type", "text/event-stream").setBody(body);
    }

    private static String verifyPosted(MockWebServer server, AnalysisRequest request, int index) throws Exception {
        RecordedRequest posted = server.takeRequest(4, TimeUnit.SECONDS);
        assertNotNull(posted);
        JSONObject body = new JSONObject(posted.getBody().readUtf8());
        assertTrue(body.getBoolean("stream"));
        assertEquals("synthetic", body.getString("model"));
        assertTrue(body.toString().contains("PRIVATE_PRIMARY"));
        assertTrue(body.toString().contains("PRIVATE_SECONDARY"));
        assertFalse(body.toString().contains("CHANGED_AFTER_PREVIEW"));
        Object content = body.getJSONArray("input").getJSONObject(0).get("content");
        String text = content instanceof String ? (String) content : ((JSONArray) content).getJSONObject(0).getString("text");
        assertEquals(1, body.getJSONArray("input").length());
        String sent = text.substring(text.indexOf("[附件文本]\n") + "[附件文本]\n".length());
        if (index < 2) {
            assertEquals(request.partDocument(index), sent);
            assertFalse(text.contains("分布具有差异"));
            assertFalse(body.toString().contains("priorAnalysis"));
            return sent;
        }
        assertTrue(body.toString().contains("priorAnalysis"));
        assertTrue(body.toString().contains("selectedComparison"));
        JSONObject summary = new JSONObject(sent);
        JSONArray prior = summary.getJSONArray("priorAnalysis");
        assertEquals(2, prior.length());
        summary.remove("priorAnalysis");
        assertEquals(request.partDocument(index), summary.toString());
        for (int step = 0; step < 2; step++) {
            JSONObject source = new JSONObject(request.partDocument(step));
            JSONObject earlier = prior.getJSONObject(step);
            assertEquals(step + 1, earlier.getInt("step"));
            JSONArray keys = source.getJSONArray("chartSources");
            JSONObject charts = earlier.getJSONObject("charts");
            assertEquals(keys.length(), charts.length());
            for (int i = 0; i < keys.length(); i++)
                assertEquals("结合记录范围理解。" + request.partTitle(step), charts.getString(keys.getString(i)));
            JSONArray facts = source.getJSONArray("selectedEvidence");
            JSONArray rows = earlier.getJSONArray("discoveries");
            assertEquals(facts.length(), rows.length());
            for (int i = 0; i < facts.length(); i++) {
                JSONObject fact = facts.getJSONObject(i);
                JSONObject item = rows.getJSONObject(i);
                assertEquals(fact.getString("id"), item.getString("evidenceId"));
                assertEquals("分布具有差异。", item.getString("explanation"));
                assertEquals("也可能与推荐有关。", item.getString("alternative"));
                assertEquals("会主动搜寻这类作品吗？", item.getString("question"));
                assertEquals(fact.getString("body"), item.getJSONObject("evidence").getString("body"));
            }
        }
        return sent;
    }

    @Test public void automaticModeUsesOneRequestForTodayAndSparseData() throws Exception {
        try (MockWebServer server = new MockWebServer()) {
            var store = settings(server);
            var data = JournalExample.withInteractions(Files.createTempDirectory(
                    RuntimeEnvironment.getApplication().getCacheDir().toPath(), "auto").toFile());
            for (int days : List.of(1, 7, 30, 90, 0)) {
                var request = AnalyticsAiAnalysis.prepareAuto(store, data, days, "", diagnostics::add);
                assertEquals(days == 1 ? 1 : 3, request.partCount());
                assertEquals(request.partDocument(0), request.previewDocument(0));
                request.cancel();
            }
            var sparse = new AnalyticsSnapshot(0, 1, 0, 0, 1, 1, 0, List.of(), List.of(), List.of(),
                    List.of(), data.features, new long[24], List.of(), data.portrait);
            var single = AnalyticsAiAnalysis.prepareAuto(store, sparse, 7, "", diagnostics::add);
            assertEquals(1, single.partCount());
            assertEquals(0, server.getRequestCount());
            single.cancel();
        }
    }

    @Test public void confirmationSendsThreeRequestsAndSynthesizesTheTwoValidatedReplies() throws Exception {
        try (MockWebServer server = new MockWebServer()) {
            var store = settings(server);
            var request = prepare(store);
            assertEquals(0, server.getRequestCount());
            assertEquals(request.partDocument(2), request.previewDocument(2));
            for (int i = 0; i < 3; i++) server.enqueue(response(request, i));
            store.putString(AnalyticsAiSettings.SECONDARY_PROMPT, "CHANGED_AFTER_PREVIEW");
            var result = AnalyticsAiAnalysis.parseResult(request.run());
            assertEquals(3, server.getRequestCount());
            for (int i = 0; i < 3; i++) verifyPosted(server, request, i);
            assertTrue(result.hasSummary());
            assertEquals("内容分布与浏览节奏各有变化，尚缺少直接关联。", result.portrait);
            assertFalse(request.document().contains("priorAnalysis"));
            assertFalse(result.partial());
            JSONObject full = new JSONObject(request.document());
            JSONArray charts = full.getJSONArray("chartSources");
            for (int i = 0; i < charts.length(); i++) assertTrue(result.hasSection(charts.getString(i)));
            JSONArray facts = full.getJSONArray("selectedEvidence");
            for (int i = 0; i < facts.length(); i++)
                assertEquals("分布具有差异。", result.explanation(facts.getJSONObject(i).getString("id")));
            assertNull(request.retryRemaining());
            assertFalse(String.join("\n", diagnostics).contains("PRIVATE_"));
        }
    }

    @Test public void largeReportsSplitBeforeTheSingleDocumentBudgetIsApplied() throws Exception {
        try (MockWebServer server = new MockWebServer()) {
            var store = settings(server);
            var snapshot = JournalExample.twoWeeks(Files.createTempDirectory(
                    RuntimeEnvironment.getApplication().getCacheDir().toPath(), "long-range").toFile(), 90);
            List<AnalyticsSnapshot.Bucket> trend = new ArrayList<>();
            for (int i = 0; i < 90; i++) trend.add(new AnalyticsSnapshot.Bucket("long-day-label-" + i, 1000 + i));
            List<AnalyticsSnapshot.Rank> ranks = new ArrayList<>();
            for (int i = 0; i < 10; i++) ranks.add(new AnalyticsSnapshot.Rank(i + "\\".repeat(59), 1000 + i));
            var rich = new AnalyticsSnapshot(100000, 20000, 90000, 5, 90, 90, 0,
                    trend, ranks, ranks, ranks, ranks, snapshot.hours, List.of(), snapshot.portrait);
            var request = AnalyticsAiAnalysis.prepareAuto(store, rich, 90, "", diagnostics::add);
            JSONObject history = new JSONObject(request.document());
            assertTrue(history.getJSONObject("portraitEvidence").has("omittedForSize"));
            JSONObject content = new JSONObject(request.partDocument(0)).getJSONObject("portraitEvidence");
            assertTrue(content.has("weekComparison"));
            assertTrue(content.has("monthComparison"));
            assertTrue(content.has("localCompositeObservations"));
            assertTrue(new JSONObject(request.partDocument(1)).getJSONObject("portraitEvidence").has("weekdayHoursMondayFirst"));
            assertEquals(90, new JSONObject(request.partDocument(2)).getJSONArray("trend").length());
            for (int i = 0; i < 3; i++) {
                assertFalse(request.partDocument(i).contains("omittedForSize"));
                server.enqueue(response(request, i));
            }
            assertFalse(AnalyticsAiAnalysis.parseResult(request.run()).partial());
            for (int i = 0; i < 3; i++) verifyPosted(server, request, i);
        }
    }

    @Test public void failureStopsAtItsStepAndExplicitResumeDoesNotRepeatEarlierCharges() throws Exception {
        try (MockWebServer server = new MockWebServer()) {
            var store = settings(server);
            var original = prepare(store);
            server.enqueue(response(original, 0));
            server.enqueue(new MockResponse().setResponseCode(503));
            AnalysisFailure failure = assertThrows(AnalysisFailure.class, original::run);
            assertEquals(AnalysisFailure.Kind.HTTP, failure.kind());
            assertEquals(1, original.partIndex());
            assertEquals(2, server.getRequestCount());
            store.putString(AnalyticsAiSettings.SECONDARY_PROMPT, "CHANGED_AFTER_PREVIEW");
            var queued = original.retryRemaining();
            queued.cancel();
            var resumed = queued.retryRemaining();
            assertNotNull(resumed);
            assertEquals(1, resumed.partIndex());
            assertEquals(original.document(), resumed.document());
            assertEquals(original.partDocument(1), resumed.partDocument(1));
            assertEquals(2, server.getRequestCount());
            server.enqueue(response(original, 1));
            server.enqueue(response(original, 2));
            assertFalse(AnalyticsAiAnalysis.parseResult(resumed.run()).partial());
            assertEquals(4, server.getRequestCount());
            for (int index : List.of(0, 1, 1, 2)) verifyPosted(server, original, index);
            assertNull(resumed.retryRemaining());
        }
    }

    @Test public void missingSynthesisRetriesOnlyTheThirdWithTheSameEvidenceAndPreview() throws Exception {
        try (MockWebServer server = new MockWebServer()) {
            var original = prepare(settings(server));
            server.enqueue(response(original, 0));
            server.enqueue(response(original, 1));
            server.enqueue(response(original, 2).setBody("data: " + new JSONObject()
                    .put("type", "response.output_text.done")
                    .put("text", "{\"version\":2,\"discoveries\":[],\"charts\":{\"trend\":\"变化明显。\"}}")
                    + "\n\ndata: {\"type\":\"response.completed\",\"response\":{\"status\":\"completed\"}}\n\n"));
            AnalysisFailure failure = assertThrows(AnalysisFailure.class, original::run);
            assertEquals(AnalysisFailure.Kind.FORMAT, failure.kind());
            assertEquals(3, server.getRequestCount());
            verifyPosted(server, original, 0);
            verifyPosted(server, original, 1);
            String before = verifyPosted(server, original, 2);
            var retry = original.retryRemaining();
            assertEquals(2, retry.partIndex());
            assertEquals(before, retry.previewDocument(2));
            server.enqueue(response(original, 2));
            assertFalse(AnalyticsAiAnalysis.parseResult(retry.run()).partial());
            assertEquals(4, server.getRequestCount());
            assertEquals(before, verifyPosted(server, retry, 2));
            assertFalse(String.join("\n", diagnostics).contains("分布具有差异"));
        }
    }

    @Test public void cancellationDuringTheSecondResponseCannotSendTheThird() throws Exception {
        var worker = Executors.newSingleThreadExecutor();
        try (MockWebServer server = new MockWebServer()) {
            var request = prepare(settings(server));
            server.enqueue(response(request, 0).setBodyDelay(1200, TimeUnit.MILLISECONDS));
            server.enqueue(new MockResponse().setSocketPolicy(SocketPolicy.NO_RESPONSE));
            var pending = worker.submit(request::run);
            assertNotNull(server.takeRequest(5, TimeUnit.SECONDS));
            assertNotNull(server.takeRequest(5, TimeUnit.SECONDS));
            assertTrue(request.progressLabel().contains("2/3"));
            assertTrue(request.estimateLabel(), request.estimateLabel().contains("还需约"));
            request.cancel();
            ExecutionException failure = assertThrows(ExecutionException.class, () -> pending.get(3, TimeUnit.SECONDS));
            assertTrue(failure.getCause() instanceof CancellationException);
            assertEquals(2, server.getRequestCount());
            assertEquals(1, request.retryRemaining().partIndex());
        } finally {
            worker.shutdownNow();
        }
    }
}
