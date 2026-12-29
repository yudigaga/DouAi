package com.douai.module.feature;

import java.lang.reflect.Method;
import java.lang.reflect.Modifier;
import java.util.List;

/** Reads only the translation state belonging to the rendered row of this comment. */
final class DisplayedCommentTranslation {
    private DisplayedCommentTranslation() { }

    static String read(Object item, Object comment, boolean kmp, boolean host417) {
        // Both builds use the same row fields. The native setter owners and enum types differ.
        if (comment == null || HostTargets.read(item, kmp ? "o" : "a") != comment) return "";
        if (kmp && (!Boolean.FALSE.equals(HostTargets.read(item, "u"))
                || !Boolean.FALSE.equals(HostTargets.read(item, "z")))) return "";
        Object state = HostTargets.read(item, kmp ? "e" : "m");
        Object status = HostTargets.read(state, kmp ? "LJIIL" : "translateStatus");
        if (!(status instanceof Enum<?> phase) || !"TRANSLATED_SHOW".equals(phase.name())) return "";
        Object value = HostTargets.read(state, kmp ? "LJIILIIL" : "text");
        if (!(value instanceof String text) || text.isBlank()) return "";
        // A null KMP flag still allows the renderer to truncate the text during layout.
        if (kmp) return Boolean.FALSE.equals(HostTargets.read(state, "LJIILLIIL")) ? text : "";
        if (!Boolean.TRUE.equals(HostTargets.read(state, "isFolded"))) return text;
        if (!(HostTargets.read(state, "truncatedText") instanceof String visible)) return "";
        int suffix = visible.lastIndexOf("... ");
        if (suffix >= 0) visible = visible.substring(0, suffix);
        return !visible.isBlank() && text.startsWith(visible) ? visible : "";
    }

    static List<Method> nativeMutations(LoadedCommentSearchHook.Types types, boolean host417)
            throws ReflectiveOperationException {
        Class<?> state = types.get(host417 ? "X.0cJd" : "X.0fMT");
        Class<?> phase = types.get(host417 ? "X.0cKF" : "X.0fN1");
        if (!phase.isEnum() || state.getDeclaredField("translateStatus").getType() != phase
                || state.getDeclaredField("text").getType() != String.class
                || state.getDeclaredField("isFolded").getType() != Boolean.class
                || state.getDeclaredField("truncatedText").getType() != String.class)
            throw new NoSuchFieldException("Native translation state changed");
        List<Method> methods = List.of(state.getDeclaredMethod("LJIILL", phase),
                state.getDeclaredMethod("LJIILIIL", String.class), state.getDeclaredMethod("LJIIIZ", Boolean.class),
                state.getDeclaredMethod("LJIILLIIL", String.class));
        for (Method method : methods) {
            if (method.getReturnType() != void.class || Modifier.isStatic(method.getModifiers()))
                throw new NoSuchMethodException("Native translation setter changed");
        }
        return methods;
    }
}
