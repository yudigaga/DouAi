package com.douai.module.ui;

import android.app.Activity;
import android.app.AlertDialog;
import android.view.View;
import android.widget.CheckBox;
import android.widget.ScrollView;
import android.widget.TextView;

import com.douai.module.analytics.AnalyticsHistory;

import org.junit.After;
import org.junit.Before;
import org.junit.Test;
import org.junit.runner.RunWith;
import org.robolectric.Robolectric;
import org.robolectric.RobolectricTestRunner;
import org.robolectric.annotation.Config;
import org.robolectric.shadows.ShadowDialog;
import org.robolectric.shadows.ShadowLooper;

import java.util.ArrayList;
import java.util.List;

import static org.junit.Assert.*;

@RunWith(RobolectricTestRunner.class)
@Config(manifest = Config.NONE, sdk = 35)
public final class AnalyticsHistoryDialogTest {
    private Activity activity;
    private AnalyticsHistoryDialog history;
    private View root;
    private String id;
    private final List<String> questions = new ArrayList<>();
    private final List<String> removed = new ArrayList<>();

    @Before public void setup() {
        activity = Robolectric.buildActivity(Activity.class).setup().get();
        AnalyticsHistory.clear(activity);
        id = AnalyticsHistory.save(activity, "{\"totals\":{\"views\":8},\"chartSources\":[\"overview\",\"hours\"]}",
                "今天", 100, "本地统计", null).id;
        AnalyticsHistory.save(activity, "{\"totals\":{\"views\":16}}", "最近 7 天", 200, "本地统计", null);
        open();
    }

    @After public void close() {
        history.close();
        AnalyticsHistory.clear(activity);
        activity.finish();
        ShadowLooper.idleMainLooper();
    }

    @Test public void followUpReceivesOnlyTheChosenReportAndExplicitlyCheckedFeedback() {
        click("open." + id);
        click("feedback");
        rate(0, 1);
        assertTrue(questions.isEmpty());
        click("ask");
        assertEquals(List.of(id + "|"), questions);

        open();
        click("open." + id);
        click("feedback");
        click("include.0");
        click("ask");
        assertEquals(2, questions.size());
        assertTrue(questions.get(1).startsWith(id + "|"));
        assertTrue(questions.get(1).contains("部分符合"));
    }

    @Test public void foldedFeedbackKeepsTheRatingAndDisclosesWhatTheQuestionWillInclude() {
        click("open." + id);
        assertEquals("逐条反馈 · 展开", text("feedback"));
        assertNull(root.findViewWithTag("analytics.history.rate.0"));
        click("feedback");
        rate(0, 0);
        click("include.0");
        click("feedback");
        CheckBox selected = root.findViewWithTag("analytics.history.include.0");
        assertFalse(selected.isShown());
        assertTrue(selected.isChecked());
        assertEquals("追问这份报告 · 引用 1 条反馈", text("ask"));
        click("feedback");
        assertTrue(selected.isShown());
        assertTrue(selected.isChecked());
        assertEquals("浏览概览 · 符合", text("rate.0"));
        click("feedback");
        assertTrue(questions.isEmpty());
        click("ask");
        assertEquals(List.of(id + "|浏览概览 · 符合"), questions);

        open();
        click("open." + id);
        assertEquals("基于这份报告追问", text("ask"));
        click("ask");
        assertEquals(id + "|", questions.get(1));
    }

    @Test public void ratingAnotherItemKeepsTheCurrentScrollAndOtherExplicitSelections() {
        click("open." + id);
        click("feedback");
        rate(0, 1);
        click("include.0");
        CheckBox first = root.findViewWithTag("analytics.history.include.0");
        ScrollView scroll = root.findViewWithTag("analytics.history.scroll");
        scroll.getChildAt(0).setMinimumHeight(2 * activity.getResources().getDisplayMetrics().heightPixels);
        scroll.measure(View.MeasureSpec.makeMeasureSpec(360, View.MeasureSpec.EXACTLY),
                View.MeasureSpec.makeMeasureSpec(200, View.MeasureSpec.EXACTLY));
        scroll.layout(0, 0, 360, 200);
        scroll.scrollTo(0, 80);
        assertEquals(80, scroll.getScrollY());
        rate(1, 0);
        assertSame(first, root.findViewWithTag("analytics.history.include.0"));
        assertTrue(first.isChecked());
        assertEquals(80, scroll.getScrollY());
        click("include.1");
        assertEquals("追问这份报告 · 引用 2 条反馈", text("ask"));
        rate(1, 2);
        assertEquals("追问这份报告 · 引用 1 条反馈", text("ask"));
        CheckBox second = root.findViewWithTag("analytics.history.include.1");
        assertFalse(second.isChecked());
        click("include.1");
        rate(1, 3);
        assertFalse(second.isChecked());
        assertFalse(second.isShown());
        assertEquals("追问这份报告 · 引用 1 条反馈", text("ask"));
        assertTrue(first.isChecked());
        assertEquals("", AnalyticsHistory.read(activity, id).rating(1));
        assertTrue(removed.isEmpty());
        click("ask");
        assertEquals(List.of(id + "|浏览概览 · 部分符合"), questions);
    }

    @Test public void viewingAndConfirmedRemovalRunLocally() {
        click("open." + id);
        click("delete");
        ((AlertDialog) ShadowDialog.getLatestDialog()).getButton(AlertDialog.BUTTON_NEGATIVE).performClick();
        ShadowLooper.idleMainLooper();
        assertTrue(removed.isEmpty());
        click("delete");
        confirm();
        assertEquals(List.of(id), removed);
        assertEquals(1, AnalyticsHistory.list(activity).size());
        click("clear");
        confirm();
        assertEquals(2, removed.size());
        assertNull(removed.get(1));
        assertTrue(AnalyticsHistory.list(activity).isEmpty());
        assertTrue(questions.isEmpty());
    }

    private void open() {
        history = new AnalyticsHistoryDialog(activity, false, Runnable::run,
                (entry, feedback) -> questions.add(entry.id + "|" + feedback), removed::add);
        history.show();
        ShadowLooper.idleMainLooper();
        root = ShadowDialog.getLatestDialog().getWindow().getDecorView();
    }

    private void rate(int item, int option) {
        click("rate." + item);
        AlertDialog choices = (AlertDialog) ShadowDialog.getLatestDialog();
        choices.getListView().performItemClick(null, option, option);
        ShadowLooper.idleMainLooper();
    }

    private void click(String part) {
        View control = root.findViewWithTag("analytics.history." + part);
        assertNotNull(part, control);
        assertTrue(part, control.isShown());
        control.performClick();
        ShadowLooper.idleMainLooper();
    }

    private String text(String part) {
        TextView control = root.findViewWithTag("analytics.history." + part);
        return control.getText().toString();
    }

    private static void confirm() {
        ((AlertDialog) ShadowDialog.getLatestDialog()).getButton(AlertDialog.BUTTON_POSITIVE).performClick();
        ShadowLooper.idleMainLooper();
    }
}
