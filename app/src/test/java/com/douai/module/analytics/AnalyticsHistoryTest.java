package com.douai.module.analytics;

import android.content.Context;
import android.content.ContextWrapper;

import org.json.JSONObject;
import org.junit.Before;
import org.junit.Rule;
import org.junit.Test;
import org.junit.rules.TemporaryFolder;
import org.junit.runner.RunWith;
import org.robolectric.RobolectricTestRunner;
import org.robolectric.RuntimeEnvironment;
import org.robolectric.annotation.Config;

import java.io.File;
import java.util.List;

import static org.junit.Assert.*;

@RunWith(RobolectricTestRunner.class)
@Config(manifest = Config.NONE, sdk = 35)
public final class AnalyticsHistoryTest {
    @Rule public TemporaryFolder temporary = new TemporaryFolder();
    private Context app;
    private static final String DOCUMENT = "{\"totals\":{\"views\":27,\"uniqueWorks\":17,\"featureUses\":4},"
            + "\"portraitEvidence\":{\"startDate\":\"2026-05-01\",\"endDate\":\"2026-05-07\"},"
            + "\"selectedEvidence\":[{\"id\":\"topic\",\"title\":\"常见话题\",\"body\":\"跨日出现\"},"
            + "{\"id\":\"hours\",\"title\":\"时段\",\"body\":\"集中在上午\"}]}";

    @Before public void setup() throws Exception {
        File root = temporary.newFolder("no-backup");
        app = new ContextWrapper(RuntimeEnvironment.getApplication()) {
            @Override public Context getApplicationContext() { return this; }
            @Override public File getNoBackupFilesDir() { return root; }
        };
    }

    @Test public void savedReportsKeepDistinctSnapshotsAndOnlyTheOriginalAnalysis() throws Exception {
        assertTrue(AnalyticsHistory.list(app).isEmpty());
        assertEquals(0, app.getNoBackupFilesDir().list().length);
        JSONObject response = new JSONObject();
        for (String key : List.of("overview", "trend", "types", "authors", "topics", "features", "hours"))
            response.put(key, "当期解读 " + key);
        AnalyticsAiAnalysis.Result ai = AnalyticsAiAnalysis.parseResult(response.toString());
        AnalyticsHistory.Entry first = AnalyticsHistory.save(app, DOCUMENT, "最近 7 天", 101, "当时模型", ai);
        AnalyticsHistory.Entry second = AnalyticsHistory.save(app, DOCUMENT.replace("27", "31"), "最近 7 天", 102, "本地统计", null);
        assertNotEquals(first.id, second.id);
        assertEquals(second.id, AnalyticsHistory.list(app).get(0).id);
        assertTrue(second.text.contains("31"));
        assertFalse(second.text.contains("当期解读"));
        AnalyticsHistory.Entry original = AnalyticsHistory.read(app, first.id);
        assertEquals("最近 7 天", original.range);
        assertEquals(101, original.generatedAt);
        assertEquals("当时模型", original.modelLabel);
        assertEquals(DOCUMENT, original.document);
        assertTrue(original.text.contains("2026-05-01"));
        assertTrue(original.text.contains(ai.shareText()));
        assertTrue(original.text.contains("跨日出现"));
    }

    @Test public void feedbackBelongsToOneSavedObservationAndMustBeExplicitlyIncluded() {
        AnalyticsHistory.Entry first = AnalyticsHistory.save(app, DOCUMENT, "最近 7 天", 100, "本地统计", null);
        AnalyticsHistory.Entry other = AnalyticsHistory.save(app, DOCUMENT, "最近 7 天", 100, "本地统计", null);
        AnalyticsHistory.rate(app, first.id, 0, "部分符合");
        AnalyticsHistory.rate(app, first.id, 1, "不符合");
        AnalyticsHistory.Entry rated = AnalyticsHistory.read(app, first.id);
        assertTrue(rated.selectedFeedback(List.of()).isEmpty());
        String one = rated.selectedFeedback(List.of(1));
        assertTrue(one.contains("时段"));
        assertTrue(one.contains("不符合"));
        assertFalse(one.contains("部分符合"));
        assertFalse(rated.text.contains("不符合"));
        assertEquals(DOCUMENT, rated.document);
        assertTrue(AnalyticsHistory.read(app, other.id).selectedFeedback(List.of(0, 1)).isEmpty());
        assertThrows(IllegalArgumentException.class, () -> AnalyticsHistory.rate(app, first.id, 2, "符合"));
        assertThrows(IllegalArgumentException.class, () -> AnalyticsHistory.rate(app, first.id, 0, "其他"));
        AnalyticsHistory.rate(app, first.id, 1, "");
        assertTrue(AnalyticsHistory.read(app, first.id).selectedFeedback(List.of(1)).isEmpty());
        AnalyticsHistory.delete(app, other.id);
        assertThrows(IllegalStateException.class, () -> AnalyticsHistory.read(app, other.id));
        assertEquals(1, AnalyticsHistory.list(app).size());
        AnalyticsHistory.clear(app);
        assertTrue(AnalyticsHistory.list(app).isEmpty());
        assertThrows(IllegalStateException.class, () -> AnalyticsHistory.read(app, first.id));
        assertThrows(IllegalStateException.class, () -> AnalyticsHistory.rate(app, first.id, 0, "符合"));
        assertTrue(AnalyticsHistory.list(app).isEmpty());
    }

    @Test public void basicStatisticsAlsoSupportOneScopedRating() {
        AnalyticsHistory.Entry plain = AnalyticsHistory.save(app, "{\"totals\":{\"views\":8}}", "今天", 1, "本地统计", null);
        AnalyticsHistory.rate(app, plain.id, 0, "符合");
        assertTrue(AnalyticsHistory.read(app, plain.id).selectedFeedback(List.of(0)).contains("符合"));
    }

    @Test public void reportWithoutStrongFindingsOffersSeparateChartFeedback() {
        AnalyticsHistory.Entry charts = AnalyticsHistory.save(app,
                "{\"totals\":{\"views\":3},\"chartSources\":[\"overview\",\"types\",\"hours\"]}",
                "今天", 102, "本地统计", null);
        assertEquals(List.of("浏览概览", "作品类型", "浏览时段"), charts.titles);
        AnalyticsHistory.Entry rated = AnalyticsHistory.rate(app, charts.id, 2, "不符合");
        assertEquals("浏览时段 · 不符合", rated.selectedFeedback(List.of(2)));
    }
}
