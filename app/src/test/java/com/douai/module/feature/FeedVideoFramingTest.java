package com.douai.module.feature;

import android.app.Activity;
import android.view.Gravity;
import android.view.MotionEvent;
import android.view.View;
import android.view.SurfaceView;
import android.view.TextureView;
import android.view.ViewGroup;
import android.view.ViewTreeObserver;
import android.view.WindowInsets;
import android.graphics.Insets;
import android.graphics.Bitmap;
import android.graphics.Color;
import android.graphics.Matrix;
import android.graphics.Rect;
import android.widget.FrameLayout;
import com.douai.module.config.VideoCropSettings;
import com.douai.module.config.VideoCropSettings.Mode;
import com.douai.module.scan.HostAdaptation;
import com.douai.module.scan.HostScanReport;
import com.douai.module.scan.RuleScanResult;
import com.ss.android.ugc.aweme.feed.adapter.IFeedPlayerView;
import java.util.ArrayList;
import java.util.List;
import org.junit.Test;
import org.junit.runner.RunWith;
import org.robolectric.Robolectric;
import org.robolectric.RobolectricTestRunner;
import org.robolectric.annotation.Config;
import static org.junit.Assert.*;

@RunWith(RobolectricTestRunner.class) @Config(manifest=Config.NONE,sdk=35)
public class FeedVideoFramingTest {
    @Test public void glassReadsOnlyTheCurrentNativePlayerWhileCommentsAreOpenAndFramingIsOff() throws Throwable {
        HostAdaptation.Profile previous = HostAdaptation.currentProfile();
        HostAdaptation.setCurrentProfile(HostAdaptation.PROFILE_413);
        try (FramingFixture fixture = new FramingFixture()) {
            fixture.holder.w.setId(0x7f0ad2c7);
            fixture.framing.setEnabled(false);
            Panel panel = fixture.holder.A2.mFeedContext;
            panel.L0.open = true;
            View decor = fixture.activity.getWindow().getDecorView();
            SurfaceView other = new SurfaceView(fixture.activity);
            fixture.activity.addContentView(other, new FrameLayout.LayoutParams(900, 1200));
            other.layout(0, 0, 900, 1200);
            fixture.select();

            assertSame(fixture.surface, FeedVideoFraming.glassMedia(decor));
            assertSame(fixture.holder.work, FeedVideoFraming.glassWork(fixture.surface));
            assertNull(FeedVideoFraming.glassWork(other));
            assertNull(FeedVideoFraming.glassMedia(new FrameLayout(fixture.activity)));

            panel.current = new Holder();
            assertNull(FeedVideoFraming.glassMedia(decor));
            assertNull(FeedVideoFraming.glassWork(fixture.surface));
        } finally {
            HostAdaptation.setCurrentProfile(previous);
        }
    }

    @Test public void host413FramesTheSelectedRendererUsingTheA2Binding() throws Throwable {
        HostAdaptation.Profile previous = HostAdaptation.currentProfile();
        HostAdaptation.setCurrentProfile(HostAdaptation.PROFILE_413);
        try (FramingFixture f = new FramingFixture()) {
            assertNull(f.holder.B2.mFeedContext.current);
            assertSame(f.holder, f.holder.A2.mFeedContext.current);
            f.selectFramed();
            f.framing.setEnabled(false);
            assertEquals(1f, f.surface.getScaleY(), 0f);
        } finally {
            HostAdaptation.setCurrentProfile(previous);
        }
    }

    @Test public void glassFollowsTheNativeCurrentCardBeforeItsSelectionHookArrives() throws Throwable {
        HostAdaptation.Profile previous = HostAdaptation.currentProfile();
        HostAdaptation.setCurrentProfile(HostAdaptation.PROFILE_413);
        try (FramingFixture fixture = new FramingFixture(true)) {
            fixture.framing.setEnabled(false);
            fixture.holder.w.setId(0x7f0ad2c7);
            Holder next = fixture.nextCard();
            next.w.setId(0x7f0ad2c7);
            Panel panel = fixture.holder.A2.mFeedContext;
            next.A2.mFeedContext = panel;
            View decor = fixture.activity.getWindow().getDecorView();
            fixture.select();

            panel.current = next;
            assertSame(next.player.getVideoView(), FeedVideoFraming.glassMedia(decor));
            assertSame(next.work, FeedVideoFraming.glassWork(next.player.getVideoView()));
            assertNull(FeedVideoFraming.glassWork(fixture.surface));

            panel.current = fixture.holder;
            assertSame(fixture.surface, FeedVideoFraming.glassMedia(decor));
            assertNull(FeedVideoFraming.glassWork(next.player.getVideoView()));
        } finally {
            HostAdaptation.setCurrentProfile(previous);
        }
    }

    @Test public void pausedGlassChecksTheSelectedWorkOncePerPollAndRechecksDuringCapture() throws Throwable {
        HostAdaptation.Profile previous = HostAdaptation.currentProfile();
        HostAdaptation.setCurrentProfile(HostAdaptation.PROFILE_413);
        try (FramingFixture fixture = new FramingFixture(true)) {
            fixture.framing.setEnabled(false);
            fixture.holder.w.setId(0x7f0ad2c7);
            TestTexture first = addTexture(fixture);
            TestTexture next = addTexture(fixture);
            fixture.holder.player = () -> first;
            fixture.select();
            View decor = fixture.activity.getWindow().getDecorView();
            long[] time = {0};
            Object state = new Object();
            try (LiquidGlassBackdrop backdrop = new LiquidGlassBackdrop(decor, ignored -> { },
                    (surface, target, listener, handler) -> fail("Textures must not request PixelCopy"), () -> time[0])) {
                backdrop.setSource(first);
                backdrop.refresh(view -> state, FeedVideoFraming.glassFeed(decor));
                assertEquals(1, first.copies);

                int before = fixture.holder.workReads;
                for (int i = 0; i < 375; i++) {
                    time[0] += 80;
                    assertSame(first, FeedVideoFraming.glassMedia(decor));
                    backdrop.refresh(view -> state);
                }
                assertEquals(750, fixture.holder.workReads - before);

                before = fixture.holder.workReads;
                for (int i = 0; i < 375; i++) {
                    time[0] += 80;
                    backdrop.refresh(view -> state, FeedVideoFraming.glassFeed(decor));
                }
                assertEquals(375, fixture.holder.workReads - before);
                assertEquals(1, first.copies);

                backdrop.invalidatePausedSample();
                first.onCopy = () -> fixture.holder.player = () -> next;
                time[0] += 80;
                backdrop.setSource(null);
                backdrop.setSource(first);
                backdrop.refresh(view -> state, FeedVideoFraming.glassFeed(decor));
                assertEquals(2, first.copies);
                assertNull(backdrop.frame());

                FeedVideoFraming.GlassFeed current = FeedVideoFraming.glassFeed(decor);
                assertSame(next, current.render());
                backdrop.setSource(next);
                backdrop.refresh(view -> state, current);
                assertEquals(1, next.copies);
                assertNotNull(backdrop.frame());
            }
        } finally {
            HostAdaptation.setCurrentProfile(previous);
        }
    }

    private static TestTexture addTexture(FramingFixture fixture) {
        TestTexture texture = new TestTexture(fixture.activity);
        fixture.holder.w.addView(texture, new FrameLayout.LayoutParams(270, 480));
        texture.layout(0, 60, 270, 540);
        return texture;
    }

    private static final class TestTexture extends TextureView {
        int copies;
        Runnable onCopy;

        TestTexture(Activity activity) { super(activity); }
        @Override public boolean isAvailable() { return true; }
        @Override public Bitmap getBitmap(Bitmap target) {
            copies++;
            if (onCopy != null) onCopy.run();
            target.eraseColor(Color.BLUE);
            return target;
        }
    }

    @Test public void fixedPortraitCropUpdatesEvenWhenTheViewportAlreadyFitsTheVideo() throws Throwable {
        try (FramingFixture f = new FramingFixture()) {
            f.holder.w.layout(0, 0, 270, 480);
            f.surface.layout(0, 0, 270, 480);
            f.select();
            ViewTreeObserver tree = f.holder.w.getViewTreeObserver();
            tree.dispatchOnPreDraw();
            assertEquals(1f, f.surface.getScaleX(), 0f);

            f.framing.setCropSettings(new VideoCropSettings(true,Mode.CROP_10,Mode.AUTO));
            tree.dispatchOnPreDraw();
            assertEquals(1.25f, f.surface.getScaleX(), 0f);
            assertEquals(1.25f, f.surface.getScaleY(), 0f);
            f.framing.setCropSettings(new VideoCropSettings(true,Mode.CROP_12_5,Mode.AUTO));
            tree.dispatchOnPreDraw();
            assertEquals(4f/3f, f.surface.getScaleY(), 0f);
            assertEquals(0f, f.surface.getTranslationY(), 0f);
            f.framing.setCropSettings(new VideoCropSettings(true,Mode.OFF,Mode.AUTO));
            tree.dispatchOnPreDraw();
            assertEquals(1f, f.surface.getScaleX(), 0f);
            assertEquals(1f, f.surface.getScaleY(), 0f);
        }
    }

    @Test @Config(qualifiers="w360dp-h800dp-port")
    public void changingOrientationModesReframesTheSelectedAndPreparedCardsAndRestoresTheirGutter() throws Throwable {
        HostAdaptation.Profile previous = HostAdaptation.currentProfile();
        HostAdaptation.setCurrentProfile(HostAdaptation.PROFILE_413);
        try (FramingFixture f = new FramingFixture(true, true)) {
            f.selectFramed();
            Holder next = f.nextCard();
            next.A2.mFeedContext = f.holder.A2.mFeedContext;
            View media = next.player.getVideoView();
            media.setLayoutParams(new FrameLayout.LayoutParams(270,150,Gravity.CENTER));
            next.w.measure(View.MeasureSpec.makeMeasureSpec(270,View.MeasureSpec.EXACTLY),
                    View.MeasureSpec.makeMeasureSpec(600,View.MeasureSpec.EXACTLY));
            next.w.layout(0,600,270,1200);
            f.bind(next,new Work(new Video(270,150)));
            ViewTreeObserver tree = f.pager.getViewTreeObserver();
            tree.dispatchOnPreDraw();
            assertEquals(4f/3f, media.getScaleY(), 0f);

            f.framing.setCropSettings(new VideoCropSettings(true,Mode.OFF,Mode.OFF));
            tree.dispatchOnPreDraw();
            assertEquals(1f, media.getScaleY(), 0f);
            f.framing.setCropSettings(new VideoCropSettings(true,Mode.OFF,Mode.CROP_10));
            tree.dispatchOnPreDraw();
            assertEquals(1f, f.surface.getScaleY(), 0f);
            assertEquals(View.VISIBLE, f.holder.A2.mFeedContext.j.getVisibility());
            assertEquals(1.25f, media.getScaleX(), 0f);

            next.w.layout(0,0,270,600);
            next.A2.mFeedContext.current = next;
            f.harness.invoke(Holder.class.getMethod("selected"), next);
            tree.dispatchOnPreDraw();
            assertEquals(150,media.getHeight());
            assertEquals(1.25f, media.getScaleX(), 0f);
            assertEquals(View.GONE, f.holder.A2.mFeedContext.j.getVisibility());
            f.framing.setCropSettings(new VideoCropSettings(true,Mode.AUTO,Mode.OFF));
            tree.dispatchOnPreDraw();
            assertEquals(1f, media.getScaleX(), 0f);
            assertEquals(View.VISIBLE, f.holder.A2.mFeedContext.j.getVisibility());
        } finally { HostAdaptation.setCurrentProfile(previous); }
    }

    @Test public void host413ReleasesThePagerGutterWithinTheSharedCropLimit() throws Throwable {
        HostAdaptation.Profile previous = HostAdaptation.currentProfile();
        HostAdaptation.setCurrentProfile(HostAdaptation.PROFILE_413);
        try (FramingFixture f = new FramingFixture(true, true)) {
            f.holder.work = new Work(new Video(270, 150));
            f.surface.layout(0, 225, 270, 375);
            f.surface.setPivotY(75f);

            f.select();
            ViewTreeObserver tree = f.holder.w.getViewTreeObserver();
            tree.dispatchOnPreDraw();
            assertEquals(View.GONE, f.holder.A2.mFeedContext.j.getVisibility());
            assertEquals(4f/3f, f.surface.getScaleY(), 0f);

            f.pager.layout(0, 0, 270, 640);
            f.holder.w.layout(0, 0, 270, 640);
            f.surface.layout(0, 245, 270, 395);
            tree.dispatchOnGlobalLayout();
            tree.dispatchOnPreDraw();
            assertEquals(View.GONE, f.holder.A2.mFeedContext.j.getVisibility());
            assertEquals(4f/3f, f.surface.getScaleY(), 0f);
            assertEquals(0f, f.surface.getTranslationY(), 0f);

            f.pager.insets = new WindowInsets.Builder()
                    .setVisible(WindowInsets.Type.navigationBars(), true).build();
            tree.dispatchOnPreDraw();
            assertEquals(View.VISIBLE, f.holder.A2.mFeedContext.j.getVisibility());
        } finally {
            HostAdaptation.setCurrentProfile(previous);
        }
    }

    @Test public void host413SuppressesNativeColourBandsEvenWhenTheCropLimitLeavesSpace() throws Throwable {
        HostAdaptation.Profile previous = HostAdaptation.currentProfile();
        HostAdaptation.setCurrentProfile(HostAdaptation.PROFILE_413);
        try (FramingFixture f = new FramingFixture()) {
            f.holder.w.setId(0x7f0ad2c7);
            var overlay = new com.ss.android.ugc.aweme.view.MeasureOnceCheckDrawChildRelativeLayout(f.activity);
            overlay.setId(0x7f0a3f3c);
            FrameLayout colours = new FrameLayout(f.activity);
            colours.setId(0x7f0a3eed);
            overlay.addView(colours, new android.widget.RelativeLayout.LayoutParams(-1, -1));
            f.holder.w.addView(overlay, new FrameLayout.LayoutParams(-1, -1));
            android.graphics.Bitmap bitmap = android.graphics.Bitmap.createBitmap(2, 2, android.graphics.Bitmap.Config.ARGB_8888);
            addNativeBand(colours, bitmap, 270, Gravity.TOP);
            addNativeBand(colours, bitmap, 270, Gravity.BOTTOM);
            overlay.layout(0, 0, 270, 600);
            colours.layout(0, 0, 270, 600);

            var tree = f.selectFramed();
            assertEquals(0f, colours.getTransitionAlpha(), 0f);

            f.holder.work = new Work(new Video(270, 360));
            f.surface.layout(0, 120, 270, 480);
            tree.dispatchOnGlobalLayout();
            tree.dispatchOnPreDraw();
            assertEquals(4f/3f, f.surface.getScaleY(), 0f);
            assertEquals(0f, colours.getTransitionAlpha(), 0f);
        } finally {
            HostAdaptation.setCurrentProfile(previous);
        }
    }

    @Test @Config(qualifiers="w360dp-h800dp-port")
    public void host413SuppressesBandsOnAnAlreadyFilledNativeRendererAndRestoresOnDisable() throws Throwable {
        HostAdaptation.Profile previous = HostAdaptation.currentProfile();
        HostAdaptation.setCurrentProfile(HostAdaptation.PROFILE_413);
        try (FramingFixture f = new FramingFixture()) {
            f.holder.w.setId(0x7f0ad2c7);
            f.holder.work = new Work(new Video(1080, 1920));
            f.surface.layout(-34, 0, 304, 600);
            var overlay = new com.ss.android.ugc.aweme.view.MeasureOnceCheckDrawChildRelativeLayout(f.activity);
            overlay.setId(0x7f0a3f3c);
            FrameLayout colours = new FrameLayout(f.activity);
            colours.setId(0x7f0a3eed);
            overlay.addView(colours, new android.widget.RelativeLayout.LayoutParams(-1, -1));
            f.holder.w.addView(overlay, new FrameLayout.LayoutParams(-1, -1));
            android.graphics.Bitmap bitmap = android.graphics.Bitmap.createBitmap(2, 2, android.graphics.Bitmap.Config.ARGB_8888);
            addNativeBand(colours, bitmap, 338, Gravity.TOP);
            addNativeBand(colours, bitmap, 338, Gravity.BOTTOM);
            overlay.layout(0, 0, 270, 600);
            colours.layout(0, 0, 270, 600);

            f.select();
            f.holder.w.getViewTreeObserver().dispatchOnPreDraw();
            assertEquals(1f, f.surface.getScaleX(), 0f);
            assertEquals(1f, f.surface.getScaleY(), 0f);
            assertEquals(0f, f.surface.getTranslationX(), 0f);
            assertEquals(0f, f.surface.getTranslationY(), 0f);
            assertEquals(0f, colours.getTransitionAlpha(), 0f);

            f.framing.setEnabled(false);
            assertEquals(1f, colours.getTransitionAlpha(), 0f);
        } finally {
            HostAdaptation.setCurrentProfile(previous);
        }
    }

    @Test public void host413HidesTheLandscapeBackgroundWithoutResizingTheNativeSurface() throws Throwable {
        HostAdaptation.Profile previous = HostAdaptation.currentProfile();
        HostAdaptation.setCurrentProfile(HostAdaptation.PROFILE_413);
        try (FramingFixture f = new FramingFixture()) {
            f.holder.w.setId(0x7f0ad2c7);
            f.holder.work = new Work(new Video(1920, 1080));
            f.surface.layout(0, 100, 270, 252);
            f.surface.setPivotY(76);
            android.widget.ImageView colour = new androidx.appcompat.widget.AppCompatImageView(f.activity);
            colour.setId(0x7f0a3efe);
            colour.setScaleType(android.widget.ImageView.ScaleType.CENTER_CROP);
            colour.setBackgroundColor(0xff3c282d);
            f.holder.w.addView(colour, 0, new FrameLayout.LayoutParams(-1, -1));
            colour.layout(0, 0, 270, 600);
            View control = new View(f.activity);
            f.holder.w.addView(control);

            f.select();
            f.holder.w.getViewTreeObserver().dispatchOnPreDraw();
            assertEquals(0f, colour.getTransitionAlpha(), 0f);
            assertEquals(View.VISIBLE, colour.getVisibility());
            assertEquals(1f, control.getTransitionAlpha(), 0f);
            assertEquals(4f/3f, f.surface.getScaleY(), 0f);
            assertEquals(152, f.surface.getHeight());

            f.framing.setEnabled(false);
            assertEquals(1f, colour.getTransitionAlpha(), 0f);
            assertEquals(0xff3c282d, ((android.graphics.drawable.ColorDrawable) colour.getBackground()).getColor());
        } finally {
            HostAdaptation.setCurrentProfile(previous);
        }
    }

    @Test @Config(qualifiers="w360dp-h800dp-port")
    public void host413KeepsAnUntranslatedHorizontalColourLeaseWhileThePreviousCardIsVisible() throws Throwable {
        HostAdaptation.Profile previous = HostAdaptation.currentProfile();
        HostAdaptation.setCurrentProfile(HostAdaptation.PROFILE_413);
        try (FramingFixture f = new FramingFixture(true)) {
            ViewTreeObserver tree = f.selectFramed();
            Holder next = f.nextCard();
            next.A2.mFeedContext = f.holder.A2.mFeedContext;
            next.work = new Work(new Video(1920, 1080));
            next.w.setId(0x7f0ad2c7);
            f.holder.w.layout(0, -300, 270, 300);
            next.w.layout(0, 300, 270, 900);
            View renderer = next.getFeedPlayerView().getVideoView();
            renderer.layout(-45, 199, 315, 401);
            android.widget.ImageView colour = new androidx.appcompat.widget.AppCompatImageView(f.activity);
            colour.setId(0x7f0a3efe);
            colour.setScaleType(android.widget.ImageView.ScaleType.CENTER_CROP);
            colour.setBackgroundColor(0xff3c282d);
            next.w.addView(colour, 0, new FrameLayout.LayoutParams(-1, -1));
            colour.layout(0, 0, 270, 600);

            next.A2.mFeedContext.current = next;
            f.harness.invoke(Holder.class.getMethod("selected"), next);
            tree.dispatchOnPreDraw();
            assertEquals("The previous visible card still owns its framing", 1.25f, f.surface.getScaleX(), 0f);
            assertEquals(1f, renderer.getScaleY(), 0f);
            assertEquals(0f, renderer.getTranslationY(), 0f);
            assertEquals(0f, colour.getTransitionAlpha(), 0f);

            tree.dispatchOnGlobalLayout();
            tree.dispatchOnPreDraw();
            assertEquals(1.25f, f.surface.getScaleX(), 0f);
            assertEquals(0f, colour.getTransitionAlpha(), 0f);

            f.framing.setEnabled(false);
            assertEquals(1f, colour.getTransitionAlpha(), 0f);
            assertEquals(1f, f.surface.getScaleX(), 0f);
        } finally {
            HostAdaptation.setCurrentProfile(previous);
        }
    }

    @Test public void host413KeepsLateNativeBandsHiddenWhenTheRendererChangesWidth() throws Throwable {
        HostAdaptation.Profile previous = HostAdaptation.currentProfile();
        HostAdaptation.setCurrentProfile(HostAdaptation.PROFILE_413);
        try (FramingFixture f = new FramingFixture()) {
            f.holder.w.setId(0x7f0ad2c7);
            var overlay = new com.ss.android.ugc.aweme.view.MeasureOnceCheckDrawChildRelativeLayout(f.activity);
            overlay.setId(0x7f0a3f3c);
            FrameLayout colours = new FrameLayout(f.activity);
            colours.setId(0x7f0a3eed);
            overlay.addView(colours, new android.widget.RelativeLayout.LayoutParams(-1, -1));
            f.holder.w.addView(overlay, new FrameLayout.LayoutParams(-1, -1));
            overlay.layout(0, 0, 270, 600);
            colours.layout(0, 0, 270, 600);
            android.graphics.Bitmap bitmap = android.graphics.Bitmap.createBitmap(2, 2, android.graphics.Bitmap.Config.ARGB_8888);
            addNativeBand(colours, bitmap, 270, Gravity.TOP);
            ViewTreeObserver tree = f.selectFramed();
            assertEquals(0f, colours.getTransitionAlpha(), 0f);

            f.surface.layout(-34, 0, 304, 600);
            addNativeBand(colours, bitmap, 270, Gravity.BOTTOM);
            addNativeBand(colours, bitmap, 338, Gravity.TOP);
            addNativeBand(colours, bitmap, 338, Gravity.BOTTOM);
            tree.dispatchOnGlobalLayout();
            tree.dispatchOnPreDraw();
            assertEquals(0f, colours.getTransitionAlpha(), 0f);
            assertEquals(1f, f.surface.getScaleX(), 0f);

            f.framing.setEnabled(false);
            assertEquals(1f, colours.getTransitionAlpha(), 0f);
            assertEquals(4, colours.getChildCount());
        } finally {
            HostAdaptation.setCurrentProfile(previous);
        }
    }

    private static void addNativeBand(FrameLayout colours, android.graphics.Bitmap bitmap, int width, int edge) {
        var band = new android.widget.ImageView(colours.getContext());
        band.setImageBitmap(bitmap);
        band.setScaleType(android.widget.ImageView.ScaleType.CENTER_CROP);
        colours.addView(band, new FrameLayout.LayoutParams(width, 60, edge | Gravity.CENTER_HORIZONTAL));
    }

    @Test public void host413OnlyReleasesAFullWidthVerifiedPagerReservationWithHiddenSystemBars() {
        Activity activity = Robolectric.buildActivity(Activity.class).setup().get();
        FrameLayout wrapper = new FrameLayout(activity);
        wrapper.setId(0x7f0ad352);
        FrameLayout pager = new FrameLayout(activity);
        pager.setId(0x7f0acc69);
        View bottom = new View(activity);
        bottom.setId(0x7f0a0bed);
        View card = new View(activity);
        pager.addView(card);
        wrapper.addView(pager);
        wrapper.addView(bottom);
        wrapper.layout(0, 0, 1440, 3200);
        pager.layout(0, 0, 1440, 3016);
        card.layout(0, 0, 1440, 3016);
        bottom.layout(0, 3016, 1440, 3200);
        WindowInsets hidden = new WindowInsets.Builder()
                .setInsets(WindowInsets.Type.navigationBars(), Insets.NONE)
                .setVisible(WindowInsets.Type.navigationBars(), false).build();
        WindowInsets visible = new WindowInsets.Builder()
                .setInsets(WindowInsets.Type.navigationBars(), Insets.of(0, 0, 0, 184))
                .setVisible(WindowInsets.Type.navigationBars(), true).build();
        assertTrue(FeedBottomSpace.isReservation(card, pager, bottom, hidden));
        assertFalse(FeedBottomSpace.isReservation(card, pager, bottom, visible));
        assertFalse(FeedBottomSpace.isReservation(card, pager, bottom, null));
        assertFalse(FeedBottomSpace.isReservation(new View(activity), pager, bottom, hidden));
        bottom.layout(0, 3020, 1440, 3200);
        assertFalse(FeedBottomSpace.isReservation(card, pager, bottom, hidden));
        bottom.layout(6, 3016, 1440, 3200);
        assertFalse(FeedBottomSpace.isReservation(card, pager, bottom, hidden));
        activity.finish();
    }

    @Test public void host413RestoresBottomSpaceWhenSelectionOrNavigationOwnershipEnds() {
        Activity activity = Robolectric.buildActivity(Activity.class).setup().visible().get();
        FrameLayout wrapper = new FrameLayout(activity);
        wrapper.setId(0x7f0ad352);
        WindowInsets hidden = new WindowInsets.Builder()
                .setInsets(WindowInsets.Type.navigationBars(), Insets.NONE)
                .setVisible(WindowInsets.Type.navigationBars(), false).build();
        WindowInsets visible = new WindowInsets.Builder()
                .setInsets(WindowInsets.Type.navigationBars(), Insets.of(0, 0, 0, 184))
                .setVisible(WindowInsets.Type.navigationBars(), true).build();
        WindowInsets[] insets = { hidden };
        int[] windowVisibility = { View.VISIBLE };
        FrameLayout pager = new FrameLayout(activity) {
            @Override public WindowInsets getRootWindowInsets() { return insets[0]; }
            @Override public int getWindowVisibility() { return windowVisibility[0]; }
        };
        pager.setId(0x7f0acc69);
        View bottom = new View(activity);
        bottom.setId(0x7f0a0bed);
        View card = new View(activity);
        pager.addView(card);
        wrapper.addView(pager);
        wrapper.addView(bottom);
        activity.setContentView(wrapper);
        org.robolectric.shadows.ShadowLooper.idleMainLooper();
        assertTrue(pager.isAttachedToWindow());
        assertTrue(pager.isShown());
        assertEquals(View.VISIBLE, pager.getWindowVisibility());
        wrapper.layout(0, 0, 1440, 3200);
        pager.layout(0, 0, 1440, 3016);
        card.layout(0, 0, 1440, 3016);
        bottom.layout(0, 3016, 1440, 3200);

        Object feed = new Object();
        boolean[] compatible = { true };
        FeedBottomSpace space = new FeedBottomSpace(() -> true,
                (owner, viewport, spacer) -> owner == feed && viewport == pager && spacer == bottom && compatible[0]);
        try {
            space.observe(feed, card, pager, bottom);
            assertEquals(View.GONE, bottom.getVisibility());
            card.getViewTreeObserver().dispatchOnPreDraw();
            assertEquals(View.GONE, bottom.getVisibility());

            View nextCard = new View(activity);
            pager.addView(nextCard);
            pager.removeView(card);
            pager.layout(0, 0, 1440, 3200);
            nextCard.layout(0, 0, 1440, 3200);
            space.observe(feed, nextCard, pager, bottom);
            assertEquals(View.GONE, bottom.getVisibility());
            assertEquals(View.GONE, space.nativeVisibility(bottom, View.VISIBLE));
            assertEquals(View.VISIBLE, space.nativeVisibility(new View(activity), View.VISIBLE));

            windowVisibility[0] = View.INVISIBLE;
            pager.getViewTreeObserver().dispatchOnPreDraw();
            assertEquals(View.VISIBLE, bottom.getVisibility());

            windowVisibility[0] = View.VISIBLE;
            pager.layout(0, 0, 1440, 3016);
            nextCard.layout(0, 0, 1440, 3016);
            space.observe(feed, nextCard, pager, bottom);
            assertEquals(View.GONE, bottom.getVisibility());
            compatible[0] = false;
            pager.getViewTreeObserver().dispatchOnPreDraw();
            assertEquals(View.VISIBLE, bottom.getVisibility());

            compatible[0] = true;
            space.observe(feed, nextCard, pager, bottom);
            assertEquals(View.GONE, bottom.getVisibility());
            insets[0] = visible;
            pager.getViewTreeObserver().dispatchOnPreDraw();
            assertEquals(View.VISIBLE, bottom.getVisibility());

            insets[0] = hidden;
            space.observe(feed, nextCard, pager, bottom);
            assertEquals(View.GONE, bottom.getVisibility());
            assertEquals(View.INVISIBLE, space.nativeVisibility(bottom, View.INVISIBLE));
            space.release();
            assertEquals(View.INVISIBLE, bottom.getVisibility());

            bottom.setVisibility(View.VISIBLE);
            space.observe(feed, nextCard, pager, bottom);
            assertEquals(View.GONE, bottom.getVisibility());
            assertEquals(View.GONE, space.nativeVisibility(bottom, View.GONE));
            space.release();
            assertEquals(View.GONE, bottom.getVisibility());
        } finally {
            space.release();
            activity.finish();
        }
    }

    @Test public void lateHostLayoutIsReconciledBeforeDrawWithoutPolling() throws Throwable {
        try (FramingFixture f=new FramingFixture()) {
            f.select();
            ViewTreeObserver tree=f.holder.w.getViewTreeObserver();
            assertFalse(tree.dispatchOnPreDraw());
            assertEquals(1.25f,f.surface.getScaleY(),0);
            float translation=f.surface.getTranslationY();
            assertEquals(0f,f.surface.getTop()+(1-f.surface.getScaleY())*f.surface.getPivotY()+translation,0);

            int reads=f.holder.workReads;
            tree.dispatchOnGlobalLayout();
            tree.dispatchOnGlobalLayout();
            f.surface.layout(0,120,270,600); // Host placement committed after global layout observers.
            assertEquals(120,f.surface.getTop());
            assertFalse(tree.dispatchOnPreDraw());
            assertEquals(translation-60f,f.surface.getTranslationY(),0);
            assertEquals(reads+1,f.holder.workReads);
            assertFalse(tree.dispatchOnPreDraw());
            assertEquals(reads+1,f.holder.workReads);
        }
    }

    @Test public void disableCancelsQueuedFramingAndRestoresTheNativeSurface() throws Throwable {
        try (FramingFixture f=new FramingFixture()) {
            f.select();
            ViewTreeObserver tree=f.holder.w.getViewTreeObserver();
            assertFalse(tree.dispatchOnPreDraw());
            assertEquals(1.25f,f.surface.getScaleX(),0);
            tree.dispatchOnGlobalLayout();
            f.framing.setEnabled(false);
            int reads=f.holder.workReads;
            assertFalse(tree.dispatchOnPreDraw());
            assertEquals(reads,f.holder.workReads);
            assertEquals(1f,f.surface.getScaleX(),0);
        }
    }

    @Test public void everyCropModeSurvivesRepeatedCommentTransitionsAndReleasesOnDisable() throws Throwable {
        HostAdaptation.Profile previous=HostAdaptation.currentProfile();
        try {
            for(HostAdaptation.Profile profile:List.of(HostAdaptation.PROFILE_413,HostAdaptation.PROFILE_417)){
                HostAdaptation.setCurrentProfile(profile);
                try(FramingFixture f=new FramingFixture(true)){
                    f.select();
                    ViewTreeObserver tree=f.holder.w.getViewTreeObserver();
                    for(int round=0;round<20;round++){
                        for(Mode mode:List.of(Mode.AUTO,Mode.CROP_10,Mode.CROP_12_5)){
                            f.framing.setCropSettings(new VideoCropSettings(true,mode,Mode.OFF));
                            tree.dispatchOnPreDraw();
                            float scale=mode==Mode.CROP_12_5?4f/3f:1.25f;
                            assertEquals(scale,f.surface.getScaleX(),0f);
                            f.comments(true);
                            tree.dispatchOnPreDraw();
                            assertEquals(scale,f.surface.getScaleY(),0f);
                            f.comments(false);
                            tree.dispatchOnPreDraw();
                            assertEquals(scale,f.surface.getScaleY(),0f);
                            tree.dispatchOnGlobalLayout();
                            f.framing.setEnabled(false);
                            int reads=f.holder.workReads;
                            tree.dispatchOnGlobalLayout();
                            tree.dispatchOnPreDraw();
                            assertEquals(reads,f.holder.workReads);
                            assertEquals(1f,f.surface.getScaleY(),0f);
                        }
                    }
                }
            }
        } finally {HostAdaptation.setCurrentProfile(previous);}
    }

    @Test public void onlyCurrentPanelSignalsCleanUpAndRepeatedSignalsRevalidateTheRenderer() throws Throwable {
        var previous=HostAdaptation.currentProfile();
        try{
            for(var profile:List.of(HostAdaptation.PROFILE_413,HostAdaptation.PROFILE_417)){
                HostAdaptation.setCurrentProfile(profile);
                try(FramingFixture f=new FramingFixture(true)){
                    ViewTreeObserver tree=f.selectFramed();
                    String method=profile==HostAdaptation.PROFILE_417?"LJJIJIL":"LJJIJIIJIL";
                    int reads=f.holder.workReads;
                    f.harness.invoke(Dialog.class.getMethod(method,String.class,boolean.class),new Dialog(),"comment_panel",true);
                    tree.dispatchOnPreDraw();
                    assertEquals(reads,f.holder.workReads);
                    f.comments(true);
                    tree.dispatchOnPreDraw();
                    f.resetScale();
                    f.comments(true);
                    tree.dispatchOnPreDraw();
                    assertEquals(1.25f,f.surface.getScaleY(),0f);
                    assertEquals(1L,framingValue(f.framing,"panelMerged"));
                    f.holder.player=()->f.surface;
                    f.comments(true);
                    tree.dispatchOnPreDraw();
                    assertEquals(1L,framingValue(f.framing,"panelMerged"));
                    f.comments(false);
                    tree.dispatchOnPreDraw();
                    assertEquals(1.25f,f.surface.getScaleY(),0f);
                }
            }
        }finally{HostAdaptation.setCurrentProfile(previous);}
    }

    @Test public void stableTransitionReusesOneListenerUntilLayerOrBindingChanges() throws Throwable {
        try(FramingFixture f=new FramingFixture(true)){
            ViewTreeObserver tree=f.selectFramed();
            f.comments(true);
            tree.dispatchOnPreDraw();
            Object held=framingValue(f.framing,"transitionDraw");
            assertNotNull(held);
            for(int n=0;n<30;n++){
                tree.dispatchOnGlobalLayout();
                tree.dispatchOnPreDraw();
                assertSame(held,framingValue(f.framing,"transitionDraw"));
            }
            assertEquals(1L,framingValue(f.framing,"transitionAdds"));
            assertEquals(30L,framingValue(f.framing,"transitionReuses"));
            f.surface.setAnimation(new android.view.animation.ScaleAnimation(.7f,1f,.7f,1f));
            f.comments(false);
            tree.dispatchOnPreDraw();
            Object closing=framingValue(f.framing,"transitionDraw");
            assertNotSame(held,closing);
            tree.dispatchOnGlobalLayout();
            tree.dispatchOnPreDraw();
            assertSame(closing,framingValue(f.framing,"transitionDraw"));
            f.bind(f.holder,f.holder.work);
            assertNull(framingValue(f.framing,"transitionDraw"));
            tree.dispatchOnPreDraw();
            assertNotSame(closing,framingValue(f.framing,"transitionDraw"));
            f.framing.setEnabled(false);
            assertNull(framingValue(f.framing,"transitionDraw"));
        }
    }

    private static Object framingValue(FeedVideoFraming framing,String name)throws Exception{
        var field=FeedVideoFraming.class.getDeclaredField(name);
        field.setAccessible(true);
        return field.get(framing);
    }

    @Test public void nativeAnimationBeforeTheCommentSignalKeepsTheWideVideoCrop() throws Throwable {
        HostAdaptation.Profile previous=HostAdaptation.currentProfile();
        try {
            for(HostAdaptation.Profile profile:List.of(HostAdaptation.PROFILE_413,HostAdaptation.PROFILE_417)){
                HostAdaptation.setCurrentProfile(profile);
                try(FramingFixture f=new FramingFixture(true)){
                    f.holder.work=new Work(new Video(1920,1080));
                    f.holder.w.layout(0,0,1440,3200);
                    f.surface.layout(0,1195,1440,2005);
                    f.surface.setPivotY(405f);
                    f.select();
                    ViewTreeObserver tree=f.holder.w.getViewTreeObserver();
                    tree.dispatchOnPreDraw();
                    assertEquals(4f/3f,f.surface.getScaleX(),0f);
                    var animation=new android.view.animation.ScaleAnimation(1f,.6f,1f,.6f);
                    f.surface.setAnimation(animation);
                    tree.dispatchOnGlobalLayout();
                    tree.dispatchOnPreDraw();
                    assertEquals(4f/3f,f.surface.getScaleX(),0f);
                    f.comments(true);
                    tree.dispatchOnPreDraw();
                    assertSame(animation,f.surface.getAnimation());
                    assertEquals(4f/3f,f.surface.getScaleY(),0f);
                }
            }
        } finally {HostAdaptation.setCurrentProfile(previous);}
    }

    @Test public void currentHolderPauseOnEitherSideOfTheCommentSignalPreservesCrop() throws Throwable {
        for(boolean pauseFirst:new boolean[]{true,false}){
            try(FramingFixture f=new FramingFixture(true)){
                ViewTreeObserver tree=f.selectFramed();
                if(pauseFirst)f.pause();
                f.comments(true);
                if(!pauseFirst)f.pause();
                tree.dispatchOnPreDraw();
                assertEquals(1.25f,f.surface.getScaleX(),0f);
                f.resetScale();
                tree.dispatchOnPreDraw();
                assertEquals(1.25f,f.surface.getScaleY(),0f);
                f.comments(false);
                f.resume();
                tree.dispatchOnPreDraw();
                assertEquals(1.25f,f.surface.getScaleX(),0f);
            }
        }
    }

    @Test public void openCommentsRecoverOnlyABothAxisResetOnTheBoundVideo() throws Throwable {
        try(FramingFixture f=new FramingFixture(true)){
            ViewTreeObserver tree=f.selectFramed();
            f.comments(true);
            tree.dispatchOnPreDraw();
            int reads=f.holder.workReads;
            for(int i=0;i<10;i++)tree.dispatchOnPreDraw();
            assertEquals(reads,f.holder.workReads);
            f.surface.setScaleX(1f);
            tree.dispatchOnPreDraw();
            assertEquals(1f,f.surface.getScaleX(),0f);
            f.surface.setScaleX(1.6f);
            f.surface.setScaleY(1.6f);
            tree.dispatchOnPreDraw();
            assertEquals(1.6f,f.surface.getScaleY(),0f);
            f.surface.setTranslationY(-75f);
            f.resetScale();
            tree.dispatchOnPreDraw();
            assertEquals(1.25f,f.surface.getScaleX(),0f);
            assertEquals(1.25f,f.surface.getScaleY(),0f);
            assertEquals(-75f,f.surface.getTranslationY(),0f);
            f.holder.player=()->new SurfaceView(f.activity);
            f.resetScale();
            tree.dispatchOnPreDraw();
            assertEquals(1f,f.surface.getScaleX(),0f);
        }
    }

    @Test public void closingCommentsWaitsForFillAfterAndTheFinalNativeOffset() throws Throwable {
        try(FramingFixture f=new FramingFixture(true)){
            ViewTreeObserver tree=f.selectFramed();
            f.comments(true);
            tree.dispatchOnPreDraw();
            var animation=new android.view.animation.ScaleAnimation(.6f,1f,.6f,1f);
            animation.setFillAfter(true);
            f.surface.setAnimation(animation);
            animation.setDuration(300);
            animation.setStartTime(0);
            animation.getTransformation(301,new android.view.animation.Transformation());
            assertTrue(animation.hasEnded());
            f.holder.w.layout(0,0,270,570);
            f.surface.setTranslationY(35f);
            f.comments(false);
            tree.dispatchOnPreDraw();
            assertSame(animation,f.surface.getAnimation());
            f.surface.clearAnimation();
            tree.dispatchOnPreDraw();
            assertEquals(35f,f.surface.getTranslationY(),0f);
            assertEquals(1.25f,f.surface.getScaleY(),0f);
            f.surface.setTranslationY(0f);
            tree.dispatchOnPreDraw();
            assertEquals(1.1875f,f.surface.getScaleY(),0f);
            assertEquals(285f,f.surface.getY()+f.surface.getHeight()/2f,0f);
        }
    }

    @Test public void pageReturnReframesAfterAnimationWithoutAnotherLayout() throws Throwable {
        try(FramingFixture f=new FramingFixture(true)){
            ViewTreeObserver tree=f.selectFramed();
            f.pause();
            f.holder.w.setVisibility(View.INVISIBLE);
            tree.dispatchOnGlobalLayout();
            tree.dispatchOnPreDraw();
            f.resetScale();
            f.holder.w.setVisibility(View.VISIBLE);
            f.surface.setAnimation(new android.view.animation.ScaleAnimation(.7f,1f,.7f,1f));
            f.resume();
            tree.dispatchOnPreDraw();
            f.surface.clearAnimation();
            tree.dispatchOnPreDraw();
            assertEquals(1.25f,f.surface.getScaleX(),0f);
            f.resetScale();
            tree.dispatchOnPreDraw();
            assertEquals(1.25f,f.surface.getScaleY(),0f);
        }
    }

    @Test public void layoutOutsidePadServiceRestoresOnlyTheResetCropAndRecenters() throws Throwable {
        try(FramingFixture f=new FramingFixture(true)){
            f.surface.layout(0,90,270,570);
            ViewTreeObserver tree=f.selectFramed();
            f.resetScale();
            f.surface.setTranslationY(0f);
            f.surface.layout(0,80,270,560);
            tree.dispatchOnGlobalLayout();
            tree.dispatchOnPreDraw();
            assertEquals(1.25f,f.surface.getScaleX(),0f);
            assertEquals(-20f,f.surface.getTranslationY(),0f);
        }
    }

    @Test public void pageCallbacksRecoverOnlyTheCurrentCardOnBothHosts() throws Throwable {
        HostAdaptation.Profile previous=HostAdaptation.currentProfile();
        try {
            for(HostAdaptation.Profile profile:List.of(HostAdaptation.PROFILE_413,HostAdaptation.PROFILE_417)){
                HostAdaptation.setCurrentProfile(profile);
                try(FramingFixture f=new FramingFixture(true)){
                    ViewTreeObserver tree=f.selectFramed();
                    Holder other=f.nextCard();
                    f.pause();
                    f.holder.w.setVisibility(View.INVISIBLE);
                    tree.dispatchOnPreDraw();
                    f.holder.w.setVisibility(View.VISIBLE);
                    f.resetScale();
                    f.harness.invoke(Holder.class.getMethod("onHolderResume",int.class),f.holder,1);
                    f.bind(f.holder,f.holder.work);
                    tree.dispatchOnPreDraw();
                    assertEquals(1.25f,f.surface.getScaleX(),0f);
                    f.resetScale();
                    tree.dispatchOnPreDraw();
                    assertEquals(1.25f,f.surface.getScaleY(),0f);
                    f.pause();
                    f.resetScale();
                    f.harness.invoke(Holder.class.getMethod("onPanelHandlePageResume"),f.holder);
                    f.harness.invoke(Holder.class.getMethod("onHolderResume",int.class),other,2);
                    tree.dispatchOnPreDraw();
                    assertEquals(1.25f,f.surface.getScaleY(),0f);
                    assertEquals(1f,other.player.getVideoView().getScaleX(),0f);
                }
            }
        } finally {HostAdaptation.setCurrentProfile(previous);}
    }

    @Test public void surfaceReturnAllowsCompletedVideoScalingWithoutClearingItsAnimation() throws Throwable {
        for(boolean scale:new boolean[]{true,false}){
            try(FramingFixture f=new FramingFixture(true)){
                ViewTreeObserver tree=f.selectFramed();
                f.pause();
                f.holder.w.setVisibility(View.INVISIBLE);
                tree.dispatchOnPreDraw();
                f.holder.w.setVisibility(View.VISIBLE);
                f.resetScale();
                var animation=new android.view.animation.AnimationSet(true);
                if(scale)animation.addAnimation(new android.view.animation.ScaleAnimation(.6f,1f,.6f,1f));
                animation.addAnimation(new android.view.animation.TranslateAnimation(0f,0f,50f,0f));
                animation.setFillAfter(true);
                animation.setDuration(300);
                f.surface.setAnimation(animation);
                animation.initialize(270,480,270,600);
                animation.setStartTime(0);
                f.resume();
                tree.dispatchOnPreDraw();
                assertEquals(1f,f.surface.getScaleX(),0f);
                animation.getTransformation(301,new android.view.animation.Transformation());
                assertTrue(animation.hasEnded());
                tree.dispatchOnPreDraw();
                assertSame(animation,f.surface.getAnimation());
                assertEquals(1.25f,f.surface.getScaleY(),0f);
                f.framing.setEnabled(false);
                assertEquals(1f,f.surface.getScaleX(),0f);
                assertSame(animation,f.surface.getAnimation());
            }
        }
    }

    @Test public void openCommentsWaitForClipRemovalAndCancelWhenDisabled() throws Throwable {
        try(FramingFixture f=new FramingFixture(true)){
            ViewTreeObserver tree=f.selectFramed();
            f.comments(true);
            tree.dispatchOnPreDraw();
            f.surface.setClipBounds(new Rect(0,1,270,480));
            f.resetScale();
            tree.dispatchOnPreDraw();
            assertEquals(1f,f.surface.getScaleX(),0f);
            f.surface.setClipBounds(null);
            tree.dispatchOnPreDraw();
            assertEquals(1.25f,f.surface.getScaleX(),0f);
            f.framing.setEnabled(false);
            int reads=f.holder.workReads;
            tree.dispatchOnPreDraw();
            assertEquals(reads,f.holder.workReads);
            assertEquals(1f,f.surface.getScaleY(),0f);
        }
    }

    @Test public void pausedCardReattachesWithoutAPageResumeCallback() throws Throwable {
        try(FramingFixture f=new FramingFixture(true)){
            f.selectFramed();
            f.pause();
            f.pager.removeView(f.holder.w);
            assertEquals(1f,f.surface.getScaleY(),0f);
            f.pager.addView(f.holder.w);
            f.holder.w.layout(0,0,270,600);
            f.surface.layout(0,60,270,540);
            f.holder.w.getViewTreeObserver().dispatchOnPreDraw();
            assertEquals(1.25f,f.surface.getScaleY(),0f);
        }
    }

    @Test public void closingPanelDefersResetUntilTemporaryClipClears() throws Throwable {
        try(FramingFixture f=new FramingFixture(true)){
            ViewTreeObserver tree=f.selectFramed();
            f.comments(true);
            tree.dispatchOnPreDraw();
            f.surface.setClipBounds(new Rect(0,1,270,480));
            f.resetScale();
            f.comments(false);
            tree.dispatchOnPreDraw();
            assertEquals(1f,f.surface.getScaleY(),0f);
            f.surface.setClipBounds(null);
            tree.dispatchOnPreDraw();
            assertEquals(1.25f,f.surface.getScaleY(),0f);
        }
    }

    @Test public void unrelatedSurfaceAnimationIsNeverClearedOrReplacedOnPageReturn() throws Throwable {
        try(FramingFixture f=new FramingFixture(true)){
            var animation=new android.view.animation.AnimationSet(true);
            animation.addAnimation(new android.view.animation.AlphaAnimation(.4f,1f));
            animation.setFillAfter(true);
            f.surface.setAnimation(animation);
            animation.initialize(270,480,270,600);
            animation.setStartTime(0);
            animation.getTransformation(301,new android.view.animation.Transformation());
            assertTrue(animation.hasEnded());
            f.resume();
            ViewTreeObserver tree=f.holder.w.getViewTreeObserver();
            tree.dispatchOnPreDraw();
            assertSame(animation,f.surface.getAnimation());
            assertEquals(1f,f.surface.getScaleY(),0f);
            f.surface.clearAnimation();
            tree.dispatchOnPreDraw();
            assertEquals(1.25f,f.surface.getScaleY(),0f);
        }
    }

    @Test public void commentsKeepTheCurrentCropThroughNativeAnimationAndReframeOnClose() throws Throwable {
        HostAdaptation.Profile previous=HostAdaptation.currentProfile();
        try {
            for(HostAdaptation.Profile profile:List.of(HostAdaptation.PROFILE_413,HostAdaptation.PROFILE_417)){
                HostAdaptation.setCurrentProfile(profile);
                try(FramingFixture f=new FramingFixture(true)){
                    ViewTreeObserver tree=f.selectFramed();
                    f.comments(true);
                    tree.dispatchOnPreDraw();
                    assertEquals(1.25f,f.surface.getScaleX(),0f);
                    var animation=new android.view.animation.ScaleAnimation(1f,.6f,1f,.6f);
                    f.surface.setAnimation(animation);
                    f.holder.w.setTranslationY(-60f);
                    f.holder.w.layout(0,0,270,570);
                    tree.dispatchOnGlobalLayout();
                    tree.dispatchOnPreDraw();
                    assertSame(animation,f.surface.getAnimation());
                    assertEquals(-60f,f.holder.w.getTranslationY(),0f);
                    assertEquals(1.25f,f.surface.getScaleY(),0f);
                    f.comments(false);
                    tree.dispatchOnPreDraw();
                    assertEquals(1.25f,f.surface.getScaleX(),0f);
                    f.surface.clearAnimation();
                    f.holder.w.setTranslationY(0f);
                    tree.dispatchOnPreDraw();
                    assertEquals(1.1875f,f.surface.getScaleX(),0f);
                    assertEquals(285f,f.surface.getY()+f.surface.getHeight()/2f,0f);
                }
            }
        } finally {HostAdaptation.setCurrentProfile(previous);}
    }

    @Test public void commentsPreserveTheVideoOnlyParentAndLeaveNativeChildMotionAlone() throws Throwable {
        try(FramingFixture f=new FramingFixture(true)){
            FrameLayout media=new FrameLayout(f.activity);
            TextureView texture=new TextureView(f.activity);
            f.holder.w.removeView(f.surface);
            f.holder.w.addView(media,new FrameLayout.LayoutParams(270,480));
            media.addView(texture,new FrameLayout.LayoutParams(270,480));
            media.layout(0,120,270,600);
            texture.layout(0,0,270,480);
            f.holder.player=()->texture;
            f.select();
            ViewTreeObserver tree=f.holder.w.getViewTreeObserver();
            tree.dispatchOnPreDraw();
            assertEquals(1.25f,media.getScaleX(),0f);
            float offset=media.getTranslationY();
            f.comments(true);
            texture.setTranslationY(-20f);
            tree.dispatchOnPreDraw();
            media.setScaleX(1f);
            media.setScaleY(1f);
            tree.dispatchOnPreDraw();
            assertEquals(1.25f,media.getScaleY(),0f);
            assertEquals(offset,media.getTranslationY(),0f);
            assertEquals(1f,texture.getScaleY(),0f);
            assertEquals(-20f,texture.getTranslationY(),0f);
            f.framing.setEnabled(false);
            assertEquals(1f,media.getScaleX(),0f);
            assertEquals(-20f,texture.getTranslationY(),0f);
        }
    }

    @Test public void closingCommentsRecalculatesAnOffsetClearedByThePanel() throws Throwable {
        try(FramingFixture f=new FramingFixture(true)){
            f.surface.layout(0,90,270,570);
            ViewTreeObserver tree=f.selectFramed();
            assertEquals(-30f,f.surface.getTranslationY(),0f);
            f.comments(true);
            f.surface.setTranslationY(18f);
            tree.dispatchOnPreDraw();
            assertEquals(18f,f.surface.getTranslationY(),0f);
            assertEquals(1.25f,f.surface.getScaleX(),0f);
            f.surface.setTranslationY(0f);
            f.comments(false);
            tree.dispatchOnPreDraw();
            assertEquals(-30f,f.surface.getTranslationY(),0f);
            assertEquals(1.25f,f.surface.getScaleY(),0f);
        }
    }

    @Test public void commentsKeepOnlyAnExistingCropOnTheSameWorkAndRenderer() throws Throwable {
        try(FramingFixture f=new FramingFixture(true)){
            ViewTreeObserver tree=f.selectFramed();
            f.comments(true);
            tree.dispatchOnPreDraw();
            assertEquals(1.25f,f.surface.getScaleX(),0f);
            f.bind(f.holder,new Work());
            tree.dispatchOnPreDraw();
            assertEquals(1f,f.surface.getScaleX(),0f);
            f.comments(false);
            tree.dispatchOnPreDraw();
            assertEquals(1.25f,f.surface.getScaleX(),0f);
            f.comments(true);
            SurfaceView other=new SurfaceView(f.activity);
            f.holder.w.addView(other,new FrameLayout.LayoutParams(270,480));
            other.layout(0,60,270,540);
            f.holder.player=()->other;
            tree.dispatchOnPreDraw();
            assertEquals(1f,f.surface.getScaleX(),0f);
            assertEquals(1f,other.getScaleX(),0f);
        }
    }

    @Test public void commentsPreserveFixedCropAfterVerifiedResetAndRespectDisable() throws Throwable {
        try(FramingFixture f=new FramingFixture(true)){
            ViewTreeObserver tree=f.selectFramed();
            f.framing.setCropSettings(new VideoCropSettings(true,Mode.CROP_12_5,Mode.AUTO));
            tree.dispatchOnPreDraw();
            f.comments(true);
            tree.dispatchOnPreDraw();
            assertEquals(4f/3f,f.surface.getScaleX(),0f);
            Runnable reset=f.prepareLayoutRecovery();
            assertNotNull(reset);
            f.surface.setScaleX(1f);
            f.surface.setScaleY(1f);
            f.holder.w.setScaleX(.8f);
            f.holder.w.setScaleY(.8f);
            reset.run();
            tree.dispatchOnPreDraw();
            assertEquals(4f/3f,f.surface.getScaleX(),0f);
            assertEquals(4f/3f,f.surface.getScaleY(),0f);
            f.framing.setEnabled(false);
            assertEquals(1f,f.surface.getScaleX(),0f);
            assertEquals(.8f,f.holder.w.getScaleX(),0f);
        }
    }

    @Test public void verifiedHostLayoutResetReframesNewBoundsBeforeDraw() throws Throwable {
        try (FramingFixture f=new FramingFixture(true)) {
            ViewTreeObserver tree=f.selectFramed();
            Runnable completion=f.prepareLayoutRecovery();
            assertNotNull(completion);

            f.holder.w.layout(0,0,270,570);
            f.surface.layout(0,80,270,560);
            f.surface.setScaleX(1f);
            f.surface.setScaleY(1f);
            completion.run();

            assertFalse(tree.dispatchOnPreDraw());
            assertEquals(1.1875f,f.surface.getScaleX(),0f);
            assertEquals(1.1875f,f.surface.getScaleY(),0f);
            assertEquals(-35f,f.surface.getTranslationY(),0f);
        }
    }

    @Test public void layoutRecoveryRequiresTheExactRendererWorkAndVideoAndACompleteReset() throws Throwable {
        try (FramingFixture f=new FramingFixture(true)) {
            ViewTreeObserver tree=f.selectFramed();
            Work work=f.holder.work;
            Video video=work.getVideo();
            SurfaceView other=new SurfaceView(f.activity);
            f.holder.w.addView(other,new FrameLayout.LayoutParams(270,480));
            other.layout(0,60,270,540);
            assertNull(f.framing.prepareLayoutRecovery(other,work,video));
            assertNull(f.framing.prepareLayoutRecovery(f.surface,new Work(),video));
            assertNull(f.framing.prepareLayoutRecovery(f.surface,work,new Video()));

            Runnable completion=f.prepareLayoutRecovery();
            assertNotNull(completion);
            f.surface.setScaleX(1f);
            completion.run();
            assertFalse(tree.dispatchOnPreDraw());
            assertEquals(1f,f.surface.getScaleX(),0f);
            assertEquals(1.25f,f.surface.getScaleY(),0f);
        }
    }

    @Test public void disablingFramingCancelsPendingLayoutRecovery() throws Throwable {
        try (FramingFixture f=new FramingFixture(true)) {
            ViewTreeObserver tree=f.selectFramed();
            Runnable completion=f.prepareLayoutRecovery();
            assertNotNull(completion);
            f.surface.setScaleX(1f);
            f.surface.setScaleY(1f);
            completion.run();
            f.framing.setEnabled(false);

            assertNull(f.prepareLayoutRecovery());
            assertFalse(tree.dispatchOnPreDraw());
            assertEquals(1f,f.surface.getScaleX(),0f);
            assertEquals(1f,f.surface.getScaleY(),0f);
        }
    }

    @Test public void layoutRecoveryUsesTheCappedScaleAndLeavesLateNativeClipsAlone() throws Throwable {
        for(boolean addClip:new boolean[]{false,true}){
            try(FramingFixture f=new FramingFixture(true)){
                ViewTreeObserver tree=f.selectFramed();
                Runnable completion=f.prepareLayoutRecovery();
                assertNotNull(completion);
                f.surface.setScaleX(1f);
                f.surface.setScaleY(1f);
                completion.run();
                Rect clip=new Rect(1,1,269,479);
                if(addClip)f.surface.setClipBounds(clip);
                else f.holder.w.layout(0,0,270,780);

                assertFalse(tree.dispatchOnPreDraw());
                float expected=addClip?1f:4f/3f;
                assertEquals(expected,f.surface.getScaleX(),0f);
                assertEquals(expected,f.surface.getScaleY(),0f);
                if(addClip)assertEquals(clip,f.surface.getClipBounds());
            }
        }
    }

    @Test public void laterLayoutForDifferentWorkCancelsQueuedRecoveryOnTheSameView() throws Throwable {
        try(FramingFixture f=new FramingFixture(true)){
            ViewTreeObserver tree=f.selectFramed();
            Runnable completion=f.prepareLayoutRecovery();
            assertNotNull(completion);
            f.surface.setScaleX(1f);
            f.surface.setScaleY(1f);
            completion.run();
            Work next=new Work();
            assertNull(f.framing.prepareLayoutRecovery(f.surface,next,next.getVideo()));

            assertFalse(tree.dispatchOnPreDraw());
            assertEquals(1f,f.surface.getScaleX(),0f);
            assertEquals(1f,f.surface.getScaleY(),0f);
        }
    }

    @Test public void layoutRecoveryDoesNotSurviveAnInterveningSelectionOrSameWorkRebind() throws Throwable {
        for(boolean sameWorkRebind:new boolean[]{false,true}) {
            try (FramingFixture f=new FramingFixture(true)) {
                ViewTreeObserver tree=f.selectFramed();
                Runnable obsolete=f.prepareLayoutRecovery();
                assertNotNull(obsolete);
                if(sameWorkRebind) {
                    f.bind(f.holder,f.holder.work);
                } else {
                    Holder other=f.nextCard();
                    other.w.layout(0,0,270,600);
                    Panel panel=f.holder.B2.mFeedContext;
                    panel.current=other;
                    f.harness.invoke(Holder.class.getMethod("selected"),other);
                    panel.current=f.holder;
                    f.select();
                }
                // Consume the legitimate draw scheduled by the replacement selection or binding.
                assertFalse(tree.dispatchOnPreDraw());
                assertEquals(1.25f,f.surface.getScaleX(),0f);
                assertEquals(1.25f,f.surface.getScaleY(),0f);

                f.surface.setScaleX(1f);
                f.surface.setScaleY(1f);
                obsolete.run();
                assertFalse(tree.dispatchOnPreDraw());
                assertEquals(1f,f.surface.getScaleX(),0f);
                assertEquals(1f,f.surface.getScaleY(),0f);
            }
        }
    }

    @Test public void detachingClearsTheOldDrawAndReattachingPreparesOneNewDraw() throws Throwable {
        try (FramingFixture f=new FramingFixture()) {
            f.select();
            FrameLayout card=f.holder.w;
            ViewTreeObserver tree=card.getViewTreeObserver();
            assertFalse(tree.dispatchOnPreDraw());
            assertEquals(1.25f,f.surface.getScaleX(),0);
            tree.dispatchOnGlobalLayout();
            ViewGroup parent=(ViewGroup)card.getParent();
            parent.removeView(card);
            int reads=f.holder.workReads;
            assertFalse(tree.dispatchOnPreDraw());
            assertEquals(reads,f.holder.workReads);
            assertEquals(1f,f.surface.getScaleX(),0);

            parent.addView(card);
            card.layout(0,0,270,600);
            f.surface.layout(0,60,270,540);
            assertFalse(card.getViewTreeObserver().dispatchOnPreDraw());
            assertEquals(reads+1,f.holder.workReads);
            assertEquals(1.25f,f.surface.getScaleX(),0);
        }
    }

    @Test public void everyAspectUsesTheLargestScaleThatKeepsAtLeastThreeQuartersVisible() {
        assertArrayEquals(new int[]{1350,2400}, FeedVideoFraming.size(1080,1920,1080,2400)); // 80% retained
        assertArrayEquals(new int[]{1440,810}, FeedVideoFraming.size(1920,1080,1080,2400));
        assertArrayEquals(new int[]{1000,1000}, FeedVideoFraming.size(400,400,750,1000)); // exactly 75%
        assertArrayEquals(new int[]{999,999}, FeedVideoFraming.size(400,400,749,1000));
        assertArrayEquals(new int[]{1920,3199}, FeedVideoFraming.size(1440,2399,1440,3200));
        assertArrayEquals(new int[]{1920,3200}, FeedVideoFraming.size(1440,2400,1440,3200));
        assertNull(FeedVideoFraming.size(0,1920,1080,2400));
        assertNull(FeedVideoFraming.size(1080,1920,0,0));
    }

    @Test public void insetMediaLayerIsCenteredInCardWithoutEverResizingTheSurfaceBuffer() {
        Activity a=Robolectric.buildActivity(Activity.class).setup().get();
        try {
            FrameLayout card=new FrameLayout(a),media=new FrameLayout(a);
            SurfaceView surface=new SurfaceView(a);
            card.addView(media,new FrameLayout.LayoutParams(1080,1920,Gravity.BOTTOM));
            media.addView(surface,new FrameLayout.LayoutParams(1080,1920));a.setContentView(card);
            card.layout(0,0,1080,2400);media.layout(0,480,1080,2400);surface.layout(0,0,1080,1920);
            FeedVideoFraming.Geometry g=new FeedVideoFraming.Geometry();
            assertTrue(g.frame(surface,card,1080,1920));
            assertEquals(1080,surface.getLayoutParams().width);assertEquals(1920,surface.getLayoutParams().height);
            assertEquals(1f,surface.getScaleY(),0);assertEquals(1.25f,media.getScaleY(),.001f);
            // Pivot is host-owned; measure the actual transformed picture's top/bottom.
            assertEquals(0f,480f+media.getPivotY()*(1-1.25f)+media.getTranslationY(),.001f);
            assertEquals(1.25f,media.getScaleX(),.001f);
            float translation=media.getTranslationY(); assertTrue(g.frame(surface,card,1080,1920));
            assertEquals(translation,media.getTranslationY(),.001f);
            g.restore();assertEquals(0f,media.getTranslationY(),0);assertEquals(1f,media.getScaleY(),0);
            assertEquals(Gravity.BOTTOM,((FrameLayout.LayoutParams)media.getLayoutParams()).gravity);
            // A mixed subtree cannot be lifted. Fit the picture symmetrically inside its real clip.
            View sibling=new View(a);media.addView(sibling);assertTrue(g.frame(surface,card,1080,1920));
            assertEquals(1f,media.getScaleY(),0);assertEquals(0f,sibling.getTranslationY(),0);
            float top=480+(1-surface.getScaleY())*surface.getPivotY()+surface.getTranslationY();
            assertEquals(480f,top,.01f);
            assertEquals(top,2400-(top+1920*surface.getScaleY()),.01f);
        } finally {a.finish();}
    }

    @Test public void promotedLayerKeepsThePictureCenteredWhenItsNestedViewportScrolls() {
        Activity a=Robolectric.buildActivity(Activity.class).setup().get();
        try {
            FrameLayout card=new FrameLayout(a),media=new FrameLayout(a),inner=new FrameLayout(a);
            SurfaceView surface=new SurfaceView(a);
            card.addView(media,new FrameLayout.LayoutParams(294,514));
            media.addView(inner,new FrameLayout.LayoutParams(274,486));
            inner.addView(surface,new FrameLayout.LayoutParams(270,480));
            a.setContentView(card);
            card.layout(0,0,300,600);
            media.layout(3,70,297,584);
            inner.layout(9,13,283,499);
            surface.layout(2,3,272,483);
            media.setPivotX(13);media.setPivotY(17);
            media.scrollTo(2,3);
            FeedVideoFraming.Geometry g=new FeedVideoFraming.Geometry();
            for(int offset:new int[]{0,1,2,0}){
                inner.scrollTo(offset,offset);
                assertTrue(g.frame(surface,card,270,480));
                assertEquals(1.25f,media.getScaleX(),0f);
                assertEquals(1f,inner.getScaleY(),0f);
                assertEquals(1f,surface.getScaleY(),0f);
                float cx=3+9-2+2-offset+135,cy=70+13-3+3-offset+240;
                assertEquals(150f,cx+.25f*(cx-3-13)+media.getTranslationX(),.001f);
                assertEquals(300f,cy+.25f*(cy-70-17)+media.getTranslationY(),.001f);
            }
        } finally {a.finish();}
    }

    @Test public void cappedWideVideoGetsSymmetricBarsAndHostAnimationOwnershipIsRespected() {
        Activity a=Robolectric.buildActivity(Activity.class).setup().get();
        try{
            FrameLayout card=new FrameLayout(a);SurfaceView surface=new SurfaceView(a);
            card.addView(surface,new FrameLayout.LayoutParams(1080,608));a.setContentView(card);
            card.layout(0,0,1080,2400);surface.layout(0,1792,1080,2400);
            FeedVideoFraming.Geometry g=new FeedVideoFraming.Geometry();
            assertTrue(g.frame(surface,card,1920,1080));
            float scale=surface.getScaleY();
            assertEquals(4f/3f,scale,0f);
            float top=surface.getTop()+surface.getTranslationY()+(1f-scale)*surface.getPivotY();
            assertEquals(top,card.getHeight()-top-surface.getHeight()*scale,.01f);
            surface.setTranslationY(17f);
            assertFalse(g.frame(surface,card,1920,1080));g.restore();
            assertEquals(17f,surface.getTranslationY(),0);
        }finally{a.finish();}
    }

    @Test public void outgoingVisibleHalfKeepsScaleUntilOffscreenAndDisableRestoresAllCards() {
        Activity a=Robolectric.buildActivity(Activity.class).setup().get();
        FeedVideoFraming.LeavingCards leaves=new FeedVideoFraming.LeavingCards();
        try{
            // Robolectric's hostless activity may report a GONE window even after setup and layout.
            FrameLayout pager=new FrameLayout(a), first=visibleCard(a), second=visibleCard(a);
            SurfaceView one=new SurfaceView(a),two=new SurfaceView(a);
            first.addView(one);second.addView(two);pager.addView(first);pager.addView(second);a.setContentView(pager);
            View decor=a.getWindow().getDecorView();int ww=View.MeasureSpec.makeMeasureSpec(270,View.MeasureSpec.EXACTLY),hh=View.MeasureSpec.makeMeasureSpec(600,View.MeasureSpec.EXACTLY);
            decor.measure(ww,hh);decor.layout(0,0,270,600);
            pager.layout(0,0,270,600);first.layout(0,-300,270,300);second.layout(0,300,270,900);
            one.layout(0,60,270,540);two.layout(0,60,270,540);
            android.graphics.Rect visible=new android.graphics.Rect();
            assertTrue("old card stays partially visible while settling",first.getGlobalVisibleRect(visible)&&visible.height()>0);
            FeedVideoFraming.Geometry old=new FeedVideoFraming.Geometry();assertTrue(old.frame(one,first,270,480));
            assertEquals("first framed",1.25f,one.getScaleX(),0);
            leaves.leave(first,old); // pause/selection before scrolling has settled
            assertFalse("partly visible card is retained",leaves.empty());
            FeedVideoFraming.Geometry next=leaves.take(second);assertTrue(next.frame(two,second,270,480));
            pager.getViewTreeObserver().dispatchOnPreDraw();
            assertEquals("outgoing",1.25f,one.getScaleX(),0);assertEquals("incoming",1.25f,two.getScaleX(),0);
            first.layout(0,-600,270,0);pager.getViewTreeObserver().dispatchOnPreDraw();
            assertEquals(1f,one.getScaleX(),0);assertEquals(1.25f,two.getScaleX(),0);
            second.layout(0,0,270,600);leaves.leave(second,next);
            assertSame(next,leaves.take(second)); // swipe cancelled: no intermediate unscale
            leaves.leave(second,next);leaves.clear();assertEquals(1f,two.getScaleX(),0);
        }finally{leaves.clear();a.finish();}
    }

    @Test public void transferredRenderSurfaceIsReleasedBeforeBecomingOwnedByANewCard() {
        Activity a=Robolectric.buildActivity(Activity.class).setup().get();
        FeedVideoFraming.LeavingCards leaves=new FeedVideoFraming.LeavingCards();
        try{
            FrameLayout pager=new FrameLayout(a),from=visibleCard(a),to=visibleCard(a);
            SurfaceView surface=new SurfaceView(a);from.addView(surface);pager.addView(from);pager.addView(to);a.setContentView(pager);
            pager.layout(0,0,270,600);from.layout(0,0,270,600);to.layout(0,0,270,600);
            surface.layout(0,60,270,540);
            FeedVideoFraming.Geometry old=new FeedVideoFraming.Geometry();assertTrue(old.frame(surface,from,270,480));leaves.leave(from,old);
            assertFalse(leaves.empty());
            from.removeView(surface);to.addView(surface);surface.layout(0,60,270,540);
            FeedVideoFraming.Geometry next=leaves.take(to);assertTrue(next.frame(surface,to,270,480));
            pager.getViewTreeObserver().dispatchOnPreDraw();leaves.clear();assertEquals(1.25f,surface.getScaleX(),0);
            next.restore();assertEquals(1f,surface.getScaleX(),0);
        }finally{leaves.clear();a.finish();}
    }
    private static FrameLayout visibleCard(Activity owner){
        return new FrameLayout(owner){@Override public int getWindowVisibility(){return View.VISIBLE;}};
    }
    @Test public void stableGeometryNeverRepeatsAndResizeBurstsAreRateLimitedEvenAcrossWorks(){
        FeedVideoFraming.ChangeGate g=new FeedVideoFraming.ChangeGate();Object a=new Object(),b=new Object();
        assertTrue(g.emit(a,123,0));assertFalse(g.emit(a,123,2000));
        assertTrue(g.emit(a,124,2001));assertFalse(g.emit(a,125,2050));
        assertFalse(g.emit(b,124,2150));assertTrue(g.emit(b,124,3000));
        assertFalse(g.emit(b,124,4000));
    }

    @Test public void anIncomingRendererIsFramedBeforeSelectionAndRestoredOnSwipeReversal() throws Throwable {
        try (FramingFixture f=new FramingFixture(true)) {
            f.select();
            Holder next=f.nextCard();
            SurfaceView media=(SurfaceView)next.player.getVideoView();
            f.bind(next,next.work);
            ViewTreeObserver tree=f.pager.getViewTreeObserver();
            assertFalse(tree.dispatchOnPreDraw());
            assertEquals("Offscreen preparation may not change the view",1f,media.getScaleX(),0);
            next.w.layout(0,100,270,700);
            assertSame(f.pager,next.w.getParent());
            assertTrue(next.w.isShown() && media.isAttachedToWindow());
            android.graphics.Rect clip=new android.graphics.Rect(), viewport=new android.graphics.Rect();
            assertTrue("Fixture card must enter the pager",next.w.getGlobalVisibleRect(clip)
                    && f.pager.getGlobalVisibleRect(viewport) && android.graphics.Rect.intersects(clip,viewport));
            assertTrue("Verified bind hook registration",f.harness.hooks.containsKey(Holder.class.getMethod("bind",Work.class)));
            assertSame(tree,next.w.getViewTreeObserver());
            assertEquals(270,media.getWidth());
            assertEquals(480,media.getHeight());
            assertFalse(tree.dispatchOnPreDraw());
            assertEquals("The verified renderer is already framed on its first visible traversal",1.25f,media.getScaleX(),0);
            assertSame(f.holder,f.holder.B2.mFeedContext.current);
            int reads=next.workReads;
            for (int i=0;i<5;i++) assertFalse(tree.dispatchOnPreDraw());
            assertEquals("Stable paint does not re-read the work or player",reads,next.workReads);
            next.w.layout(0,600,270,1200);
            assertFalse(tree.dispatchOnPreDraw());
            assertEquals("An aborted swipe releases the incoming transform",1f,media.getScaleX(),0);
        }
    }

    @Test public void selectingTheSameIncomingOwnerKeepsTheFrameButRebindFirstRestoresIt() throws Throwable {
        try (FramingFixture f=new FramingFixture(true)) {
            f.select();
            Holder next=f.nextCard();
            SurfaceView media=(SurfaceView)next.player.getVideoView();
            f.bind(next,next.work);
            next.w.layout(0,100,270,700);
            ViewTreeObserver tree=f.pager.getViewTreeObserver();
            assertFalse(tree.dispatchOnPreDraw());
            assertEquals(1.25f,media.getScaleX(),0);
            next.beforeBind=()->assertEquals("Release old view state before host reuse",1f,media.getScaleX(),0);
            f.harness.invoke(Holder.class.getMethod("bind",Work.class,int.class),next,new Work(),1);
            assertFalse(tree.dispatchOnPreDraw());
            assertEquals(1.25f,media.getScaleX(),0);
            f.holder.B2.mFeedContext.current=next;
            f.harness.invoke(Holder.class.getMethod("selected"),next);
            assertEquals("The same selected binding never flashes at its native size",1.25f,media.getScaleX(),0);
            assertFalse(tree.dispatchOnPreDraw());
            assertEquals(1.25f,media.getScaleX(),0);
            f.framing.setEnabled(false);
            assertEquals(1f,media.getScaleX(),0);
        }
    }

    @Test public void programmaticSettlingDoesNotStartAnIncomingTransform() throws Throwable {
        try (FramingFixture f=new FramingFixture(true)) {
            f.select();
            Holder next=f.nextCard();
            SurfaceView media=(SurfaceView)next.player.getVideoView();
            f.bind(next,next.work);
            f.pager.state=2; // Programmatic settling, with no preceding user drag.
            next.w.layout(0,100,270,700);
            ViewTreeObserver tree=f.pager.getViewTreeObserver();
            assertFalse(tree.dispatchOnPreDraw());
            tree.dispatchOnGlobalLayout();
            assertFalse(tree.dispatchOnPreDraw());
            assertEquals(1f,media.getScaleX(),0);
            next.w.layout(0,600,270,1200);
            assertFalse(tree.dispatchOnPreDraw());
            f.pager.state=1;
            next.w.layout(0,100,270,700);
            assertFalse(tree.dispatchOnPreDraw());
            assertEquals(1.25f,media.getScaleX(),0);
        }
    }

    @Test @Config(qualifiers="w360dp-h800dp-port")
    public void host413FramesBoundAdjacentVideoBeforeItEntersTheViewport() throws Throwable {
        HostAdaptation.Profile previous = HostAdaptation.currentProfile();
        HostAdaptation.setCurrentProfile(HostAdaptation.PROFILE_413);
        try {
            for (int state : new int[]{0, 2}) {
                try (FramingFixture f = new FramingFixture(true)) {
                    f.pager.state = state;
                    f.selectFramed();
                    Holder next = f.nextCard();
                    next.A2.mFeedContext = f.holder.A2.mFeedContext;
                    View media = next.player.getVideoView();
                    Rect clip = new Rect(), viewport = new Rect();
                    assertTrue(f.pager.getGlobalVisibleRect(viewport));
                    assertFalse(next.w.getGlobalVisibleRect(clip) && Rect.intersects(clip, viewport));

                    f.bind(next, next.work);
                    ViewTreeObserver tree = f.pager.getViewTreeObserver();
                    tree.dispatchOnPreDraw();
                    assertEquals("Prepare the verified card before its first visible frame", 1.25f, media.getScaleX(), 0f);

                    next.beforeBind = () -> assertEquals("Release the earlier transform before recycling", 1f, media.getScaleX(), 0f);
                    f.bind(next, new Work());
                    tree.dispatchOnPreDraw();
                    assertEquals(1.25f, media.getScaleX(), 0f);

                    next.w.layout(0, 0, 270, 600);
                    next.A2.mFeedContext.current = next;
                    f.harness.invoke(Holder.class.getMethod("selected"), next);
                    assertEquals("Handoff must keep the prepared frame", 1.25f, media.getScaleX(), 0f);
                    tree.dispatchOnPreDraw();
                    assertEquals(1.25f, media.getScaleX(), 0f);

                    f.framing.setEnabled(false);
                    assertEquals(1f, media.getScaleX(), 0f);
                    assertEquals(1f, f.surface.getScaleX(), 0f);
                }
            }
        } finally {
            HostAdaptation.setCurrentProfile(previous);
        }
    }

    @Test @Config(qualifiers="w360dp-h800dp-port")
    public void host413PreparesThreeBoundPagesAndRetainsFramingOnAProgrammaticSkip() throws Throwable {
        HostAdaptation.Profile previous = HostAdaptation.currentProfile();
        HostAdaptation.setCurrentProfile(HostAdaptation.PROFILE_413);
        try (FramingFixture f = new FramingFixture(true)) {
            f.pager.state = 0;
            ViewTreeObserver tree = f.selectFramed();
            List<Holder> ahead = new ArrayList<>();
            Rect clip = new Rect(), viewport = new Rect();
            assertTrue(f.pager.getGlobalVisibleRect(viewport));
            for (int page = 1; page <= 4; page++) {
                Holder card = f.nextCard();
                card.A2.mFeedContext = f.holder.A2.mFeedContext;
                card.w.layout(0, page * 600, 270, (page + 1) * 600);
                assertFalse(card.w.getGlobalVisibleRect(clip) && Rect.intersects(clip, viewport));
                f.bind(card, card.work);
                ahead.add(card);
            }
            for (int frame = 0; frame < 3; frame++) tree.dispatchOnPreDraw();
            for (int index = 0; index < 3; index++) {
                assertEquals("Prepare each of the first three already bound pages",
                        1.25f, ahead.get(index).player.getVideoView().getScaleX(), 0f);
            }
            assertEquals("A bound page beyond the preparation radius keeps its native properties",
                    1f, ahead.get(3).player.getVideoView().getScaleX(), 0f);

            f.pager.state = 2;
            f.holder.w.layout(0, -1800, 270, -1200);
            for (int index = 0; index < ahead.size(); index++) {
                int y = (index - 2) * 600;
                ahead.get(index).w.layout(0, y, 270, y + 600);
            }
            Holder target = ahead.get(2);
            target.A2.mFeedContext.current = target;
            f.harness.invoke(Holder.class.getMethod("selected"), target);
            assertEquals(1.25f, target.player.getVideoView().getScaleX(), 0f);
            tree.dispatchOnPreDraw();
            assertEquals(1.25f, target.player.getVideoView().getScaleX(), 0f);

            f.framing.setEnabled(false);
            for (Holder card : ahead) assertEquals(1f, card.player.getVideoView().getScaleX(), 0f);
        } finally {
            HostAdaptation.setCurrentProfile(previous);
        }
    }

    @Test @Config(qualifiers="w360dp-h800dp-port")
    public void host413PreparesTheReverseCardAndKeepsItsLateBandsHiddenThroughHandoff() throws Throwable {
        HostAdaptation.Profile previous = HostAdaptation.currentProfile();
        HostAdaptation.setCurrentProfile(HostAdaptation.PROFILE_413);
        try (FramingFixture f = new FramingFixture(true)) {
            f.pager.state = 0;
            ViewTreeObserver tree = f.selectFramed();
            Holder behind = f.nextCard();
            behind.A2.mFeedContext = f.holder.A2.mFeedContext;
            behind.w.setId(0x7f0ad2c7);
            behind.w.layout(0, -600, 270, 0);
            View renderer = behind.player.getVideoView();
            var overlay = new com.ss.android.ugc.aweme.view.MeasureOnceCheckDrawChildRelativeLayout(f.activity);
            overlay.setId(0x7f0a3f3c);
            FrameLayout colours = new FrameLayout(f.activity);
            colours.setId(0x7f0a3eed);
            overlay.addView(colours, new android.widget.RelativeLayout.LayoutParams(-1, -1));
            behind.w.addView(overlay, new FrameLayout.LayoutParams(-1, -1));
            overlay.layout(0, 0, 270, 600);
            colours.layout(0, 0, 270, 600);

            f.bind(behind, behind.work);
            tree.dispatchOnPreDraw();
            assertEquals(1.25f, renderer.getScaleX(), 0f);
            assertEquals("The verified empty container already owns the paint lease", 0f,
                    colours.getTransitionAlpha(), 0f);

            android.graphics.Bitmap bitmap = android.graphics.Bitmap.createBitmap(2, 2, android.graphics.Bitmap.Config.ARGB_8888);
            addNativeBand(colours, bitmap, 270, Gravity.TOP);
            addNativeBand(colours, bitmap, 270, Gravity.BOTTOM);
            assertEquals(0f, colours.getTransitionAlpha(), 0f);

            f.pager.state = 1;
            behind.w.layout(0, -260, 270, 340);
            f.holder.w.layout(0, 340, 270, 940);
            behind.A2.mFeedContext.current = behind;
            f.harness.invoke(Holder.class.getMethod("selected"), behind);
            assertEquals(1.25f, renderer.getScaleX(), 0f);
            assertEquals(0f, colours.getTransitionAlpha(), 0f);
            tree.dispatchOnPreDraw();

            behind.beforeBind = () -> assertEquals("Release the selected card's paint before recycling", 1f,
                    colours.getTransitionAlpha(), 0f);
            f.bind(behind, new Work());
            tree.dispatchOnPreDraw();
            assertEquals(0f, colours.getTransitionAlpha(), 0f);

            f.harness.invoke(Holder.class.getMethod("pause"),behind);
            tree.dispatchOnPreDraw();
            assertEquals(0f,colours.getTransitionAlpha(),0f);
            f.holder.A2.mFeedContext.current = f.holder;
            f.select();
            tree.dispatchOnPreDraw();
            assertEquals("The still visible outgoing card keeps its paint lease", 0f,
                    colours.getTransitionAlpha(), 0f);

            behind.w.layout(0, -2400, 270, -1800);
            f.holder.w.layout(0, 0, 270, 600);
            tree.dispatchOnGlobalLayout();
            tree.dispatchOnPreDraw();
            assertEquals(1f, renderer.getScaleX(), 0f);
            assertEquals(1f, colours.getTransitionAlpha(), 0f);
            f.framing.setEnabled(false);
            assertEquals(1f, f.surface.getScaleX(), 0f);
        } finally {
            HostAdaptation.setCurrentProfile(previous);
        }
    }

    @Test public void rendererMustBelongToCardAndLeaveRotatedPinchedOrUnclippedLayoutsAlone() {
        Activity a=Robolectric.buildActivity(Activity.class).setup().get();
        try {
            FrameLayout card=new FrameLayout(a),parent=new FrameLayout(a);
            card.addView(parent,new FrameLayout.LayoutParams(-1,-1));
            SurfaceView surface=new SurfaceView(a);parent.addView(surface,new FrameLayout.LayoutParams(-1,-1));a.setContentView(card);
            Matrix m=new Matrix();
            card.layout(0,0,1080,2400);parent.layout(0,0,1080,2400);surface.layout(0,240,1080,2160);
            FeedVideoFraming.Geometry g=new FeedVideoFraming.Geometry();
            assertTrue(g.frame(surface,card,1080,1920));g.restore();
            assertFalse(g.frame(parent,card,1080,1920)); // not a render surface
            assertFalse(g.frame(surface,new FrameLayout(a),1080,1920));
            surface.setRotation(90);assertFalse(g.frame(surface,card,1080,1920));surface.setRotation(0);
            parent.setScaleX(.7f);assertFalse(g.frame(surface,card,1080,1920));parent.setScaleX(1);
            card.setClipChildren(false);assertFalse(g.frame(surface,card,1080,1920));card.setClipChildren(true);
            assertFalse(g.frame(surface,card,1920,1080)); // host plane doesn't match supplied video's aspect
        } finally {a.finish();}
    }

    @Test public void framingDenialsDistinguishNativeLayersFromWrongAncestry() throws Exception {
        try (FramingFixture f=new FramingFixture()) {
            FeedVideoFraming.Geometry geometry=new FeedVideoFraming.Geometry();
            f.surface.setAnimation(new android.view.animation.AlphaAnimation(1f,1f));
            assertFalse(geometry.frame(f.surface,f.holder.w,270,480));
            assertEquals("native_animation",geometry.reason);
            f.surface.clearAnimation();
            f.surface.setClipBounds(new android.graphics.Rect(0,0,270,400));
            assertFalse(geometry.frame(f.surface,f.holder.w,270,480));
            assertEquals("native_clip",geometry.reason);
            f.surface.setClipBounds(null);
            f.surface.setTranslationY(10f);
            assertFalse(geometry.frame(f.surface,f.holder.w,270,480));
            assertEquals("native_translation",geometry.reason);
            f.surface.setTranslationY(0f);
            assertNull(f.surface.getClipBounds());
            f.holder.w.setClipBounds(new android.graphics.Rect(0,0,270,590));
            assertFalse(geometry.frame(f.surface,f.holder.w,270,480));
            assertEquals("native_clip",geometry.reason);
            assertEquals("card",geometry.blockedLayer);
            FrameLayout unrelated=new FrameLayout(f.activity);
            unrelated.layout(0,0,270,600);
            assertFalse(geometry.frame(f.surface,unrelated,270,480));
            assertEquals("renderer_outside_card",geometry.reason);
            assertEquals("ancestry",geometry.blockedLayer);
            assertEquals(1f,f.surface.getScaleX(),0f);
        }
    }

    @Test public void onlyVerifiedColourBandsAreSuppressedWhileVideoIsEnlargedToFill() throws Exception {
        try (FramingFixture f=new FramingFixture()) {
            FrameLayout card=f.holder.w;
            View overlay=new View(f.activity);
            card.addView(overlay,new FrameLayout.LayoutParams(270,90));
            com.ss.android.ugc.aweme.view.MeasureOnceCheckDrawChildRelativeLayout decoration=
                    new com.ss.android.ugc.aweme.view.MeasureOnceCheckDrawChildRelativeLayout(f.activity);
            decoration.setId(0x7f0a3ffa);
            FrameLayout colours=new FrameLayout(f.activity);
            colours.setId(0x7f0a3fac);
            decoration.addView(colours,new android.widget.RelativeLayout.LayoutParams(-1,-1));
            card.addView(decoration,new FrameLayout.LayoutParams(-1,-1));
            for (int gravity:new int[]{Gravity.TOP,Gravity.BOTTOM}) {
                android.widget.ImageView band=new android.widget.ImageView(f.activity);
                band.setScaleType(android.widget.ImageView.ScaleType.CENTER_CROP);
                band.setImageDrawable(new android.graphics.drawable.ColorDrawable(0xff75675f));
                colours.addView(band,new FrameLayout.LayoutParams(270,70,gravity|Gravity.CENTER_HORIZONTAL));
            }
            decoration.layout(0,0,270,600);
            colours.layout(0,0,270,600);
            FeedVideoFraming.Geometry geometry=new FeedVideoFraming.Geometry();
            assertTrue(geometry.frame(f.surface,card,270,480));
            geometry.syncColouring(card,f.surface);
            assertEquals(0f,colours.getTransitionAlpha(),0f);
            assertEquals(1f,overlay.getTransitionAlpha(),0f);
            assertEquals(View.VISIBLE,colours.getVisibility());
            assertEquals(1f,colours.getAlpha(),0f);

            f.surface.layout(0,225,270,375);
            assertTrue(geometry.frame(f.surface,card,270,150));
            geometry.syncColouring(card,f.surface);
            assertEquals("Horizontal fit still owns its native fill",1f,colours.getTransitionAlpha(),0f);

            f.surface.layout(0,60,270,540);
            assertTrue(geometry.frame(f.surface,card,270,480));
            colours.addView(new View(f.activity),new FrameLayout.LayoutParams(30,30));
            geometry.syncColouring(card,f.surface);
            assertEquals("Unexpected children preserve native behavior",1f,colours.getTransitionAlpha(),0f);
            colours.removeViewAt(2);
            geometry.syncColouring(card,f.surface);
            assertEquals(0f,colours.getTransitionAlpha(),0f);
            colours.setTransitionAlpha(.5f);
            geometry.restore();
            assertEquals("Restore must yield to a newer native value",.5f,colours.getTransitionAlpha(),0f);
        }
    }

    @Test @Config(qualifiers="w360dp-h800dp-port")
    public void translatedUpperBandTracksTheRealCurrentBindingAndReleasesBeforeSameWorkRebind() throws Throwable {
        try (FramingFixture f=new FramingFixture(true)) {
            FrameLayout card=f.holder.w;
            com.ss.android.ugc.aweme.view.MeasureOnceCheckDrawChildRelativeLayout overlay=
                    new com.ss.android.ugc.aweme.view.MeasureOnceCheckDrawChildRelativeLayout(f.activity);
            overlay.setId(0x7f0a3ffa);
            FrameLayout colours=new FrameLayout(f.activity);
            colours.setId(0x7f0a3fac);
            overlay.addView(colours,new android.widget.RelativeLayout.LayoutParams(-1,-1));
            card.addView(overlay,new FrameLayout.LayoutParams(-1,-1));

            android.widget.ImageView top=new android.widget.ImageView(f.activity);
            top.setScaleType(android.widget.ImageView.ScaleType.CENTER_CROP);
            android.graphics.Bitmap bitmap=android.graphics.Bitmap.createBitmap(2,2,android.graphics.Bitmap.Config.ARGB_8888);
            top.setImageDrawable(new android.graphics.drawable.BitmapDrawable(f.activity.getResources(),bitmap));
            colours.addView(top,new FrameLayout.LayoutParams(270,70,Gravity.TOP|Gravity.CENTER_HORIZONTAL));
            overlay.layout(0,0,270,600);
            colours.layout(0,0,270,600);
            top.layout(0,0,270,70);

            f.select();
            ViewTreeObserver tree=card.getViewTreeObserver();
            assertFalse(tree.dispatchOnPreDraw());
            assertEquals(0f,colours.getTransitionAlpha(),0f);

            android.graphics.Rect cardRect=new android.graphics.Rect(),videoRect=new android.graphics.Rect();
            assertSame(card.getWindowToken(),f.surface.getWindowToken());
            assertTrue(card.getGlobalVisibleRect(cardRect));
            assertTrue(f.surface.getGlobalVisibleRect(videoRect));
            assertEquals("Full card must be visible in the fixture: "+cardRect,card.getHeight(),cardRect.height());
            assertTrue("Renderer "+videoRect+" must fill card "+cardRect,videoRect.contains(cardRect));

            top.setTranslationY(1.5f);
            tree.dispatchOnGlobalLayout();
            assertFalse(tree.dispatchOnPreDraw());
            assertEquals(1f,colours.getTransitionAlpha(),0f);
            assertEquals("A currently bound, fully covering renderer can retain the translated top",0f,top.getTransitionAlpha(),0f);

            card.offsetTopAndBottom(2);
            assertTrue(card.getGlobalVisibleRect(cardRect) && cardRect.height()<card.getHeight());
            assertFalse(tree.dispatchOnPreDraw());
            assertEquals("A clipped card restores the translated band",1f,top.getTransitionAlpha(),0f);
            card.offsetTopAndBottom(-2);
            tree.dispatchOnGlobalLayout();
            assertFalse(tree.dispatchOnPreDraw());
            assertEquals(0f,top.getTransitionAlpha(),0f);

            f.holder.B2.mFeedContext.current=null;
            assertFalse(tree.dispatchOnPreDraw());
            assertEquals("Losing the current holder revokes suppression without a layout event",1f,top.getTransitionAlpha(),0f);
            f.holder.B2.mFeedContext.current=f.holder;
            tree.dispatchOnGlobalLayout();
            assertFalse(tree.dispatchOnPreDraw());
            assertEquals(0f,top.getTransitionAlpha(),0f);

            f.holder.beforeBind=()->assertEquals("The old lease is restored before the host writes a new binding",1f,top.getTransitionAlpha(),0f);
            f.bind(f.holder,f.holder.work);
            assertFalse(tree.dispatchOnPreDraw());
            assertEquals("A rebind must never reuse the previous top proof",1f,top.getTransitionAlpha(),0f);
            assertEquals(1.5f,top.getTranslationY(),0f);

            top.setTranslationY(0f);
            tree.dispatchOnGlobalLayout();
            tree.dispatchOnPreDraw();
            assertEquals(0f,colours.getTransitionAlpha(),0f);

            f.holder.work=new Work(); // A replaced work can also be observed without a bind callback.
            top.setTranslationY(1.5f);
            tree.dispatchOnGlobalLayout();
            tree.dispatchOnPreDraw();
            assertEquals("The new work cannot inherit the previous bitmap proof",1f,top.getTransitionAlpha(),0f);
        }
    }

    private static final class FramingFixture implements AutoCloseable {
        final Activity activity=Robolectric.buildActivity(Activity.class).setup().visible().get();
        final Holder holder=new Holder();
        final SurfaceView surface=new SurfaceView(activity);
        final Pager pager;
        final VideoPageEntryHookTest.Harness harness=new VideoPageEntryHookTest.Harness();
        final FeedVideoFraming framing;

        FramingFixture() throws Exception {
            this(false);
        }
        FramingFixture(boolean incoming) throws Exception {
            this(incoming, false);
        }
        FramingFixture(boolean incoming, boolean bottomSpace) throws Exception {
            holder.w=visibleCard(activity);
            Params params = params();
            params.mFeedContext.current=holder;
            holder.player=()->surface;
            holder.w.addView(surface,new FrameLayout.LayoutParams(270,480));
            pager=incoming?new Pager(activity):null;
            if (pager==null) activity.setContentView(holder.w);
            else {
                params.mFeedContext.f=pager;
                pager.addView(holder.w,new FrameLayout.LayoutParams(270,600));
                if (bottomSpace) {
                    FrameLayout wrapper = new FrameLayout(activity);
                    wrapper.setId(0x7f0ad352);
                    pager.setId(0x7f0acc69);
                    pager.insets = new WindowInsets.Builder()
                            .setVisible(WindowInsets.Type.navigationBars(), false).build();
                    pager.windowVisibility = View.VISIBLE;
                    View spacer = new View(activity);
                    spacer.setId(0x7f0a0bed);
                    params.mFeedContext.j = spacer;
                    wrapper.addView(pager, new FrameLayout.LayoutParams(270, 600));
                    wrapper.addView(spacer, new FrameLayout.LayoutParams(270, 40, Gravity.BOTTOM));
                    activity.setContentView(wrapper);
                    wrapper.layout(0, 0, 270, 640);
                    spacer.layout(0, 600, 270, 640);
                } else activity.setContentView(pager);
                View decor=activity.getWindow().getDecorView();
                decor.measure(View.MeasureSpec.makeMeasureSpec(270,View.MeasureSpec.EXACTLY),
                        View.MeasureSpec.makeMeasureSpec(bottomSpace ? 640 : 600,View.MeasureSpec.EXACTLY));
                decor.layout(0,0,270,bottomSpace ? 640 : 600);pager.layout(0,0,270,600);
            }
            holder.w.layout(0,0,270,600);
            surface.layout(0,60,270,540);
            surface.setPivotY(240f);
            List<RuleScanResult> results=new ArrayList<>();
            add(results,"feed_holder_page_selected",Holder.class,"selected");
            add(results,"feed_holder_resume",Holder.class,"resume");
            add(results,"feed_holder_pause",Holder.class,"pause");
            add(results,"feed_aweme_accessor",Holder.class,"getAweme");
            add(results,"auto_slide_current_holder",Panel.class,"currentHolder");
            add(results,"auto_slide_comments_showing",Dialog.class,"comments",boolean.class);
            if (incoming) {
                add(results,"feed_item_bind_aweme",Holder.class,"bind",Work.class);
                add(results,"feed_item_bind_aweme_position",Holder.class,"bind",Work.class,int.class);
                add(results,"auto_slide_pager_touch",Pager.class,"dispatchTouchEvent",MotionEvent.class);
                add(results,"auto_slide_scroll_state",Pager.class,"getScrollState");
            }
            framing=FeedVideoFraming.install(harness.framework,new HostScanReport("test",results,false),
                    getClass().getClassLoader(),true,s->{}, bottomSpace ? () -> true : null);
        }

        private static void add(List<RuleScanResult> results,String id,Class<?> owner,String name,Class<?>... args)
                throws NoSuchMethodException {
            VideoPageEntryHookTest.add(results,id,owner.getMethod(name,args));
        }

        private Params params(){
            if(HostAdaptation.currentProfile()==HostAdaptation.PROFILE_417)return holder.M2;
            return HostAdaptation.currentProfile()==HostAdaptation.PROFILE_413?holder.A2:holder.B2;
        }
        void comments(boolean open) throws Throwable {
            String change=HostAdaptation.currentProfile()==HostAdaptation.PROFILE_417?"LJJIJIL":"LJJIJIIJIL";
            harness.invoke(Dialog.class.getMethod(change,String.class,boolean.class),params().mFeedContext.L0,"comment_panel",open);
        }
        void pause() throws Throwable {harness.invoke(Holder.class.getMethod("pause"),holder);}
        void resume() throws Throwable {harness.invoke(Holder.class.getMethod("resume"),holder);}
        void resetScale(){surface.setScaleX(1f);surface.setScaleY(1f);}
        void select() throws Throwable {harness.invoke(Holder.class.getMethod("selected"),holder);}
        ViewTreeObserver selectFramed() throws Throwable {
            select();
            ViewTreeObserver tree=holder.w.getViewTreeObserver();
            assertFalse(tree.dispatchOnPreDraw());
            assertEquals(1.25f,surface.getScaleX(),0f);
            assertEquals(1.25f,surface.getScaleY(),0f);
            return tree;
        }
        Runnable prepareLayoutRecovery() {
            return framing.prepareLayoutRecovery(surface,holder.work,holder.work.getVideo());
        }
        void bind(Holder target,Work work) throws Throwable {harness.invoke(Holder.class.getMethod("bind",Work.class),target,work);}
        Holder nextCard() {
            Holder next=new Holder();
            next.B2.mFeedContext=holder.B2.mFeedContext;
            next.w=visibleCard(activity);
            SurfaceView media=new SurfaceView(activity);
            next.player=()->media;
            next.w.addView(media,new FrameLayout.LayoutParams(270,480,Gravity.CENTER));
            pager.addView(next.w,new FrameLayout.LayoutParams(270,600));
            next.w.measure(View.MeasureSpec.makeMeasureSpec(270,View.MeasureSpec.EXACTLY),
                    View.MeasureSpec.makeMeasureSpec(600,View.MeasureSpec.EXACTLY));
            next.w.layout(0,600,270,1200);
            return next;
        }
        @Override public void close(){framing.close();activity.finish();}
    }

    public static class Holder {
        public FrameLayout w;
        public final Params B2=new Params();
        public final Params A2=new Params();
        public final Params M2=new Params();
        private Work work=new Work();
        Runnable beforeBind;
        IFeedPlayerView player;
        int workReads;

        public void selected(){}
        public void resume(){}
        public void onHolderResume(int reason){}
        public void onPanelHandlePageResume(){}
        public void pause(){}
        public void bind(Work bound){if(beforeBind!=null)beforeBind.run();work=bound;}
        public void bind(Work bound,int position){bind(bound);}
        public Work getAweme(){workReads++;return work;}
        public IFeedPlayerView getFeedPlayerView(){return player;}
    }

    public static class Pager extends FrameLayout {
        int state=1;
        WindowInsets insets;
        Integer windowVisibility;
        Pager(Activity owner){super(owner);}
        @Override public boolean dispatchTouchEvent(MotionEvent event){return super.dispatchTouchEvent(event);}
        @Override public WindowInsets getRootWindowInsets(){return insets==null?super.getRootWindowInsets():insets;}
        @Override public int getWindowVisibility(){return windowVisibility==null?super.getWindowVisibility():windowVisibility;}
        public int getScrollState(){return state;}
    }
    public static class Params {public Panel mFeedContext=new Panel();}
    public static class Panel {
        public final Dialog L0=new Dialog();
        public Pager f;
        public View j;
        Holder current;
        public Holder currentHolder(){return current;}
        public String getEventType(){return "homepage_hot";}
    }
    public static class Dialog {
        boolean open;
        public boolean comments(boolean unused){return open;}
        public void LJJIJIIJIL(String name,boolean show){open=show;}
        public void LJJIJIL(String name,boolean show){open=show;}
    }
    public static class Work {
        private final Video video;
        Work(){this(new Video());}
        Work(Video video){this.video=video;}
        public int getAwemeType(){return 0;}
        public boolean isLive(){return false;}
        public boolean getAd(){return false;}
        public Video getVideo(){return video;}
    }
    public static class Video {
        public final int t,s;
        Video(){this(270,480);}
        Video(int width,int height){t=width;s=height;}
    }
}
