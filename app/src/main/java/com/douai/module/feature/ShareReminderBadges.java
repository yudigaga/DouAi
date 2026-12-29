package com.douai.module.feature;

import android.graphics.Canvas;
import android.graphics.Color;
import android.graphics.ColorFilter;
import android.graphics.Paint;
import android.graphics.PixelFormat;
import android.graphics.Rect;
import android.graphics.drawable.Drawable;
import android.view.View;

import java.lang.ref.WeakReference;
import java.util.ArrayList;
import java.util.WeakHashMap;

import static com.douai.module.feature.HostTargets.read;

/** A drawable in the avatar overlay leaves native selection, labels and touch handling intact. */
final class ShareReminderBadges {
    private final ShareReminder reminders;
    private final WeakHashMap<View, WeakReference<Badge>> rows = new WeakHashMap<>();

    ShareReminderBadges(ShareReminder reminders) { this.reminders = reminders; }

    void bind(Object holder, Object contact, boolean modern) {
        if (!(read(holder, "f") instanceof View avatar)) return;
        unbind(avatar);
        if (read(holder, modern ? "b" : "d") != contact) return;
        Object pkg = read(read(holder, modern ? "d" : "a"), "f");
        if (!PlaybackBookmarkStore.id(AnalyticsImShareHook.aid(pkg)) || !reminders.canBind(contact)) return;
        Badge badge = new Badge(holder, contact, pkg, modern);
        rows.put(avatar, new WeakReference<>(badge));
        avatar.addOnAttachStateChangeListener(badge);
        avatar.addOnLayoutChangeListener(badge);
        badge.update(avatar);
    }

    void unbind(View avatar) {
        WeakReference<Badge> ref = rows.remove(avatar);
        Badge badge = ref == null ? null : ref.get();
        if (badge != null) {
            avatar.removeOnAttachStateChangeListener(badge);
            avatar.removeOnLayoutChangeListener(badge);
            badge.hide(avatar);
        }
    }

    void clear() {
        for (View avatar : new ArrayList<>(rows.keySet())) unbind(avatar);
    }

    void refresh() {
        for (View avatar : new ArrayList<>(rows.keySet())) {
            WeakReference<Badge> ref = rows.get(avatar);
            Badge badge = ref == null ? null : ref.get();
            if (badge != null) badge.update(avatar);
        }
    }

    private final class Badge extends Drawable implements View.OnAttachStateChangeListener, View.OnLayoutChangeListener {
        private static final String LABEL = "今天发过";
        private final WeakReference<Object> owner, contact, pkg;
        private final boolean modern;
        private final Paint paint = new Paint(Paint.ANTI_ALIAS_FLAG);
        private boolean visible;

        Badge(Object owner, Object contact, Object pkg, boolean modern) {
            this.owner = new WeakReference<>(owner);
            this.contact = new WeakReference<>(contact);
            this.pkg = new WeakReference<>(pkg);
            this.modern = modern;
        }

        void update(View avatar) {
            Object holder = owner.get(), user = contact.get(), share = pkg.get();
            if (holder == null || user == null || share == null || read(holder, "f") != avatar
                    || read(holder, modern ? "b" : "d") != user || read(read(holder, modern ? "d" : "a"), "f") != share) {
                unbind(avatar);
                return;
            }
            int width = avatar.getWidth(), height = avatar.getHeight();
            if (!avatar.isAttachedToWindow() || width <= 0 || height <= 0
                    || !reminders.sentToday(AnalyticsImShareHook.aid(share), user)) {
                hide(avatar);
                return;
            }
            float density = avatar.getResources().getDisplayMetrics().density;
            paint.setTextSize(Math.min(11 * density, Math.min(width / 4.5f, height / 4f)));
            int band = Math.round(paint.getTextSize() * 1.45f);
            setBounds(0, height - band, width, height);
            if (!visible) {
                avatar.getOverlay().add(this);
                visible = true;
            }
        }

        void hide(View avatar) {
            if (visible) avatar.getOverlay().remove(this);
            visible = false;
        }

        @Override public void onViewAttachedToWindow(View view) { ShareReminder.observe(() -> update(view)); }
        @Override public void onViewDetachedFromWindow(View view) { ShareReminder.observe(() -> hide(view)); }
        @Override public void onLayoutChange(View v, int l, int t, int r, int b, int ol, int ot, int or, int ob) {
            ShareReminder.observe(() -> update(v));
        }

        @Override public void draw(Canvas canvas) {
            Rect bounds = getBounds();
            float radius = bounds.height() / 2f;
            paint.setColor(0xe61e4540);
            canvas.drawRoundRect(bounds.left, bounds.top, bounds.right, bounds.bottom, radius, radius, paint);
            paint.setColor(Color.WHITE);
            paint.setTextAlign(Paint.Align.CENTER);
            canvas.drawText(LABEL, bounds.exactCenterX(), bounds.exactCenterY() - (paint.ascent() + paint.descent()) / 2, paint);
        }

        @Override public void setAlpha(int alpha) { paint.setAlpha(alpha); }
        @Override public void setColorFilter(ColorFilter filter) { paint.setColorFilter(filter); }
        @Override public int getOpacity() { return PixelFormat.TRANSLUCENT; }
    }
}
