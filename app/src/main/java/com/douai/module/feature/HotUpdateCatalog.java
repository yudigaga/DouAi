package com.douai.module.feature;

import android.content.Context;
import android.content.SharedPreferences;

import com.douai.module.config.HotUpdatePolicy;
import com.douai.module.scan.HostAdaptation.Profile;
import com.douai.module.diagnostics.DouAiLog;

import java.nio.charset.StandardCharsets;
import java.security.MessageDigest;
import java.security.NoSuchAlgorithmException;
import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Locale;
import java.util.concurrent.ScheduledFuture;
import java.util.concurrent.ScheduledThreadPoolExecutor;
import java.util.concurrent.TimeUnit;
import java.util.regex.Pattern;

import org.json.JSONArray;
import org.json.JSONException;

/** Bounded, device-local display history. Only the user's policy determines admission. */
final class HotUpdateCatalog {
    static final int LIMIT = 4096;
    private static final String FILE = "douai_update_catalog";
    private static final Pattern LABEL = Pattern.compile("[\\p{L}\\p{N}_. ()（）【】、，。-]{1,96}");
    private static final Pattern STORED = Pattern.compile("[\\p{L}\\p{N}_. ()（）【】、，。#·-]{1,150}");
    private static final Pattern SECRET = Pattern.compile("(?i).*?(?:token|cookie|password|bearer|secret|api[._ -]?key|[a-z0-9]{32,}).*");
    private static final ScheduledThreadPoolExecutor WRITER = writer();

    private static ScheduledThreadPoolExecutor writer() {
        ScheduledThreadPoolExecutor service = new ScheduledThreadPoolExecutor(1, task -> {
            Thread thread = new Thread(task, "DouAi-UpdateHistory");
            thread.setDaemon(true);
            return thread;
        });
        service.setKeepAliveTime(15, TimeUnit.SECONDS);
        service.allowCoreThreadTimeOut(true);
        service.setRemoveOnCancelPolicy(true);
        return service;
    }

    private final Context app;
    private final String host;
    private final LinkedHashMap<String, HotUpdateItem> recent = new LinkedHashMap<>(16, .75f, true);
    private ScheduledFuture<?> pending;
    private boolean loaded, closed, storageFailed, writing;

    HotUpdateCatalog(Context context, Profile profile) {
        app = context.getApplicationContext() == null ? context : context.getApplicationContext();
        host = Long.toString(profile.versionCode);
    }

    private static String safeLabel(String value, String fallback) {
        if (value == null || value.length() > 96) return fallback;
        String trimmed = value.trim();
        return LABEL.matcher(trimmed).matches() && !SECRET.matcher(trimmed).matches() ? trimmed : fallback;
    }

    private String key(String kind, String source, String name, long version) {
        // The access key participates in identity but is never stored.
        try {
            MessageDigest digest = MessageDigest.getInstance("SHA-256");
            String material = source.length() + ":" + source + name.length() + ":" + name + ":" + version;
            byte[] bytes = digest.digest(material.getBytes(StandardCharsets.UTF_8));
            StringBuilder id = new StringBuilder(kind).append(':').append(host).append(':');
            for (int i = 0; i < 16; i++) {
                id.append(Character.forDigit(bytes[i] >>> 4 & 15, 16)).append(Character.forDigit(bytes[i] & 15, 16));
            }
            return id.toString();
        } catch (NoSuchAlgorithmException unavailable) {
            throw new IllegalStateException(unavailable);
        }
    }

    boolean patch(HotUpdatePolicy policy, String appVersion, int patch, int version, String title, String checksum) {
        if (appVersion == null || appVersion.isEmpty() || patch <= 0 || version < 0)
            return policy.accepts(HotUpdatePolicy.PATCH, null);
        String versionId = key(HotUpdatePolicy.PATCH, appVersion, Integer.toString(patch), version);
        String series = key("patch_series", appVersion, Integer.toString(patch), -1);
        if (checksum == null || checksum.trim().isEmpty())
            return policy.accepts(HotUpdatePolicy.PATCH, null, series);
        String file = key("patch", versionId, checksum.trim().toLowerCase(Locale.ROOT), version);
        String id = versionId + file.substring(file.lastIndexOf(':'));
        boolean allow = policy.accepts(HotUpdatePolicy.PATCH, id, series);
        observe(id, series, safeLabel(title, "补丁") + " #" + patch + " · v" + version
                + " · " + id.substring(id.length() - 8), allow, "", 0);
        return allow;
    }

    boolean resource(HotUpdatePolicy policy, String accessKey, String channel, long version, long local, String reason) {
        if (accessKey == null || accessKey.isEmpty() || channel == null || channel.isEmpty())
            return policy.accepts(HotUpdatePolicy.RESOURCE, null);
        String series = key("resource_series", accessKey, channel, -1);
        if (version <= 0) return policy.accepts(HotUpdatePolicy.RESOURCE, null, series);
        String id = key(HotUpdatePolicy.RESOURCE, accessKey, channel, version);
        boolean allow = policy.accepts(HotUpdatePolicy.RESOURCE, id, series);
        String label = safeLabel(channel, "资源") + " · v" + version + " · " + id.substring(id.length() - 6);
        observe(id, series, label, allow, reason, Math.max(0, local));
        return allow;
    }

    boolean home(HotUpdatePolicy policy, String tabId, String tabTitle) {
        if (tabId == null || tabId.isEmpty()) return true;
        String id = key(HotUpdatePolicy.HOME, "top", tabId, 0);
        boolean visible = policy.showTab(id);
        observe(id, "", safeLabel(tabTitle, "首页栏目") + " · " + safeLabel(tabId, "未命名"), visible, "", 0);
        return visible;
    }

    private synchronized void observe(String id, String series, String label, boolean allow, String reason, long local) {
        if (closed) return;
        long now = System.currentTimeMillis();
        HotUpdateItem current = recent.get(id);
        if (current != null && now >= current.seen() && now - current.seen() < 60000
                && current.label().equals(label) && current.allowed() == allow && current.reason().equals(reason)
                && current.local() == local && current.series().equals(series)) return;
        put(new HotUpdateItem(id, series, label, now, allow, reason, local));
        if (pending == null) pending = WRITER.schedule(this::save, 1500, TimeUnit.MILLISECONDS);
    }

    private void put(HotUpdateItem item) {
        recent.put(item.id(), item);
        if (recent.size() <= LIMIT) return;
        // A large resource check must not displace all patch and home entries.
        String oldest = recent.keySet().iterator().next();
        if (item.id().startsWith("resource:")) {
            for (String id : recent.keySet()) {
                if (id.startsWith("resource:")) { oldest = id; break; }
            }
        }
        recent.remove(oldest);
    }

    List<HotUpdateItem> entries() {
        load();
        ArrayList<HotUpdateItem> items;
        synchronized (this) { items = new ArrayList<>(recent.values()); }
        java.util.Collections.reverse(items);
        return items;
    }

    Map<String, String> items() {
        LinkedHashMap<String, String> result = new LinkedHashMap<>();
        for (HotUpdateItem item : entries()) result.put(item.id(), item.label());
        return result;
    }

    private SharedPreferences store() { return app.getSharedPreferences(FILE, Context.MODE_PRIVATE); }

    static void readAsync(Runnable action) { WRITER.execute(action); }

    private void load() {
        synchronized (this) { if (loaded) return; }
        List<HotUpdateItem> stored = new ArrayList<>();
        try {
            JSONArray rows = new JSONArray(store().getString("items", "[]"));
            for (int i = Math.max(0, rows.length() - LIMIT); i < rows.length(); i++) {
                JSONArray row = rows.optJSONArray(i);
                if (row == null || row.length() != 2 && row.length() != 7) continue;
                String id = row.optString(0, "");
                String label = row.optString(1, "");
                String series = row.optString(2, "");
                if (!(HotUpdatePolicy.isItem(id) || HotUpdatePolicy.isTab(id)) || !id.contains(":" + host + ":")
                        || !STORED.matcher(label).matches() || SECRET.matcher(label).matches()) continue;
                if (!series.isEmpty() && (!HotUpdatePolicy.isSeries(series)
                        || !series.startsWith(id.substring(0, id.indexOf(':')) + "_series:" + host + ":"))) continue;
                String reason = row.optString(5, "");
                if (!HotUpdateItem.REASONS.contains(reason)) continue;
                stored.add(new HotUpdateItem(id, series, label, row.optLong(3, 0), row.optBoolean(4, false),
                        reason, row.optLong(6, 0)));
            }
        } catch (JSONException | RuntimeException problem) {
            reportStorageFailure();
        }
        synchronized (this) {
            if (loaded) return;
            loaded = true;
            // Keep all observations received while the history was being read.
            List<HotUpdateItem> current = new ArrayList<>(recent.values());
            recent.clear();
            for (HotUpdateItem item : stored) put(item);
            for (HotUpdateItem item : current) put(item);
        }
    }

    private void save() {
        load();
        List<HotUpdateItem> snapshot;
        synchronized (this) {
            if (pending == null && !writing) return;
            writing = true;
            pending = null;
            snapshot = new ArrayList<>(recent.values());
        }
        try {
            JSONArray rows = new JSONArray();
            for (HotUpdateItem item : snapshot)
                rows.put(new JSONArray().put(item.id()).put(item.label()).put(item.series()).put(item.seen())
                        .put(item.allowed()).put(item.reason()).put(item.local()));
            String encoded = rows.toString();
            synchronized (this) {
                if (!closed) store().edit().putString("items", encoded).apply();
            }
        } catch (RuntimeException problem) {
            reportStorageFailure();
        } finally {
            synchronized (this) { writing = false; }
        }
    }

    private synchronized void reportStorageFailure() {
        if (storageFailed) return;
        storageFailed = true;
        DouAiLog.event("hot_update", "adapter_state", "history_unavailable", "policy_unchanged=true");
    }

    synchronized void close() {
        if (closed) return;
        if (pending != null) pending.cancel(false);
        if (pending != null || writing) save();
        closed = true;
    }
}
