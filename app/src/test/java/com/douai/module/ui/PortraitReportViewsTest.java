package com.douai.module.ui;

import android.content.Context;
import android.graphics.Bitmap;
import android.graphics.Canvas;
import android.view.View;
import org.junit.Test;
import org.junit.runner.RunWith;
import org.robolectric.RobolectricTestRunner;
import org.robolectric.RuntimeEnvironment;
import org.robolectric.annotation.Config;
import org.robolectric.annotation.GraphicsMode;
import java.lang.reflect.Constructor;
import java.lang.reflect.Field;
import java.util.ArrayList;
import java.util.List;
import java.util.function.Consumer;
import static org.junit.Assert.*;

@RunWith(RobolectricTestRunner.class)
@Config(sdk = 35, qualifiers = "notnight")
@GraphicsMode(GraphicsMode.Mode.NATIVE)
public final class PortraitReportViewsTest {
    @Test public void pagesHaveExplicitOwnersIndependentOfAccessOrder() throws Exception {
        Context c=RuntimeEnvironment.getApplication();
        var data=com.douai.module.analytics.JournalExample.twoWeeks(
                java.nio.file.Files.createTempDirectory(c.getCacheDir().toPath(),"pages").toFile()).portrait;
        var owners=new java.util.LinkedHashMap<String,String>();
        var cards=new java.util.LinkedHashMap<String,android.widget.LinearLayout>();
        var questions=new ArrayList<String>();
        var views=new PortraitReportViews(c,data,new PortraitReportViews.Host() {
            public android.widget.LinearLayout section(String title) { throw new AssertionError(title); }
            public android.widget.LinearLayout section(String key,String title) {
                var v=new android.widget.LinearLayout(c); v.setTag(key); v.setOrientation(1);
                assertNull(cards.put(key,v));return v;
            }
            public void analysis(android.widget.LinearLayout card,String key) {
                assertNull(owners.put(key,String.valueOf(card.getTag())));
            }
            public void question(android.widget.LinearLayout group,String title,String fact) { questions.add(fact); }
        });
        for(String page:List.of("changes","rhythm","interest"))views.page(page);
        for(String id:List.of("changes","trend","hours","associations","types","topics","authors"))
            assertEquals(id,owners.get(id));
        assertNotNull(cards.get("topics").findViewWithTag("analytics.interest.topics.bars"));
        View choice=cards.get("hours").findViewWithTag("analytics.rhythm.list");
        assertNotNull(choice);
        choice.performClick();
        assertNotNull(cards.get("hours").findViewWithTag("analytics.rhythm.cell.0"));
        cards.get("hours").findViewWithTag("analytics.rhythm.cell.8").performClick();
        String fact=questions.get(questions.size()-1);
        assertTrue(fact,fact.contains("周一 8 时") && fact.contains("2026-11-02") && fact.contains("摄影 2 次"));
        assertTrue(fact,fact.contains("短视频 2 段"));
        assertFalse(fact.contains("fixture-work-"));
    }

    @Test public void unlistedTopicsKeepAStableColorAndSymbol() {
        JournalTopicColors first=new JournalTopicColors(null,List.of(),null);
        JournalTopicColors second=new JournalTopicColors(null,List.of(),null);
        for(String topic:List.of("私藏","远方","第九十名")) {
            second.color("额外话题",false);
            assertEquals(first.color(topic,true),second.color(topic,true));
            assertEquals(first.marker(topic),second.marker(topic));
        }
    }
    @Test @Config(qualifiers="notnight-mdpi")
    public void theSameTwoTopicsKeepTheirHuesAndBothTiedEndpointsAcrossScreenAndPaper() throws Exception {
        Context c=RuntimeEnvironment.getApplication();
        var snapshot=com.douai.module.analytics.JournalExample.twoWeeks(
                java.nio.file.Files.createTempDirectory(c.getCacheDir().toPath(),"ink").toFile());
        var source=snapshot.portrait;
        var comparison=new com.douai.module.analytics.PortraitSnapshot.Comparison(
                "2026-11-01","2026-11-07","2026-10-25","2026-10-31",24,21,7,7,
                List.of(),List.of(),true,true,"完整自然日",source.topicTiles,
                List.of(new com.douai.module.analytics.AnalyticsSnapshot.Rank("旅行",14),
                        new com.douai.module.analytics.AnalyticsSnapshot.Rank("摄影",7)),List.of(),List.of());
        var data=new com.douai.module.analytics.PortraitSnapshot(source.startDate,source.endDate,source.days,
                source.weekdayHours,source.topicTiles,source.authorPareto,source.featureSources,source.browseDays,
                source.authorCount,source.topicCount,source.topicOccurrences,source.repeatedWorks,source.capturedVisits,
                source.finishedVisits,source.visibleMillis,source.queueDropped,source.authorDiversity,source.topicDiversity,
                source.topAuthorShare,source.topTopicShare,source.crossDayRepeatShare,source.nightShare,source.weekendShare,
                comparison,comparison,source.monthComparison,source.insights,source.topicHours,source.typeActions,
                source.coverage,source.evidenceLevel,source.evidence);
        var colors=new JournalTopicColors(data.evidence,data.topicTiles,data.comparison);
        for(String surface : List.of("light","dark","paper")) {
            boolean paper=surface.equals("paper"),dark=surface.equals("dark");
            RuntimeEnvironment.setQualifiers(dark?"night-mdpi":"notnight-mdpi");
            var root=new android.widget.LinearLayout(c);
            var host=new PortraitReportViews.Host() {
                public android.widget.LinearLayout section(String title) {return root;}
                public void analysis(android.widget.LinearLayout section,String key) {}
            };
            if(paper)PortraitReportViews.appendPaper(c,data,host);else new PortraitReportViews(c,data,host).journal();
            android.widget.TextView title=root.findViewWithTag("analytics.story.headline");
            var spans=(android.text.Spanned)title.getText();
            Bitmap tiles=render(root.findViewWithTag("analytics.portrait.journal.topics.chart"),400,175);
            Bitmap ranks=render(root.findViewWithTag("analytics.journal.rank-lines"),400,122);
            try {
                for(int i=0;i<2;i++) {
                    String name=data.topicTiles.get(i).label;
                    int label=spans.toString().indexOf(name), expected=colors.color(name,dark);
                    assertTrue(label>=0);
                    assertEquals(colors.color(name,!paper),spans.getSpans(label,label+1,
                            android.text.style.ForegroundColorSpan.class)[0].getForegroundColor());
                    assertEquals("tile: "+name,expected,tiles.getPixel(100+i*200,12));
                    int wide=0;
                    // Only the two tied markers should span five adjacent pixels on this rank.
                    for(int x=346;x<=375;x++) {
                        boolean inside=true;
                        for(int dx=-2;dx<=2;dx++)inside &= ranks.getPixel(x+dx,20)==expected
                                && ranks.getPixel(x+dx,19)==expected;
                        if(inside)wide++;
                    }
                    assertTrue("missing visible #1 marker for "+name+" on "+surface,wide>0);
                }
                assertEquals("The newcomer must sit beyond the connected line end",
                        colors.color("赛事",dark),ranks.getPixel(368,20));
                assertEquals(colors.color("摄影",dark),ranks.getPixel(356,20));
            } finally {tiles.recycle();ranks.recycle();}
        }
    }

    @Test public void repeatedFramesKeepGeometryAndRenderTheSamePixels() throws Exception {
        View chart = rhythm(new ArrayList<>());
        Bitmap first = render(chart, 600, 220);
        Object originalHits = hits(chart).get(0);
        String originalDescription = chart.getContentDescription().toString();
        Bitmap latest = null;
        for (int frame = 0; frame < 100; frame++) {
            if (latest != null) latest.recycle();
            latest = render(chart, 600, 220);
            assertSame(originalHits, hits(chart).get(0));
        }
        assertTrue(first.sameAs(latest));
        assertEquals(originalDescription, chart.getContentDescription().toString());
        assertEquals(168, hits(chart).size());
        first.recycle(); latest.recycle();
    }

    @Test public void selectionChangesOverlayWithoutRebuildingGeometry() throws Exception {
        List<String> selected = new ArrayList<>();
        View chart = rhythm(selected);
        Bitmap before = render(chart, 600, 220);
        Object originalHits = hits(chart).get(0);
        assertTrue(chart.performClick());
        Bitmap after = render(chart, 600, 220);
        assertEquals(1, selected.size());
        assertTrue(selected.get(0).contains("周一"));
        assertSame(originalHits, hits(chart).get(0));
        assertFalse(before.sameAs(after));
        before.recycle(); after.recycle();
    }

    @Test public void resizeAndThemeChangeRebuildGeometryAndKeepAccessibleSelection() throws Exception {
        List<String> selected = new ArrayList<>();
        View chart = rhythm(selected);
        Bitmap initial = render(chart, 600, 220);
        Object original = hits(chart).get(0);
        Bitmap resized = render(chart, 900, 220);
        assertNotSame(original, hits(chart).get(0));
        Object resizedHit = hits(chart).get(0);
        RuntimeEnvironment.setQualifiers("night");
        Bitmap dark = render(chart, 900, 220);
        assertNotSame(resizedHit, hits(chart).get(0));
        assertFalse(resized.sameAs(dark));
        assertTrue(chart.performClick());
        assertTrue(selected.get(0).contains("周一"));
        initial.recycle(); resized.recycle(); dark.recycle();
    }

    private static View rhythm(List<String> selected) throws Exception {
        Class<?> type = Class.forName("com.douai.module.ui.PortraitReportViews$RhythmChart");
        Constructor<?> constructor = type.getDeclaredConstructor(Context.class, long[][].class, Consumer.class);
        constructor.setAccessible(true);
        long[][] values = new long[7][24];
        values[0][0] = 10;
        return (View) constructor.newInstance(RuntimeEnvironment.getApplication(), values, (Consumer<String>) selected::add);
    }

    private static List<?> hits(View chart) throws Exception {
        Field field = chart.getClass().getSuperclass().getDeclaredField("hits");
        field.setAccessible(true);
        return (List<?>) field.get(chart);
    }

    private static Bitmap render(View chart, int width, int height) {
        chart.measure(View.MeasureSpec.makeMeasureSpec(width, View.MeasureSpec.EXACTLY),
                View.MeasureSpec.makeMeasureSpec(height, View.MeasureSpec.EXACTLY));
        chart.layout(0, 0, width, height);
        Bitmap bitmap = Bitmap.createBitmap(width, height, Bitmap.Config.ARGB_8888);
        chart.draw(new Canvas(bitmap));
        return bitmap;
    }
}
