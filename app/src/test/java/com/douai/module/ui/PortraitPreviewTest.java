package com.douai.module.ui;

import android.app.Activity;
import android.app.AlertDialog;
import android.content.Intent;
import android.graphics.Bitmap;
import android.graphics.Canvas;
import android.graphics.Color;
import android.view.View;
import android.widget.TextView;

import com.douai.module.analytics.AnalyticsAiAnalysis;
import com.douai.module.analytics.AnalyticsSnapshot;
import com.douai.module.analytics.JournalExample;

import org.junit.Test;
import org.junit.runner.RunWith;
import org.robolectric.Robolectric;
import org.robolectric.RobolectricTestRunner;
import org.robolectric.annotation.Config;
import org.robolectric.annotation.GraphicsMode;
import org.robolectric.shadow.api.Shadow;
import org.robolectric.shadows.ShadowActivity;
import org.robolectric.shadows.ShadowDialog;
import org.robolectric.shadows.ShadowLooper;

import java.io.File;
import java.io.FileOutputStream;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.util.concurrent.atomic.AtomicInteger;

import static org.junit.Assert.*;

@RunWith(RobolectricTestRunner.class)
@Config(sdk = 35, qualifiers = "notnight-xhdpi")
@GraphicsMode(GraphicsMode.Mode.NATIVE)
public final class PortraitPreviewTest {
    @Test public void oneSyntheticSnapshotDrivesThePhoneTextAndBothPaperFormats() throws Exception {
        Activity activity = Robolectric.buildActivity(Activity.class).setup().get();
        AnalyticsSnapshot data = JournalExample.twoWeeks(Files.createTempDirectory(activity.getCacheDir().toPath(), "portrait").toFile());
        AnalyticsAiAnalysis.Result result = JournalExample.interpretation(data);
        String document = AnalyticsAiAnalysis.document(data, 7, "");
        AtomicInteger requests = new AtomicInteger();
        LocalAnalyticsDialog.Source source = new LocalAnalyticsDialog.Source() {
            public boolean isEnabled() { return true; }
            public void setEnabled(boolean enabled) { throw new AssertionError(); }
            public AnalyticsSnapshot snapshot(int days) { assertEquals(7, days); return data; }
            public void clear() { throw new AssertionError(); }
        };
        LocalAnalyticsDialog.AnalysisService model = new LocalAnalyticsDialog.AnalysisService() {
            public boolean isConfigured() { return true; }
            public String modelLabel() { return "合成样例"; }
            public Request prepare(AnalyticsSnapshot snapshot, int days) {
                return new Request() {
                    public String modelLabel() { return "合成样例"; }
                    public String document() { return document; }
                    public String run() { requests.incrementAndGet(); return result.toJson(); }
                    public void cancel() { }
                };
            }
        };
        File root = new File("build/reports/portrait-preview");
        Files.createDirectories(root.toPath());
        try (LocalAnalyticsDialog page = new LocalAnalyticsDialog(activity, source, Runnable::run, model, Runnable::run)) {
            page.dialog().show();
            ShadowLooper.idleMainLooper();
            View screen = page.dialog().getWindow().getDecorView().findViewWithTag("analytics.root");
            assertEquals(0, requests.get());
            screen.findViewWithTag("analytics.analysis.request").performClick();
            AlertDialog preview = (AlertDialog) ShadowDialog.getLatestDialog();
            assertEquals(0, requests.get());
            preview.getButton(AlertDialog.BUTTON_POSITIVE).performClick();
            ShadowLooper.idleMainLooper();
            TextView text = screen.findViewWithTag("analytics.analysis.result");
            assertEquals(result.shareText(), text.getText().toString());
            assertTrue(result.hasAiText());
            assertTrue(result.shareText().contains("摄影"));
            assertNotNull(screen.findViewWithTag("analytics.story.headline"));
            TextView insight = screen.findViewWithTag("analytics.story.explanation.0");
            assertEquals(View.VISIBLE, insight.getVisibility());
            assertTrue(insight.getText().toString().contains("日常浏览和集中刷到"));
            int width = 780, height = 1688;
            screen.measure(View.MeasureSpec.makeMeasureSpec(width, View.MeasureSpec.EXACTLY),
                    View.MeasureSpec.makeMeasureSpec(height, View.MeasureSpec.EXACTLY));
            screen.layout(0, 0, width, height);
            Bitmap bitmap = Bitmap.createBitmap(width, height, Bitmap.Config.ARGB_8888);
            try (FileOutputStream output = new FileOutputStream(new File(root, "portrait-phone.png"))) {
                Canvas canvas = new Canvas(bitmap);
                canvas.drawColor(Color.WHITE);
                screen.draw(canvas);
                assertTrue(bitmap.compress(Bitmap.CompressFormat.PNG, 100, output));
            } finally { bitmap.recycle(); }
            assertFalse(screen.findViewWithTag("analytics.analysis.share").isShown());
            screen.findViewWithTag("analytics.analysis.full").performClick();
            assertTrue(screen.findViewWithTag("analytics.analysis.share").isShown());
            screen.findViewWithTag("analytics.analysis.share").performClick();
            Intent chooser = ((ShadowActivity) Shadow.extract(activity)).getNextStartedActivity();
            Intent send = chooser.getParcelableExtra(Intent.EXTRA_INTENT);
            String shared = send.getStringExtra(Intent.EXTRA_TEXT);
            assertTrue(shared.contains(result.shareText()));
            Files.write(new File(root, "portrait-share.txt").toPath(), shared.getBytes(StandardCharsets.UTF_8));
            write(root, "portrait-full", page.captureReportImage(864, 4096));
            View summary = ReportPresentation.buildSummary(activity, data, "最近 7 天", System.currentTimeMillis());
            write(root, "portrait-summary", ReportImageExport.capture(summary, "最近 7 天", false, 864, 4096,
                    ReportPresentation.LOGICAL_WIDTH));
            assertEquals(1, requests.get());
            page.dialog().dismiss();
        } finally {
            activity.finish();
            ShadowLooper.idleMainLooper();
        }
    }

    private static void write(File root, String name, ReportImageExport.Document report) throws Exception {
        for (ReportImageExport.Format format : ReportImageExport.Format.values()) {
            File output = new File(root, name + "." + format.extension);
            try (FileOutputStream stream = new FileOutputStream(output)) {
                report.write(format, stream, () -> true);
            }
            assertTrue(output.length() > 0);
        }
    }
}
