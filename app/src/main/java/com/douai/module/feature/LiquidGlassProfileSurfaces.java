package com.douai.module.feature;

import android.annotation.SuppressLint;
import android.graphics.drawable.Drawable;
import android.view.View;
import android.widget.FrameLayout;
import android.widget.ImageView;
import android.widget.LinearLayout;
import android.widget.RelativeLayout;

import com.douai.module.scan.HostAdaptation;

import java.lang.reflect.Field;
import java.lang.reflect.Modifier;

import static com.douai.module.feature.LiquidGlassSurfaces.child;
import static com.douai.module.feature.LiquidGlassSurfaces.surfaceId;
import static com.douai.module.feature.LiquidGlassSurfaces.parent;
import static com.douai.module.feature.LiquidGlassSurfaces.typed;

/** Backgrounds, foreground controls and cover images in the original profile layouts. */
@SuppressLint("ResourceType") // These resource IDs belong to the original Douyin APK.
final class LiquidGlassProfileSurfaces {
    private static final String PROFILE_HEADER =
            "com.ss.android.ugc.aweme.profile.widgets.NoticeConstraintLayout";
    private static final String PROFILE_BANNER =
            "com.ss.android.ugc.aweme.profile.ui.ProfileBannerLayout";
    private static final String BANNER_PAGER =
            "com.ss.android.ugc.aweme.discover.widget.BannerViewPager";
    private static final String COVER_IMAGE = "com.bytedance.lighten.loader.SmartImageView";
    private static final String PROFILE_TABS =
            "com.bytedance.ies.dmt.ui.widget.tablayout.DmtTabLayout";
    private static final int BANNER_PAGER_ID = 0x7f0a938c;
    private static final int COVER_GRADIENT_ID = 0x7f0a938f;
    private static volatile ProfileBindingFields bindingFields;

    private LiquidGlassProfileSurfaces() { }

    static boolean matches(View view) {
        return switch (surfaceId(view)) {
            case 0x7f0ab8d7 -> profileToolbar(view);
            case 0x7f0a8688 -> isProfileCard(view);
            case 0x7f0a9455 -> profileTabs(view);
            default -> false;
        };
    }

    static boolean isProfileCard(View view) {
        if (surfaceId(view) != 0x7f0a8688 || view.getClass() != View.class) return false;
        View header = parent(view);
        return profileHeader(header) && child(header, 0x7f0a8695) instanceof LinearLayout;
    }

    static Drawable toneBackground(View view) {
        if (!isProfileCard(view) && (surfaceId(view) != 0x7f0a9455 || !profileTabs(view))) return null;
        View underlay = child(parent(view), 0x7f0a8687);
        return underlay != null ? underlay.getBackground() : null;
    }

    static View foregroundScope(View anchor) {
        return switch (surfaceId(anchor)) {
            case 0x7f0a8688 -> isProfileCard(anchor) ? child(parent(anchor), 0x7f0a8695) : null;
            case 0x7f0a9455 -> profileTabs(anchor) ? anchor : null;
            case 0x7f0ab8d7 -> profileToolbar(anchor) ? parent(anchor) : null;
            default -> null;
        };
    }

    static boolean isBackdropImage(View view) {
        return imageBannerContent(view) != null;
    }

    static boolean isBackdropGradient(View view) {
        if (!HostAdaptation.is413Or417() || !coverGradient(view)) return false;
        View content = parent(view);
        return verifiedBannerContent(content) && child(content, COVER_GRADIENT_ID) == view;
    }

    static View gradientForImage(View verifiedImage) {
        View gradient = child(imageBannerContent(verifiedImage), COVER_GRADIENT_ID);
        return coverGradient(gradient) ? gradient : null;
    }

    static Drawable backdropBase(View verifiedGradient) {
        return isBackdropGradient(verifiedGradient) ? parent(parent(verifiedGradient)).getBackground() : null;
    }

    private static boolean coverGradient(View view) {
        if (view == null || surfaceId(view) != COVER_GRADIENT_ID || view.getClass() != View.class) return false;
        Drawable background = view.getBackground();
        String gradient = HostAdaptation.currentProfile() == HostAdaptation.PROFILE_417 ? "X.1jB9" : "X.12jo";
        return background != null && gradient.equals(background.getClass().getName());
    }

    private static View imageBannerContent(View view) {
        if (!HostAdaptation.is413Or417()
                || !(view instanceof ImageView) || !typed(view, COVER_IMAGE)) return null;
        boolean is417 = HostAdaptation.currentProfile() == HostAdaptation.PROFILE_417;
        View pager;
        if (view.getId() == View.NO_ID && tagged(view, is417 ? "X.1iQ7" : "X.12jf")) {
            // The adapter adds its programmatically created SmartImageView directly to the pager.
            pager = parent(view);
        } else if (surfaceId(view) == 0x7f0a860d) {
            View region = parent(view);
            View holder = parent(region);
            if (!(region instanceof FrameLayout) || surfaceId(region) != 0x7f0a85d1
                    || !(holder instanceof FrameLayout) || !tagged(holder, is417 ? "X.1iQ6" : "X.12je")) return null;
            pager = parent(holder);
        } else {
            return null;
        }
        if (!typed(pager, BANNER_PAGER) || surfaceId(pager) != BANNER_PAGER_ID) return null;
        View content = parent(pager);
        return verifiedBannerContent(content) && child(content, BANNER_PAGER_ID) == pager ? content : null;
    }

    private static boolean verifiedBannerContent(View content) {
        // The native banner inflates a FrameLayout containing only its pager, gradient and cover controls.
        if (!(content instanceof FrameLayout) || content.getId() != View.NO_ID
                || !typed(child(content, BANNER_PAGER_ID), BANNER_PAGER)) return false;
        View banner = parent(content);
        if (!typed(banner, PROFILE_BANNER) || surfaceId(banner) != 0x7f0a938b) return false;
        View bannerMount = parent(banner);
        View cover = parent(bannerMount);
        View root = parent(cover);
        return profileRoot(root) && child(root, 0x7f0a938e) == cover
                && child(cover, 0x7f0a2b3a) == bannerMount && child(bannerMount, 0x7f0a938b) == banner;
    }

    private static boolean tagged(View view, String className) {
        Object holder = view.getTag();
        return holder != null && className.equals(holder.getClass().getName());
    }

    private static boolean profileTabs(View view) {
        return typed(view, PROFILE_TABS) && profileHeader(parent(view));
    }

    private static boolean profileToolbar(View view) {
        View bar = parent(view);
        View mount = parent(bar);
        return view.getClass() == View.class && bar instanceof RelativeLayout && surfaceId(bar) == 0x7f0a8f6c
                && profileNavigation(mount) && profileRoot(parent(mount));
    }

    private static boolean profileHeader(View header) {
        if (!typed(header, PROFILE_HEADER) || surfaceId(header) != 0x7f0a942c) return false;
        View ancestor = parent(header);
        for (int depth = 0; ancestor != null && depth < 30; depth++, ancestor = parent(ancestor)) {
            if (surfaceId(ancestor) != 0x7f0aa102) continue;
            return parent(ancestor) instanceof LinearLayout content && surfaceId(content) == 0x7f0a7032
                    && profileRoot(parent(content));
        }
        return false;
    }

    private static boolean profileRoot(View root) {
        if (!(root instanceof FrameLayout)) return false;
        View cover = child(root, 0x7f0a938e);
        View bannerMount = child(cover, 0x7f0a2b3a);
        return child(root, 0x7f0a7032) instanceof LinearLayout
                && (profileNavigation(child(root, 0x7f0ab955)) || profileNavigation(child(root, 0x7f0ace79)))
                && cover instanceof FrameLayout && typed(bannerMount, "androidx.constraintlayout.widget.ConstraintLayout")
                && typed(child(bannerMount, 0x7f0a938b), PROFILE_BANNER);
    }

    static View profileOwner(View view) {
        for(int depth=0;view!=null && depth<30;depth++,view=parent(view)){
            if(profileRoot(view))return view;
        }
        return null;
    }

    /** The cover adapter's current User reference changes when the host rebinds a profile. */
    static Object profileBinding(View owner) {
        if (!HostAdaptation.is413Or417() || !profileRoot(owner)) return null;
        View cover = child(owner, 0x7f0a938e);
        View banner = child(child(cover, 0x7f0a2b3a), 0x7f0a938b);
        if (banner == null) return null;
        Class<?> bannerType = banner.getClass();
        ProfileBindingFields fields = bindingFields;
        if (fields == null || fields.bannerType != bannerType) {
            fields = ProfileBindingFields.resolve(bannerType);
            bindingFields = fields;
        }
        return fields.read(banner);
    }

    private record ProfileBindingFields(Class<?> bannerType, Field adapter, Field data, Field user) {
        static ProfileBindingFields resolve(Class<?> bannerType) {
            try {
                boolean is417 = HostAdaptation.currentProfile() == HostAdaptation.PROFILE_417;
                Field adapter = exactField(bannerType, "d", is417 ? "X.1iQ5" : "X.12jd");
                Field data = exactField(adapter.getType(), "i", is417 ? "X.1iQ3" : "X.12jV");
                Field user = exactField(data.getType(), is417 ? "v" : "LIZ",
                        "com.ss.android.ugc.aweme.profile.model.User");
                return new ProfileBindingFields(bannerType, adapter, data, user);
            } catch (ReflectiveOperationException | SecurityException | LinkageError unavailable) {
                return new ProfileBindingFields(bannerType, null, null, null);
            }
        }

        Object read(View banner) {
            if (adapter == null) return null;
            try {
                Object pagerAdapter = adapter.get(banner);
                Object binding = pagerAdapter == null ? null : data.get(pagerAdapter);
                return binding == null ? null : user.get(binding);
            } catch (IllegalAccessException | LinkageError unavailable) {
                return null;
            }
        }

        private static Field exactField(Class<?> owner, String name, String type) throws NoSuchFieldException {
            Field field = owner.getField(name);
            if (field.getDeclaringClass() != owner || Modifier.isStatic(field.getModifiers())
                    || !type.equals(field.getType().getName())) throw new NoSuchFieldException(name);
            return field;
        }
    }

    private static boolean profileNavigation(View view) {
        return view instanceof RelativeLayout && (surfaceId(view) == 0x7f0ab955 || surfaceId(view) == 0x7f0ace79);
    }
}
