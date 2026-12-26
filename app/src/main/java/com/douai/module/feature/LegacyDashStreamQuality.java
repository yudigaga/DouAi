package com.douai.module.feature;

import com.douai.module.diagnostics.DouAiLog;

import java.lang.reflect.Field;
import java.lang.reflect.Method;
import java.lang.reflect.Modifier;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.function.BiConsumer;
import java.util.function.BooleanSupplier;

import io.github.libxposed.api.XposedInterface;

/** Selects a verified original resolution in the legacy DASH selector. */
final class LegacyDashStreamQuality {
    private final Method fallback, sourceId, encrypted, copyright, vr, resolveTier;
    private final List<Method> manifestCandidates;
    private final Class<?> candidateType;
    private final Field tier, width, height, fileId, resolvedTier, resolvedFileId;
    private final ThreadLocal<Selection> selection = new ThreadLocal<>();

    LegacyDashStreamQuality(ClassLoader loader, boolean host417) throws ReflectiveOperationException {
        Class<?> model = type(loader, "com.ss.android.ugc.playerkit.simapicommon.model.SimVideoUrlModel");
        Class<?> dash = type(loader, host417 ? "X.0HHM" : "X.1TzX");
        Class<?> first = type(loader, host417 ? "X.0HGq" : "X.1U0A");
        Class<?> second = type(loader, host417 ? "X.0HGp" : "X.1U0B");
        Class<?> result = type(loader, host417 ? "X.0HIs" : "X.1TzP");
        Class<?> resolution = type(loader, host417 ? "X.0HO8" : "X.1j4a");
        candidateType = type(loader, host417 ? "X.0HGr" : "X.1TzV");
        if (!dash.isInterface() || !dash.isAssignableFrom(first) || !dash.isAssignableFrom(second)
                || !resolution.isEnum()) throw new NoSuchMethodException("Legacy DASH selection hierarchy changed");
        fallback = method(type(loader, host417 ? "X.0HKo" : "X.1TzL"), "LJI", result, true, model, dash, boolean.class);
        sourceId = method(model, host417 ? "LJJJJLL" : "LJJJJZ", String.class, false);
        encrypted = method(model, host417 ? "LJJLI" : "LJJLIIIJ", boolean.class, false);
        copyright = method(model, host417 ? "LJJL" : "LJJLIIIIJ", boolean.class, false);
        vr = method(model, host417 ? "LJJLIIIJLLLLLLLZ" : "LJJLIL", boolean.class, false);
        manifestCandidates = List.of(method(first, "LIZLLL", List.class, false, model),
                method(second, "LIZLLL", List.class, false, model));
        resolveTier = method(dash, host417 ? "LIZIZ" : "LIZJ", result, false, resolution);
        tier = field(candidateType, "LIZ", resolution);
        width = field(candidateType, "LJIIL", int.class);
        height = field(candidateType, "LJIILIIL", int.class);
        fileId = field(candidateType, "LJFF", String.class);
        resolvedTier = field(result, "LJ", resolution);
        resolvedFileId = field(result, "LJIIIZ", String.class);
    }

    void install(XposedInterface framework, BehaviorHookGroup group, BooleanSupplier enabled,
                 BiConsumer<String, Object> onConfirmedPlan) {
        group.add(framework, fallback, chain -> {
            Selection previous = selection.get();
            Object model = chain.getArg(0), dash = chain.getArg(1);
            Selection current = enabled.getAsBoolean() && dash != null && ordinary(model)
                    ? new Selection(model, dash) : null;
            if (current == null) selection.remove();
            else selection.set(current);
            Object result;
            try {
                result = chain.proceed();
            } finally {
                if (previous == null) selection.remove();
                else selection.set(previous);
            }
            if (current != null && current.chosen != null && result != null && enabled.getAsBoolean()) {
                confirm(current, result, onConfirmedPlan);
            }
            return result;
        });
        for (Method candidates : manifestCandidates) {
            group.add(framework, candidates, chain -> {
                Selection current = selection.get();
                Object original = chain.proceed();
                if (current == null || current.handled || current.dash != chain.getThisObject()
                        || current.model != chain.getArg(0) || !enabled.getAsBoolean()
                        || !(original instanceof List<?> tracks)) return original;
                // Leave the full manifest available for subsequent native metadata lookups.
                current.handled = true;
                Object best = highest(current.dash, tracks);
                if (best == null || !enabled.getAsBoolean()) return original;
                current.chosen = best;
                return List.of(best);
            });
        }
    }

    private void confirm(Selection current, Object result, BiConsumer<String, Object> onConfirmedPlan) {
        try {
            String key = (String) fileId.get(current.chosen);
            if (key == null || key.trim().isEmpty() || !key.equals(resolvedFileId.get(result))
                    || tier.get(current.chosen) != resolvedTier.get(result)) return;
            String source = (String) sourceId.invoke(current.model);
            if (source != null && !source.trim().isEmpty()) onConfirmedPlan.accept(source, result);
        } catch (ReflectiveOperationException | RuntimeException | LinkageError unavailable) {
            // The native result remains authoritative when plan identity cannot be confirmed.
        }
    }

    private boolean ordinary(Object model) {
        if (model == null) return false;
        try {
            return Boolean.FALSE.equals(encrypted.invoke(model)) && Boolean.FALSE.equals(copyright.invoke(model))
                    && Boolean.FALSE.equals(vr.invoke(model));
        } catch (ReflectiveOperationException | RuntimeException | LinkageError unavailable) {
            return false;
        }
    }

    private Object highest(Object dash, List<?> tracks) {
        try {
            Map<String, Integer> occurrences = new HashMap<>();
            for (Object track : tracks) {
                if (!candidateType.isInstance(track)) return null;
                String key = (String) fileId.get(track);
                if (key != null && !key.trim().isEmpty()) occurrences.merge(key, 1, Integer::sum);
            }
            Object best = null;
            int bestEdge = 0;
            long bestArea = 0;
            for (Object track : tracks) {
                String key = (String) fileId.get(track);
                Object level = tier.get(track);
                int w = width.getInt(track), h = height.getInt(track);
                int edge = Math.min(w, h);
                if (occurrences.getOrDefault(key, 0) != 1 || level == null || edge <= 0) continue;
                long area = (long) w * h;
                if (edge < bestEdge || edge == bestEdge && area <= bestArea) continue;
                Object resolved = resolveTier.invoke(dash, level);
                if (resolved == null || resolvedTier.get(resolved) != level || !key.equals(resolvedFileId.get(resolved))) continue;
                best = track;
                bestEdge = edge;
                bestArea = area;
            }
            if (best != null) {
                DouAiLog.event("video_quality", "stream_selection", "legacy_dash_highest_requested",
                        "tier=" + bestEdge + ";fps=unknown;candidate_count=" + tracks.size());
            }
            return best;
        } catch (ReflectiveOperationException | RuntimeException | LinkageError unavailable) {
            return null;
        }
    }

    private static Class<?> type(ClassLoader loader, String name) throws ClassNotFoundException {
        return Class.forName(name, false, loader);
    }

    private static Method method(Class<?> owner, String name, Class<?> result, boolean isStatic,
                                 Class<?>... args) throws NoSuchMethodException {
        Method method = owner.getDeclaredMethod(name, args);
        if (method.getReturnType() != result || Modifier.isStatic(method.getModifiers()) != isStatic) {
            throw new NoSuchMethodException(owner.getName() + "." + name);
        }
        method.setAccessible(true);
        return method;
    }

    private static Field field(Class<?> owner, String name, Class<?> value) throws NoSuchFieldException {
        Field field = owner.getDeclaredField(name);
        if (field.getType() != value || Modifier.isStatic(field.getModifiers())) {
            throw new NoSuchFieldException(owner.getName() + "." + name);
        }
        field.setAccessible(true);
        return field;
    }

    private static final class Selection {
        final Object model, dash;
        boolean handled;
        Object chosen;

        Selection(Object model, Object dash) {
            this.model = model;
            this.dash = dash;
        }
    }
}
