package com.douai.module.feature;

import static org.junit.Assert.*;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.List;
import org.junit.Test;

public final class PlaybackChaptersTest {
    private record Point(String desc, String detail) { }
    private record Chapter(String desc, String keyWord, Integer timestamp, String detail, List<Point> points) { }
    public record Work(List<Chapter> entries, Integer duration) {
        public List<Chapter> getMoreChapterList() { return entries; }
    }
    private record Section(String desc, int timestamp, boolean addByClient, List<Point> points) {
        Section(String desc, int timestamp) { this(desc, timestamp, false, List.of()); }
    }
    private record Data(List<Integer> adChapterIndexList, List<Integer> adChapterAutoSkipIndexList) { }
    private record Video(int x) { }
    public record MarkedWork(List<Section> entries, Data chapterData, Integer duration, Video video) {
        public List<Section> getMoreChapterList() { return entries; }
        public Video getVideo() { return video; }
    }

    @Test public void markerIndicesPrecedeDisplayFilteringAndConsecutivePromotionsShareOneTarget() {
        var sections = new ArrayList<>(Arrays.asList(
                new Section("客户端补章", 0, true, List.of()), null,
                new Section("", 4_000),
                new Section("设备展示", 8_000, false, List.of(new Point("机位", "支架高度"))),
                new Section("试用", 10_000), new Section("", 12_000), new Section("总结", 14_000)));
        var input = new MarkedWork(sections, new Data(Arrays.asList(2, 1, null, 1, -1, 17), List.of(0)), 16_000, null);
        var items = PlaybackChapters.read(input, true);
        assertEquals(5, items.size());
        assertNull(items.get(0).promotion());
        assertEquals(3, items.get(1).number());
        var interval = new PlaybackChapters.Promotion(8_000, 12_000, true);
        for (int i = 1; i <= 3; i++) {
            assertEquals(interval, items.get(i).promotion());
            assertTrue(PlaybackChapters.canNavigate(input, items.get(i)));
        }
        assertEquals(10_000, items.get(3).line().millis);
        assertEquals("机位\n支架高度", items.get(2).excerpt());
        assertNull(items.get(4).promotion());
        sections.set(5, new Section("", 13_000));
        assertFalse(PlaybackChapters.canNavigate(input, items.get(1)));
    }

    @Test public void finalRunUsesTheVideoDurationButCannotSeekToTheEnd() {
        var input = new MarkedWork(List.of(new Section("开篇", 0), new Section("器材", 3_333),
                new Section("结尾", 7_000)), new Data(List.of(1, 2), null), 9_000, new Video(10_000));
        var items = PlaybackChapters.read(input, true);
        assertEquals(new PlaybackChapters.Promotion(3_333, 10_000, false), items.get(1).promotion());
        assertEquals(items.get(1).promotion(), items.get(2).promotion());
        assertFalse(PlaybackChapters.canNavigate(input, items.get(2)));
        assertNull(PlaybackChapters.read(input, false).get(1).promotion());
    }

    @Test public void theVideoClockAlsoBoundsNotesAndChangingAChapterInvalidatesItsOldStart() {
        var chapters = new ArrayList<>(List.of(new Section("片头",0),new Section("实拍",12000),
                new Section("幕后",16000,false,List.of(new Point("器材","快门")))));
        var input = new MarkedWork(chapters,null,20000,new Video(15000));
        var items = PlaybackChapters.read(input, true);
        assertEquals(-1,items.get(2).line().millis);
        assertEquals(-1,items.get(3).line().millis);
        assertTrue(PlaybackChapters.sameStart(input,items.get(1)));
        chapters.set(1,new Section("实拍",14000));
        assertFalse(PlaybackChapters.sameStart(input,items.get(1)));
    }

    @Test public void aMarkedRunWithoutAnyDisplayTextStillHasOneNavigationTarget() {
        var chapters=List.of(new Section("开头",0),new Section("",3000),new Section("",5000),new Section("正文",7000));
        var input=new MarkedWork(chapters,new Data(List.of(1,2),null),12000,null);
        var entries=PlaybackChapters.read(input,true);
        assertEquals(3,entries.size());
        var marker=entries.get(1);
        assertTrue(marker.line().text.isEmpty());
        assertEquals(new PlaybackChapters.Promotion(3000,7000,true),marker.promotion());
        assertTrue(PlaybackChapters.canNavigate(input,marker));
    }

    @Test public void explicitHostLabelsRequireAnOrderedTimelineAndAKnownDuration() {
        for (int invalid : List.of(-1, 0, 1_000, 4_000, 9_000)) {
            var input = new MarkedWork(List.of(new Section("开篇", 1_000), new Section("推荐", invalid),
                    new Section("总结", 4_000)), new Data(List.of(0), null), 9_000, null);
            var items = PlaybackChapters.read(input, true);
            assertEquals(3, items.size());
            assertNull(items.get(0).promotion());
        }
        var sections = List.of(new Section("广告与推广", 0), new Section("结束", 3_000));
        var noLabel = new MarkedWork(sections, new Data(List.of(), List.of(0)), 6_000, null);
        assertNull(PlaybackChapters.read(noLabel, true).get(0).promotion());
        var unknown = new MarkedWork(sections, new Data(List.of(0), null), null, new Video(0));
        assertNull(PlaybackChapters.read(unknown, true).get(0).promotion());
    }

    @Test public void headingDetailAndEachPointAreSearchableAndAllUseTheChapterStart() {
        String detail = "段落".repeat(2_200) + "天空亮度";
        var input = new Work(List.of(new Chapter("曝光设置", "夜景", 42_000, detail,
                List.of(new Point("降低曝光", "保留高光细节"), new Point(null, "观察直方图")))), 100_000);
        var items = PlaybackChapters.read(input, true);
        assertEquals(3, items.size());
        assertEquals("曝光设置 · 夜景\n" + detail, items.get(0).line().text);
        assertEquals(detail, items.get(0).excerpt());
        assertEquals("章节详情 · 曝光设置 · 夜景", items.get(0).noteTitle());
        assertEquals("章节要点 · 曝光设置 · 夜景", items.get(1).noteTitle());
        assertEquals("降低曝光\n保留高光细节", items.get(1).line().text);
        assertEquals("观察直方图", items.get(2).excerpt());
        assertEquals(1, items.stream().filter(entry -> entry.line().text.contains("高光")).count());
        for (var entry : items) assertEquals(42_000, entry.line().millis);
    }

    @Test public void missingTimesAndOutOfRangeChaptersRemainTextOnly() {
        var input = new Work(Arrays.asList(null,
                new Chapter(null, null, null, "", Arrays.asList(null, new Point("", "只有要点"))),
                new Chapter(null, null, -1, "只有详情", null),
                new Chapter("", "", 90_000, "长度边界", null),
                new Chapter("开篇", "", 0, "", null)), 90_000);
        var items = PlaybackChapters.read(input, true);
        assertEquals(4, items.size());
        assertEquals("章节要点 · 第 1 章", items.get(0).noteTitle());
        assertEquals("只有要点", items.get(0).excerpt());
        assertEquals("只有详情", items.get(1).line().text);
        for (int i = 0; i < 3; i++) assertEquals(-1, items.get(i).line().millis);
        assertEquals(0, items.get(3).line().millis);
        assertEquals("章节标题", items.get(3).source());
        assertTrue(items.get(3).excerpt().isEmpty());
    }

    @Test public void legacyReadingKeepsTitlesAndKeywordsOnly() {
        var input = new Work(List.of(new Chapter("", "机位", 9_000, "位置选择",
                List.of(new Point("取景", "构图")))), null);
        var items = PlaybackChapters.read(input, false);
        assertEquals(1, items.size());
        assertEquals("机位", items.get(0).line().text);
        assertEquals(9_000, items.get(0).line().millis);
        assertTrue(items.get(0).excerpt().isEmpty());
        assertTrue(PlaybackChapters.read(new Work(null, null), true).isEmpty());
    }
}
