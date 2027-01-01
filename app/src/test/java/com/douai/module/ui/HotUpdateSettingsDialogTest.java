package com.douai.module.ui;

import android.app.Activity;
import android.app.AlertDialog;
import android.app.Dialog;
import android.view.View;
import android.widget.ListView;
import android.widget.Switch;

import com.douai.module.config.FeatureSettings;
import com.douai.module.config.HotUpdatePolicy;
import com.douai.module.config.SettingsStore;
import com.douai.module.feature.HotUpdateItem;

import org.junit.After;
import org.junit.Before;
import org.junit.Test;
import org.junit.runner.RunWith;
import org.robolectric.Robolectric;
import org.robolectric.RobolectricTestRunner;
import org.robolectric.annotation.Config;
import org.robolectric.shadows.ShadowLooper;

import java.util.ArrayList;
import java.util.List;
import java.util.Map;
import java.util.Set;

import static com.douai.module.config.HotUpdatePolicy.*;
import static org.junit.Assert.*;

@RunWith(RobolectricTestRunner.class)
@Config(manifest = Config.NONE, sdk = {28, 35})
public final class HotUpdateSettingsDialogTest {
    private static final String FIX = "patch:410701:0123456789abcdef0123456789abcdef:aaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaa";
    private static final String RESOURCE_1 = "resource:410701:0123456789abcdef0123456789abcdef";
    private static final String RESOURCE_2 = "resource:410701:0123456789abcdef0123456789abcde0";
    private final Store store = new Store();
    private final List<AlertDialog> dialogs = new ArrayList<>();
    private final List<String> changes = new ArrayList<>();
    private Activity activity;
    private AlertDialog page;

    @Before public void setup() {
        activity = Robolectric.buildActivity(Activity.class).setup().get();
    }

    @After public void close() {
        for (Dialog dialog : dialogs) dialog.dismiss();
        ShadowLooper.idleMainLooper();
        activity.finish();
    }

    @Test public void modesAndSelectionsPublishOnceAndWholeCategoriesCoverNewVersions() {
        assertEquals("跟随抖音", HotUpdateSettingsDialog.summary(store));
        open(Map.of(FIX, "代码补丁 #2", RESOURCE_1, "频道 v1"));
        chooseMode(1);
        chooseItem("选择代码补丁", true);
        chooseItem("选择资源更新", true);
        toggle("接收全部资源更新").setChecked(true);
        assertFalse(row("选择资源更新").isEnabled());
        toggle("接收首页栏目同步").setChecked(true);
        assertEquals(0, store.writes);
        button(page, AlertDialog.BUTTON_POSITIVE);
        assertEquals(1, store.writes);
        assertEquals(List.of(HotUpdateSettingsDialog.summary(store)), changes);
        HotUpdatePolicy policy = parse(store.raw);
        assertEquals(SELECTED, policy.mode);
        assertEquals(Set.of(FIX, RESOURCE_1, RESOURCE, HOME), policy.allowed);
        assertTrue(policy.accepts(RESOURCE, RESOURCE_2));
        assertTrue(policy.accepts(PATCH, FIX));
        assertFalse(policy.accepts(PATCH, null));

        open(Map.of(RESOURCE_1, "频道 v1"));
        toggle("接收全部资源更新").setChecked(false);
        chooseMode(2);
        button(page, AlertDialog.BUTTON_POSITIVE);
        assertEquals(BLOCK, parse(store.raw).mode);
        assertEquals(Set.of(FIX, RESOURCE_1, HOME), parse(store.raw).allowed);
        assertEquals("全部屏蔽", HotUpdateSettingsDialog.summary(store));
        open(Map.of());
        chooseMode(1);
        button(page, AlertDialog.BUTTON_POSITIVE);
        assertTrue(parse(store.raw).accepts(RESOURCE, RESOURCE_1));
        assertFalse(parse(store.raw).accepts(RESOURCE, RESOURCE_2));
    }

    @Test public void childCancelMainCancelAndDetachedChildDoNotPublish() {
        open(Map.of(FIX, "补丁 #2"));
        chooseMode(1);
        chooseItem("选择代码补丁", false);
        row("选择代码补丁").performClick();
        AlertDialog child = latest();
        assertFalse(child.getListView().isItemChecked(0));
        clickItem(child, 0);
        button(child, AlertDialog.BUTTON_POSITIVE);
        button(page, AlertDialog.BUTTON_NEGATIVE);
        assertEquals(0, store.writes);
        assertTrue(changes.isEmpty());
        open(Map.of(FIX, "补丁 #2"));
        chooseMode(1);
        row("选择代码补丁").performClick();
        child = latest();
        page.dismiss();
        clickItem(child, 0);
        button(child, AlertDialog.BUTTON_POSITIVE);
        assertEquals(0, store.writes);
        assertTrue(changes.isEmpty());
    }

    @Test public void emptyCatalogAllowsCategorySelectionAndUnseenSavedItemsCanBeRemoved() {
        store.raw = new HotUpdatePolicy(SELECTED, Set.of(FIX)).encode();
        open(Map.of());
        assertFalse(row("选择资源更新").isEnabled());
        row("选择代码补丁").performClick();
        AlertDialog child = latest();
        String title = child.getListView().getAdapter().getItem(0).toString();
        assertTrue(title.contains("本次未发现"));
        assertFalse(title.contains(FIX));
        // AlertController applies initial multi-choice checks while binding the visible rows.
        ListView list = child.getListView();
        list.getAdapter().getView(0, null, list);
        assertTrue(list.isItemChecked(0));
        clickItem(child, 0);
        button(child, AlertDialog.BUTTON_POSITIVE);
        assertFalse(row("选择代码补丁").isEnabled());
        toggle("接收全部资源更新").setChecked(true);
        button(page, AlertDialog.BUTTON_POSITIVE);
        assertEquals(Set.of(RESOURCE), parse(store.raw).allowed);
    }

    @Test public void unavailableOrChangedStorePreservesOtherEditsAndKeepsTheEditorOpen() {
        HotUpdateSettingsDialog.show(activity, store, false, this::show, changes::add);
        page = latest();
        chooseMode(2);
        store.fail = true;
        button(page, AlertDialog.BUTTON_POSITIVE);
        assertTrue(page.isShowing());
        assertEquals(FOLLOW, store.raw);
        store.fail = false;
        store.raw = SELECTED;
        button(page, AlertDialog.BUTTON_POSITIVE);
        assertTrue(page.isShowing());
        assertEquals(SELECTED, store.raw);
        assertTrue(changes.isEmpty());
        assertEquals(0, store.writes);
    }

    @Test public void browserSearchesRealChannelsAndDefersPersistentRulesUntilFinalSave() {
        String series = "resource_series:410701:" + "c".repeat(32);
        var item = new HotUpdateItem(RESOURCE_1, series, "danmu_manager · v7 · abcdef", 1000, true, "", 6);
        var other = new HotUpdateItem(RESOURCE_2, "", "hidden · v2 · aaaaaa", 1001, false, "LAZY_UPDATE", 0);
        new HotUpdateSettingsDialog(activity, store, false, this::show, changes::add, List.of(other, item)).open();
        page = latest();
        assertTrue(row("推送明细").performClick());
        AlertDialog browser = latest();
        android.widget.EditText search = browser.getWindow().getDecorView().findViewWithTag("hot_update.query");
        ListView list = browser.getWindow().getDecorView().findViewWithTag("hot_update.results");
        assertEquals(2, list.getCount());
        search.setText("弹幕");
        assertEquals(1, list.getCount());
        assertTrue(list.getAdapter().getItem(0).toString().contains("弹幕管理"));
        list.performItemClick(list.getAdapter().getView(0, null, list), 0, 0);
        AlertDialog detail = latest();
        android.widget.RadioGroup group = detail.getWindow().getDecorView().findViewWithTag("hot_update.rule");
        assertEquals(5, group.getChildCount());
        group.getChildAt(4).performClick();
        button(detail, AlertDialog.BUTTON_POSITIVE);
        button(browser, AlertDialog.BUTTON_POSITIVE);
        assertEquals(0, store.writes);
        button(page, AlertDialog.BUTTON_POSITIVE);
        HotUpdatePolicy policy = parse(store.raw);
        assertEquals(EXCEPT, policy.mode);
        assertEquals(Set.of(series), policy.denied);
        assertFalse(item.accepted(policy));
        assertTrue(other.accepted(policy));
        assertTrue(policy.accepts(HOME, null));
        assertEquals(1, store.writes);
    }

    @Test public void homeEntryCanBeHiddenSeparatelyAndBrowserCancelPreservesDraft() {
        String id = "home:410701:" + "f".repeat(32);
        var tab = new HotUpdateItem(id, "", "短剧 · homepage_playlet_stream", 990, true, "", 0);
        new HotUpdateSettingsDialog(activity, store, false, this::show, changes::add, List.of(tab)).open();
        page = latest();
        chooseMode(3);
        for (boolean save : List.of(false, true)) {
            row("推送明细").performClick();
            AlertDialog browser = latest();
            ListView list = browser.getWindow().getDecorView().findViewWithTag("hot_update.results");
            list.performItemClick(list.getAdapter().getView(0, null, list), 0, 0);
            AlertDialog detail = latest();
            android.widget.RadioGroup group = detail.getWindow().getDecorView().findViewWithTag("hot_update.rule");
            assertEquals(2, group.getChildCount());
            assertEquals(group.getChildAt(0).getId(), group.getCheckedRadioButtonId());
            group.getChildAt(1).performClick();
            button(detail, AlertDialog.BUTTON_POSITIVE);
            button(browser, save ? AlertDialog.BUTTON_POSITIVE : AlertDialog.BUTTON_NEGATIVE);
        }
        button(page, AlertDialog.BUTTON_POSITIVE);
        HotUpdatePolicy policy = parse(store.raw);
        assertFalse(policy.showTab(id));
        assertTrue(policy.accepts(HOME, null));
        assertTrue(new HotUpdatePolicy(BLOCK, policy.allowed, policy.denied).showTab(id));
        assertTrue(new HotUpdatePolicy(FOLLOW, policy.allowed, policy.denied).showTab(id));
    }

    @Test public void versionResetLeavesSeriesBlockedAndUnchangedDetailNeverResumesPausedRules() {
        String series = "resource_series:410701:" + "b".repeat(32);
        HotUpdateItem item = new HotUpdateItem(RESOURCE_1, series, "danmu_manager · v8 · abcdef", 5000, false, "", 6);
        for (String mode : List.of(FOLLOW, EXCEPT)) {
            String original = new HotUpdatePolicy(mode, Set.of(RESOURCE_1), Set.of(series)).encode();
            store.raw = original;
            new HotUpdateSettingsDialog(activity, store, false, this::show, changes::add, List.of(item)).open();
            page = latest();
            row("推送明细").performClick();
            AlertDialog browser = latest();
            ListView list = browser.getWindow().getDecorView().findViewWithTag("hot_update.results");
            list.performItemClick(list.getAdapter().getView(0, null, list), 0, 0);
            AlertDialog detail = latest();
            android.widget.RadioGroup group = detail.getWindow().getDecorView().findViewWithTag("hot_update.rule");
            assertEquals(group.getChildAt(1).getId(), group.getCheckedRadioButtonId());
            if (EXCEPT.equals(mode)) group.getChildAt(0).performClick();
            button(detail, AlertDialog.BUTTON_POSITIVE);
            button(browser, AlertDialog.BUTTON_POSITIVE);
            button(page, AlertDialog.BUTTON_POSITIVE);
            if (FOLLOW.equals(mode)) assertEquals(original, store.raw);
            else {
                assertTrue(parse(store.raw).allowed.isEmpty());
                assertEquals(Set.of(series), parse(store.raw).denied);
                assertFalse(item.accepted(parse(store.raw)));
            }
        }
    }

    @Test public void versionPickerReflectsInheritedChoicesAndCanSetASingleException() {
        String series = "resource_series:410701:" + "b".repeat(32);
        HotUpdateItem item = new HotUpdateItem(RESOURCE_1, series, "danmu_manager · v9 · abcdef", 6000, true, "", 8);
        store.raw = new HotUpdatePolicy(SELECTED, Set.of(series)).encode();
        new HotUpdateSettingsDialog(activity, store, false, this::show, changes::add, List.of(item)).open();
        page = latest();
        assertTrue(((android.widget.TextView) row("选择资源更新")).getText().toString().contains("已选 1 项"));
        row("选择资源更新").performClick();
        AlertDialog child = latest();
        ListView list = child.getListView();
        list.getAdapter().getView(0, null, list);
        assertTrue(list.isItemChecked(0));
        clickItem(child, 0);
        button(child, AlertDialog.BUTTON_POSITIVE);
        button(page, AlertDialog.BUTTON_POSITIVE);
        HotUpdatePolicy saved = parse(store.raw);
        assertFalse(item.accepted(saved));
        assertTrue(saved.accepts(RESOURCE, RESOURCE_2, series));
    }

    @Test public void explicitAcceptanceFromFollowDoesNotOpenOtherUpdates() {
        var a = new HotUpdateItem(RESOURCE_1, "resource_series:410701:" + "b".repeat(32),
                "danmu_manager · v8 · abcdef", 1234, false, "", 0);
        var b = new HotUpdateItem(RESOURCE_2, "", "comment_block_keywords · v9 · 111aaa", 1231, false, "", 0);
        for (int action : List.of(1, 3)) {
            store.raw = FOLLOW;
            new HotUpdateSettingsDialog(activity, store, false, this::show, changes::add, List.of(a, b)).open();
            page = latest();
            row("推送明细").performClick();
            AlertDialog browser = latest();
            ListView list = browser.getWindow().getDecorView().findViewWithTag("hot_update.results");
            list.performItemClick(list.getAdapter().getView(0, null, list), 0, 0);
            AlertDialog detail = latest();
            android.widget.RadioGroup group = detail.getWindow().getDecorView().findViewWithTag("hot_update.rule");
            group.getChildAt(action).performClick();
            button(detail, AlertDialog.BUTTON_POSITIVE);
            button(browser, AlertDialog.BUTTON_POSITIVE);
            button(page, AlertDialog.BUTTON_POSITIVE);
            HotUpdatePolicy saved = parse(store.raw);
            assertTrue(a.accepted(saved));
            assertFalse(b.accepted(saved));
            assertFalse(saved.accepts(PATCH, null));
            assertEquals(action == 3, saved.accepts(RESOURCE, RESOURCE_2, a.series()));
        }
    }

    @Test public void clearingMissingRuleRemovesItsRowBeforeSaving() {
        store.raw = new HotUpdatePolicy(EXCEPT, Set.of(), Set.of(RESOURCE_2)).encode();
        open(Map.of());
        row("推送明细").performClick();
        AlertDialog browser = latest();
        ListView list = browser.getWindow().getDecorView().findViewWithTag("hot_update.results");
        assertEquals(1, list.getCount());
        list.performItemClick(list.getAdapter().getView(0, null, list), 0, 0);
        AlertDialog detail = latest();
        android.widget.RadioGroup group = detail.getWindow().getDecorView().findViewWithTag("hot_update.rule");
        group.getChildAt(1).performClick();
        button(detail, AlertDialog.BUTTON_POSITIVE);
        assertEquals(0, list.getCount());
        button(browser, AlertDialog.BUTTON_POSITIVE);
        button(page, AlertDialog.BUTTON_POSITIVE);
        assertTrue(parse(store.raw).denied.isEmpty());
    }

    @Test public void legacyPatchDoesNotOfferFileApprovalOrHideItsIndependentSeriesRule() {
        String old = FIX.substring(0, FIX.lastIndexOf(':'));
        String series = "patch_series:410701:" + "e".repeat(32);
        store.raw = new HotUpdatePolicy(SELECTED, Set.of(series, old)).encode();
        HotUpdateItem earlier = new HotUpdateItem(old, series, "补丁 #2 · v3", 5600, true, "", 0);
        new HotUpdateSettingsDialog(activity, store, false, this::show, changes::add, List.of(earlier)).open();
        page = latest();
        assertFalse(row("选择代码补丁").isEnabled());
        row("推送明细").performClick();
        AlertDialog browser = latest();
        ListView list = browser.getWindow().getDecorView().findViewWithTag("hot_update.results");
        assertEquals(2, list.getCount());
        list.performItemClick(list.getAdapter().getView(0, null, list), 0, 0);
        AlertDialog detail = latest();
        android.widget.RadioGroup choices = detail.getWindow().getDecorView().findViewWithTag("hot_update.rule");
        assertEquals(2, choices.getChildCount());
        choices.getChildAt(1).performClick();
        button(detail, AlertDialog.BUTTON_POSITIVE);
        assertEquals(1, list.getCount());
        button(browser, AlertDialog.BUTTON_POSITIVE);
        button(page, AlertDialog.BUTTON_POSITIVE);
        assertEquals(Set.of(series), parse(store.raw).allowed);
    }

    private void show(Dialog d) {
        dialogs.add((AlertDialog) d);
        d.show();
    }

    private void open(Map<String, String> observed) {
        new HotUpdateSettingsDialog(activity, store, false, this::show, changes::add, observed).open();
        page = latest();
    }

    private AlertDialog latest() { return dialogs.get(dialogs.size() - 1); }

    private View row(String title) { return page.getWindow().getDecorView().findViewWithTag("settings.option." + title); }

    private Switch toggle(String title) { return page.getWindow().getDecorView().findViewWithTag("settings.toggle." + title); }

    private void chooseMode(int mode) {
        assertTrue(row("接收方式").performClick());
        clickItem(latest(), mode);
    }

    private void chooseItem(String title, boolean confirm) {
        assertTrue(row(title).performClick());
        AlertDialog child = latest();
        clickItem(child, 0);
        button(child, confirm ? AlertDialog.BUTTON_POSITIVE : AlertDialog.BUTTON_NEGATIVE);
    }

    private static void button(AlertDialog dialog, int which) {
        dialog.getButton(which).performClick();
        ShadowLooper.idleMainLooper();
    }

    private static void clickItem(AlertDialog dialog, int position) {
        ListView list = dialog.getListView();
        list.performItemClick(list.getAdapter().getView(position, null, list), position, position);
        ShadowLooper.idleMainLooper();
    }

    private static final class Store implements SettingsStore {
        String raw = FOLLOW;
        int writes;
        boolean fail;
        @Override public String getString(String key, String fallback) {
            assertEquals(KEY, key);
            return raw;
        }
        @Override public void putString(String key, String value) {
            assertEquals(KEY, key);
            if (fail) throw new IllegalStateException();
            raw = value;
            writes++;
        }
        @Override public FeatureSettings load() { throw new AssertionError(); }
        @Override public void save(FeatureSettings settings) { throw new AssertionError(); }
        @Override public boolean getBoolean(String key, boolean fallback) { throw new AssertionError(); }
        @Override public void putBoolean(String key, boolean value) { throw new AssertionError(); }
    }
}
