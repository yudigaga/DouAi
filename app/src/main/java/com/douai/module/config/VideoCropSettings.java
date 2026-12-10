package com.douai.module.config;

public record VideoCropSettings(boolean enabled, Mode portraitMode, Mode landscapeMode) {
    public static final String ENABLED = "hide_video_black_edges";
    public static final String PORTRAIT_MODE = "video_crop_portrait_mode";
    public static final String LANDSCAPE_MODE = "video_crop_landscape_mode";

    public enum Mode {
        OFF("off"), AUTO("auto"), CROP_10("10"), CROP_12_5("12.5");

        public final String id;

        Mode(String id) { this.id = id; }

        public static Mode read(String id) {
            if (OFF.id.equals(id)) return OFF;
            if (CROP_10.id.equals(id)) return CROP_10;
            if (CROP_12_5.id.equals(id)) return CROP_12_5;
            return AUTO;
        }
    }

    public static VideoCropSettings defaults(boolean enabled) {
        return new VideoCropSettings(enabled, Mode.AUTO, Mode.AUTO);
    }

    public static VideoCropSettings read(LocalOptions options) {
        if (options == null) return defaults(false);
        return new VideoCropSettings(options.enabled(ENABLED), Mode.read(options.text(PORTRAIT_MODE, Mode.AUTO.id)),
                Mode.read(options.text(LANDSCAPE_MODE, Mode.AUTO.id)));
    }

    public boolean active() {
        return enabled && (portraitMode != Mode.OFF || landscapeMode != Mode.OFF);
    }

    public Mode modeFor(int videoWidth, int videoHeight) {
        if (!enabled || videoWidth <= 0 || videoHeight <= 0) return Mode.OFF;
        return videoWidth > videoHeight ? landscapeMode : portraitMode;
    }

    static boolean isModeKey(String key) {
        return PORTRAIT_MODE.equals(key) || LANDSCAPE_MODE.equals(key);
    }

    static boolean isModeId(Object id) {
        return Mode.OFF.id.equals(id) || Mode.AUTO.id.equals(id) || Mode.CROP_10.id.equals(id) || Mode.CROP_12_5.id.equals(id);
    }
}
