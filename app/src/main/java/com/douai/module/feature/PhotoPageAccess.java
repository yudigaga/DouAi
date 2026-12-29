package com.douai.module.feature;

import com.douai.module.scan.HostAdaptation;
import java.lang.reflect.Method;
import java.lang.reflect.Modifier;
import java.nio.charset.StandardCharsets;
import java.security.MessageDigest;
import java.security.NoSuchAlgorithmException;
import java.util.HashSet;
import java.util.List;
import java.util.Set;

/** Reads the logical photo index from the bound Horizon pager. Never retains a host object. */
final class PhotoPageAccess {
    record Page(int index, int count, String identity) { }

    private PhotoPageAccess() { }

    static Page read(Object holder, Object aweme) {
        if (!HostAdaptation.is413Or417()) return null;
        return read(holder, aweme, horizon(holder));
    }

    private static Object horizon(Object holder) {
        Object vm = HostTargets.invoke(holder, "getFeedSlidesPhotosVM");
        return HostTargets.invoke(HostTargets.invoke(vm, "getCurrentHorizonView"), "getValue");
    }

    private static Page read(Object holder, Object aweme, Object view) {
        if (view == null || aweme == null || HostTargets.invoke(holder, "getAweme") != aweme
                || !Boolean.FALSE.equals(HostTargets.invoke(aweme, "getAd"))
                || !Boolean.FALSE.equals(HostTargets.invoke(aweme, "isLive"))
                || !(HostTargets.invoke(aweme, "getAid") instanceof String aid) || !PlaybackBookmarkStore.id(aid)
                || !(HostTargets.read(aweme, "images") instanceof List<?> images) || images.size() < 2) return null;
        Object params = HostTargets.read(view, "I");
        Object pager = HostTargets.read(view, "C");
        if (HostTargets.read(params, "LJI") != view || HostTargets.read(params, "LIZLLL") != aweme
                || !(HostTargets.read(params, "LJ") instanceof List<?> clips) || clips.size() != images.size()
                || !(HostTargets.invoke(view, "getClipCount") instanceof Integer count) || count != images.size()
                || !Integer.valueOf(0).equals(HostTargets.invoke(pager, "getHorizonScrollState"))
                || !(HostTargets.invoke(view, "getCurrentPosition") instanceof Integer index)
                || !(HostTargets.invoke(pager, "getCurrentItem") instanceof Integer raw)
                || raw < 0 || index < 0 || raw % count != index) return null;
        // The pager and VM can advance before the selected holder has rebound to the target clip.
        Object visible = HostTargets.invoke(view, "getCurrentViewHolder");
        Object clip = HostTargets.read(visible, "struct");
        if (clip == null || clip != clips.get(index) || !index.equals(HostTargets.read(visible, "position"))
                || !raw.equals(HostTargets.read(visible, "originPos"))) return null;
        return new Page(index, count, identity(aid, aweme, images, clips));
    }

    private static String identity(String aid, Object aweme, List<?> images, List<?> clips) {
        // The rendered list can be reordered or contain video clips. Such a bookmark is a page hint only.
        Set<String> seen = new HashSet<>();
        StringBuilder ordered = new StringBuilder(aid).append(':');
        for (int i = 0; i < images.size(); i++) {
            Object image = images.get(i), clip = clips.get(i);
            if (HostTargets.read(clip, "aweme") != aweme || HostTargets.read(clip, "urlStruct") != image
                    || !(HostTargets.read(image, "clipType") instanceof Integer type) || (type != 0 && type != 2)
                    || !Integer.valueOf(0).equals(HostTargets.read(image, "livePhotoType"))
                    || HostTargets.read(image, "video") != null
                    || !(HostTargets.read(image, "uri") instanceof String uri) || uri.trim().isEmpty()
                    || !seen.add(uri)) return "";
            ordered.append(type).append(':').append(uri.length()).append(':').append(uri);
        }
        try {
            byte[] hash = MessageDigest.getInstance("SHA-256").digest(ordered.toString().getBytes(StandardCharsets.UTF_8));
            StringBuilder value = new StringBuilder(64);
            for (byte b : hash) value.append(Character.forDigit((b & 255) >>> 4, 16)).append(Character.forDigit(b & 15, 16));
            return value.toString();
        } catch (NoSuchAlgorithmException impossible) {
            throw new AssertionError(impossible);
        }
    }

    /** Dispatches at most once. Only the caller's subsequent read can confirm that the pager moved. */
    static boolean select(Object holder, Object aweme, Page expected) {
        HostAdaptation.Profile profile = HostAdaptation.currentProfile();
        if (!HostAdaptation.is413Or417(profile) || expected == null || expected.identity().isEmpty()
                || expected.index() < 0 || expected.index() >= expected.count()) return false;
        Object view = horizon(holder);
        Page current = read(holder, aweme, view);
        if (current == null || current.count() != expected.count()
                || !current.identity().equals(expected.identity())) return false;
        if (current.index() == expected.index()) return true;
        boolean modern = profile == HostAdaptation.PROFILE_417;
        if (current.index() != 0
                || !Boolean.FALSE.equals(HostTargets.invoke(HostTargets.read(view, "A"), modern ? "gI" : "PF"))
                || !Integer.valueOf(-1).equals(HostTargets.invoke(HostTargets.read(view, "C"), "getActivePointerId"))
                || horizon(holder) != view || HostTargets.invoke(holder, "getAweme") != aweme) return false;
        try {
            Method method = view.getClass().getDeclaredMethod(modern ? "LJLL" : "LLIIII",
                    int.class, long.class, boolean.class);
            if (Modifier.isStatic(method.getModifiers()) || method.getReturnType() != void.class) return false;
            method.invoke(view, expected.index(), 0L, false);
            return true;
        } catch (ReflectiveOperationException | RuntimeException | LinkageError unavailable) {
            return false;
        }
    }
}
