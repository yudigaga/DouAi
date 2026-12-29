package com.douai.module.ui;

import android.app.Activity;
import android.graphics.Bitmap;
import android.graphics.Canvas;
import android.graphics.Rect;
import android.graphics.drawable.GradientDrawable;
import android.view.View;
import android.view.ViewGroup;
import android.widget.ScrollView;
import android.widget.TextView;

import com.douai.module.analytics.AnalyticsSnapshot;
import com.douai.module.analytics.JournalExample;
import org.junit.Test;
import org.junit.runner.RunWith;
import org.robolectric.Robolectric;
import org.robolectric.RobolectricTestRunner;
import org.robolectric.RuntimeEnvironment;
import org.robolectric.annotation.Config;
import org.robolectric.annotation.GraphicsMode;
import org.robolectric.shadows.ShadowLooper;

import java.io.File;
import java.io.FileOutputStream;
import java.nio.file.Files;
import java.util.List;

import static org.junit.Assert.*;

@RunWith(RobolectricTestRunner.class)
@Config(sdk = 35, qualifiers = "w412dp-h820dp-notnight-mdpi")
@GraphicsMode(GraphicsMode.Mode.NATIVE)
public class AnalyticsPageLayoutTest {
    private static final File DIR = new File("build/reports/portrait-preview");
    private static final List<String> PAGES = List.of("overview", "interest", "rhythm", "actions", "changes");

    @Test public void nativePages() throws Exception { matrix(false); }
    @Config(sdk = 28, qualifiers = "w412dp-h820dp-notnight-mdpi")
    @Test public void miuixPages() throws Exception { matrix(true); }

    @Test
    @Config(sdk = 35, qualifiers = "w384dp-h850dp-night-600dpi")
    public void highDensityOverviewKeepsAdCountInsideTheCardAcrossThemes() throws Exception {
        verifyHighDensityOverview(false);
    }

    @Test
    @Config(sdk = 28, qualifiers = "w384dp-h850dp-night-600dpi")
    public void highDensityMiuixOverviewKeepsAdCountInsideTheCardAcrossThemes() throws Exception {
        verifyHighDensityOverview(true);
    }

    private void verifyHighDensityOverview(boolean miuix) throws Exception {
        Files.createDirectories(DIR.toPath());
        try (var activity = Robolectric.buildActivity(androidx.activity.ComponentActivity.class).setup()) {
            Activity context = activity.get();
            AnalyticsSnapshot base = JournalExample.withInteractions(Files.createTempDirectory(
                    context.getCacheDir().toPath(), "ad-overview").toFile());
            AnalyticsSnapshot sample = new AnalyticsSnapshot(820, base.totalFeatureUses, 750, 1,
                    base.activeDays, base.currentStreak, base.firstSeen, base.trend, base.types, base.authors,
                    base.topics, base.features, base.hours, base.recent, base.portrait);
            try (LocalAnalyticsDialog dialog = new LocalAnalyticsDialog(context, new Source(sample), Runnable::run,
                    configuredModel(), Runnable::run, miuix)) {
                dialog.dialog().show();
                ShadowLooper.idleMainLooper();
                View root = dialog.dialog().getWindow().getDecorView().findViewWithTag("analytics.root");
                float density = root.getResources().getDisplayMetrics().density;
                assertTrue(density >= 3f);
                ViewGroup contents = root.findViewWithTag("analytics.section.body.overview");
                View overview = (View) contents.getParent();
                for (boolean dark : new boolean[]{true, false, true}) {
                    RuntimeEnvironment.setQualifiers(dark ? "+night" : "+notnight");
                    ModuleTheme.bind(root);
                    int width = Math.round(352 * density);
                    int height = Math.round(390 * density);
                    root.measure(View.MeasureSpec.makeMeasureSpec(width, View.MeasureSpec.EXACTLY),
                            View.MeasureSpec.makeMeasureSpec(height, View.MeasureSpec.EXACTLY));
                    root.layout(0, 0, width, height);
                    root.getViewTreeObserver().dispatchOnPreDraw();
                    save(root, dark, (miuix ? "miuix" : "native") + "-ad-overview-" + (dark ? "dark" : "light"));
                    ViewGroup row = (ViewGroup) contents.getChildAt(1);
                    assertEquals("其中广告作品，1", row.getContentDescription());
                    assertCardInsets(overview, density);
                    assertCardInsets(root.findViewWithTag("analytics.analysis.card"), density);
                    assertTrue("left inset", row.getLeft() + contents.getLeft() >= 12 * density);
                    assertTrue("right inset", overview.getWidth() - row.getRight() - contents.getLeft() >= 12 * density);
                    assertTrue("bottom inset", overview.getHeight() - row.getBottom() - contents.getTop() >= 10 * density);
                }
                dialog.dialog().dismiss();
            }
        }
        ShadowLooper.idleMainLooper();
    }

    private void matrix(boolean miuix) throws Exception {
        Files.createDirectories(DIR.toPath());
        AnalyticsSnapshot snapshot = JournalExample.withInteractions(Files.createTempDirectory(
                RuntimeEnvironment.getApplication().getCacheDir().toPath(), "navigation").toFile());
        for (boolean dark : new boolean[]{false, true}) {
            RuntimeEnvironment.setQualifiers(dark ? "+night" : "+notnight");
            for (float scale : new float[]{1, 1.5f, 2}) {
                RuntimeEnvironment.setFontScale(scale);
                try (var activity = Robolectric.buildActivity(androidx.activity.ComponentActivity.class).setup()) {
                    verify(activity.get(), snapshot, miuix, dark, scale);
                }
            }
        }
    }

    private static final class Source implements LocalAnalyticsDialog.Source {
        final AnalyticsSnapshot data;
        int reads;
        Source(AnalyticsSnapshot data) { this.data = data; }
        public boolean isEnabled() { return true; }
        public void setEnabled(boolean enabled) { fail(); }
        public AnalyticsSnapshot snapshot(int days) { reads++; return data; }
        public void clear() { fail(); }
    }

    private static LocalAnalyticsDialog.AnalysisService configuredModel() {
        return new LocalAnalyticsDialog.AnalysisService() {
            public boolean isConfigured() { return true; }
            public String modelLabel() { return "合成样例"; }
            public Request prepare(AnalyticsSnapshot snapshot, int days) { throw new AssertionError(); }
        };
    }

    private static void assertCardInsets(View card, float density) {
        GradientDrawable shape = (GradientDrawable) card.getBackground();
        assertEquals(16 * density, shape.getCornerRadius(), 1f);
        assertTrue(card.getPaddingLeft() >= 12 * density && card.getPaddingRight() >= 12 * density);
        assertTrue(card.getPaddingTop() >= 10 * density && card.getPaddingBottom() >= 10 * density);
    }

    private void verify(Activity activity, AnalyticsSnapshot data, boolean miuix, boolean dark, float scale) throws Exception {
        Source source = new Source(data);
        try (LocalAnalyticsDialog dialog = new LocalAnalyticsDialog(activity, source, Runnable::run, configuredModel(), Runnable::run, miuix)) {
            dialog.dialog().show();
            ShadowLooper.idleMainLooper();
            View root = dialog.dialog().getWindow().getDecorView().findViewWithTag("analytics.root");
            assertNotNull(root);
            assertEquals(dark, ModuleTheme.isDark(root.getContext()));
            assertEquals(scale, root.getResources().getConfiguration().fontScale, 0.01f);
            ScrollView scroll = root.findViewWithTag("analytics.scroll");
            for (String page : PAGES) {
                View tab = root.findViewWithTag("analytics.tab." + page);
                tab.performClick();
                for (int width : new int[]{320, 360, 412, 600}) {
                    int height = width == 600 ? 230 : 460;
                    root.measure(View.MeasureSpec.makeMeasureSpec(width, View.MeasureSpec.EXACTLY),
                            View.MeasureSpec.makeMeasureSpec(height, View.MeasureSpec.EXACTLY));
                    root.layout(0, 0, width, height);
                    root.getViewTreeObserver().dispatchOnPreDraw();
                    assertTrue(tab.isSelected());
                    assertTrue(tab.getContentDescription().toString().contains("当前分区"));
                    assertTrue(scroll.getTop() <= 104 && scroll.getHeight() >= height - 104);
                    ViewGroup sections = root.findViewWithTag("analytics.page." + page);
                    assertTrue(sections.isShown());
                    for (int i = 0; i < sections.getChildCount(); i++) {
                        View card = sections.getChildAt(i);
                        if (card.getBackground() instanceof GradientDrawable) assertCardInsets(card, 1f);
                        assertTrue(page, card.getLeft() >= 0 && card.getRight() <= sections.getWidth());
                    }
                    if (page.equals("overview")) {
                        ViewGroup body = sections.findViewWithTag("analytics.section.body.overview");
                        assertCardInsets((View) body.getParent(), 1f);
                        assertNull(((View) sections.findViewWithTag("analytics.section.body.story").getParent()).getBackground());
                        assertStatisticsFit(body);
                    }
                    for (String key : PAGES) {
                        TextView item = root.findViewWithTag("analytics.tab." + key);
                        assertTrue(item.getWidth() >= 48 && item.getHeight() >= 48);
                        assertEquals(0, item.getLayout().getEllipsisCount(0));
                    }
                    if (page.equals("overview") && scale == 1 && width == 360) {
                        View action = root.findViewWithTag("analytics.analysis.request");
                        assertTrue(action.isShown());
                        View surface = com.douai.module.ui.miuix.MiuixFormControls.viewFor(action);
                        Rect actionBounds = new Rect();
                        surface.getDrawingRect(actionBounds);
                        ((ViewGroup) root).offsetDescendantRectToMyCoords(surface, actionBounds);
                        assertTrue(actionBounds.toString(), actionBounds.bottom <= height && actionBounds.height() >= 48);
                        View first = root.findViewWithTag("analytics.story.headline");
                        Rect rect = new Rect();
                        first.getDrawingRect(rect);
                        ((ViewGroup) root).offsetDescendantRectToMyCoords(first, rect);
                        assertTrue("First finding at " + rect.top, rect.top < height);
                    }
                    if ((width == 360 && scale == 1) || (width == 320 && scale == 2) ||
                            (page.equals("actions") && width == 412 && scale == 1.5f)) {
                        String id = (miuix ? "miuix" : "native") + "-" + page + "-" + width + (dark ? "-dark" : "-light");
                        save(root, dark, id);
                    }
                }
            }
            assertEquals(1, source.reads);
            dialog.dialog().dismiss();
        }
        ShadowLooper.idleMainLooper();
    }

    private static void assertStatisticsFit(View view) {
        if (view instanceof TextView text && text.getLayout() != null) {
            assertTrue(text.getText().toString(), text.getLayout().getHeight() <= text.getHeight()
                    - text.getCompoundPaddingTop() - text.getCompoundPaddingBottom());
            for (int i = 0; i < text.getLineCount(); i++) {
                assertTrue(text.getText().toString(), text.getLayout().getLineWidth(i)
                        <= text.getWidth() - text.getCompoundPaddingLeft() - text.getCompoundPaddingRight() + 1);
            }
        }
        if (view instanceof ViewGroup group) {
            for (int i = 0; i < group.getChildCount(); i++) assertStatisticsFit(group.getChildAt(i));
        }
    }

    private static void save(View view, boolean dark, String name) throws Exception {
        Bitmap b = Bitmap.createBitmap(view.getWidth(), view.getHeight(), Bitmap.Config.ARGB_8888);
        try (FileOutputStream out = new FileOutputStream(new File(DIR, name + ".png"))) {
            Canvas canvas = new Canvas(b);
            canvas.drawColor(dark ? 0xFF141414 : 0xFFF7F8FB);
            view.draw(canvas);
            assertTrue(b.compress(Bitmap.CompressFormat.PNG, 100, out));
        } finally {
            b.recycle();
        }
    }
}
