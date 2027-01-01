package com.douai.module.feature;

import android.annotation.SuppressLint;
import android.graphics.Color;
import android.graphics.drawable.ColorDrawable;
import android.graphics.drawable.Drawable;
import android.graphics.drawable.GradientDrawable;
import android.os.Build;
import android.view.View;
import android.widget.FrameLayout;
import android.widget.ImageView;
import android.widget.LinearLayout;
import com.douai.module.scan.HostAdaptation;

import static com.douai.module.feature.LiquidGlassSurfaces.child;
import static com.douai.module.feature.LiquidGlassSurfaces.surfaceId;
import static com.douai.module.feature.LiquidGlassSurfaces.parent;
import static com.douai.module.feature.LiquidGlassSurfaces.typed;

/** Native sheet and idle composer backgrounds, identified independently of their controls. */
@SuppressLint("ResourceType") // These resource IDs belong to the original Douyin APKs.
final class LiquidGlassCommentSurfaces {
    static final int COMPOSER_MOUNT = 0x7f0a2443;
    static final int COMPOSER_ROW = 0x7f0a24ba;
    static final int COMPOSER_CAPSULE = 0x7f0a16b5;
    static final int EXTERNAL_COMPOSER_ROW = 0x7f0a3cb4;
    static final int EXTERNAL_COMPOSER_CAPSULE = 0x7f0a3cb6;

    private static final int COMPOSER_WRAPPER = 0x7f0a567f;
    private static final int EDITOR = 0x7f0a2459;
    private static final int EXTERNAL_LABEL = 0x7f0a3cb7;
    private static final String CONSTRAINT = "androidx.constraintlayout.widget.ConstraintLayout";
    private static final String DMT_TEXT = "com.bytedance.ies.dmt.ui.widget.DmtTextView";
    private static final String COMMENT_WIDGET = "com.ss.android.ugc.aweme.comment.widget.";
    private static final String COMMENT_NESTED = COMMENT_WIDGET + "CommentNestedLayout";
    private static final String COMMENT_PAGER = COMMENT_WIDGET + "FixedCommentViewPager";
    private static final String COMMENT_LIST = COMMENT_WIDGET + "CommentRecyclerView";
    private static final String COMMENT_EDITOR = COMMENT_WIDGET + "CommentMentionEditText";

    private LiquidGlassCommentSurfaces() { }

    static boolean isPageLoupe(Object owner, Object icon) {
        return owner instanceof FrameLayout frame && frame.getId() == 0x7f0a2483
                && icon instanceof ImageView image && image.getId() == 0x7f0a2528 && image.getParent() == frame;
    }

    static View loupeSheet(ImageView icon) {
        View owner = parent(icon);
        if (!isPageLoupe(owner, icon) || !(parent(owner) instanceof FrameLayout page)
                || page.getId() != 0x7f0a1cfb) return null;
        View nested = child(page, 0x7f0a795e);
        return typed(nested, COMMENT_NESTED) ? child(nested, 0x7f0a4211) : null;
    }

    // The page mirrors the feed loupe beside CommentNestedLayout, outside the sheet and its header.
    static ImageView pageLoupe(View sheet) {
        if (HostAdaptation.currentProfile() != HostAdaptation.PROFILE_417) return null;
        View nested = parent(sheet);
        if (!typed(nested, COMMENT_NESTED) || nested.getId() != 0x7f0a795e
                || !(parent(nested) instanceof FrameLayout page) || page.getId() != 0x7f0a1cfb) return null;
        for (int i = 0; i < page.getChildCount(); i++) {
            if (!(page.getChildAt(i) instanceof FrameLayout frame) || frame.getId() != 0x7f0a2483) continue;
            View icon = frame.getChildAt(0);
            if (isPageLoupe(frame, icon)) return (ImageView) icon;
        }
        return null;
    }

    static boolean isSheet(View view) {
        return switch (surfaceId(view)) {
            case 0x7f0a4211 -> sheet(view, true);
            case 0x7f0a42dc -> sheet(view, false);
            default -> false;
        };
    }

    static boolean matches(View view, boolean newer) {
        if (newer) {
            return switch (surfaceId(view)) {
                case 0x7f0a4211 -> sheet(view, true);
                case COMPOSER_WRAPPER -> wrapper(view, true);
                case COMPOSER_MOUNT -> mount(view) && row(child(view, COMPOSER_ROW));
                case COMPOSER_ROW -> row(view);
                case COMPOSER_CAPSULE -> capsule(view) && row(parent(view));
                case EXTERNAL_COMPOSER_ROW -> externalRow(view);
                case EXTERNAL_COMPOSER_CAPSULE -> view.getClass() == View.class && externalRow(parent(view));
                default -> false;
            };
        }
        return switch (surfaceId(view)) {
            case 0x7f0a42dc -> sheet(view, false);
            case 0x7f0a5735 -> wrapper(view, false);
            default -> false;
        };
    }

    static boolean canContainCoveringRow(View view) {
        if (!(view instanceof FrameLayout)) return false;
        int id = surfaceId(view);
        return id == COMPOSER_WRAPPER || id == COMPOSER_MOUNT;
    }

    /** Returns the single row that fills a redundant background. The caller verifies its paint is owned. */
    static View coveringRow(View view, Drawable nativeBackground) {
        if (!(view instanceof FrameLayout frame) || view.getBackgroundTintList() != null
                || view.getZ() != 0 || !plainBackground(nativeBackground)) return null;
        if (mount(view)) return fillingRow(frame, COMPOSER_ROW);
        if (!wrapper(view, true)) return null;

        View direct = fillingRow(frame, COMPOSER_ROW);
        View external = fillingRow(frame, EXTERNAL_COMPOSER_ROW);
        View mount = child(frame, COMPOSER_MOUNT);
        View nested = mount instanceof FrameLayout inner && fills(frame, inner) ? fillingRow(inner, COMPOSER_ROW) : null;
        if (direct != null) return external == null && nested == null ? direct : null;
        if (external != null) return nested == null ? external : null;
        return nested;
    }

    private static View fillingRow(FrameLayout host, int id) {
        View candidate = child(host, id);
        boolean correct = id == COMPOSER_ROW ? row(candidate) : externalRow(candidate);
        return correct && fills(host, candidate) ? candidate : null;
    }

    private static boolean fills(FrameLayout host, View child) {
        boolean paddingClips = host.getClipToPadding() && (host.getPaddingLeft() != 0 || host.getPaddingTop() != 0
                || host.getPaddingRight() != 0 || host.getPaddingBottom() != 0);
        return !paddingClips && host.getScrollX() == 0 && host.getScrollY() == 0
                && laidOutAndVisible(host) && laidOutAndVisible(child)
                && child.getLeft() == 0 && child.getTop() == 0
                && child.getRight() == host.getWidth() && child.getBottom() == host.getHeight();
    }

    private static boolean laidOutAndVisible(View view) {
        return view.isLaidOut() && view.getWidth() > 0 && view.getHeight() > 0
                && view.getVisibility() == View.VISIBLE && view.getAlpha() == 1
                && (Build.VERSION.SDK_INT < 29 || view.getTransitionAlpha() == 1)
                && view.getMatrix().isIdentity() && view.getAnimation() == null
                && view.getClipBounds() == null && !view.getClipToOutline();
    }

    private static boolean plainBackground(Drawable drawable) {
        if (drawable == null || drawable.getAlpha() != 255 || drawable.isStateful()
                || drawable.getColorFilter() != null) return false;
        if (drawable.getClass() == ColorDrawable.class) return true;
        if (drawable.getClass() != GradientDrawable.class) return false;
        GradientDrawable shape = (GradientDrawable) drawable;
        return shape.getShape() == GradientDrawable.RECTANGLE && shape.getCornerRadius() == 0
                && shape.getCornerRadii() == null && shape.getColors() == null
                && shape.getColor() != null && Color.alpha(shape.getColor().getDefaultColor()) == 255;
    }

    private static boolean sheet(View view, boolean newer) {
        if (!(view instanceof FrameLayout)) return false;
        View outer = parent(view);
        View column = child(view, newer ? 0x7f0a70f7 : 0x7f0a7204);
        if (!(column instanceof LinearLayout)) return false;
        if (outer != null && surfaceId(outer) == 0x7f0a795e && typed(outer, COMMENT_NESTED)) {
            return parent(outer) instanceof FrameLayout root && surfaceId(root) == 0x7f0a1cfb
                    && child(column, newer ? 0x7f0a28dd : 0x7f0a2973) instanceof FrameLayout
                    && typed(child(column, newer ? 0x7f0a9d99 : 0x7f0a9ef4), COMMENT_PAGER);
        }
        return listColumn(column, newer) && !insideSheet(view);
    }

    private static boolean wrapper(View view, boolean newer) {
        return view instanceof FrameLayout && surfaceId(view) == (newer ? COMPOSER_WRAPPER : 0x7f0a5735)
                && listColumn(parent(view), newer);
    }

    private static boolean mount(View view) {
        return view instanceof FrameLayout && surfaceId(view) == COMPOSER_MOUNT;
    }

    private static boolean row(View view) {
        if (!constraint(view) || surfaceId(view) != COMPOSER_ROW) return false;
        View host = parent(view);
        boolean v2 = capsule(child(view, COMPOSER_CAPSULE));
        if (mount(host)) return v2 && wrapper(parent(host), true);
        return wrapper(host, true) && (v2 || typed(child(view, EDITOR), COMMENT_EDITOR));
    }

    private static boolean capsule(View view) {
        return constraint(view) && surfaceId(view) == COMPOSER_CAPSULE
                && typed(child(view, EDITOR), COMMENT_EDITOR);
    }

    private static boolean externalRow(View view) {
        if (!constraint(view) || surfaceId(view) != EXTERNAL_COMPOSER_ROW || !wrapper(parent(view), true)) return false;
        View surface = child(view, EXTERNAL_COMPOSER_CAPSULE);
        return surface != null && surface.getClass() == View.class && typed(child(view, EXTERNAL_LABEL), DMT_TEXT);
    }

    private static boolean constraint(View view) {
        return view != null && CONSTRAINT.equals(view.getClass().getName());
    }

    private static boolean listColumn(View column, boolean newer) {
        int rootId = newer ? 0x7f0a4211 : 0x7f0a42dc;
        int columnId = newer ? 0x7f0a70f7 : 0x7f0a7204;
        return column instanceof LinearLayout && surfaceId(column) == columnId
                && parent(column) instanceof FrameLayout root && surfaceId(root) == rootId
                && typed(child(child(column, newer ? 0x7f0a4212 : 0x7f0a42dd), 0x7f0a74f1), COMMENT_LIST);
    }

    private static boolean insideSheet(View view) {
        for (int depth = 0; view != null && depth < 20; depth++, view = parent(view)) {
            if (surfaceId(view) == 0x7f0a795e && typed(view, COMMENT_NESTED)) return true;
        }
        return false;
    }
}
