package com.douai.module.feature;

import android.annotation.SuppressLint;
import android.view.View;
import android.view.ViewGroup;
import android.widget.FrameLayout;
import android.widget.GridLayout;
import android.widget.LinearLayout;

import com.douai.module.scan.HostAdaptation;

import static com.douai.module.feature.LiquidGlassSurfaces.child;
import static com.douai.module.feature.LiquidGlassSurfaces.surfaceId;
import static com.douai.module.feature.LiquidGlassSurfaces.parent;
import static com.douai.module.feature.LiquidGlassSurfaces.typed;

/** Background anchors for the sidebar panes and their verified card shells. */
@SuppressLint("ResourceType") // Surface IDs are normalized to the 41.3 layout.
final class LiquidGlassSidebarSurfaces {
    private static final String SIDEBAR_SCROLL =
            "com.ss.android.ugc.aweme.sidebar.panel.ui.SideBarNestedScrollView";
    private static final String PROFILE_UI = "com.ss.android.ugc.aweme.sidebar.profilesidebar.panel.ui.";
    private static final String ROUNDED_LINEAR = "com.ss.android.ugc.aweme.views.RoundedLinearLayout";
    private static final String ROUNDED_FRAME = "com.ss.android.ugc.aweme.views.RoundedFrameLayout";
    private static final String CARD_VIEW =
            "com.ss.android.ugc.aweme.sidebar.panel.ui.template.cell.CardModuleView";
    private static final String NOTICE_CONTENT =
            "com.ss.android.ugc.aweme.notification.sidebar.view.SideBarNoticeContentView";
    private static final String MODULE_SECTION = "com.douai.module.feature.HomeSidebarModuleHook$Section";
    private static final int PANEL = 0x7f0a1dfc, FRAME = 0x7f0a7b60, SCROLL = 0x7f0a7bdb, LIST = 0x7f0a226b;
    private static final int PROFILE_STRETCH = 0x7f0a74bc, PROFILE_STRETCH_LIST = 0x7f0a7b5d;
    private static final int PROFILE_NESTED = 0x7f0a7ba9, PROFILE_NESTED_LIST = 0x7f0a7ba5;
    private static final int PROFILE_BOTTOM = 0x7f0a1646, CARD_ITEMS = 0x7f0a1a35;

    private LiquidGlassSidebarSurfaces() { }

    static boolean isPanel(View view) {
        return supported() && view!=null && (sharedPanel(view) || legacyProfilePanel(view));
    }

    static boolean matches(View view) {
        if (!supported() || view == null) return false;
        if (sharedPanel(view) || legacyProfilePanel(view)) return true;
        View owner = parent(view);
        if (sidebarList(owner)) return nativeCard(view);
        return modulePanel(owner) == view || moduleNativePanel(owner) == view;
    }

    /** Exposes the known module background without opening its otherwise opaque subtree. */
    static View modulePanel(View view) {
        if (!(view instanceof ViewGroup section) || !moduleSection(section)) return null;
        View module = section.getChildAt(1);
        return module.getClass() == LinearLayout.class ? module : null;
    }

    static View moduleNativePanel(View view) {
        if (!(view instanceof ViewGroup section) || !moduleSection(section)) return null;
        View nativeView = section.getChildAt(0);
        return nativeCard(nativeView) ? nativeView : null;
    }

    private static boolean moduleSection(ViewGroup section) {
        return supported() && MODULE_SECTION.equals(section.getClass().getName())
                && section.getChildCount() == 2 && sidebarList(parent(section));
    }

    private static boolean supported() {
        return HostAdaptation.is413Or417();
    }

    private static boolean sharedPanel(View view) {
        if (!(view instanceof LinearLayout) || surfaceId(view) != PANEL) return false;
        View content = child(view, FRAME);
        if (!(content instanceof FrameLayout)) return false;
        View scroll = child(content, SCROLL);
        return typed(scroll, SIDEBAR_SCROLL) && child(scroll, LIST) instanceof LinearLayout;
    }

    private static boolean legacyProfilePanel(View view) {
        if (!typed(view, "androidx.constraintlayout.widget.ConstraintLayout")
                || !(child(view, PROFILE_BOTTOM) instanceof LinearLayout)) return false;
        View frame = child(view, FRAME);
        if (!typed(frame, PROFILE_UI + "ProfileSideBarFrameLayout")) return false;
        View stretch = child(frame, PROFILE_STRETCH);
        View nested = child(frame, PROFILE_NESTED);
        return typed(stretch, PROFILE_UI + "ProfileSideBarStretchScrollView")
                && child(stretch, PROFILE_STRETCH_LIST) instanceof LinearLayout
                && typed(nested, PROFILE_UI + "ProfileSideBarNestedScrollView")
                && child(nested, PROFILE_NESTED_LIST) instanceof LinearLayout;
    }

    private static boolean sidebarList(View list) {
        if (!(list instanceof LinearLayout)) return false;
        View scroll = parent(list);
        View frame = parent(scroll);
        View panel = parent(frame);
        if (surfaceId(list) == LIST) {
            return sharedPanel(panel) && child(panel, FRAME) == frame
                    && child(frame, SCROLL) == scroll && child(scroll, LIST) == list;
        }
        if (surfaceId(list) != PROFILE_STRETCH_LIST && surfaceId(list) != PROFILE_NESTED_LIST) return false;
        int scrollId = surfaceId(list) == PROFILE_STRETCH_LIST ? PROFILE_STRETCH : PROFILE_NESTED;
        return legacyProfilePanel(panel) && child(panel, FRAME) == frame
                && child(frame, scrollId) == scroll && child(scroll, surfaceId(list)) == list;
    }

    private static boolean nativeCard(View view) {
        if (!(view.getTag() instanceof String tag)) return false;
        // The host tags the returned native container, not the rows/buttons inside it.
        return switch (tag) {
            case "grid_list" -> typed(view, ROUNDED_LINEAR) && child(view, CARD_ITEMS) instanceof GridLayout;
            case "vertical_list" -> typed(view, ROUNDED_LINEAR);
            case "more_function_view_module" -> typed(view, ROUNDED_FRAME);
            case "custom_view_module" -> notificationCard(view);
            case "profile_grid_list" -> view instanceof LinearLayout && child(view, CARD_ITEMS) instanceof GridLayout;
            case "profile_vertical_list" -> typed(view, HostAdaptation.currentProfile() == HostAdaptation.PROFILE_417
                    ? "X.0hO2" : "X.0m78") && child(view, CARD_ITEMS) instanceof LinearLayout;
            default -> false;
        };
    }

    private static boolean notificationCard(View view) {
        // SideBarNotificationCellComponent inserts the notice view directly in CardModuleView.
        if (!typed(view, ROUNDED_FRAME) || !(view instanceof ViewGroup shell)) return false;
        for (int i = 0; i < shell.getChildCount(); i++) {
            View child = shell.getChildAt(i);
            if (!typed(child, CARD_VIEW) || !(child instanceof ViewGroup card)) continue;
            for (int j = 0; j < card.getChildCount(); j++) {
                if (typed(card.getChildAt(j), NOTICE_CONTENT)) return true;
            }
        }
        return false;
    }
}
