package com.douai.module.feature;

import android.app.Activity;
import android.graphics.Bitmap;
import android.graphics.Canvas;
import android.graphics.Color;
import android.graphics.Paint;
import android.graphics.drawable.GradientDrawable;
import android.view.Gravity;
import android.view.View;
import android.widget.FrameLayout;
import android.widget.TextView;

import org.junit.Test;
import org.junit.runner.RunWith;
import org.robolectric.Robolectric;
import org.robolectric.RobolectricTestRunner;
import org.robolectric.annotation.Config;
import org.robolectric.annotation.GraphicsMode;
import org.robolectric.annotation.LooperMode;

import java.io.File;
import java.io.FileOutputStream;
import java.util.List;

import static com.douai.module.feature.AnalyticsImShareHookTest.*;
import static org.junit.Assert.*;

@RunWith(RobolectricTestRunner.class)
@Config(manifest = Config.NONE, sdk = 28, qualifiers = "xhdpi")
@LooperMode(LooperMode.Mode.PAUSED)
@GraphicsMode(GraphicsMode.Mode.NATIVE)
public final class ShareReminderBadgesTest {
    static final class Holder {
        Object a, b, d;
        final View f;
        Holder(View avatar) { f = avatar; }
    }
    static final class Model {
        final SharePackage f;
        Model(SharePackage pkg) { f = pkg; }
    }

    @Test public void groupSelfAndUnknownRowsReleaseThePreviousAvatarListeners() throws Exception {
        Activity owner = Robolectric.buildActivity(Activity.class).setup().visible().get();
        try (Reminders test = new Reminders()) {
            var avatar = new View(owner) {
                int listeners;
                @Override public void addOnLayoutChangeListener(OnLayoutChangeListener listener) {
                    super.addOnLayoutChangeListener(listener);
                    listeners++;
                }
                @Override public void removeOnLayoutChangeListener(OnLayoutChangeListener listener) {
                    super.removeOnLayoutChangeListener(listener);
                    listeners--;
                }
            };
            Holder holder = new Holder(avatar);
            holder.d = new Model(new SharePackage("101"));
            for (Object other : List.of(new Object(), new User(test.account), new User(""))) {
                holder.b = new User("51");
                test.reminder.badges.bind(holder, holder.b, true);
                assertEquals(1, avatar.listeners);
                holder.b = other;
                test.reminder.badges.bind(holder, other, true);
                assertEquals(0, avatar.listeners);
            }
        } finally {
            owner.finish();
        }
    }

    @Test public void bothRowsKeepTheOriginalAvatarClickableAndClearItOnReuseOrShutdown() throws Exception {
        Activity owner = Robolectric.buildActivity(Activity.class).setup().visible().get();
        try (Reminders test = new Reminders()) {
            TextView avatar = new TextView(owner);
            avatar.setBackgroundColor(Color.WHITE);
            owner.setContentView(avatar, new FrameLayout.LayoutParams(128, 128));
            View decor = owner.getWindow().getDecorView();
            decor.measure(View.MeasureSpec.makeMeasureSpec(480, View.MeasureSpec.EXACTLY),
                    View.MeasureSpec.makeMeasureSpec(800, View.MeasureSpec.EXACTLY));
            decor.layout(0, 0, 480, 800);
            int[] taps = {0};
            avatar.setOnClickListener(v -> taps[0]++);
            User user = new User("51");
            SharePackage pkg = new SharePackage("101");
            Message message = new Message(new Session(pkg, List.of(user)), 1, 1);
            ShareReminder reminder = test.reminder;
            ShareReminder.Ticket ticket = reminder.capture("101", List.of(user)).get(0);
            reminder.accepted(ticket, "101", user, message, User.conversation("51"));
            Holder holder = new Holder(avatar);
            holder.a = new Model(pkg);
            holder.d = user;
            reminder.badges.bind(holder, user, false);
            assertTrue(hasBadge(avatar));
            String path = System.getenv("DOUAI_CHAT_SCREENSHOTS");
            Bitmap preview = path == null ? null : Bitmap.createBitmap(480, 268, Bitmap.Config.ARGB_8888);
            if (preview != null) {
                preview.eraseColor(Color.WHITE);
                drawContact(preview, avatar, 56, "小北", 0xff407d75);
            }
            assertTrue(avatar.performClick());
            assertEquals(1, taps[0]);
            holder.d = new User("52");
            reminder.badges.bind(holder, holder.d, false);
            assertFalse(hasBadge(avatar));
            if (preview != null) {
                drawContact(preview, avatar, 296, "阿禾", 0xff7079a3);
                File directory = new File(path);
                assertTrue(directory.isDirectory() || directory.mkdirs());
                try (FileOutputStream output = new FileOutputStream(new File(directory, "share-reminder.png"))) {
                    assertTrue(preview.compress(Bitmap.CompressFormat.PNG, 100, output));
                }
                preview.recycle();
            }
            holder.b = user;
            holder.d = new Model(new SharePackage("202"));
            reminder.badges.bind(holder, user, true);
            assertFalse(hasBadge(avatar));
            holder.d = new Model(pkg);
            reminder.badges.bind(holder, user, true);
            assertTrue(hasBadge(avatar));
            reminder.setEnabled(false);
            assertFalse(hasBadge(avatar));
        } finally {
            owner.finish();
        }
    }

    private static void drawContact(Bitmap preview, TextView avatar, int left, String name, int color) {
        GradientDrawable circle = new GradientDrawable();
        circle.setShape(GradientDrawable.OVAL);
        circle.setColor(color);
        avatar.setBackground(circle);
        avatar.setGravity(Gravity.CENTER);
        avatar.setTextColor(Color.WHITE);
        avatar.setTextSize(22);
        avatar.setText(name.substring(0, 1));
        avatar.measure(View.MeasureSpec.makeMeasureSpec(128, View.MeasureSpec.EXACTLY),
                View.MeasureSpec.makeMeasureSpec(128, View.MeasureSpec.EXACTLY));
        avatar.layout(0, 0, 128, 128);
        Canvas canvas = new Canvas(preview);
        canvas.translate(left, 40);
        avatar.draw(canvas);
        Paint label = new Paint(Paint.ANTI_ALIAS_FLAG);
        label.setColor(0xff25323a);
        label.setTextAlign(Paint.Align.CENTER);
        label.setTextSize(26);
        canvas.drawText(name, 64, 178, label);
        avatar.setText("");
        avatar.setBackgroundColor(Color.WHITE);
    }

    private static boolean hasBadge(View view) {
        Bitmap bitmap = Bitmap.createBitmap(view.getWidth(), view.getHeight(), Bitmap.Config.ARGB_8888);
        view.draw(new Canvas(bitmap));
        int count = 0;
        for (int y = bitmap.getHeight() / 2; y < bitmap.getHeight(); y++) {
            for (int x = 0; x < bitmap.getWidth(); x++) if (Color.red(bitmap.getPixel(x, y)) < 120) count++;
        }
        return count > 60;
    }
}
