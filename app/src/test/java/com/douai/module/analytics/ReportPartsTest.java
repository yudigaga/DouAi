package com.douai.module.analytics;

import org.json.JSONArray;
import org.json.JSONObject;
import org.junit.Rule;
import org.junit.Test;
import org.junit.rules.TemporaryFolder;
import org.junit.runner.RunWith;
import org.robolectric.RobolectricTestRunner;
import org.robolectric.annotation.Config;

import java.nio.charset.StandardCharsets;
import java.util.ArrayList;
import java.util.Iterator;
import java.util.List;

import static org.junit.Assert.*;

@RunWith(RobolectricTestRunner.class)
@Config(manifest = Config.NONE, sdk = 35)
public class ReportPartsTest {
    @Rule public final TemporaryFolder cache = new TemporaryFolder();
    private static final List<String> CHARTS = List.of("overview", "trend", "types", "authors", "topics", "features", "hours");

    @Test public void requiresThreeUsefulTasksInAMultiDayReport() {
        for (int days : List.of(7, 30, 90, 0)) assertTrue(ReportParts.supports(CHARTS, days));
        assertFalse(ReportParts.supports(CHARTS, 1));
        assertFalse(ReportParts.supports(List.of("overview", "hours"), 30));
        assertFalse(ReportParts.supports(List.of("types", "authors", "overview"), 7));
        assertTrue(ReportParts.supports(List.of("types", "overview", "hours"), 7));
    }

    @Test public void segmentsCoverTheEntirePreviewAndAssignEachTaskExactlyOnce() throws Exception {
        for (int days : List.of(7, 30, 90, 0)) {
            var data = days == 7 ? JournalExample.withInteractions(cache.newFolder())
                    : JournalExample.twoWeeks(cache.newFolder(), days);
            String original = AnalyticsAiAnalysis.document(data, days, "观察摄影和旅行🌟");
            JSONObject root = new JSONObject(original);
            ReportParts request = ReportParts.create(original);
            List<JSONObject> segments = new ArrayList<>(), portraits = new ArrayList<>();
            List<String> charts = new ArrayList<>(), facts = new ArrayList<>();
            for (int i = 0; i < ReportParts.COUNT; i++) {
                String raw = request.document(i);
                assertTrue(raw.length() < original.length());
                assertTrue(raw.getBytes(StandardCharsets.UTF_8).length <= 32768);
                JSONObject doc = new JSONObject(raw);
                segments.add(doc);
                JSONObject portrait = doc.getJSONObject("portraitEvidence");
                portraits.add(portrait);
                assertEquals("观察摄影和旅行🌟", doc.getString("selfReport"));
                assertEquals(root.getJSONObject("range").toString(), doc.getJSONObject("range").toString());
                assertEquals(root.getJSONObject("portraitEvidence").getJSONArray("coverageLimitations").toString(),
                        portrait.getJSONArray("coverageLimitations").toString());
                assertTrue(request.task(i).contains(request.title(i)));
                assertEquals(i == 2, request.task(i).contains("\"summary\""));
                charts.addAll(rows(doc.getJSONArray("chartSources")));
                facts.addAll(rows(doc.getJSONArray("selectedEvidence")));
            }
            assertPreserved(root, segments, List.of("selectedEvidence", "chartSources", "portraitEvidence"));
            assertPreserved(root.getJSONObject("portraitEvidence"), portraits, List.of());
            assertEquals(rows(root.getJSONArray("chartSources")).stream().sorted().toList(), charts.stream().sorted().toList());
            assertEquals(rows(root.getJSONArray("selectedEvidence")).stream().sorted().toList(), facts.stream().sorted().toList());
            assertTrue(segments.get(2).has("trend"));
            assertTrue(segments.get(2).has("typesTop10"));
            if (days == 7) {
                assertTrue(portraits.get(1).has("behaviorDetails"));
                assertTrue(portraits.get(2).has("behaviorDetails"));
            }
        }
    }

    private static void assertPreserved(JSONObject original, List<JSONObject> parts, List<String> split) throws Exception {
        for (Iterator<String> it = original.keys(); it.hasNext();) {
            String key = it.next();
            if (split.contains(key)) continue;
            boolean found = false;
            for (JSONObject part : parts) {
                if (!part.has(key)) continue;
                found = true;
                assertEquals(key, original.get(key).toString(), part.get(key).toString());
            }
            assertTrue(key, found);
        }
    }

    private static List<String> rows(JSONArray values) throws Exception {
        List<String> result = new ArrayList<>();
        for (int i = 0; i < values.length(); i++) result.add(values.get(i).toString());
        return result;
    }

    private static JSONObject fixture() throws Exception {
        JSONArray observations = new JSONArray();
        for (String type : List.of("trend", "hours", "types"))
            observations.put(new JSONObject().put("id", type + "-id").put("type", type).put("title", type)
                    .put("body", "本地事实 778 次").put("coverage", new JSONArray().put("覆盖有限")));
        return new JSONObject().put("range", new JSONObject().put("days", 7))
                .put("portraitEvidence", new JSONObject()).put("chartSources", new JSONArray(CHARTS))
                .put("selectedEvidence", observations);
    }

    private static JSONObject reply(ReportParts parts, int index) throws Exception {
        JSONObject doc = new JSONObject(parts.document(index));
        JSONObject charts = new JSONObject();
        for (String chart : rows(doc.getJSONArray("chartSources"))) charts.put(chart, "图表解读" + chart);
        String id = doc.getJSONArray("selectedEvidence").getJSONObject(0).getString("id");
        JSONObject row = new JSONObject().put("evidenceId", id).put("explanation", "解释" + id)
                .put("alternative", "也可能受分发影响。").put("question", "主动搜索过吗？");
        JSONObject answer = new JSONObject().put("version", 2).put("charts", charts)
                .put("discoveries", new JSONArray().put(row));
        if (index == 2) answer.put("summary", "综合观察");
        return answer;
    }

    @Test public void mergeKeepsEvidenceOrderAndRestoresTheFullLocalReport() throws Exception {
        JSONObject source = fixture();
        ReportParts parts = ReportParts.create(source.toString());
        for (int i : List.of(2, 0, 1)) parts.accept(i, "```json\n" + reply(parts, i) + "\n```");
        JSONObject merged = new JSONObject(parts.merged());
        assertEquals("综合观察", merged.getString("summary"));
        JSONArray evidence = source.getJSONArray("selectedEvidence");
        for (int i = 0; i < 3; i++) assertEquals(evidence.getJSONObject(i).getString("id"),
                merged.getJSONArray("discoveries").getJSONObject(i).getString("evidenceId"));
        var result = AnalyticsAiAnalysis.parseResult(PortraitAiStories.normalize(parts.merged(), evidence, CHARTS));
        assertFalse(result.partial());
        for (String key : CHARTS) assertTrue(key, result.hasSection(key));
        assertTrue(result.trend.contains("778 次"));
        assertEquals("解释hours-id", result.explanation("hours-id"));
    }

    @Test public void invalidAndCrossTaskRepliesCannotReplaceAnAcceptedResult() throws Exception {
        ReportParts parts = ReportParts.create(fixture().toString());
        for (int i = 0; i < 3; i++) parts.accept(i, reply(parts, i).toString());
        String saved = parts.merged();
        for (String invalid : List.of("", "{}", reply(parts, 0) + " tail", reply(parts, 1).toString(),
                reply(parts, 2).toString(), "{\"version\":2,\"discoveries\":[]}",
                "{\"version\":2,\"discoveries\":[],\"charts\":{\"types\":\"虚构 120 次\"}}")) {
            assertThrows(Exception.class, () -> parts.accept(0, invalid));
            assertEquals(saved, parts.merged());
        }
        ReportParts retry = parts.copyBefore(1);
        retry.accept(1, reply(retry, 1).toString());
        assertThrows(IllegalStateException.class, retry::merged);
        retry.accept(2, reply(retry, 2).put("summary", "再次观察").toString());
        assertEquals("再次观察", new JSONObject(retry.merged()).getString("summary"));
        assertEquals(saved, parts.merged());
    }

    @Test public void partialAnswersKeepOnlyUsableFieldsFromTheirAssignedTask() throws Exception {
        ReportParts parts = ReportParts.create(fixture().toString());
        JSONObject first = reply(parts, 0).put("summary", "越界总结");
        first.getJSONObject("charts").put("hours", "越界时段").put("types", "虚构 99 次");
        JSONArray rows = first.getJSONArray("discoveries");
        rows.put(rows.getJSONObject(0)).put(reply(parts, 1).getJSONArray("discoveries").getJSONObject(0));
        parts.accept(0, first.toString());
        parts.accept(1, reply(parts, 1).toString());
        JSONObject third = new JSONObject(parts.previewDocument(2));
        assertFalse(third.toString().contains("越界"));
        assertFalse(third.toString().contains("虚构"));
        JSONArray prior = third.getJSONArray("priorAnalysis");
        assertEquals(0, prior.getJSONObject(0).getJSONArray("discoveries").length());
        assertFalse(prior.getJSONObject(0).getJSONObject("charts").has("types"));
        assertEquals("hours-id", prior.getJSONObject(1).getJSONArray("discoveries").getJSONObject(0).getString("evidenceId"));
        assertEquals(parts.previewDocument(2), parts.copyBefore(2).previewDocument(2));
        assertEquals(parts.document(2), parts.copyBefore(1).previewDocument(2));
        parts.accept(2, reply(parts, 2).toString());
        String merged = parts.merged();
        assertFalse(merged.contains("越界"));
        assertFalse(merged.contains("虚构"));
        var result = AnalyticsAiAnalysis.parseResult(PortraitAiStories.normalize(merged,
                fixture().getJSONArray("selectedEvidence"), CHARTS));
        assertTrue(result.partial());
        assertTrue(result.hasSection("authors"));
        assertFalse(result.hasSection("types"));
        assertEquals("解释hours-id", result.explanation("hours-id"));
        assertEquals("", result.explanation("types-id"));
    }
}
