package com.douai.module.ui;

import android.view.View;
import android.view.ViewGroup;
import android.widget.Button;
import android.widget.LinearLayout;
import android.widget.TextView;

import com.douai.module.BuildConfig;
import com.douai.module.analytics.AnalyticsAiAnalysis;
import com.douai.module.analytics.AnalyticsSnapshot;
import com.douai.module.analytics.PortraitEvidence;
import com.douai.module.analytics.PortraitEvidence.ActionCoverage;
import com.douai.module.analytics.PortraitEvidence.ActionRate;
import com.douai.module.analytics.PortraitEvidence.Group;

import java.util.List;

import org.json.JSONObject;
import org.junit.Test;
import org.junit.runner.RunWith;
import org.robolectric.RobolectricTestRunner;
import org.robolectric.RuntimeEnvironment;
import org.robolectric.annotation.Config;

import static org.junit.Assert.*;

@RunWith(RobolectricTestRunner.class)
@Config(manifest = Config.NONE, sdk = 35)
public final class PortraitActionCoverageViewsTest {
    private static final Group EMPTY = new Group(0, 0, 0, 0);
    private static final Group ZERO = new Group(0, 12, 8, 3);

    @Test public void paperSummarizesUnobservedCopiesOnceAndScreenRetainsBothTopicDenominators() {
        List<ActionRate> rows = List.of(
                rate("城市", ZERO, new Group(0, 18, 12, 3), ActionCoverage.UNKNOWN),
                rate("美食", new Group(0, 20, 12, 3), new Group(0, 10, 7, 2), ActionCoverage.UNKNOWN));
        LinearLayout paper = render(rows, true);
        assertTrue(text(paper).contains("动作覆盖未知"));
        assertTrue(text(paper).contains("30 段"));
        assertFalse(text(paper).contains("0.0%"));
        assertFalse(text(paper).contains("城市"));
        assertFalse(text(paper).contains("美食"));

        LinearLayout screen = render(rows, false);
        Button details = button(screen);
        assertNotNull(details);
        details.performClick();
        assertTrue(text(screen).contains("0/12"));
        assertTrue(text(screen).contains("0/18"));
        assertTrue(text(screen).contains("0/20"));
        assertTrue(text(screen).contains("0/10"));
        assertFalse(text(screen).contains("0.0%"));
    }

    @Test public void observedZeroAndMissingDenominatorStayDistinct() {
        LinearLayout paper = render(List.of(rate("城市", ZERO, new Group(2, 18, 12, 3), ActionCoverage.OBSERVED)), true);
        assertTrue(text(paper).contains("0/12 段 · 0.0%"));
        assertTrue(text(paper).contains("2/18"));
        LinearLayout empty = render(List.of(rate("城市", EMPTY, EMPTY, ActionCoverage.UNKNOWN)), true);
        assertTrue(text(empty).contains("比例未知"));
        assertFalse(text(empty).contains("0/0"));
    }

    @Test public void exclusionReasonsRemainSeparateFromTheHistoryCoverageCount() {
        var empty = new PortraitEvidence.Distribution(0, null, null, null);
        var counts = new PortraitEvidence.FamiliarityExclusions(1, 2, 3, 4, 6);
        var excluded = new PortraitEvidence.Familiarity("short_video", "unknown", empty, empty, counts, false, List.of());
        var evidence = new PortraitEvidence("2026-11-01", "2026-11-07", 3, List.of(), List.of(),
                PortraitEvidence.Decomposition.empty("样本不足"), List.of(), List.of(), List.of(), List.of(), List.of(excluded));
        String result = text(render(evidence, true));
        assertTrue(result.contains("排除 10 个片段"));
        assertTrue(result.contains("缺少作品标识 1"));
        assertTrue(result.contains("未自然结束 2"));
        assertTrue(result.contains("历史覆盖未知 3"));
        assertTrue(result.contains("同作品同日重复 4"));
        assertTrue(result.contains("6 段的所在日期具备完整历史覆盖"));
    }

    @Test public void paperRetainsRealAiTextAndLabelsTheGeneratingModuleVersion() throws Exception {
        JSONObject sections = new JSONObject();
        String fallback = "本地依据已显示在图表中；样本与覆盖限制见对应章节。";
        for (String key : List.of("overview", "trend", "types", "authors", "topics", "features", "hours"))
            sections.put(key, fallback);
        sections.put("overview", "这段时间在三个不同日期有作品记录。");
        var result = AnalyticsAiAnalysis.parseResult(sections.toString());
        String rendered = text(ReportPresentation.build(RuntimeEnvironment.getApplication(), AnalyticsSnapshot.empty(),
                "选择范围", 1_795_000_000_000L, result, "本地样例", "AI原范围", 1_794_000_000_000L));
        assertTrue(rendered.contains("这段时间在三个不同日期有作品记录。"));
        assertTrue(rendered.contains("AI原范围"));
        assertTrue(rendered.contains("本地样例"));
        assertTrue(rendered.contains("生成报告的模块版本  DouAi " + BuildConfig.VERSION_NAME));
        assertTrue(rendered.contains("浏览趋势、内容构成、作者接触、话题接触、功能使用、时段节奏"));
    }

    private static ActionRate rate(String topic, Group yes, Group no, ActionCoverage coverage) {
        return new ActionRate("copy:" + topic, topic, "copy_text:success", "复制作品文案", yes, no, false,
                List.of(), "2026-11-01", "2026-11-07", coverage);
    }

    private static LinearLayout render(List<ActionRate> rates, boolean paper) {
        PortraitEvidence data = new PortraitEvidence("2026-11-01", "2026-11-07", 3, List.of(), rates,
                PortraitEvidence.Decomposition.empty("样本不足"), List.of(), List.of());
        return render(data, paper);
    }

    private static LinearLayout render(PortraitEvidence data, boolean paper) {
        LinearLayout root = new LinearLayout(RuntimeEnvironment.getApplication());
        PortraitReportViews.Host host = new PortraitReportViews.Host() {
            public LinearLayout section(String title) { return root; }
            public void analysis(LinearLayout section, String key) { }
        };
        PortraitStoryViews stories = new PortraitStoryViews(root.getContext(), data, host, paper);
        stories.actions(root);
        if (!data.familiarity.isEmpty()) stories.rhythmDetails(root);
        return root;
    }

    private static String text(View view) {
        if (view instanceof TextView label) return label.getText().toString();
        StringBuilder result = new StringBuilder();
        if (view instanceof ViewGroup group)
            for (int i = 0; i < group.getChildCount(); i++) result.append(text(group.getChildAt(i))).append('\n');
        return result.toString();
    }

    private static Button button(View view) {
        if (view instanceof Button result) return result;
        if (view instanceof ViewGroup group) for (int i = 0; i < group.getChildCount(); i++) {
            Button result = button(group.getChildAt(i));
            if (result != null) return result;
        }
        return null;
    }
}
