package com.douai.module.ui;

import android.app.Activity;
import android.app.AlertDialog;
import android.app.Dialog;
import android.view.View;
import android.widget.ListView;
import android.widget.Switch;
import android.widget.TextView;

import com.douai.module.config.HostSettingsStore;
import com.douai.module.scan.HostAdaptation;

import org.junit.After;
import org.junit.Test;
import org.junit.runner.RunWith;
import org.robolectric.Robolectric;
import org.robolectric.RobolectricTestRunner;
import org.robolectric.annotation.Config;
import org.robolectric.shadows.ShadowDialog;
import org.robolectric.shadows.ShadowLooper;

import static org.junit.Assert.*;

@RunWith(RobolectricTestRunner.class)
@Config(manifest = Config.NONE, sdk = 35, packageName = "com.douai.module")
public final class VideoCropSettingsDialogTest {
    private Activity activity;
    private ModuleSettingsScreen screen;
    private HostSettingsStore store;

    @After public void close() {
        if (screen != null) screen.close();
        if (activity != null) activity.finish();
        HostAdaptation.setCurrentProfile(null);
    }

    @Test public void directionChoicesKeepIndependentModesIncludingNoCropAcrossReopening() {
        View category = open(HostAdaptation.PROFILE_413);
        Switch master = category.findViewWithTag("settings.toggle.隐藏上下黑边");
        assertFalse(master.isChecked());
        master.setChecked(true);
        View crop = cropDialog(category);
        Dialog settingsDialog = ShadowDialog.getLatestDialog();
        assertEquals("自适应", value(crop, "竖屏视频"));
        assertEquals("自适应", value(crop, "横屏视频"));
        choose(crop, "竖屏视频", 2);
        choose(crop, "横屏视频", 3);
        assertEquals("10", store.getString("video_crop_portrait_mode", ""));
        assertEquals("12.5", store.getString("video_crop_landscape_mode", ""));
        choose(crop, "竖屏视频", 0);
        assertEquals("off", store.getString("video_crop_portrait_mode", ""));
        assertEquals("12.5%", value(crop, "横屏视频"));
        settingsDialog.dismiss();
        ShadowLooper.idleMainLooper();
        master.setChecked(false);
        master.setChecked(true);
        crop = cropDialog(category);
        assertEquals("不裁剪", value(crop, "竖屏视频"));
        assertEquals("12.5%", value(crop, "横屏视频"));
    }

    @Test public void framingOptionsAreAvailableOn410AndLegacy408KeepsItsExistingSwitch() {
        View category = open(HostAdaptation.PROFILE_410);
        Switch master = category.findViewWithTag("settings.toggle.隐藏上下黑边");
        master.setChecked(true);
        assertNotNull(cropDialog(category).findViewWithTag("settings.option.横屏视频"));
        close();
        category = open(HostAdaptation.PROFILE_408);
        assertNotNull(category.findViewWithTag("settings.toggle.隐藏上下黑边"));
        assertNull(category.findViewWithTag("settings.option.视频裁剪设置"));
    }

    private View open(HostAdaptation.Profile profile) {
        HostAdaptation.setCurrentProfile(profile);
        activity = Robolectric.buildActivity(Activity.class).setup().get();
        store = new HostSettingsStore(activity);
        screen = new ModuleSettingsScreen(activity, store);
        View home = screen.createView();
        activity.setContentView(home);
        assertTrue(home.findViewWithTag("settings.category.INTERFACE").performClick());
        ShadowLooper.idleMainLooper();
        return ShadowDialog.getLatestDialog().getWindow().getDecorView();
    }

    private View cropDialog(View page) {
        View entry = page.findViewWithTag("settings.option.视频裁剪设置");
        assertNotNull(entry);
        assertTrue(entry.performClick());
        ShadowLooper.idleMainLooper();
        return ShadowDialog.getLatestDialog().getWindow().getDecorView();
    }

    private static String value(View crop, String label) {
        TextView value = crop.findViewWithTag("settings.value." + label);
        return value.getText().toString();
    }

    private static void choose(View crop, String label, int index) {
        assertTrue(crop.findViewWithTag("settings.option." + label).performClick());
        AlertDialog dialog = (AlertDialog) ShadowDialog.getLatestDialog();
        ListView list = dialog.getListView();
        list.performItemClick(list.getAdapter().getView(index, null, list), index, index);
        ShadowLooper.idleMainLooper();
    }
}
