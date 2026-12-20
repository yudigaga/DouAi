package com.douai.module.config;

import org.junit.Before;
import org.junit.Test;
import org.junit.runner.RunWith;
import org.robolectric.RobolectricTestRunner;
import org.robolectric.RuntimeEnvironment;
import org.robolectric.annotation.Config;

import java.util.Map;

import static org.junit.Assert.*;

@RunWith(RobolectricTestRunner.class)
@Config(sdk = 28)
public final class SettingsScenesTest {
    private SettingsStore store;

    @Before public void openSettings() {
        store = new HostSettingsStore(RuntimeEnvironment.getApplication());
    }

    @Test public void presetUndoKeepsNewHandEditsAndRestoresMissingValues() {
        store.putBoolean("native_auto_reply", true);
        SettingsScenes.Preview applied = SettingsScenes.previewPreset(store, SettingsScenes.Preset.IMMERSIVE);
        assertTrue(applied.changes.contains("隐藏状态栏"));
        assertFalse(store.getBoolean("remove_black_edges", false));
        applied.apply(store);
        assertTrue(store.getBoolean("remove_black_edges", false));
        assertTrue(store.getBoolean("hide_navigation_bar", false));
        assertTrue(SettingsScenes.canUndo(store));
        store.putBoolean("hide_navigation_bar", false);
        SettingsScenes.Preview undo = SettingsScenes.previewUndo(store);
        assertEquals(1, undo.preserved);
        undo.apply(store);
        assertFalse(store.snapshot().containsKey("remove_black_edges"));
        assertEquals(false, store.snapshot().get("hide_navigation_bar"));
        assertTrue(store.getBoolean("native_auto_reply", false));
        assertFalse(SettingsScenes.canUndo(store));
    }

    @Test public void pausePreservesExplicitAndLegacyGestureBindingsUntilResume() {
        store.putString("double_tap_action", "copy_text");
        store.putString("long_press_top_left", "menu");
        store.putBoolean("toolbar_enabled", true);
        store.putBoolean("native_auto_comment", true);
        SettingsScenes.Scope scope = SettingsScenes.Scope.CUSTOM_GESTURES;
        SettingsScenes.previewPauseOrResume(store, scope).apply(store);
        assertTrue(SettingsScenes.isPaused(store, scope));
        assertEquals("none", store.getString("double_tap_action", ""));
        assertEquals("none", store.getString("long_press_top_left", ""));
        assertFalse(store.getBoolean("toolbar_enabled", true));

        SettingsStore reopened = new HostSettingsStore(RuntimeEnvironment.getApplication());
        SettingsScenes.previewPauseOrResume(reopened, scope).apply(reopened);
        assertFalse(SettingsScenes.isPaused(reopened, scope));
        assertEquals("copy_text", reopened.getString("double_tap_action", ""));
        assertEquals("menu", reopened.getString("long_press_top_left", ""));
        assertTrue(reopened.getBoolean("toolbar_enabled", false));
        assertTrue(reopened.getBoolean("native_auto_comment", false));
    }

    @Test public void previewInvalidatesWhenSettingsChangeBeforeConfirmation() {
        SettingsScenes.Preview preview = SettingsScenes.previewPreset(store, SettingsScenes.Preset.DAILY);
        assertTrue(preview.hasChanges());
        store.putBoolean("confirm_refresh", true);
        Map<String, ?> changed = store.snapshot();
        assertThrows(IllegalStateException.class, () -> preview.apply(store));
        assertEquals(changed, store.snapshot());
        assertFalse(SettingsScenes.canUndo(store));
    }
}
