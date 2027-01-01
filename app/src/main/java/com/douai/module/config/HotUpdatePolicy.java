package com.douai.module.config;

import java.util.Collections;
import java.util.LinkedHashSet;
import java.util.Set;
import java.util.regex.Pattern;

/** One atomic preference. The discovery history is device-local and never part of a backup. */
public final class HotUpdatePolicy {
    public static final String KEY = "host_hot_updates";
    public static final String FOLLOW = "follow", SELECTED = "selected", BLOCK = "block";
    public static final String EXCEPT = "except";
    public static final String PATCH = "patch", RESOURCE = "resource", HOME = "home";
    private static final Pattern ID = Pattern.compile("(?:resource:[0-9]{1,10}:[0-9a-f]{32}|patch:[0-9]{1,10}:[0-9a-f]{32}(?::[0-9a-f]{32})?)");
    private static final Pattern SERIES = Pattern.compile("(?:patch_series|resource_series):[0-9]{1,10}:[0-9a-f]{32}");
    private static final Pattern TAB = Pattern.compile("home:[0-9]{1,10}:[0-9a-f]{32}");
    public static final int MAX_SELECTIONS = 512;
    public final String mode;
    public final Set<String> allowed;
    public final Set<String> denied;

    public HotUpdatePolicy(String mode, Set<String> allowed) {
        this(mode, allowed, Collections.emptySet());
    }

    public HotUpdatePolicy(String mode, Set<String> allowed, Set<String> denied) {
        if (!(FOLLOW.equals(mode) || SELECTED.equals(mode) || BLOCK.equals(mode) || EXCEPT.equals(mode))
                || allowed.size() + denied.size() > MAX_SELECTIONS) throw new IllegalArgumentException("热更新策略无效");
        for (String key : allowed) {
            if (!HOME.equals(key) && !PATCH.equals(key) && !RESOURCE.equals(key) && !isItem(key) && !isSeries(key))
                throw new IllegalArgumentException("热更新选择无效");
        }
        for (String key : denied)
            if (allowed.contains(key) || !(isItem(key) || isSeries(key) || isTab(key)))
                throw new IllegalArgumentException("热更新屏蔽项无效");
        this.mode = mode;
        this.allowed = Collections.unmodifiableSet(new LinkedHashSet<>(allowed));
        this.denied = Collections.unmodifiableSet(new LinkedHashSet<>(denied));
    }

    public static boolean isItem(String key) {
        return key != null && ID.matcher(key).matches();
    }

    public static boolean unverifiedPatch(String id) {
        return id != null && id.startsWith("patch:") && id.lastIndexOf(':') == id.indexOf(':', "patch:".length());
    }

    public boolean deniedByPatchVersion(String id) {
        if (id == null || !id.startsWith("patch:") || unverifiedPatch(id)) return false;
        // Older rules identify a version without identifying the file. Preserve refusals only.
        return denied.contains(id.substring(0, id.lastIndexOf(':')));
    }

    public static boolean isSeries(String key) { return key != null && SERIES.matcher(key).matches(); }
    public static boolean isTab(String key) { return key != null && TAB.matcher(key).matches(); }

    public boolean accepts(String kind, String id) {
        return accepts(kind, id, null);
    }

    public boolean accepts(String kind, String id, String series) {
        if (FOLLOW.equals(mode)) return true;
        if (BLOCK.equals(mode)) return false;
        if (id != null && id.startsWith(kind + ":")) {
            if (denied.contains(id)) return false;
            if (allowed.contains(id)) return true;
            if (deniedByPatchVersion(id)) return false;
        }
        if (series != null && series.startsWith(kind + "_series:")) {
            if (denied.contains(series)) return false;
            if (allowed.contains(series)) return true;
        }
        return EXCEPT.equals(mode) || allowed.contains(kind);
    }

    public boolean showTab(String id) {
        // Stopping a sync does not revoke the channels already on the device.
        return FOLLOW.equals(mode) || BLOCK.equals(mode) || !denied.contains(id);
    }

    public String encode() {
        StringBuilder text = new StringBuilder(mode);
        for (String key : allowed) text.append('\n').append(key);
        for (String key : denied) text.append("\n!").append(key);
        return text.toString();
    }

    public static HotUpdatePolicy parse(String text) {
        if (text == null || text.length() > MAX_SELECTIONS * 84 + 16) throw new IllegalArgumentException("热更新策略无效");
        String[] lines = text.split("\n", MAX_SELECTIONS + 2);
        Set<String> ids = new LinkedHashSet<>(), denied = new LinkedHashSet<>();
        for (int i = 1; i < lines.length; i++) {
            String key = lines[i];
            if (!(key.startsWith("!") ? denied.add(key.substring(1)) : ids.add(key)))
                throw new IllegalArgumentException("热更新选择重复");
        }
        return new HotUpdatePolicy(lines[0], ids, denied);
    }

    public static HotUpdatePolicy read(String text) {
        try { return parse(text); }
        catch (IllegalArgumentException invalid) { return new HotUpdatePolicy(FOLLOW, Collections.emptySet()); }
    }
}
