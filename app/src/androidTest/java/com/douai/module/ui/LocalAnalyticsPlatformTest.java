package com.douai.module.ui;

import android.content.Context;
import android.content.ContextWrapper;
import android.graphics.Bitmap;
import android.graphics.BitmapFactory;
import android.graphics.pdf.PdfRenderer;
import android.os.ParcelFileDescriptor;
import android.view.View;
import android.view.ViewGroup;
import android.widget.LinearLayout;
import android.widget.TextView;

import androidx.test.ext.junit.runners.AndroidJUnit4;
import androidx.test.platform.app.InstrumentationRegistry;

import com.douai.module.analytics.AnalyticsAiAnalysis;
import com.douai.module.analytics.AnalyticsHistory;
import com.douai.module.analytics.AnalyticsSnapshot;
import com.douai.module.analytics.LocalAnalytics;

import org.json.JSONObject;
import org.junit.Rule;
import org.junit.Test;
import org.junit.rules.TemporaryFolder;
import org.junit.runner.RunWith;

import java.io.File;
import java.io.FileOutputStream;
import java.util.List;
import java.util.concurrent.atomic.AtomicReference;

import static org.junit.Assert.*;

@RunWith(AndroidJUnit4.class)
public final class LocalAnalyticsPlatformTest {
    private final Context app = InstrumentationRegistry.getInstrumentation().getTargetContext();
    @Rule public final TemporaryFolder folder = new TemporaryFolder(app.getCacheDir());
    private final Context fixture = new ContextWrapper(app) {
        @Override public File getNoBackupFilesDir() { return folder.getRoot(); }
        @Override public Context getApplicationContext() { return this; }
    };

    private AnalyticsSnapshot collect(LocalAnalytics store) {
        assertFalse(store.isEnabled());
        store.setEnabled(true);
        String visit = store.beginVisit(store.generation(), "fixture-raw-id", "short_video", "fixture-author-id",
                "私有作者样例", List.of("私有话题样例"), false, 9500, "manual");
        assertNotNull(visit);
        store.recordAction(store.generation(), visit, "fixture-raw-id", "copy_text", "复制文案", "manual", "success");
        store.finishVisit(visit, 0, "selection_changed");
        AnalyticsSnapshot result = store.snapshot(7);
        assertEquals(1, result.totalViews);
        assertEquals(1, result.portrait.evidence.behavior.incompleteIntervals);
        assertEquals(1, result.portrait.evidence.behavior.copied);
        return result;
    }

    @Test public void localHistoryKeepsSnapshotsAndRatingsSeparate() throws Exception {
        try (LocalAnalytics store = LocalAnalytics.get(fixture)) {
            String first = AnalyticsAiAnalysis.document(collect(store), 7, "合成自述");
            assertTrue(first.contains("私有作者样例"));
            assertFalse(first.contains("fixture-raw-id"));
            assertFalse(first.contains("fixture-author-id"));
            AnalyticsHistory.Entry older = AnalyticsHistory.save(fixture, first, "最近 7 天", 101, "本地统计", null);
            store.recordView("next-work", "image", "next-author", "另一位作者", List.of(), false, 0);
            String second = AnalyticsAiAnalysis.document(store.snapshot(7), 7, "");
            AnalyticsHistory.Entry newer = AnalyticsHistory.save(fixture, second, "最近 7 天", 102, "本地统计", null);
            assertEquals(2, new JSONObject(second).getJSONObject("totals").getInt("views"));
            assertEquals(newer.id, AnalyticsHistory.list(fixture).get(0).id);
            AnalyticsHistory.rate(fixture, older.id, 0, "部分符合");
            AnalyticsHistory.Entry original = AnalyticsHistory.read(fixture, older.id);
            assertEquals(first, original.document);
            assertEquals("部分符合", original.rating(0));
            assertTrue(original.selectedFeedback(List.of()).isEmpty());
            assertTrue(original.selectedFeedback(List.of(0)).contains("部分符合"));
            assertTrue(AnalyticsHistory.read(fixture, newer.id).rating(0).isEmpty());
            AnalyticsHistory.delete(fixture, newer.id);
            assertEquals(1, AnalyticsHistory.list(fixture).size());
            assertEquals(older.id, AnalyticsHistory.list(fixture).get(0).id);
            AnalyticsHistory.clear(fixture);
            assertTrue(AnalyticsHistory.list(fixture).isEmpty());
            store.clear();
            assertEquals(0, store.snapshot(7).totalViews);
        }
    }

    @Test public void aggregateOnlyReportOmitsIdentityAndRendersPngAndPdf() throws Exception {
        AnalyticsSnapshot snapshot;
        try (LocalAnalytics store = LocalAnalytics.get(fixture)) { snapshot = collect(store); }
        AtomicReference<ReportImageExport.Document> rendering = new AtomicReference<>();
        AtomicReference<String> visible = new AtomicReference<>();
        InstrumentationRegistry.getInstrumentation().runOnMainSync(() -> {
            LinearLayout paper = ReportPresentation.buildSummary(app, snapshot, "最近 7 天", System.currentTimeMillis());
            StringBuilder text = new StringBuilder();
            collectText(paper, text);
            visible.set(text.toString());
            rendering.set(ReportImageExport.capture(paper, "最近 7 天", false, 540, 1050, ReportPresentation.LOGICAL_WIDTH));
        });
        assertTrue(visible.get().contains("短视频"));
        assertFalse(visible.get().contains("私有作者样例"));
        assertFalse(visible.get().contains("私有话题样例"));
        assertFalse(visible.get().contains("最近记录"));
        ReportImageExport.Document document = rendering.get();
        assertEquals("本地使用汇总", document.title);
        File png = folder.newFile("summary.png"), pdf = folder.newFile("summary.pdf");
        try (FileOutputStream output = new FileOutputStream(png)) {
            document.write(ReportImageExport.Format.LONG_PNG, output, () -> true);
        }
        Bitmap image = BitmapFactory.decodeFile(png.getAbsolutePath());
        assertNotNull(image);
        try {
            assertEquals(540, image.getWidth());
            assertEquals(document.longPngHeight(), image.getHeight());
        } finally { image.recycle(); }
        try (FileOutputStream output = new FileOutputStream(pdf)) {
            document.write(ReportImageExport.Format.PDF, output, () -> true);
        }
        try (PdfRenderer renderer = new PdfRenderer(ParcelFileDescriptor.open(pdf, ParcelFileDescriptor.MODE_READ_ONLY))) {
            assertEquals(document.pdfPageCount(), renderer.getPageCount());
            assertTrue(renderer.getPageCount() > 0);
        }
    }

    private static void collectText(View view, StringBuilder out) {
        if (view instanceof TextView) out.append(((TextView) view).getText()).append('\n');
        if (view instanceof ViewGroup group) {
            for (int i = 0; i < group.getChildCount(); i++) collectText(group.getChildAt(i), out);
        }
    }
}
