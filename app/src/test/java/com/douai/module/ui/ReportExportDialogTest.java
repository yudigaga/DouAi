package com.douai.module.ui;

import android.app.Activity;
import android.content.Intent;
import android.graphics.Bitmap;
import android.graphics.BitmapFactory;
import android.graphics.Canvas;
import android.view.View;
import android.widget.TextView;

import com.douai.module.analytics.AnalyticsAiAnalysis;
import com.douai.module.analytics.AnalyticsSnapshot;
import com.douai.module.analytics.JournalExample;

import org.junit.After;
import org.junit.Before;
import org.junit.Test;
import org.junit.runner.RunWith;
import org.robolectric.Robolectric;
import org.robolectric.RobolectricTestRunner;
import org.robolectric.annotation.Config;
import org.robolectric.annotation.GraphicsMode;
import org.robolectric.shadows.ShadowDialog;
import org.robolectric.shadows.ShadowLooper;

import java.io.ByteArrayOutputStream;
import java.io.File;
import java.io.FileOutputStream;
import java.nio.file.Files;
import java.util.List;

import static org.junit.Assert.*;

@RunWith(RobolectricTestRunner.class)
@Config(sdk = 35, qualifiers = "notnight-mdpi")
@GraphicsMode(GraphicsMode.Mode.NATIVE)
public final class ReportExportDialogTest implements ReportExportDialog.Host {
    private Activity activity;
    private ReportExportDialog dialog;
    private ReportImageExport.Document exported;
    private ReportImageExport.Format format;
    private int switched;
    private final File samples = new File("build/reports/portrait-preview");

    @Before public void setup() throws Exception {
        activity = Robolectric.buildActivity(Activity.class).setup().get();
        Files.createDirectories(samples.toPath());
    }

    @After public void close() {
        if (dialog != null) dialog.close();
        activity.finish();
        ShadowLooper.idleMainLooper();
    }

    @Override public void switchRange(int days) { switched = days; }
    @Override public void export(ReportImageExport.Format selected, ReportImageExport.Document document) {
        assertNull(exported);
        exported = document;
        format = selected;
    }

    @Test public void privateCardMatchesThePreviewAndNeverIncludesFreeText() throws Exception {
        var provider = ReportImageExportTest.provider(activity);
        open(privateSnapshot("PRIVATE"), 7, privateAi(), false);
        tap("content.card");
        tap("format.png");
        assertTrue(disclosure().contains("不含"));
        assertTrue(disclosure().contains("Pictures/DouAi"));
        assertEquals(0, provider.inserts);
        assertNull(exported);
        View preview = find("image");
        preview.measure(View.MeasureSpec.makeMeasureSpec(1080, View.MeasureSpec.EXACTLY),
                View.MeasureSpec.makeMeasureSpec(0, View.MeasureSpec.UNSPECIFIED));
        preview.layout(0, 0, preview.getMeasuredWidth(), preview.getMeasuredHeight());
        Bitmap before = Bitmap.createBitmap(preview.getWidth(), preview.getHeight(), Bitmap.Config.ARGB_8888);
        preview.draw(new Canvas(before));
        tap("confirm");
        assertEquals(0, provider.inserts);
        assertEquals(ReportImageExport.Format.LONG_PNG, format);
        assertEquals("精简分享卡", exported.title);
        byte[] bytes = encode(exported);
        Bitmap image = BitmapFactory.decodeByteArray(bytes, 0, bytes.length);
        try {
            assertEquals(1080, image.getWidth());
            assertEquals(1440, image.getHeight());
            for (int y = 20; y < 1440; y += 72) for (int x = 25; x < 1080; x += 65)
                assertEquals("preview pixel " + x + "," + y, before.getPixel(x, y), image.getPixel(x, y));
        } finally { image.recycle(); before.recycle(); }
        exported = null;
        open(privateSnapshot("OTHER"), 7, null, false);
        tap("content.card");
        tap("format.png");
        tap("confirm");
        assertArrayEquals("Free text must not change any pixel", bytes, encode(exported));
        var saved = ReportImageShare.save(activity, exported, format, null, () -> true);
        Intent send = saved.chooser().getParcelableExtra(Intent.EXTRA_INTENT);
        assertEquals("DouAi · 精简分享卡", send.getStringExtra(Intent.EXTRA_SUBJECT));
        assertFalse(provider.lastDisplayName.contains("PRIVATE"));
        assertFalse(provider.lastDisplayName.contains("OTHER"));
        saved.handOff();
    }

    @Test public void cancellationAndChangingThePeriodDoNotPublishAnything() {
        var provider = ReportImageExportTest.provider(activity);
        open(privateSnapshot("PRIVATE"), 90, privateAi(), false);
        assertTrue(find("content.full").isShown());
        assertTrue(find("content.card").isShown());
        assertFalse(find("content.week").isShown());
        assertFalse(find("content.month").isShown());
        tap("content.periods");
        assertTrue(find("content.week").isShown());
        assertTrue(find("content.month").isShown());
        tap("content.periods");
        assertFalse(find("content.week").isShown());
        assertFalse(find("content.month").isShown());
        assertEquals(0, switched);
        assertNull(exported);
        tap("content.periods");
        tap("content.week");
        assertEquals(7, switched);
        assertNull(exported);
        open(privateSnapshot("PRIVATE"), 7, null, true);
        tap("format.pdf");
        assertTrue(disclosure().contains("Download/DouAi"));
        dialog.close();
        ShadowLooper.idleMainLooper();
        assertNull(exported);
        assertEquals(0, provider.inserts);
    }

    @Test public void fullAndAggregatePreviewsDescribeWhatWillBeShared() {
        open(privateSnapshot("PRIVATE"), 7, privateAi(), false);
        String info = ((TextView) find("full.info")).getText().toString();
        assertTrue(info.contains("PDF 或长图 · 含 AI 解读"));
        tap("content.full");
        tap("format.pdf");
        for (String label : List.of("作者","话题","互动","最近记录","AI")) assertTrue(label, disclosure().contains(label));
        tap("back");
        tap("back");
        tap("content.card");
        tap("format.summary_pdf");
        assertTrue(disclosure().contains("不含"));
        tap("confirm");
        assertEquals("本地使用汇总", exported.title);
        assertEquals(ReportImageExport.Format.PDF, format);
    }

    @Test public void rollingReportsUseTheChosenSnapshotAndStayWithinThreeSheets() throws Exception {
        for (int days : List.of(7, 30)) {
            File directory = Files.createTempDirectory(activity.getCacheDir().toPath(), "export").toFile();
            AnalyticsSnapshot sample = days == 7 ? JournalExample.withInteractions(directory) : JournalExample.twoWeeks(directory, days);
            AnalyticsAiAnalysis.Result ai = days == 7 ? JournalExample.interpretation(sample) : null;
            exported = null;
            open(sample, days, ai, false);
            assertTrue(((TextView) find("full.info")).getText().toString()
                    .contains(ai == null ? "未含 AI 解读" : "· 含 AI 解读"));
            tap("content.periods");
            tap(days == 7 ? "content.week" : "content.month");
            tap("format.pdf");
            assertTrue(disclosure().contains(sample.portrait.startDate));
            assertTrue(disclosure().contains(sample.portrait.endDate));
            assertNull(exported);
            tap("confirm");
            assertEquals(days == 7 ? "个人周报" : "个人月报", exported.title);
            assertTrue("period pages: " + exported.pdfPageCount(), exported.pdfPageCount() >= 1 && exported.pdfPageCount() <= 3);
            try (var out = new FileOutputStream(new File(samples, days == 7 ? "portrait-week.pdf" : "portrait-month.pdf"))) {
                exported.write(format, out, () -> true);
            }
            if (days == 7) {
                exported = null;
                open(sample, days, ai, false);
                tap("content.card");
                tap("format.png");
                tap("confirm");
                Files.write(new File(samples, "portrait-card.png").toPath(), encode(exported));
            }
        }
    }

    private void open(AnalyticsSnapshot data, int days, AnalyticsAiAnalysis.Result ai, boolean period) {
        if (dialog != null) dialog.close();
        dialog = new ReportExportDialog(activity, false, data, days, ai, "PRIVATE-MODEL", System.currentTimeMillis(), this);
        if (period) dialog.showPeriod(); else dialog.show();
        ShadowLooper.idleMainLooper();
    }

    private View find(String key) {
        View view = ShadowDialog.getLatestDialog().getWindow().getDecorView().findViewWithTag("analytics.export." + key);
        assertNotNull(key, view);
        return view;
    }

    private String disclosure() { return ((TextView) find("preview")).getText().toString(); }

    private void tap(String key) {
        find(key).performClick();
        ShadowLooper.idleMainLooper();
    }

    private byte[] encode(ReportImageExport.Document document) throws Exception {
        ByteArrayOutputStream out = new ByteArrayOutputStream();
        document.write(ReportImageExport.Format.LONG_PNG, out, () -> true);
        return out.toByteArray();
    }

    private static AnalyticsSnapshot privateSnapshot(String text) {
        var rows = List.of(new AnalyticsSnapshot.Rank(text, 5));
        long[] hours = new long[24];
        hours[10] = 5;
        return new AnalyticsSnapshot(5, 9, 4, 0, 1, 1, 42, List.of(new AnalyticsSnapshot.Bucket(text, 5)),
                rows, rows, rows, rows, hours, List.of(new AnalyticsSnapshot.Recent(1, text, "view")));
    }

    private static AnalyticsAiAnalysis.Result privateAi() {
        return AnalyticsAiAnalysis.parseResult("{\"overview\":\"PRIVATE\",\"trend\":\"PRIVATE\",\"types\":\"PRIVATE\","
                + "\"authors\":\"PRIVATE\",\"topics\":\"PRIVATE\",\"features\":\"PRIVATE\",\"hours\":\"PRIVATE\"}");
    }
}
