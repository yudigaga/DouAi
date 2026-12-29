package com.douai.module.feature;

import com.douai.module.scan.HostAdaptation;
import org.junit.Test;
import java.util.ArrayList;
import java.util.List;
import static org.junit.Assert.*;

public class SearchVideoSegmentsTest {
    public static class Work {
        public String aid = "77";
        public int awemeType;
        public boolean ad;
        public boolean getAd() { return ad; }
        public Integer duration = 90000;
        public Summary videoAbstract = new Summary();
    }
    public static class Summary {
        public String d = "仅摘要命中";
        public List<Section> f = new ArrayList<>();
    }
    public static class Section {
        public String b, d;
        public long f, g;
        Section(String title, String text, long start, long end) {
            b = title; d = text; f = start; g = end;
        }
    }

    @Test public void matchedSectionsRetainOriginalOrderAndMillisecondPrecision() {
        Work work = new Work();
        work.videoAbstract.f = List.of(new Section("蓝调时刻", "调整 ISO", 60500, 70500),
                new Section("蓝调时刻", "机位选择", 15000, 25000),
                new Section("蓝调时刻的 ISO", "", 31000, -1));
        List<DouyinSearch.Segment> matches = HostDouyinSearch.matchingSegments("蓝调时刻 iso", "77", work);
        assertEquals(List.of(new DouyinSearch.Segment("蓝调时刻", "调整 ISO", 60500, 70500),
                new DouyinSearch.Segment("蓝调时刻的 ISO", "", 31000, -1)), matches);
        assertTrue(HostDouyinSearch.matchingSegments("仅摘要命中", "77", work).isEmpty());
        assertTrue(HostDouyinSearch.matchingSegments("蓝调时刻", "78", work).isEmpty());
        work.ad = true;
        assertTrue(HostDouyinSearch.matchingSegments("蓝调时刻", "77", work).isEmpty());
        work.ad = false;
        work.awemeType = 68;
        assertTrue(HostDouyinSearch.matchingSegments("蓝调时刻", "77", work).isEmpty());
    }

    @Test public void nativeRowsOnlyProjectIntoReviewedManualCards() {
        HostAdaptation.Profile before = HostAdaptation.currentProfile();
        try {
            Work work = new Work();
            work.videoAbstract.f.add(new Section("调色", "", 2100, 3800));
            var source = new DouyinSearch.Item("77", "教程", "作者", "", "摘要");
            var result = new DouyinSearch.Result("调色", List.of(source), List.of(work));
            HostAdaptation.setCurrentProfile(HostAdaptation.PROFILE_410);
            assertTrue(HostDouyinSearch.cardSegments(result, 0).isEmpty());
            for (var profile : List.of(HostAdaptation.PROFILE_413, HostAdaptation.PROFILE_417)) {
                HostAdaptation.setCurrentProfile(profile);
                assertEquals(2100, HostDouyinSearch.cardSegments(result, 0).get(0).startMs());
                assertTrue(source.segments.isEmpty());
            }
        } finally { HostAdaptation.setCurrentProfile(before); }
    }

    @Test public void absentOrContradictoryTimesDoNotOfferAJumpTarget() {
        Work work = new Work();
        assertTrue(HostDouyinSearch.matchingSegments("仅摘要命中", "77", work).isEmpty());
        work.videoAbstract.f = List.of(new Section("白平衡", "", -1, 8000),
                new Section("白平衡", "", 90000, -1), new Section("白平衡", "", 1000, 1000),
                new Section("白平衡", "", 5000, 2000), new Section("白平衡", "", 5500, 90001),
                new Section("白平衡", "", 1025, 90000));
        assertEquals(List.of(new DouyinSearch.Segment("白平衡", "", 1025, 90000)),
                HostDouyinSearch.matchingSegments("白平衡", "77", work));
        work.duration = null;
        assertTrue(HostDouyinSearch.matchingSegments("白平衡", "77", work).isEmpty());
    }

    @Test public void largeSearchPagesUseBoundedExcerptsWithTheMatchedText() {
        Work work = new Work();
        String text = "前".repeat(200) + "机位" + "后".repeat(250);
        for (int i = 0; i < 80; i++) work.videoAbstract.f.add(new Section("", text, i * 1000, -1));
        List<DouyinSearch.Segment> matches = HostDouyinSearch.matchingSegments("机位", "77", work);
        assertEquals(12, matches.size());
        assertEquals(0, matches.get(0).startMs());
        assertTrue(matches.get(0).excerpt().contains("机位"));
        assertTrue(matches.get(0).excerpt().length() <= 122);
    }
}
