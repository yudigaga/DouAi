package com.douai.module.feature;

import com.douai.module.scan.HostAdaptation;

import java.lang.reflect.Constructor;
import java.lang.reflect.Field;
import java.lang.reflect.Modifier;
import java.util.Map;

/** Allocates the data-only builder whose Object constructor the verified host DEX inlines. */
final class NativeCommentThreadBuilder {
    private static final Map<String, String> FIELDS_413 = Map.ofEntries(
            Map.entry("LIZ", "X.0fg0"), Map.entry("LIZIZ", "int"),
            Map.entry("LIZJ", "java.lang.String"), Map.entry("LIZLLL", "java.lang.String"),
            Map.entry("LJ", "java.lang.Integer"), Map.entry("LJFF", "int"),
            Map.entry("LJI", "java.lang.String"), Map.entry("LJII", "java.lang.String"),
            Map.entry("LJIIIIZZ", "java.lang.String"), Map.entry("LJIIIZ", "java.lang.Long"),
            Map.entry("LJIIJ", "java.lang.String"), Map.entry("LJIIJJI", "java.lang.Integer"),
            Map.entry("LJIIL", "java.lang.String"), Map.entry("LJIILIIL", "java.lang.Integer"),
            Map.entry("LJIILJJIL", "java.lang.Integer"), Map.entry("LJIILL", "java.lang.String"),
            Map.entry("LJIILLIIL", "java.lang.String"), Map.entry("LJIIZILJ", "java.lang.String"),
            Map.entry("LJIJ", "java.lang.String"), Map.entry("LJIJI", "java.lang.String"),
            Map.entry("LJIJJ", "X.0fsQ"), Map.entry("LJIJJLI", "int"),
            Map.entry("LJIL", "java.lang.String"), Map.entry("LJJ", "boolean"),
            Map.entry("LJJI", "X.0fW1"), Map.entry("LJJIFFI", "java.lang.Integer"),
            Map.entry("LJJII", "com.ss.android.ugc.aweme.comment.model.Comment"),
            Map.entry("LJJIII", "java.lang.String"));

    private final Class<?> type;
    private final Constructor<?> constructor;

    private NativeCommentThreadBuilder(Class<?> type, Constructor<?> constructor) {
        this.type = type;
        this.constructor = constructor;
    }

    static NativeCommentThreadBuilder resolve(Class<?> type) throws ReflectiveOperationException {
        try {
            return new NativeCommentThreadBuilder(type, type.getConstructor());
        } catch (NoSuchMethodException missing) {
            boolean host417 = HostAdaptation.currentProfile() == HostAdaptation.PROFILE_417;
            if (!HostAdaptation.is413Or417()
                    || !(host417 ? "X.0cU0" : "X.0fVv").equals(type.getName()) || type.getSuperclass() != Object.class
                    || type.getModifiers() != (Modifier.PUBLIC | Modifier.FINAL)
                    || type.getInterfaces().length != 0 || type.getDeclaredConstructors().length != 0
                    || type.getDeclaredFields().length != FIELDS_413.size()) throw missing;
            for (Map.Entry<String, String> expected : FIELDS_413.entrySet()) {
                Field field = type.getDeclaredField(expected.getKey());
                String fieldType = host417 ? switch (expected.getKey()) {
                    case "LIZ" -> "X.0cag";
                    case "LJIJJ" -> "X.0cjg";
                    case "LJJI" -> "X.0cUE";
                    default -> expected.getValue();
                } : expected.getValue();
                if (field.getModifiers() != Modifier.PUBLIC || !field.getType().getName().equals(fieldType)) {
                    throw new NoSuchFieldException("Unexpected native comment thread builder field");
                }
            }
            Inline413.ensureLoaded();
            return new NativeCommentThreadBuilder(type, null);
        }
    }

    Object create() throws ReflectiveOperationException {
        if (constructor != null) return constructor.newInstance();
        try {
            Object builder = allocate413(type);
            if (!type.isInstance(builder)) throw new InstantiationException("Native reply-list builder unavailable");
            return builder;
        } catch (LinkageError unavailable) {
            throw new ReflectiveOperationException("Native reply-list builder bridge unavailable", unavailable);
        }
    }

    private static native Object allocate413(Class<?> type);

    private static final class Inline413 {
        static { System.loadLibrary("douai_comment_audio"); }
        private static void ensureLoaded() { }
    }
}
