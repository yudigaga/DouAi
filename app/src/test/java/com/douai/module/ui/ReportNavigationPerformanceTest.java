package com.douai.module.ui;

import android.app.Activity;
import android.view.View;
import android.view.ViewGroup;
import com.douai.module.analytics.AnalyticsSnapshot;
import com.douai.module.analytics.JournalExample;
import org.junit.Test;
import org.junit.runner.RunWith;
import org.robolectric.Robolectric;
import org.robolectric.RobolectricTestRunner;
import org.robolectric.annotation.Config;
import org.robolectric.annotation.GraphicsMode;
import org.robolectric.shadows.ShadowLooper;

import java.io.File;
import java.nio.file.Files;
import java.util.Arrays;
import java.util.concurrent.atomic.AtomicInteger;

import static org.junit.Assert.*;

@RunWith(RobolectricTestRunner.class)
@Config(sdk = 35, qualifiers = "notnight-mdpi")
@GraphicsMode(GraphicsMode.Mode.NATIVE)
public class ReportNavigationPerformanceTest {
    private static int nodes(View view) {
        int count = 1;
        if (view instanceof ViewGroup group)
            for (int i = 0; i < group.getChildCount(); i++) count += nodes(group.getChildAt(i));
        return count;
    }

    private static void layout(View view) {
        ShadowLooper.idleMainLooper();
        view.measure(View.MeasureSpec.makeMeasureSpec(360, View.MeasureSpec.EXACTLY),
                View.MeasureSpec.makeMeasureSpec(460, View.MeasureSpec.EXACTLY));
        view.layout(0, 0, 360, 460);
        ShadowLooper.idleMainLooper();
    }

    @Test public void journalFirstPaint() throws Exception {
        Activity activity = Robolectric.buildActivity(Activity.class).setup().get();
        AnalyticsSnapshot data = JournalExample.twoWeeks(Files.createTempDirectory(activity.getCacheDir().toPath(),"baseline").toFile());
        AtomicInteger reads = new AtomicInteger();
        LocalAnalyticsDialog.Source source = new LocalAnalyticsDialog.Source() {
            public boolean isEnabled() { return true; }
            public void setEnabled(boolean value) { fail(); }
            public AnalyticsSnapshot snapshot(int days) { reads.incrementAndGet(); return data; }
            public void clear() { fail(); }
        };
        long[] times = new long[5];
        int count=0;
        long peak = 0;
        Runtime vm = Runtime.getRuntime();
        for (int iteration=-1; iteration<5; iteration++) {
            long before = System.nanoTime();
            try (LocalAnalyticsDialog report = new LocalAnalyticsDialog(activity,source,Runnable::run)) {
                report.dialog().show();
                ShadowLooper.idleMainLooper();
                View root = report.dialog().getWindow().getDecorView().findViewWithTag("analytics.root");
                layout(root);
                if (iteration >= 0) times[iteration]=(System.nanoTime()-before)/1000000;
                count=nodes(root);
                if (iteration >= 0) peak = Math.max(peak, vm.totalMemory()-vm.freeMemory());
                assertEquals(iteration+2,reads.get());
                report.dialog().dismiss();
            }
            ShadowLooper.idleMainLooper();
        }
        Arrays.sort(times);
        File dir = new File("build/reports/portrait-preview");
        Files.createDirectories(dir.toPath());
        String result = "firstLayoutMs="+Arrays.toString(times)+" medianMs="+times[2]+" firstNodes="+count+" sampledHeapMaxBytes="+peak;
        String[] sequence = {"actions", "interest", "rhythm", "changes", "overview"};
        long[] switches = new long[20];
        try (LocalAnalyticsDialog report = new LocalAnalyticsDialog(activity,source,Runnable::run)) {
            report.dialog().show();
            ShadowLooper.idleMainLooper();
            View root = report.dialog().getWindow().getDecorView().findViewWithTag("analytics.root");
            layout(root);
            int warmed = 0;
            for (int i = 0; i < switches.length; i++) {
                String key = sequence[i % sequence.length];
                long before = System.nanoTime();
                root.findViewWithTag("analytics.tab." + key).performClick();
                layout(root);
                switches[i] = (System.nanoTime()-before) / 1000000;
                assertTrue(root.findViewWithTag("analytics.page." + key).isShown());
                assertEquals(7, reads.get());
                if (i == 4) warmed = nodes(root);
                if (i >= 4) assertEquals(warmed, nodes(root));
            }
            result += "\nswitchLayoutMs=" + Arrays.toString(switches) + " warmedNodes=" + warmed + " snapshotReads=1";
            report.dialog().dismiss();
        }
        Files.writeString(new File(dir, "navigation-perf.txt").toPath(), result);
        System.out.println(result);
        activity.finish();
    }
}
