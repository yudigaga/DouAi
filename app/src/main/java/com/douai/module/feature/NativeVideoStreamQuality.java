package com.douai.module.feature;

import android.util.Pair;

import com.douai.module.diagnostics.DouAiLog;

import io.github.libxposed.api.XposedInterface;

import java.lang.ref.WeakReference;
import java.lang.reflect.Constructor;
import java.lang.reflect.Field;
import java.lang.reflect.Method;
import java.lang.reflect.Modifier;
import java.util.ArrayList;
import java.util.Comparator;
import java.util.HashMap;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.function.BooleanSupplier;

/** Douyin ordinary-video selection after the host has filtered its candidates. */
final class NativeVideoStreamQuality {
    record Track(Object nativeTrack, int resolution, long fps, int hdr, int bitrate) { }

    private static final Comparator<Track> QUALITY = Comparator.comparingInt(Track::resolution)
            .thenComparingLong(Track::fps).thenComparingInt(Track::hdr).thenComparingInt(Track::bitrate);

    static Track highest(Track stock, List<Track> candidates) {
        if (stock == null) return null;
        Track best = stock;
        for (Track candidate : candidates) {
            if (QUALITY.compare(candidate, best) > 0) best = candidate;
        }
        return best;
    }

    private final Method chooseStream, commitStream, prepareDash;
    private final Method sourceId, encrypted, copyrightVideo, vr;
    private final Method resolution, fps, hdr, bitrate, urlKey, urls, playAddress, addressKey;
    private final Method dashMapping, dashAudio;
    private final Field selectedTrack, audioTrack, addressOverride, selectionKind;
    private final Field mediaSelection, dashTrack, dashQuality;
    private final Constructor<?> resultConstructor;
    private final List<Field> resultFields;
    private final Class<?> bitrateType;
    private final LegacyDashStreamQuality legacyDash;
    private final ThreadLocal<Selection> selection = new ThreadLocal<>();
    private final Map<String, WeakReference<Object>> dashLocks = new LinkedHashMap<>();

    NativeVideoStreamQuality(ClassLoader loader, boolean host417) throws ReflectiveOperationException {
        Class<?> model = type(loader, "com.ss.android.ugc.playerkit.simapicommon.model.SimVideoUrlModel");
        Class<?> urlModel = type(loader, "com.ss.android.ugc.playerkit.simapicommon.model.SimUrlModel");
        Class<?> audio = type(loader, "com.ss.android.ugc.playerkit.simapicommon.model.SimAudioBitrate");
        Class<?> selector = type(loader, host417 ? "X.0HKo" : "X.1TzL");
        Class<?> selected = type(loader, host417 ? "X.0HKu" : "X.1TzO");
        Class<?> stream = type(loader, host417 ? "X.0HLK" : "X.1TyF");
        Class<?> resultBase = type(loader, host417 ? "X.0HKy" : "X.1TyE");
        bitrateType = type(loader, host417 ? "X.0HKt" : "X.1TyR");
        Class<?> dash = type(loader, host417 ? "X.0HHM" : "X.1TzX");
        Class<?> dashResult = type(loader, host417 ? "X.0HIs" : "X.1TzP");
        Class<?> media = type(loader, host417 ? "X.0HGH" : "X.1U1j");
        Class<?> engine = type(loader, host417 ? "X.0HFf" : "X.1U3J");
        if (selected.getSuperclass() != resultBase || !stream.isInterface()
                || !stream.isAssignableFrom(bitrateType) || !dash.isInterface()) {
            throw new NoSuchMethodException("Native video selection hierarchy changed");
        }
        chooseStream = method(selector, "LJFF", selected, false, int.class, dash,
                type(loader, host417 ? "X.0HNh" : "X.1UA0"), model, boolean.class, boolean.class);
        commitStream = method(selector, "LJIIIIZZ", void.class, true, model, selected, List.class, boolean.class);
        prepareDash = method(engine, host417 ? "LJJJJL" : "LJJJJJL", void.class, false, media, String.class, Map.class);
        sourceId = method(model, host417 ? "LJJJJLL" : "LJJJJZ", String.class, false);
        encrypted = method(model, host417 ? "LJJLI" : "LJJLIIIJ", boolean.class, false);
        copyrightVideo = method(model, host417 ? "LJJL" : "LJJLIIIIJ", boolean.class, false);
        vr = method(model, host417 ? "LJJLIIIJLLLLLLLZ" : "LJJLIL", boolean.class, false);
        resolution = method(type(loader, host417 ? "X.0HLx" : "X.1TyA"), "LJI", int.class, true, stream);
        fps = method(stream, "getFps", long.class, false);
        hdr = method(stream, "LJI", int.class, false);
        bitrate = method(stream, "getBitRate", int.class, false);
        urlKey = method(stream, "getUrlKey", String.class, false);
        urls = method(stream, "LJFF", List.class, false);
        playAddress = method(bitrateType, "LJIIJJI", urlModel, false);
        addressKey = method(urlModel, "LJIIIIZZ", String.class, false);
        dashMapping = method(dash, host417 ? "LIZJ" : "LIZIZ", Pair.class, false, bitrateType);
        dashAudio = method(type(loader, host417 ? "X.0HHK" : "X.1TyT"), "LIZIZ", audio, true, dash, bitrateType, model);
        selectedTrack = field(resultBase, "a", stream);
        audioTrack = field(selected, "C", audio);
        addressOverride = field(selected, "F", String.class);
        selectionKind = field(selected, "E", int.class);
        mediaSelection = field(media, "LIZJ", dashResult);
        dashTrack = field(dashResult, "LIZ", bitrateType);
        dashQuality = field(dashResult, "LJIIIIZZ", String.class);
        resultConstructor = selected.getConstructor();
        resultFields = new ArrayList<>();
        for (Class<?> owner : new Class<?>[]{selected, resultBase}) {
            for (Field member : owner.getDeclaredFields()) {
                if ((member.getModifiers() & (Modifier.FINAL | Modifier.STATIC)) != 0) continue;
                member.setAccessible(true);
                resultFields.add(member);
            }
        }
        legacyDash = new LegacyDashStreamQuality(loader, host417);
    }

    void install(XposedInterface framework, BehaviorHookGroup group, BooleanSupplier enabled) {
        group.add(framework, chooseStream, chain -> {
            Selection previous = selection.get();
            Selection current = enabled.getAsBoolean()
                    ? capture(chain.getArg(3), chain.getArg(1), Boolean.TRUE.equals(chain.getArg(5))) : null;
            if (current == null && previous == null) return chain.proceed();
            selection.set(current);
            try {
                Object stock = chain.proceed();
                if (current == null || stock != current.stock) return stock;
                if (current.replacement != null) {
                    try {
                        selectionKind.setInt(current.replacement, selectionKind.getInt(stock));
                    } catch (IllegalAccessException invalid) {
                        return stock;
                    }
                }
                if (current.dash != null && current.best != null && enabled.getAsBoolean()) {
                    remember(current.id, current.best.nativeTrack());
                }
                return current.replacement == null ? stock : current.replacement;
            } finally {
                if (previous == null) selection.remove();
                else selection.set(previous);
            }
        });
        group.add(framework, commitStream, chain -> {
            Selection current = selection.get();
            if (current == null || current.model != chain.getArg(0) || !enabled.getAsBoolean()) return chain.proceed();
            replace(current, chain.getArg(1), chain.getArg(2));
            if (current.replacement == null) return chain.proceed();
            return chain.proceed(new Object[]{chain.getArg(0), current.replacement, chain.getArg(2), chain.getArg(3)});
        });
        group.add(framework, prepareDash, chain -> {
            if (enabled.getAsBoolean()) {
                Map<?, ?> headers = lockedHeaders(chain.getArg(0), chain.getArg(2));
                if (headers != null) return chain.proceed(new Object[]{chain.getArg(0), chain.getArg(1), headers});
            }
            return chain.proceed();
        });
        legacyDash.install(framework, group, enabled, this::remember);
    }

    private Selection capture(Object model, Object dash, boolean dashPlayback) {
        if (model == null || dashPlayback && dash == null) return null;
        try {
            if ((boolean) encrypted.invoke(model) || (boolean) copyrightVideo.invoke(model) || (boolean) vr.invoke(model)) return null;
            String id = (String) sourceId.invoke(model);
            return id == null || id.isEmpty() ? null : new Selection(model, id, dashPlayback ? dash : null);
        } catch (ReflectiveOperationException | RuntimeException | LinkageError unavailable) {
            return null;
        }
    }

    private void replace(Selection current, Object stock, Object available) {
        if (stock == null || !(available instanceof List<?> candidates)) return;
        try {
            Object nativeStock = selectedTrack.get(stock);
            if (!bitrateType.isInstance(nativeStock)) return;
            Object stockKey = urlKey.invoke(nativeStock);
            if (!(stockKey instanceof String) || ((String) stockKey).isEmpty()) return;
            Object originalAudio = audioTrack.get(stock);
            Map<String, Object> byKey = new LinkedHashMap<>();
            for (Object candidate : candidates) {
                if (!bitrateType.isInstance(candidate)) continue;
                String key = (String) urlKey.invoke(candidate);
                if (key == null || key.isEmpty()) continue;
                if (byKey.containsKey(key) && byKey.get(key) != candidate) byKey.put(key, null);
                else byKey.put(key, candidate);
            }
            if (byKey.get(stockKey) == null) return;
            List<Track> eligible = new ArrayList<>(candidates.size());
            Track original = null;
            for (Map.Entry<String, Object> candidateEntry : byKey.entrySet()) {
                Object candidate = candidateEntry.getValue();
                if (candidate == null) continue;
                if (current.dash == null) {
                    if (!(urls.invoke(candidate) instanceof List<?> addresses) || addresses.isEmpty()) continue;
                } else {
                    Object mapped = dashMapping.invoke(current.dash, candidate);
                    if (!(mapped instanceof Pair<?, ?> pair) || pair.first == null
                            || !(pair.second instanceof String quality) || quality.isEmpty()) continue;
                    if (originalAudio != null && dashAudio.invoke(null, current.dash, candidate, current.model) != originalAudio) continue;
                }
                Track track = readTrack(candidate);
                if (track.resolution() <= 0) continue;
                eligible.add(track);
                if (candidateEntry.getKey().equals(stockKey)) original = track;
            }
            if (original == null) return;
            Track best = highest(original, eligible);
            Object replacement = null;
            if (best != original) {
                replacement = resultConstructor.newInstance();
                for (Field member : resultFields) member.set(replacement, member.get(stock));
                selectedTrack.set(replacement, best.nativeTrack());
                Object address = playAddress.invoke(best.nativeTrack());
                addressOverride.set(replacement, address == null ? null : addressKey.invoke(address));
            }
            current.stock = stock;
            current.best = best;
            current.replacement = replacement;
            DouAiLog.event("video_quality", "stream_selection", best == original ? "highest_already_selected" : "highest_requested",
                    "tier=" + best.resolution() + ";fps=" + best.fps() + ";hdr=" + best.hdr()
                            + ";candidate_count=" + eligible.size() + ";dash=" + (current.dash != null));
        } catch (ReflectiveOperationException | RuntimeException | LinkageError unavailable) {
            // Retain the host's complete selection if any component of the native contract fails.
        }
    }

    private Track readTrack(Object track) throws ReflectiveOperationException {
        return new Track(track, (int) resolution.invoke(null, track), (long) fps.invoke(track),
                (int) hdr.invoke(track), (int) bitrate.invoke(track));
    }

    private synchronized void remember(String id, Object trackOrPlan) {
        dashLocks.remove(id);
        if (dashLocks.size() >= 64) dashLocks.remove(dashLocks.keySet().iterator().next());
        dashLocks.put(id, new WeakReference<>(trackOrPlan));
    }

    synchronized void clear() { dashLocks.clear(); }

    private Map<?, ?> lockedHeaders(Object media, Object value) {
        if (media == null || !(value instanceof Map<?, ?> headers)
                || !(headers.get("group_id") instanceof String id) || Boolean.TRUE.equals(headers.get("header_manual_resolution"))) return null;
        try {
            Object result = mediaSelection.get(media);
            if (result == null || !(dashQuality.get(result) instanceof String quality) || quality.isEmpty()) return null;
            Object track = dashTrack.get(result);
            synchronized (this) {
                WeakReference<Object> reference = dashLocks.get(id);
                Object expected = reference == null ? null : reference.get();
                if (expected == null || (expected != track && expected != result)) return null;
            }
            Map<Object, Object> copy = new HashMap<>(headers);
            copy.put("header_manual_resolution", Boolean.TRUE);
            DouAiLog.event("video_quality", "stream_prepare", "dash_lock_requested",
                    "matched_source=true;matched_track=true;physical_playback=unverified");
            return copy;
        } catch (ReflectiveOperationException | RuntimeException | LinkageError unavailable) {
            return null;
        }
    }

    private static Class<?> type(ClassLoader loader, String name) throws ClassNotFoundException {
        return Class.forName(name, false, loader);
    }

    private static Method method(Class<?> owner, String name, Class<?> result, boolean isStatic,
                                 Class<?>... arguments) throws NoSuchMethodException {
        Method method = owner.getDeclaredMethod(name, arguments);
        if (method.getReturnType() != result || Modifier.isStatic(method.getModifiers()) != isStatic) {
            throw new NoSuchMethodException(owner.getName() + "." + name);
        }
        method.setAccessible(true);
        return method;
    }

    private static Field field(Class<?> owner, String name, Class<?> type) throws NoSuchFieldException {
        Field field = owner.getDeclaredField(name);
        if (field.getType() != type || Modifier.isStatic(field.getModifiers())) {
            throw new NoSuchFieldException(owner.getName() + "." + name);
        }
        field.setAccessible(true);
        return field;
    }

    private static final class Selection {
        final Object model, dash;
        final String id;
        Object stock, replacement;
        Track best;

        Selection(Object model, String id, Object dash) {
            this.model = model;
            this.id = id;
            this.dash = dash;
        }
    }
}
