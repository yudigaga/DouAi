package com.douai.module.ui;

import android.app.Activity;
import android.graphics.Bitmap;
import android.graphics.Canvas;
import android.graphics.Rect;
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

    private void verify(Activity activity, AnalyticsSnapshot data, boolean miuix, boolean dark, float scale) throws Exception {
        class Source implements LocalAnalyticsDialog.Source {
            int reads;
            public boolean isEnabled() { return true; }
            public void setEnabled(boolean enabled) { fail(); }
            public AnalyticsSnapshot snapshot(int days) { reads++; return data; }
            public void clear() { fail(); }
        }
        Source source = new Source();
        LocalAnalyticsDialog.AnalysisService service = new LocalAnalyticsDialog.AnalysisService() {
            public boolean isConfigured() { return true; }
            public String modelLabel() { return "合成样例"; }
            public Request prepare(AnalyticsSnapshot snapshot, int days) { throw new AssertionError(); }
        };
        try (LocalAnalyticsDialog dialog = new LocalAnalyticsDialog(activity, source, Runnable::run, service, Runnable::run, miuix)) {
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
                    assertTrue(root.findViewWithTag("analytics.page." + page).isShown());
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
