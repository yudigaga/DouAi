package com.douai.module.feature;

import com.douai.module.scan.HostAdaptation;

import java.io.File;
import java.lang.reflect.Constructor;
import java.lang.reflect.Field;
import java.lang.reflect.Modifier;
import java.util.List;
import java.util.Objects;

final class NativeCommentAudioModel {
    private final Class<?> type;
    private final Constructor<?> constructor;

    private NativeCommentAudioModel(Class<?> type, Constructor<?> constructor) {
        this.type = type;
        this.constructor = constructor;
    }

    static NativeCommentAudioModel resolve(Class<?> type) throws ReflectiveOperationException {
        try {
            return new NativeCommentAudioModel(type, type.getConstructor(File.class, List.class, Long.class));
        } catch (NoSuchMethodException missing) {
            boolean host417 = HostAdaptation.currentProfile() == HostAdaptation.PROFILE_417;
            if (!HostAdaptation.is413Or417()
                    || !(host417 ? "X.0chD" : "X.0foa").equals(type.getName())
                    || (host417 ? !"com.ss.android.ugc.bytex.kt_intermediate.runtime.CompactDataClassBase"
                            .equals(type.getSuperclass().getName()) : type.getSuperclass() != Object.class)
                    || type.getModifiers() != (Modifier.PUBLIC | Modifier.FINAL)
                    || type.getInterfaces().length != 0 || type.getDeclaredConstructors().length != 0
                    || type.getDeclaredFields().length != 4) throw missing;
            requireField(type, "localFile", File.class);
            requireField(type, "waveList", List.class);
            requireField(type, "duration", Long.class);
            requireField(type, "vid", String.class);
            Inline413.ensureLoaded();
            return new NativeCommentAudioModel(type, null);
        }
    }

    private static void requireField(Class<?> type, String name, Class<?> fieldType) throws NoSuchFieldException {
        Field field = type.getDeclaredField(name);
        if (field.getType() != fieldType || field.getModifiers() != Modifier.PUBLIC) {
            throw new NoSuchFieldException("Unexpected native comment audio field: " + name);
        }
    }

    Object create(File file, List<Float> waveform, long duration) throws ReflectiveOperationException {
        Objects.requireNonNull(file, "file");
        Objects.requireNonNull(waveform, "waveform");
        if (duration <= 0L) throw new IllegalArgumentException("Audio duration must be positive");
        if (constructor != null) return constructor.newInstance(file, waveform, duration);
        try {
            Object audio = create413(type, file, waveform, duration);
            if (audio == null) throw new InstantiationException("Native comment audio was not created");
            return audio;
        } catch (LinkageError unavailable) {
            throw new ReflectiveOperationException("Native comment audio bridge unavailable", unavailable);
        }
    }

    boolean isInstance(Object value) { return type.isInstance(value); }

    private static native Object create413(Class<?> type, File file, List<Float> waveform, Long duration)
            throws InstantiationException;

    private static final class Inline413 {
        static { System.loadLibrary("douai_comment_audio"); }

        private Inline413() { }

        static void ensureLoaded() { }
    }
}
