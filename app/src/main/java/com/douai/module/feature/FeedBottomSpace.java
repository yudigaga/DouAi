package com.douai.module.feature;

import android.os.Build;
import android.view.View;
import android.view.ViewGroup;
import android.view.ViewTreeObserver;
import android.view.WindowInsets;

import com.douai.module.diagnostics.DouAiLog;
import com.douai.module.scan.HostAdaptation;

import java.lang.ref.WeakReference;
import java.util.function.BooleanSupplier;

/** Hides a verified pager reservation while the feed viewport remains eligible. */
final class FeedBottomSpace {
    private static final int PAGER = 0x7f0acc69;
    private static final int BOTTOM_SPACE = 0x7f0a0bed;

    interface CurrentVideo {
        boolean compatible(Object panel, View pager, View bottom);
    }

    private final BooleanSupplier enabled;
    private final CurrentVideo selected;
    private Binding active;

    FeedBottomSpace(BooleanSupplier enabled, CurrentVideo selected) {
        this.enabled = enabled;
        this.selected = selected;
    }

    void observe(Object panel, View card, View pager, View bottom) {
        if (active != null && active.matches(panel, pager, bottom) && active.update()) return;
        release();
        if (!enabled.getAsBoolean() || !selected.compatible(panel, pager, bottom)
                || !isReservation(card, pager, bottom, pager.getRootWindowInsets())) return;
        ViewTreeObserver observer = pager.getViewTreeObserver();
        if (!observer.isAlive()) return;
        active = new Binding(panel, pager, bottom, observer);
        observer.addOnPreDrawListener(active);
        pager.addOnAttachStateChangeListener(active);
        DouAiLog.event("hide_video_black_edges", "layout", "verified_bottom_space",
                "pager_height=" + pager.getHeight() + ";bottom_height=" + bottom.getHeight()
                        + ";result_scope=host_viewport");
        if (!active.update()) release();
    }

    int nativeVisibility(View view, int requested) {
        Binding binding = active;
        if (binding == null || binding.bottom.get() != view || binding.applying || !binding.ownsViewport()) return requested;
        if (requested == View.VISIBLE || requested == View.INVISIBLE || requested == View.GONE) {
            binding.nativeVisibility = requested;
        }
        return requested == View.VISIBLE ? View.GONE : requested;
    }

    void release() {
        Binding previous = active;
        active = null;
        if (previous != null) previous.restore();
    }

    static boolean isReservation(View card, View pager, View bottom, WindowInsets insets) {
        if (!hasAnchors(card, pager, bottom) || !navigationHidden(insets)) return false;
        ViewGroup wrapper = (ViewGroup) pager.getParent();
        return bottom.getVisibility() == View.VISIBLE && bottom.getHeight() > 0 && pager.getHeight() > 0
                && pager.getBottom() == bottom.getTop()
                && bottom.getBottom() == wrapper.getHeight() - wrapper.getPaddingBottom()
                && bottom.getLeft() == wrapper.getPaddingLeft() && bottom.getLeft() == pager.getLeft()
                && bottom.getRight() == wrapper.getWidth() - wrapper.getPaddingRight()
                && bottom.getRight() == pager.getRight();
    }

    private static boolean hasAnchors(View card, View pager, View bottom) {
        if (!validViewport(pager, bottom) || card.getWidth() != pager.getWidth()) return false;
        for (View view = card; view != pager.getParent(); ) {
            if (view == pager) return true;
            if (!(view.getParent() instanceof View parent)) return false;
            view = parent;
        }
        return false;
    }

    private static boolean validViewport(View pager, View bottom) {
        int wrapperId = HostAdaptation.currentProfile() == HostAdaptation.PROFILE_417 ? 0x7f0ad26f : 0x7f0ad352;
        if (pager.getId() != PAGER || bottom.getId() != BOTTOM_SPACE
                || !(pager.getParent() instanceof ViewGroup wrapper) || wrapper.getId() != wrapperId
                || bottom.getParent() != wrapper) return false;
        return pager.getWidth() > 0;
    }

    private static boolean navigationHidden(WindowInsets insets) {
        if (Build.VERSION.SDK_INT < 30 || insets == null) return false;
        int navigation = WindowInsets.Type.navigationBars();
        return !insets.isVisible(navigation) && insets.getInsets(navigation).bottom == 0;
    }

    private final class Binding implements ViewTreeObserver.OnPreDrawListener, View.OnAttachStateChangeListener {
        private final WeakReference<Object> panel;
        private final WeakReference<View> pager, bottom;
        private final WeakReference<ViewTreeObserver> observer;
        private boolean applying;
        private boolean applied;
        private int nativeVisibility = View.VISIBLE;

        Binding(Object panel, View pager, View bottom, ViewTreeObserver observer) {
            this.panel = new WeakReference<>(panel);
            this.pager = new WeakReference<>(pager);
            this.bottom = new WeakReference<>(bottom);
            this.observer = new WeakReference<>(observer);
        }

        boolean matches(Object panel, View pager, View bottom) {
            return this.panel.get() == panel && this.pager.get() == pager && this.bottom.get() == bottom;
        }

        boolean ownsViewport() {
            Object feed = panel.get();
            View viewport = pager.get(), space = bottom.get();
            return enabled.getAsBoolean() && feed != null && viewport != null && space != null
                    && viewport.isAttachedToWindow() && viewport.isShown() && viewport.getWindowVisibility() == View.VISIBLE
                    && navigationHidden(viewport.getRootWindowInsets()) && validViewport(viewport, space)
                    && selected.compatible(feed, viewport, space);
        }

        boolean update() {
            View space = bottom.get();
            if (!ownsViewport() || space == null || space.getVisibility() == View.INVISIBLE) return false;
            if (space.getVisibility() == View.VISIBLE) {
                // Expanded pager geometry cannot prove the original gap again after a native visibility write.
                applying = true;
                try {
                    space.setVisibility(View.GONE);
                    applied = true;
                } finally {
                    applying = false;
                }
            }
            return true;
        }

        @Override public boolean onPreDraw() {
            if (active == this && !update()) release();
            return true;
        }

        @Override public void onViewAttachedToWindow(View view) { }

        @Override public void onViewDetachedFromWindow(View view) {
            if (active == this) release();
        }

        void restore() {
            ViewTreeObserver tree = observer.get();
            if (tree != null && tree.isAlive()) tree.removeOnPreDrawListener(this);
            View viewport = pager.get();
            if (viewport != null) viewport.removeOnAttachStateChangeListener(this);
            View space = bottom.get();
            if (applied && space != null && space.getVisibility() == View.GONE) {
                space.setVisibility(nativeVisibility);
            }
        }
    }
}
