package com.douai.module.feature;

import android.os.Build;
import android.view.Surface;
import android.view.SurfaceControl;
import android.view.SurfaceView;

import androidx.annotation.RequiresApi;

import com.douai.module.scan.HostAdaptation;

import java.lang.ref.Reference;
import java.lang.reflect.Field;
import java.lang.reflect.Modifier;
import java.util.concurrent.ConcurrentHashMap;

/** Reads the existing Douyin parent-to-player-buffer mapping without changing playback. */
final class FeedPlaybackSurface {
    private final Field bindings, parent, visibleAttachment, hidden, surface, width, height;

    static FeedPlaybackSurface find(ClassLoader loader) {
        if (Build.VERSION.SDK_INT < 33) return null;
        try {
            return new FeedPlaybackSurface(loader);
        } catch (ReflectiveOperationException | RuntimeException | LinkageError unavailable) {
            return null;
        }
    }

    @RequiresApi(29)
    private FeedPlaybackSurface(ClassLoader loader) throws ReflectiveOperationException {
        Class<?> registry = Class.forName(HostAdaptation.currentProfile() == HostAdaptation.PROFILE_417
                ? "X.0HDA" : "X.1U7Q", false, loader);
        Class<?> container = Class.forName(
                "com.ss.android.ugc.aweme.player.sdk.util.SurfaceControlContainer", false, loader);
        bindings = field(registry, "LJFF", ConcurrentHashMap.class, true);
        parent = field(container, "LIZ", SurfaceControl.class, false);
        visibleAttachment = field(container, "LJ", boolean.class, false);
        hidden = field(container, "LJII", boolean.class, false);
        surface = field(container, "mSurface", Surface.class, false);
        width = field(container, "LIZJ", int.class, false);
        height = field(container, "LIZLLL", int.class, false);
    }

    private static Field field(Class<?> owner, String name, Class<?> type, boolean isStatic)
            throws NoSuchFieldException {
        Field field = owner.getField(name);
        if (field.getDeclaringClass() != owner || field.getType() != type
                || Modifier.isStatic(field.getModifiers()) != isStatic) throw new NoSuchFieldException(name);
        return field;
    }

    record Buffer(Surface surface, int width, int height) { }

    Buffer childBuffer(SurfaceView renderer, Surface outer) {
        if (outer == null || Build.VERSION.SDK_INT < 33) return null;
        try {
            if (!(bindings.get(null) instanceof ConcurrentHashMap<?, ?> map)
                    || !(map.get(outer) instanceof Reference<?> reference)) return null;
            Object container = reference.get();
            if (!surface.getDeclaringClass().isInstance(container)) return null;
            SurfaceControl control = renderer.getSurfaceControl();
            if (control == null || !control.isValid() || parent.get(container) != control) return null;
            if (!visibleAttachment.getBoolean(container) || hidden.getBoolean(container)) {
                return new Buffer(null, 0, 0);
            }
            Surface output = (Surface) surface.get(container);
            int w = width.getInt(container), h = height.getInt(container);
            if (parent.get(container) != control || map.get(outer) != reference) return null;
            return new Buffer(output, w, h);
        } catch (ReflectiveOperationException | RuntimeException | LinkageError unavailable) {
            return null;
        }
    }
}
