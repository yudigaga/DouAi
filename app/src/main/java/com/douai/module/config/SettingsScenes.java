package com.douai.module.config;

import com.douai.module.feature.FeedGestureToolsHook;
import org.json.JSONArray;
import org.json.JSONException;
import org.json.JSONObject;

import java.util.LinkedHashMap;
import java.util.Map;
import java.util.Objects;

/** Small, reversible edits to selected playback, gesture, and appearance settings. */
public final class SettingsScenes {
    private static final String UNDO = "settings_scene_undo";
    private static final Map<String, Setting> EDITABLE = new LinkedHashMap<>();
    private static final Map<String, Object> PLAYBACK = new LinkedHashMap<>();
    private static final Map<String, Object> GESTURES = new LinkedHashMap<>();
    private static final Map<String, Object> APPEARANCE = new LinkedHashMap<>();

    static {
        add(PLAYBACK, "auto_play", "自动滑动", false);
        add(PLAYBACK, "auto_speed", "自动倍速", false);
        add(PLAYBACK, "author_speed_enabled", "作者独立倍速", false);
        add(PLAYBACK, LocalOptions.MODULE_ONLY_SPEED, "仅模块控制倍速", false);
        add(PLAYBACK, "resume_playback_mode", "断点续播", "off");
        add(PLAYBACK, LocalOptions.LOCK_HIGHEST_VIDEO_QUALITY, "锁定最高画质", false);

        add(GESTURES, "toolbar_enabled", "悬浮条", false);
        add(GESTURES, LocalOptions.INTERCEPT_NATIVE_LONG_PRESS, "拦截系统长按手势", false);
        add(GESTURES, "block_long_press_speed", "拦截原生长按倍速", false);
        add(GESTURES, "disable_double_tap_like", "禁用原生双击点赞", false);
        addGesture("long_press", "长按");
        addGesture("double_tap", "双击");

        add(APPEARANCE, LiquidGlassSettings.STYLE, "界面主题", LiquidGlassSettings.ORIGINAL);
        add(APPEARANCE, "remove_black_edges", "隐藏状态栏", false);
        add(APPEARANCE, "hide_navigation_bar", "隐藏导航栏", false);
        add(APPEARANCE, SidebarSettings.ENABLED, "首页侧边栏", false);
        add(APPEARANCE, "component_hide_enabled", "隐藏首页组件", false);
        add(APPEARANCE, "hide_interface", "隐藏界面组件", false);
        add(APPEARANCE, VideoCropSettings.ENABLED, "隐藏上下黑边", false);
    }

    private SettingsScenes() { }

    public enum Preset {
        DAILY("日常", Map.of("toolbar_enabled", true, "remove_black_edges", false, "hide_navigation_bar", false)),
        IMMERSIVE("沉浸", Map.of("toolbar_enabled", false, "remove_black_edges", true, "hide_navigation_bar", true)),
        LIGHT("轻量", Map.of("toolbar_enabled", false, "auto_play", false, "auto_speed", false,
                LiquidGlassSettings.STYLE, LiquidGlassSettings.ORIGINAL));

        public final String title;
        private final Map<String, Object> values;

        Preset(String title, Map<String, Object> values) {
            this.title = title;
            this.values = values;
        }
    }

    public enum Scope {
        PLAYBACK_ENHANCEMENTS("播放增强", "playback", PLAYBACK),
        CUSTOM_GESTURES("自定义手势", "gestures", GESTURES),
        VISUAL_ENHANCEMENTS("界面增强", "appearance", APPEARANCE);

        public final String title;
        private final String marker;
        private final Map<String, Object> pausedValues;

        Scope(String title, String marker, Map<String, Object> pausedValues) {
            this.title = title;
            this.marker = "settings_scene_pause_" + marker;
            this.pausedValues = pausedValues;
        }
    }

    public static boolean isPaused(SettingsStore store, Scope scope) {
        return !store.getString(scope.marker, "").isEmpty();
    }

    public static boolean canUndo(SettingsStore store) {
        return !store.getString(UNDO, "").isEmpty();
    }

    public static Preview previewPreset(SettingsStore store, Preset preset) {
        return change(store.snapshot(), preset.values, UNDO);
    }

    public static Preview previewUndo(SettingsStore store) {
        return restore(store.snapshot(), UNDO, EDITABLE);
    }

    public static Preview previewPauseOrResume(SettingsStore store, Scope scope) {
        Map<String, ?> before = store.snapshot();
        return before.containsKey(scope.marker)
                ? restore(before, scope.marker, scope.pausedValues)
                : change(before, scope.pausedValues, scope.marker);
    }

    private static Preview change(Map<String, ?> before, Map<String, Object> values, String marker) {
        Map<String, Object> after = new LinkedHashMap<>(before);
        JSONObject undo = new JSONObject();
        StringBuilder diff = new StringBuilder();
        for (Map.Entry<String, Setting> field : EDITABLE.entrySet()) {
            String key = field.getKey();
            if (!values.containsKey(key)) continue;
            Setting setting = field.getValue();
            Object current = before.get(key);
            Object desired = values.get(key);
            if (Objects.equals(setting.effective(current), desired)) continue;
            try {
                undo.put(key, new JSONArray().put(current == null ? JSONObject.NULL : current).put(desired));
            } catch (JSONException failure) {
                throw new IllegalStateException("无法生成设置还原记录", failure);
            }
            after.put(key, desired);
            appendDiff(diff, key, setting, current, desired);
        }
        if (undo.length() > 0) after.put(marker, undo.toString());
        return new Preview(before, after, diff.toString(), 0);
    }

    private static Preview restore(Map<String, ?> before, String marker, Map<String, ?> allowed) {
        Map<String, Object> after = new LinkedHashMap<>(before);
        StringBuilder diff = new StringBuilder();
        int preserved = 0;
        if (before.get(marker) instanceof String && !((String) before.get(marker)).isEmpty()) {
            try {
                JSONObject undo = new JSONObject((String) before.get(marker));
                for (Map.Entry<String, Setting> field : EDITABLE.entrySet()) {
                    String key = field.getKey();
                    if (!allowed.containsKey(key) || !undo.has(key)) continue;
                    JSONArray versions = undo.getJSONArray(key);
                    Object original = readValue(versions, 0, field.getValue());
                    Object applied = readValue(versions, 1, field.getValue());
                    if (!Objects.equals(before.get(key), applied)) {
                        preserved++;
                        continue;
                    }
                    if (original == null) after.remove(key);
                    else after.put(key, original);
                    appendDiff(diff, key, field.getValue(), applied, original);
                }
            } catch (JSONException failure) {
                throw new IllegalStateException("无法读取设置还原记录", failure);
            }
            after.remove(marker);
        }
        return new Preview(before, after, diff.toString(), preserved);
    }

    private static Object readValue(JSONArray versions, int index, Setting setting) throws JSONException {
        Object value = versions.get(index);
        if (value == JSONObject.NULL) return null;
        if (setting.fallback.getClass().isInstance(value)) return value;
        throw new JSONException("Unsupported restore value type");
    }

    private static void add(Map<String, Object> scope, String key, String title, Object pausedValue) {
        EDITABLE.put(key, new Setting(title, pausedValue));
        scope.put(key, pausedValue);
    }

    private static void addGesture(String prefix, String title) {
        add(GESTURES, prefix + "_action", title + "动作", "none");
        add(GESTURES, prefix + "_left", title + "旧版左栏", "none");
        add(GESTURES, prefix + "_center", title + "旧版中栏", "none");
        add(GESTURES, prefix + "_right", title + "旧版右栏", "none");
        for (int i = 0; i < FeedGestureToolsHook.REGION_IDS.length; i++) {
            add(GESTURES, prefix + "_" + FeedGestureToolsHook.REGION_IDS[i],
                    title + " · " + FeedGestureToolsHook.REGION_LABELS[i], "none");
        }
    }

    private static void appendDiff(StringBuilder diff, String key, Setting setting, Object from, Object to) {
        if (diff.length() > 0) diff.append('\n');
        diff.append(setting.title).append("　").append(render(key, setting.effective(from)))
                .append(" → ").append(render(key, setting.effective(to)));
    }

    private static String render(String key, Object value) {
        if (value instanceof Boolean) return Boolean.TRUE.equals(value) ? "开启" : "关闭";
        if (LiquidGlassSettings.STYLE.equals(key)) {
            return LiquidGlassSettings.LIQUID_GLASS.equals(value) ? "液态玻璃" : "原版";
        }
        if ("resume_playback_mode".equals(key)) {
            if ("prompt".equals(value)) return "提示恢复";
            return "auto".equals(value) ? "自动恢复" : "关闭";
        }
        for (int i = 0; i < FeedGestureToolsHook.ACTION_IDS.length; i++) {
            if (FeedGestureToolsHook.ACTION_IDS[i].equals(value)) return FeedGestureToolsHook.ACTION_LABELS[i];
        }
        return "原设置";
    }

    private static final class Setting {
        final String title;
        final Object fallback;

        Setting(String title, Object fallback) {
            this.title = title;
            this.fallback = fallback;
        }

        Object effective(Object value) {
            if (value == null) return fallback;
            if (fallback.getClass().isInstance(value)) return value;
            throw new IllegalStateException("设置格式无法确认，请先在对应页面重新保存");
        }
    }

    public static final class Preview {
        private final Map<String, ?> before, after;
        public final String changes;
        public final int preserved;

        Preview(Map<String, ?> before, Map<String, ?> after, String changes, int preserved) {
            this.before = before;
            this.after = after;
            this.changes = changes;
            this.preserved = preserved;
        }

        public boolean hasChanges() {
            return !before.equals(after);
        }

        public void apply(SettingsStore store) {
            if (!hasChanges()) return;
            if (!before.equals(store.snapshot())) throw new IllegalStateException("设置已发生变化，请重新预览方案");
            store.replaceSnapshot(before, after);
        }
    }
}
