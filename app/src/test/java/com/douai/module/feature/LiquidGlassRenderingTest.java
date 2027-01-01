package com.douai.module.feature;

import android.app.Activity;
import android.graphics.Bitmap;
import android.graphics.BitmapShader;
import android.graphics.Canvas;
import android.graphics.Color;
import android.graphics.Rect;
import android.graphics.RenderEffect;
import android.graphics.Matrix;
import android.graphics.Paint;
import android.graphics.Outline;
import android.graphics.RectF;
import android.graphics.RuntimeShader;
import android.graphics.Shader;
import android.graphics.SurfaceTexture;
import android.graphics.drawable.ColorDrawable;
import android.os.Handler;
import android.view.PixelCopy;
import android.view.Surface;
import android.view.SurfaceHolder;
import android.view.SurfaceView;
import android.view.TextureView;
import android.view.View;
import android.widget.FrameLayout;
import android.widget.ImageView;
import android.widget.LinearLayout;
import android.widget.RelativeLayout;
import android.widget.TextView;

import androidx.constraintlayout.widget.ConstraintLayout;

import com.bytedance.lighten.loader.SmartImageView;
import com.douai.module.scan.HostAdaptation;
import com.ss.android.ugc.aweme.discover.widget.BannerViewPager;
import com.ss.android.ugc.aweme.profile.ui.ProfileBannerLayout;

import org.junit.Test;
import org.junit.runner.RunWith;
import org.robolectric.Robolectric;
import org.robolectric.RobolectricTestRunner;
import org.robolectric.annotation.Config;
import org.robolectric.annotation.LooperMode;
import org.robolectric.annotation.GraphicsMode;
import org.robolectric.shadows.ShadowLooper;

import java.lang.reflect.Proxy;
import java.util.ArrayList;
import java.util.List;

import static org.junit.Assert.*;

@RunWith(RobolectricTestRunner.class)
@Config(manifest = Config.NONE, sdk = 35, packageName = "com.douai.module")
@LooperMode(LooperMode.Mode.PAUSED)
public final class LiquidGlassRenderingTest {
    @Test public void stablePauseKeepsOneSampleUntilSeekGeometryOrResume() {
        try (Fixture f = new Fixture(); LiquidGlassBackdrop backdrop = f.backdrop()) {
            backdrop.setSource(f.surface);
            Object paused = new Object();
            for (int i = 0; i < 375; i++) {
                f.now += 80;
                backdrop.refresh(view -> null);
                f.copy.complete(i, PixelCopy.SUCCESS);
            }
            assertEquals(375, f.copy.requests.size());
            f.now += 80;
            backdrop.refresh(view -> paused);
            assertEquals(80,backdrop.nextPollMillis());
            f.copy.complete(375, PixelCopy.SUCCESS);
            Bitmap held = backdrop.frame();
            int checks=0;
            long end=f.now+30_000;
            while(f.now<end){
                assertEquals(240,backdrop.nextPollMillis());
                f.now+=backdrop.nextPollMillis();
                backdrop.prepareForDraw();
                backdrop.refresh(view -> paused);
                checks++;
            }
            assertEquals(125,checks);
            assertEquals(376, f.copy.requests.size());
            assertEquals(376, backdrop.counts.copies);
            assertSame(held, backdrop.frame());
            backdrop.refresh(view -> null);
            assertEquals(80,backdrop.nextPollMillis());
            f.copy.complete(376, PixelCopy.SUCCESS);
            assertTrue(held.isRecycled());
            f.now += 80;
            backdrop.refresh(view -> paused);
            f.copy.complete(377, PixelCopy.SUCCESS);
            f.surface.setTranslationY(10);
            backdrop.prepareForDraw();
            f.now += 80;
            backdrop.refresh(view -> paused);
            f.copy.complete(378, PixelCopy.SUCCESS);
            f.now += 80;
            backdrop.refresh(view -> null);
            assertEquals(380, f.copy.requests.size());
            f.copy.complete(379, PixelCopy.SUCCESS);
        }
        assertBudgetAvailable();
    }

    @Test public void seekInvalidatesDelayedPausedCopyWithoutInterruptingAnOrdinaryPlayingCopy() {
        try (Fixture f = new Fixture(); LiquidGlassBackdrop backdrop = f.backdrop()) {
            backdrop.setSource(f.surface);
            Object pause = new Object();
            backdrop.refresh(view -> null);
            backdrop.invalidatePausedSample();
            f.copy.complete(0, PixelCopy.SUCCESS);
            Bitmap playing = backdrop.frame();
            assertNotNull(playing);

            f.now += 80;
            backdrop.refresh(view -> pause);
            backdrop.invalidatePausedSample();
            f.now += 80;
            backdrop.refresh(view -> null);
            assertEquals(2, f.copy.requests.size());
            f.now += 400;
            f.copy.complete(1, PixelCopy.SUCCESS);
            assertTrue(f.copy.requests.get(1).bitmap.isRecycled());
            assertSame(playing, backdrop.frame());

            backdrop.refresh(view -> pause);
            f.copy.complete(2, PixelCopy.SUCCESS);
            assertTrue(playing.isRecycled());
            f.now += 80;
            backdrop.refresh(view -> pause);
            assertEquals(3, f.copy.requests.size());
        }
        assertBudgetAvailable();
    }

    @Test public void pausedSampleCannotOverwriteAnotherPlaybackSession() {
        try (Fixture f = new Fixture(); LiquidGlassBackdrop backdrop = f.backdrop()) {
            backdrop.setSource(f.surface);
            Object[] pause = {new Object()};
            backdrop.refresh(view -> pause[0]);
            pause[0] = new Object();
            f.copy.complete(0, PixelCopy.SUCCESS);
            assertNull(backdrop.frame());
            assertTrue(f.copy.requests.get(0).bitmap.isRecycled());
            f.now += 80;
            backdrop.refresh(view -> pause[0]);
            f.copy.complete(1, PixelCopy.SUCCESS);
            assertNotNull(backdrop.frame());
            ValidSurface replacement = new ValidSurface();
            try {
                f.surface.currentSurface = replacement;
                f.now += 80;
                backdrop.refresh(view -> pause[0]);
                assertSame(replacement, f.copy.requests.get(2).source);
                f.copy.complete(2, PixelCopy.SUCCESS);
            } finally {
                replacement.release();
            }
        }
        assertBudgetAvailable();
    }

    @Test public void theSameNativeViewCanBeReboundAfterTemporaryDetach() {
        try(Fixture f=new Fixture();LiquidGlassBackdrop backdrop=f.backdrop()){
            backdrop.setSource(f.surface);
            backdrop.refresh();
            f.copy.complete(0,PixelCopy.SUCCESS);
            assertTrue(backdrop.owns(f.surface));
            Bitmap previous=backdrop.frame();
            assertNotNull(previous);
            f.root.removeView(f.surface);
            assertFalse(backdrop.owns(f.surface));
            assertTrue(previous.isRecycled());
            f.root.addView(f.surface,0,new FrameLayout.LayoutParams(240,320));
            f.surface.layout(40,60,280,380);
            if(!backdrop.owns(f.surface))backdrop.setSource(f.surface);
            backdrop.refresh();
            f.copy.complete(1,PixelCopy.SUCCESS);
            assertTrue(backdrop.owns(f.surface));
            assertNotNull(backdrop.frame());
            assertNotSame(previous,backdrop.frame());
        }
        assertBudgetAvailable();
    }

    @Test @GraphicsMode(GraphicsMode.Mode.NATIVE)
    public void defaultProfileUsesNativeGradientEvenWhenThePictureIsOnlyAPlaceholder() {
        try(Fixture f=new Fixture()){
            android.widget.ImageView image=new android.widget.ImageView(f.activity);
            var placeholder=new ColorDrawable(Color.WHITE);
            image.setImageDrawable(placeholder);
            image.layout(0,0,80,40);
            placeholder.setBounds(0,0,80,40);
            var gradient=new android.graphics.drawable.GradientDrawable(
                    android.graphics.drawable.GradientDrawable.Orientation.TOP_BOTTOM,
                    new int[]{Color.TRANSPARENT,0xffff6598});
            gradient.setBounds(11,7,91,47);
            Bitmap sample=Bitmap.createBitmap(40,20,Bitmap.Config.ARGB_8888);
            try {
                assertEquals(LiquidGlassBackdrop.ProfilePaint.BACKGROUND,
                        LiquidGlassBackdrop.drawProfileCover(image,placeholder,gradient,null,sample));
                int high=sample.getPixel(20,1),low=sample.getPixel(20,18);
                assertEquals(255,Color.alpha(high));
                assertEquals(255,Color.alpha(low));
                assertTrue(Color.green(high)>Color.green(low)+60);
                assertTrue(Color.red(low)>Color.green(low)+60);
                assertEquals(LiquidGlassBackdrop.ProfilePaint.NONE,
                        LiquidGlassBackdrop.drawProfileCover(new View(f.activity),null,null,null,sample));
            }finally {
                sample.recycle();
            }
        }
    }

    @Test public void uniformlyScaledVideoStillSamplesItsBufferAndMapsTheClippedFootprint() {
        try(Fixture f=new Fixture();LiquidGlassBackdrop backdrop=f.backdrop()){
            f.surface.setPivotX(0);
            f.surface.setPivotY(0);
            f.surface.setScaleX(1.25f);
            f.surface.setScaleY(1.25f);
            f.surface.setTranslationX(-80);
            backdrop.setSource(f.surface);
            backdrop.refresh();
            assertEquals(1,f.copy.requests.size());
            f.copy.complete(0,PixelCopy.SUCCESS);
            assertEquals(new Rect(-40,60,260,460),backdrop.sourceBounds());
            assertEquals(new Rect(0,60,260,460),backdrop.visibleBounds());
            assertEquals(240,backdrop.frame().getWidth());

            f.surface.setRotation(10);
            f.now=200;
            backdrop.refresh();
            assertNull(backdrop.frame());
            assertEquals(1,f.copy.requests.size());
        }
        assertBudgetAvailable();
    }

    @Test public void nonuniformCommentAncestorCanSampleOnlyTheIndependentRawBuffer() {
        try (Fixture f = new Fixture(); LiquidGlassBackdrop backdrop = f.backdrop()) {
            FrameLayout commentVideoHost = new FrameLayout(f.activity);
            f.root.removeView(f.surface);
            f.root.addView(commentVideoHost, new FrameLayout.LayoutParams(480, 560));
            commentVideoHost.addView(f.surface, new FrameLayout.LayoutParams(240, 320));
            commentVideoHost.layout(0, 0, 480, 560);
            f.surface.layout(40, 60, 280, 380);
            commentVideoHost.setPivotX(0);
            commentVideoHost.setPivotY(0);
            commentVideoHost.setScaleX(.8f);
            commentVideoHost.setScaleY(1.15f);

            backdrop.setSource(f.surface);
            backdrop.refresh();
            assertEquals(1, f.copy.requests.size());
            f.copy.complete(0, PixelCopy.SUCCESS);
            Bitmap raw = backdrop.frame();
            assertNotNull(raw);
            assertEquals(240, raw.getWidth());
            assertEquals(320, raw.getHeight());
            assertFalse(backdrop.isScreenMapped());
        }
        assertBudgetAvailable();
    }

    @Test public void transientFailureKeepsOnlyARecentCopyOfTheSameVideoBuffer() {
        try (Fixture f = new Fixture(); LiquidGlassBackdrop backdrop = f.backdrop()) {
            backdrop.setSource(f.surface);
            backdrop.refresh();
            f.copy.complete(0, PixelCopy.SUCCESS);
            Bitmap recent = backdrop.frame();
            assertNotNull(recent);

            f.now = 100;
            backdrop.refresh();
            assertEquals(2, f.copy.requests.size());
            f.copy.complete(1, PixelCopy.ERROR_SOURCE_NO_DATA);
            assertTrue(f.copy.requests.get(1).bitmap.isRecycled());
            assertSame(recent, backdrop.frame());

            f.now = 351;
            assertNull(backdrop.frame());
            assertTrue(recent.isRecycled());
        }
        assertBudgetAvailable();
    }

    @Test public void aNewSurfaceOnTheSameViewInvalidatesThePriorBufferEvenAtTheSameSize() {
        ValidSurface replacement = new ValidSurface();
        try (Fixture f = new Fixture(); LiquidGlassBackdrop backdrop = f.backdrop()) {
            backdrop.setSource(f.surface);
            backdrop.refresh();
            f.copy.complete(0, PixelCopy.SUCCESS);
            Bitmap old = backdrop.frame();
            assertNotNull(old);

            f.surface.currentSurface = replacement;
            assertNull(backdrop.frame());
            assertTrue(old.isRecycled());
        } finally {
            replacement.release();
        }
        assertBudgetAvailable();
    }

    @Test public void changingTheBufferOnTheSameViewClearsTheOldCaptureBackoff() {
        try (Fixture f = new Fixture(); LiquidGlassBackdrop backdrop = f.backdrop()) {
            backdrop.setSource(f.surface);
            for (int i = 0; i < 3; i++) {
                f.now = i * 100;
                backdrop.refresh();
                f.copy.complete(i, PixelCopy.ERROR_SOURCE_NO_DATA);
            }
            Surface replacement = new ValidSurface();
            try {
                f.surface.currentSurface = replacement;
                f.now = 201;
                backdrop.refresh();
                assertEquals(4, f.copy.requests.size());
                assertSame(replacement, f.copy.requests.get(3).source);
                f.copy.complete(3, PixelCopy.SUCCESS);
                assertNotNull(backdrop.frame());
            } finally {
                replacement.release();
            }
        }
        assertBudgetAvailable();
    }

    @Test @GraphicsMode(GraphicsMode.Mode.NATIVE)
    public void decorativeSamplingDrawsOnlyTheCoverDrawableIntoABoundedBitmap() {
        try(Fixture f=new Fixture()){
            android.widget.ImageView image=new android.widget.ImageView(f.activity);
            image.setBackgroundColor(Color.YELLOW);
            image.layout(0,0,80,40);
            Bitmap artwork=Bitmap.createBitmap(80,40,Bitmap.Config.ARGB_8888);
            Bitmap sample=Bitmap.createBitmap(40,20,Bitmap.Config.ARGB_8888);
            try {
                Canvas original=new Canvas(artwork);
                original.drawColor(Color.RED);
                Paint blue=new Paint();blue.setColor(Color.BLUE);
                original.drawRect(40,0,80,40,blue);
                var drawable=new android.graphics.drawable.BitmapDrawable(f.activity.getResources(),artwork);
                image.setImageDrawable(drawable);
                drawable.setBounds(0,0,80,40);
                assertTrue(LiquidGlassBackdrop.drawCover(image,drawable,sample));
                assertEquals(Color.RED,sample.getPixel(6,10));
                assertEquals(Color.BLUE,sample.getPixel(34,10));
            }finally{
                sample.recycle();
                artwork.recycle();
            }
        }
    }

    @Test @GraphicsMode(GraphicsMode.Mode.NATIVE)
    public void movingTheSameVerifiedDecorativeImageKeepsThePublishedSample() throws Exception {
        HostAdaptation.Profile previous = HostAdaptation.currentProfile();
        HostAdaptation.setCurrentProfile(HostAdaptation.PROFILE_413);
        Bitmap artwork = checker(240, 320);
        try (Fixture f = new Fixture(); LiquidGlassBackdrop backdrop = f.backdrop()) {
            SmartImageView cover = addVerifiedDecorativeCover(f);
            cover.setImageBitmap(artwork);
            cover.getDrawable().setBounds(0, 0, 240, 320);
            assertTrue(LiquidGlassProfileSurfaces.isBackdropImage(cover));

            backdrop.setSource(cover);
            backdrop.refresh();
            Bitmap original = backdrop.frame();
            assertNotNull(original);
            assertTrue(backdrop.isDecorativeSample());
            assertEquals(640,backdrop.nextPollMillis());
            f.now=110;
            backdrop.refresh();
            assertEquals(560,backdrop.nextPollMillis());
            cover.setTranslationY(16);

            f.now = 900;
            backdrop.refresh();
            assertSame(original, backdrop.frame());
            assertTrue(f.copy.requests.isEmpty());

            ProfileBannerLayout nativeBanner=f.root.findViewById(0x7f0a938b);
            nativeBanner.bind(null);
            assertNull("A reused photo drawable cannot carry across an unbound profile", backdrop.frame());
            assertEquals(80,backdrop.nextPollMillis());
            assertTrue(original.isRecycled());
        } finally {
            artwork.recycle();
            HostAdaptation.setCurrentProfile(previous);
        }
        assertBudgetAvailable();
    }

    @Test @GraphicsMode(GraphicsMode.Mode.NATIVE)
    public void panelFallbackDoesNotShowUnfilteredVideoEdgesAndStillHasGlassTone() {
        try (Fixture f=new Fixture(); LiquidGlassBackdrop backdrop=f.backdrop()) {
            f.label.setBackgroundColor(Color.WHITE);
            try (LiquidGlassDrawable glass=new LiquidGlassDrawable(f.label,false,backdrop)) {
                Bitmap image=Bitmap.createBitmap(160,240,Bitmap.Config.ARGB_8888);
                try {
                    glass.setBounds(0,0,160,240);
                    image.eraseColor(Color.BLACK);
                    glass.draw(new Canvas(image));
                    int overBlack=image.getPixel(80,120);
                    image.eraseColor(Color.WHITE);
                    glass.draw(new Canvas(image));
                    assertEquals(overBlack,image.getPixel(80,120));
                    assertNotEquals(Color.WHITE,image.getPixel(80,120));
                    assertNotEquals(image.getPixel(80,22),image.getPixel(80,218));
                }finally{
                    image.recycle();
                }
            }
        }
    }

    @Test public void largePortraitAndLandscapeCaptureFit512WithoutUpscaling() {
        assertArrayEquals(new int[]{230, 512}, LiquidGlassBackdrop.captureSize(1080, 2400));
        assertArrayEquals(new int[]{512, 230}, LiquidGlassBackdrop.captureSize(2400, 1080));
        assertArrayEquals(new int[]{120, 80}, LiquidGlassBackdrop.captureSize(120, 80));
        assertArrayEquals(new int[]{1, 512}, LiquidGlassBackdrop.captureSize(1, Integer.MAX_VALUE));
    }

    @Test public void oneFlightPerWindowAnd15HzLimitBoundCaptureWork() {
        try (Fixture f = new Fixture(); LiquidGlassBackdrop backdrop = f.backdrop()) {
            backdrop.setSource(f.surface);
            backdrop.refresh(); backdrop.refresh();
            assertEquals(1, f.copy.requests.size());
            try (LiquidGlassBackdrop other = f.backdrop()) {
                other.setSource(f.surface); other.refresh();
                assertEquals(1, f.copy.requests.size());
            }
            f.copy.complete(0, PixelCopy.SUCCESS);
            assertNotNull(backdrop.frame());
            f.now = 66; backdrop.refresh();
            assertEquals(1, f.copy.requests.size());
            f.now = 67; backdrop.refresh();
            assertEquals(2, f.copy.requests.size());
            f.copy.complete(1, PixelCopy.SUCCESS);
        }
        assertBudgetAvailable();
    }

    @Test public void sourceChangeAndCloseDiscardLateCopiesWithoutRecyclingInFlight() {
        try (Fixture f = new Fixture(); LiquidGlassBackdrop backdrop = f.backdrop()) {
            backdrop.setSource(f.surface); backdrop.refresh();
            Bitmap pending = f.copy.requests.get(0).bitmap;
            backdrop.setSource(null);
            assertFalse("PixelCopy may still be writing", pending.isRecycled());
            f.copy.complete(0, PixelCopy.SUCCESS);
            assertTrue(pending.isRecycled()); assertNull(backdrop.frame());
            f.now = 100; backdrop.setSource(f.surface); backdrop.refresh();
            Bitmap closing = f.copy.requests.get(1).bitmap;
            backdrop.close();
            assertFalse(closing.isRecycled());
            f.copy.complete(1, PixelCopy.SUCCESS);
            assertTrue(closing.isRecycled());
            f.copy.complete(1, PixelCopy.SUCCESS);
        }
        assertBudgetAvailable();
    }

    @Test public void budgetExhaustionFallsBackBeforeAllocatingOrStartingPixelCopy() {
        try (Fixture f = new Fixture(); LiquidGlassBackdrop backdrop = f.backdrop();
             MediaMemoryBudget.Reservation all = MediaMemoryBudget.tryAcquire(MediaMemoryBudget.CAPACITY_BYTES)) {
            assertNotNull(all);
            backdrop.setSource(f.surface); backdrop.refresh();
            assertTrue(f.copy.requests.isEmpty()); assertNull(backdrop.frame());
        }
        assertBudgetAvailable();
    }

    @Test public void movedOrResizedSourcesCannotPublishStaleGeometry() {
        try (Fixture f = new Fixture(); LiquidGlassBackdrop backdrop = f.backdrop()) {
            backdrop.setSource(f.surface); backdrop.refresh();
            f.surface.setTranslationX(20);
            f.copy.complete(0, PixelCopy.SUCCESS);
            assertNull(backdrop.frame()); assertTrue(f.copy.requests.get(0).bitmap.isRecycled());
            f.now = 100; backdrop.refresh(); f.copy.complete(1, PixelCopy.SUCCESS);
            assertEquals(new Rect(60, 60, 300, 380), backdrop.sourceBounds());
            f.surface.layout(40, 60, 400, 400);
            assertNull(backdrop.frame());
        }
        assertBudgetAvailable();
    }

    @Test public void ordinaryForegroundViewIsNeverCapturedAsItsOwnBackdrop() {
        try (Fixture f = new Fixture(); LiquidGlassBackdrop backdrop = f.backdrop()) {
            backdrop.setSource(f.label); backdrop.refresh();
            assertTrue(f.copy.requests.isEmpty()); assertNull(backdrop.frame());
            assertTrue(backdrop.sourceBounds().isEmpty());
        }
    }

    @Test public void switchingToAnOrdinaryDecoratedImageReleasesThePreviousSource() {
        try (Fixture f = new Fixture(); LiquidGlassBackdrop backdrop = f.backdrop()) {
            backdrop.setSource(f.surface);
            backdrop.refresh();
            f.copy.complete(0, PixelCopy.SUCCESS);
            Bitmap previous = backdrop.frame();
            assertNotNull(previous);

            ImageView ordinary = new ImageView(f.activity);
            ordinary.setId(0x7f0a860d);
            ordinary.setBackgroundColor(Color.YELLOW);
            ordinary.setImageDrawable(new ColorDrawable(Color.BLUE));
            f.root.addView(ordinary, new FrameLayout.LayoutParams(240, 320));
            ordinary.layout(40, 60, 280, 380);
            backdrop.setSource(ordinary);
            backdrop.refresh();
            assertTrue(previous.isRecycled());
            assertNull(backdrop.frame());
            assertEquals(1, f.copy.requests.size());
        }
        assertBudgetAvailable();
    }

    @Test public void drawableChangesOnlyBackgroundAndClearsResourcesBeforeFrameRecycle() {
        try (Fixture f = new Fixture(); LiquidGlassBackdrop backdrop = f.backdrop();
             LiquidGlassDrawable glass = new LiquidGlassDrawable(f.label, true, backdrop)) {
            f.label.setBackground(glass);
            glass.setBounds(0, 0, 160, 48);
            glass.setLight(Float.NaN, Float.POSITIVE_INFINITY);
            f.label.setAlpha(.7f); f.label.setTextColor(Color.MAGENTA);
            backdrop.setSource(f.surface); backdrop.refresh(); f.copy.complete(0, PixelCopy.SUCCESS);
            Bitmap image = Bitmap.createBitmap(160, 48, Bitmap.Config.ARGB_8888);
            glass.draw(new Canvas(image));
            assertEquals("Foreground", f.label.getText().toString());
            assertEquals(Color.MAGENTA, f.label.getCurrentTextColor());
            assertEquals(.7f, f.label.getAlpha(), 0f);
            assertEquals(0, f.label.effectChanges);
            Bitmap sampled = backdrop.frame();
            boolean[] notified = {false};
            Runnable notification = () -> {
                assertFalse("Shader owners must be notified before recycle", sampled.isRecycled());
                notified[0] = true;
            };
            backdrop.addObserver(notification);
            backdrop.setSource(null);
            backdrop.removeObserver(notification);
            assertTrue(notified[0]);
            assertTrue(sampled.isRecycled());
            glass.draw(new Canvas(image));
            image.recycle();
        }
        assertBudgetAvailable();
    }

    @Test public void failureAndDetachReturnReservationsAndLeaveCompatibilityMaterial() {
        try (Fixture f = new Fixture(); LiquidGlassBackdrop backdrop = f.backdrop()) {
            backdrop.setSource(f.surface); backdrop.refresh();
            f.copy.complete(0, PixelCopy.ERROR_SOURCE_NO_DATA);
            assertNull(backdrop.frame()); assertBudgetAvailable();
            f.now = 200; backdrop.refresh(); f.copy.complete(1, PixelCopy.SUCCESS);
            Bitmap sampled = backdrop.frame(); assertNotNull(sampled);
            f.root.removeView(f.surface);
            assertNull(backdrop.frame()); assertTrue(sampled.isRecycled());
        }
        assertBudgetAvailable();
    }

    @Test public void textureReadsUseTheSameBoundedOwnedBufferAndRejectUnknownCropTransforms() {
        try (Fixture f = new Fixture(); LiquidGlassBackdrop backdrop = f.backdrop()) {
            VideoTexture texture = new VideoTexture(f.activity);
            f.root.addView(texture, new FrameLayout.LayoutParams(1080, 1920));
            texture.layout(0, 0, 1080, 1920);
            backdrop.setSource(texture); backdrop.refresh();
            assertNotNull(backdrop.frame());
            assertEquals(288, backdrop.frame().getWidth());
            assertEquals(512, backdrop.frame().getHeight());
            assertEquals(1, texture.reads);
            texture.cropped = true; f.now = 100; backdrop.refresh();
            assertNull(backdrop.frame()); assertEquals(1, texture.reads);
        }
        assertBudgetAvailable();
    }

    @Test @Config(sdk = 28) public void oldAndroidUsesCompatibilityWithoutCapturingUnusedFrames() {
        try (Fixture f = new Fixture(); LiquidGlassBackdrop backdrop = f.backdrop();
             LiquidGlassDrawable glass = new LiquidGlassDrawable(f.label, true, backdrop)) {
            backdrop.setSource(f.surface); backdrop.refresh();
            assertNull(backdrop.frame()); assertTrue(f.copy.requests.isEmpty());
            Bitmap image = Bitmap.createBitmap(160, 48, Bitmap.Config.ARGB_8888);
            glass.setBounds(0, 0, 160, 48); glass.draw(new Canvas(image));
            assertEquals(0, f.label.effectChanges); image.recycle();
        }
        assertBudgetAvailable();
    }

    @Test @GraphicsMode(GraphicsMode.Mode.NATIVE)
    public void navigationMaterialUsesItsWholeCapsuleRegardlessOfDescendantResourceIds() {
        Activity activity = Robolectric.buildActivity(Activity.class).setup().get();
        FrameLayout navigation = new FrameLayout(activity);
        activity.setContentView(navigation); navigation.layout(0, 0, 240, 64);
        try {
            for (int id : new int[]{0x7f0a30de, 0x7f0a3fb2}) {
                navigation.setId(id);
                try (LiquidGlassBackdrop backdrop = new LiquidGlassBackdrop(navigation, ignored -> {});
                     LiquidGlassDrawable glass = new LiquidGlassDrawable(navigation, true, backdrop)) {
                    Bitmap image = Bitmap.createBitmap(240, 64, Bitmap.Config.ARGB_8888);
                    try {
                        glass.setBounds(0, 0, 240, 64); glass.draw(new Canvas(image));
                        assertTrue("Navigation must not shrink into an old Feed icon or progress shape",
                                Color.alpha(image.getPixel(180, 24)) > 0);
                        assertEquals("The navigation capsule keeps its transparent outer corner",
                                0, Color.alpha(image.getPixel(0, 0)));
                    } finally { image.recycle(); }
                }
            }
        } finally { activity.finish(); }
    }

    @Test @GraphicsMode(GraphicsMode.Mode.NATIVE)
    public void fiveStableLabelsReuseOnlyGlyphWidthsAcrossThreeHundredMaterialDraws() {
        Activity activity = Robolectric.buildActivity(Activity.class).setup().get();
        FrameLayout navigation = new FrameLayout(activity);
        for (String value : List.of("首页", "朋友", "消息", "推荐", "我")) {
            TextView label = new TextView(activity);
            label.setText(value);
            label.setTextColor(Color.WHITE);
            navigation.addView(label);
        }
        Bitmap image = Bitmap.createBitmap(160, 48, Bitmap.Config.ARGB_8888);
        Canvas canvas = new Canvas(image);
        try (LiquidGlassBackdrop backdrop = new LiquidGlassBackdrop(navigation, null);
             LiquidGlassDrawable glass = new LiquidGlassDrawable(navigation, true, backdrop)) {
            glass.setBounds(0, 0, 160, 48);
            glass.draw(canvas);
            assertEquals(5, backdrop.counts.measurements);
            for (int i = 0; i < 300; i++) glass.draw(canvas);
            assertEquals(301, backdrop.counts.draws);
            assertEquals(5, backdrop.counts.measurements);
            assertTrue(Color.red(image.getPixel(80,24)) < 100);
            for (int i = 0; i < 5; i++) ((TextView) navigation.getChildAt(i)).setTextColor(Color.BLACK);
            image.eraseColor(Color.GRAY);
            glass.draw(canvas);
            assertTrue(Color.red(image.getPixel(80,24)) > Color.red(Color.GRAY));
            assertEquals(5, backdrop.counts.measurements);

            TextView title = (TextView) navigation.getChildAt(2);
            title.setText("新消息");
            glass.draw(canvas);
            assertEquals(6, backdrop.counts.measurements);
            title.getPaint().setTextSize(40);
            glass.draw(canvas);
            assertEquals(7, backdrop.counts.measurements);
            title.setText(new android.text.SpannableString("富文本"),TextView.BufferType.SPANNABLE);
            glass.draw(canvas);
            glass.draw(canvas);
            assertEquals(9, backdrop.counts.measurements);
            title.setText("输入", TextView.BufferType.EDITABLE);
            glass.draw(canvas);
            title.getEditableText().append("中");
            glass.draw(canvas);
            assertEquals(11, backdrop.counts.measurements);
        } finally { image.recycle(); activity.finish(); }
    }

    @Test @GraphicsMode(GraphicsMode.Mode.NATIVE)
    public void ancestorOpacityAndCompoundPaddingReweightLabelsWithoutNewMeasurements() {
        Activity activity = Robolectric.buildActivity(Activity.class).setup().get();
        FrameLayout navigation = new FrameLayout(activity);
        FrameLayout parent = new FrameLayout(activity);
        TextView dark = new TextView(activity), light = new TextView(activity);
        dark.setTextColor(Color.BLACK); dark.setText("WWWWWWWWWW");
        light.setTextColor(Color.WHITE); light.setText("WW");
        navigation.addView(parent); parent.addView(dark); navigation.addView(light);
        dark.layout(0,0,120,36);
        Bitmap image = Bitmap.createBitmap(160,48,Bitmap.Config.ARGB_8888);
        Canvas canvas = new Canvas(image);
        try (LiquidGlassBackdrop backdrop = new LiquidGlassBackdrop(navigation, null);
             LiquidGlassDrawable glass = new LiquidGlassDrawable(navigation,true,backdrop)) {
            glass.setBounds(0,0,160,48);
            image.eraseColor(Color.GRAY);
            glass.draw(canvas);
            int first = Color.red(image.getPixel(80,24));
            assertTrue(first > Color.red(Color.GRAY));
            parent.setAlpha(.01f);
            image.eraseColor(Color.GRAY);
            glass.draw(canvas);
            assertTrue(Color.red(image.getPixel(80,24)) < Color.red(Color.GRAY));
            parent.setAlpha(1);
            dark.setPadding(119,0,0,0);
            image.eraseColor(Color.GRAY);
            glass.draw(canvas);
            assertTrue(Color.red(image.getPixel(80,24)) < Color.red(Color.GRAY));
            assertEquals(2, backdrop.counts.measurements);
        } finally { image.recycle(); activity.finish(); }
    }

    @Test @GraphicsMode(GraphicsMode.Mode.NATIVE)
    public void whiteTextInsideNavigationUsesATranslucentDarkMaterial() {
        Activity activity = Robolectric.buildActivity(Activity.class).setup().get();
        FrameLayout navigation = new FrameLayout(activity);
        TextView whiteText = new TextView(activity);
        whiteText.setText("推荐"); whiteText.setTextColor(Color.WHITE);
        navigation.addView(whiteText); activity.setContentView(navigation);
        try (LiquidGlassBackdrop backdrop = new LiquidGlassBackdrop(navigation, ignored -> {});
             LiquidGlassDrawable glass = new LiquidGlassDrawable(navigation, true, backdrop)) {
            Bitmap image = Bitmap.createBitmap(160, 48, Bitmap.Config.ARGB_8888);
            glass.setBounds(0, 0, 160, 48); glass.draw(new Canvas(image));
            int pixel = image.getPixel(80, 24);
            assertTrue("White text must receive a dark backing", Color.red(pixel) < 100);
            assertTrue("Navigation must retain more than half of the media", Color.alpha(pixel) <= 128);
            image.recycle();
        } finally { activity.finish(); }
    }

    @Test @GraphicsMode(GraphicsMode.Mode.NATIVE) @Config(qualifiers = "notnight-mdpi")
    public void deepDominantWhiteTextOutweighsASmallDarkBadgeInDayMode() {
        Activity activity = Robolectric.buildActivity(Activity.class).setup().get();
        FrameLayout navigation = new FrameLayout(activity);
        TextView badge = new TextView(activity);
        badge.setText("1"); badge.setTextColor(Color.BLACK);
        navigation.addView(badge, new FrameLayout.LayoutParams(12, 12));
        FrameLayout parent = navigation;
        for (int depth = 0; depth < 5; depth++) {
            FrameLayout child = new FrameLayout(activity);
            parent.addView(child, new FrameLayout.LayoutParams(160, 48)); parent = child;
        }
        TextView title = new TextView(activity);
        title.setText("推荐频道"); title.setTextColor(Color.WHITE);
        parent.addView(title, new FrameLayout.LayoutParams(144, 40));
        activity.setContentView(navigation);
        navigation.measure(View.MeasureSpec.makeMeasureSpec(160, View.MeasureSpec.EXACTLY),
                View.MeasureSpec.makeMeasureSpec(48, View.MeasureSpec.EXACTLY));
        navigation.layout(0, 0, 160, 48);
        try (LiquidGlassBackdrop backdrop = new LiquidGlassBackdrop(navigation, ignored -> {});
             LiquidGlassDrawable glass = new LiquidGlassDrawable(navigation, true, backdrop)) {
            Bitmap image = Bitmap.createBitmap(160, 48, Bitmap.Config.ARGB_8888);
            image.eraseColor(Color.GRAY);
            glass.setBounds(0, 0, 160, 48); glass.draw(new Canvas(image));
            assertTrue("The main white title needs dark tint even beyond three levels",
                    Color.red(image.getPixel(80, 24)) < Color.red(Color.GRAY));
            assertEquals(Color.WHITE, title.getCurrentTextColor());
            assertEquals("推荐频道", title.getText().toString());
            image.recycle();
        } finally { activity.finish(); }
    }

    @Test @GraphicsMode(GraphicsMode.Mode.NATIVE) @Config(qualifiers = "notnight-mdpi")
    public void navigationCompatibilityMaterialPreservesTheUnderlyingCheckerContrast() {
        Activity activity = Robolectric.buildActivity(Activity.class).setup().get();
        TextView label = new TextView(activity);
        label.setText("Foreground"); label.setTextColor(Color.WHITE);
        activity.setContentView(label);
        try (LiquidGlassBackdrop backdrop = new LiquidGlassBackdrop(label, ignored -> {});
             LiquidGlassDrawable glass = new LiquidGlassDrawable(label, true, backdrop)) {
            Bitmap image = checker(160, 64);
            glass.setBounds(0, 0, 160, 64); glass.draw(new Canvas(image));
            assertTrue("Navigation must transmit at least half of the video contrast",
                    Color.red(image.getPixel(56, 32)) - Color.red(image.getPixel(72, 32)) >= 128);
            image.eraseColor(Color.TRANSPARENT); glass.draw(new Canvas(image));
            assertTrue("Compatibility tint must keep the navigation translucent",
                    Color.alpha(image.getPixel(80, 32)) <= 128);
            assertEquals(Color.WHITE, label.getCurrentTextColor());
            assertEquals("Foreground", label.getText().toString());
            image.recycle();
        } finally { activity.finish(); }
    }

    @Test @GraphicsMode(GraphicsMode.Mode.NATIVE) @Config(qualifiers = "notnight-mdpi")
    public void nearlyTransparentAncestorCannotDominateTextMaterial() {
        Activity activity = Robolectric.buildActivity(Activity.class).setup().get();
        FrameLayout navigation = new FrameLayout(activity);
        TextView visible = new TextView(activity); visible.setText("设置"); visible.setTextColor(Color.BLACK);
        navigation.addView(visible, new FrameLayout.LayoutParams(80, 32));
        FrameLayout faded = new FrameLayout(activity); faded.setAlpha(.01f);
        TextView white = new TextView(activity); white.setText("本来不可见的白色标题"); white.setTextColor(Color.WHITE);
        faded.addView(white, new FrameLayout.LayoutParams(144, 40));
        navigation.addView(faded, new FrameLayout.LayoutParams(160, 48)); activity.setContentView(navigation);
        navigation.measure(View.MeasureSpec.makeMeasureSpec(160, View.MeasureSpec.EXACTLY),
                View.MeasureSpec.makeMeasureSpec(48, View.MeasureSpec.EXACTLY));
        navigation.layout(0, 0, 160, 48);
        try (LiquidGlassBackdrop backdrop = new LiquidGlassBackdrop(navigation, ignored -> {});
             LiquidGlassDrawable glass = new LiquidGlassDrawable(navigation, true, backdrop)) {
            Bitmap image = Bitmap.createBitmap(160, 48, Bitmap.Config.ARGB_8888); image.eraseColor(Color.GRAY);
            glass.setBounds(0, 0, 160, 48); glass.draw(new Canvas(image));
            assertTrue("An almost hidden white title cannot outweigh the visible black text",
                    Color.red(image.getPixel(80, 24)) > Color.red(Color.GRAY));
            image.recycle();
        } finally { activity.finish(); }
    }

    @Test @GraphicsMode(GraphicsMode.Mode.NATIVE) @Config(qualifiers = "notnight-mdpi")
    public void navigationOutlineKeepsItsBoundsWithoutAddingOrInflatingHostShadows() {
        Activity activity = Robolectric.buildActivity(Activity.class).setup().get();
        View navigation = new View(activity); navigation.setClipToOutline(true);
        activity.setContentView(navigation); navigation.layout(0, 0, 240, 64);
        try {
            for (int color : new int[]{Color.TRANSPARENT, 0x20000000, Color.BLACK}) {
                ColorDrawable original = new ColorDrawable(color); original.setBounds(0, 0, 240, 64);
                navigation.setBackground(color == Color.TRANSPARENT ? null : original);
                try (LiquidGlassBackdrop backdrop = new LiquidGlassBackdrop(navigation, ignored -> {});
                     LiquidGlassDrawable glass = new LiquidGlassDrawable(navigation, true, backdrop)) {
                    glass.setBounds(0, 0, 240, 64); Outline outline = new Outline(); glass.getOutline(outline);
                    Rect bounds = new Rect(); assertTrue(outline.getRect(bounds));
                    assertEquals("Navigation content keeps the full clipping bounds", new Rect(0, 0, 240, 64), bounds);
                    assertEquals(32f, outline.getRadius(), 0f);
                    assertEquals("Glass cannot add or strengthen the original host shadow",
                            Math.min(Color.alpha(color) / 255f, .45f), outline.getAlpha(), .001f);
                }
            }
        } finally { activity.finish(); }
    }

    private static Bitmap checker(int width, int height) {
        Bitmap image = Bitmap.createBitmap(width, height, Bitmap.Config.ARGB_8888);
        for (int y = 0; y < height; y++) for (int x = 0; x < width; x++) {
            image.setPixel(x, y, ((x / 16 + y / 16) & 1) == 0 ? Color.BLACK : Color.WHITE);
        }
        return image;
    }

    private static SmartImageView addVerifiedDecorativeCover(Fixture f) throws Exception {
        FrameLayout profile = new FrameLayout(f.activity);
        FrameLayout cover = new FrameLayout(f.activity);
        ConstraintLayout mount = new ConstraintLayout(f.activity);
        ProfileBannerLayout banner = new ProfileBannerLayout(f.activity);
        banner.bind(new com.ss.android.ugc.aweme.profile.model.User());
        FrameLayout content = new FrameLayout(f.activity);
        BannerViewPager pager = new BannerViewPager(f.activity);
        SmartImageView image = new SmartImageView(f.activity);
        LinearLayout profileBody = new LinearLayout(f.activity);
        RelativeLayout toolbar = new RelativeLayout(f.activity);
        cover.setId(0x7f0a938e);
        mount.setId(0x7f0a2b3a);
        banner.setId(0x7f0a938b);
        pager.setId(0x7f0a938c);
        profileBody.setId(0x7f0a7032);
        toolbar.setId(0x7f0ab955);
        image.setTag(Class.forName("X.12jf").getConstructor().newInstance());
        pager.addView(image, new FrameLayout.LayoutParams(-1, -1));
        content.addView(pager, new FrameLayout.LayoutParams(-1, -1));
        banner.addView(content, new FrameLayout.LayoutParams(-1, -1));
        mount.addView(banner, new ConstraintLayout.LayoutParams(-1, -1));
        cover.addView(mount, new FrameLayout.LayoutParams(-1, -1));
        profile.addView(cover, new FrameLayout.LayoutParams(-1, -1));
        profile.addView(profileBody, new FrameLayout.LayoutParams(0, 0));
        profile.addView(toolbar, new FrameLayout.LayoutParams(0, 0));
        f.root.addView(profile, new FrameLayout.LayoutParams(240, 320));
        profile.measure(View.MeasureSpec.makeMeasureSpec(240, View.MeasureSpec.EXACTLY),
                View.MeasureSpec.makeMeasureSpec(320, View.MeasureSpec.EXACTLY));
        profile.layout(0, 0, 240, 320);
        return image;
    }

    @Test @GraphicsMode(GraphicsMode.Mode.NATIVE)
    public void nativeRuntimeShaderAcceptsTheBackgroundRefractionProgram() throws Exception {
        Bitmap source = Bitmap.createBitmap(32, 32, Bitmap.Config.ARGB_8888);
        try {
            Class<?> api = Class.forName("com.douai.module.feature.LiquidGlassDrawable$Api33");
            java.lang.reflect.Method create = api.getDeclaredMethod("create", Shader.class);
            create.setAccessible(true);
            BitmapShader input = new BitmapShader(source, Shader.TileMode.CLAMP, Shader.TileMode.CLAMP);
            assertNotNull("The actual AGSL program and child bitmap shader must compile", create.invoke(null, input));
        } finally { source.recycle(); }
    }

    @Test @GraphicsMode(GraphicsMode.Mode.NATIVE)
    public void newFramesKeepTheCompiledProgramAndDisconnectOldBitmapBeforeRecycling() throws Exception {
        Activity activity = Robolectric.buildActivity(Activity.class).setup().get();
        FrameLayout root = new FrameLayout(activity);
        VideoTexture texture = new VideoTexture(activity);
        TextView label = new TextView(activity);
        root.addView(texture, new FrameLayout.LayoutParams(240, 320));
        root.addView(label, new FrameLayout.LayoutParams(160, 48));
        activity.setContentView(root);
        root.measure(View.MeasureSpec.makeMeasureSpec(1080, View.MeasureSpec.EXACTLY),
                View.MeasureSpec.makeMeasureSpec(2400, View.MeasureSpec.EXACTLY));
        root.layout(0, 0, 1080, 2400);
        texture.layout(40, 60, 280, 380); label.layout(70, 80, 230, 128);
        long[] now = {0};
        java.lang.reflect.Field programField = LiquidGlassDrawable.class.getDeclaredField("sampled");
        java.lang.reflect.Field bitmapField = LiquidGlassDrawable.class.getDeclaredField("sampledBitmap");
        programField.setAccessible(true); bitmapField.setAccessible(true);
        try (LiquidGlassBackdrop backdrop = new LiquidGlassBackdrop(root, ignored -> {},
                (s, b, l, h) -> fail("A texture never uses PixelCopy"), () -> now[0]);
             LiquidGlassDrawable glass = new LiquidGlassDrawable(label, true, backdrop);
             LiquidGlassDrawable secondGlass = new LiquidGlassDrawable(label, true, backdrop)) {
            glass.setBounds(0, 0, 160, 48);
            backdrop.setSource(texture); backdrop.refresh();
            Bitmap old = backdrop.frame(); assertNotNull(old);
            ShaderCanvas canvas = new ShaderCanvas();
            glass.draw(canvas);
            Shader program = canvas.program; assertNotNull("The real shader path must run", program);
            Shader firstInput = shaderInput(program);
            assertTrue(firstInput instanceof BitmapShader);
            secondGlass.setBounds(0, 0, 120, 36);
            secondGlass.draw(canvas);
            Shader secondProgram = canvas.program;
            assertNotSame(program, secondProgram);
            assertSame(firstInput, shaderInput(secondProgram));
            boolean[] detachedBeforeRecycle = {false};
            Runnable notification = () -> {
                try {
                    detachedBeforeRecycle[0] = programField.get(glass) == program && bitmapField.get(glass) == null
                            && !(shaderInput(program) instanceof BitmapShader)
                            && !(shaderInput(secondProgram) instanceof BitmapShader) && !old.isRecycled();
                } catch (ReflectiveOperationException failure) { throw new AssertionError(failure); }
            };
            backdrop.addObserver(notification);
            now[0] = 100; backdrop.refresh();
            backdrop.removeObserver(notification);
            assertTrue("The same program must detach old bitmap input before recycling", detachedBeforeRecycle[0]);
            assertTrue(old.isRecycled());
            canvas.program = null; glass.draw(canvas);
            assertSame(program, canvas.program);
            assertSame(backdrop.frame(), bitmapField.get(glass));
            assertTrue(shaderInput(program) instanceof BitmapShader);
            assertNotSame(firstInput, shaderInput(program));
            secondGlass.draw(canvas);
            assertSame(secondProgram, canvas.program);
            assertSame(shaderInput(program), shaderInput(secondProgram));
            backdrop.setSource(null);
            assertSame(program, programField.get(glass));
            assertFalse(shaderInput(program) instanceof BitmapShader);
            glass.close(); assertNull(programField.get(glass));
        } finally { activity.finish(); }
        assertBudgetAvailable();
    }

    private static Shader shaderInput(Shader program) throws ReflectiveOperationException {
        // This test is pinned to Android 15; inspect the actual child graph, not a mocked setter.
        java.lang.reflect.Field uniforms = RuntimeShader.class.getDeclaredField("mShaderUniforms");
        uniforms.setAccessible(true);
        return (Shader) ((java.util.Map<?, ?>) uniforms.get(program)).get("image");
    }

    @Test @GraphicsMode(GraphicsMode.Mode.NATIVE)
    public void perspectiveTiltKeepsTheActualBackgroundShaderAndFullWindowMapping() throws Exception {
        Activity activity = Robolectric.buildActivity(Activity.class).setup().get();
        FrameLayout root = new FrameLayout(activity);
        VideoTexture texture = new VideoTexture(activity);
        TextView label = new TextView(activity);
        root.addView(texture, new FrameLayout.LayoutParams(240, 320));
        root.addView(label, new FrameLayout.LayoutParams(160, 48));
        activity.setContentView(root);
        root.measure(View.MeasureSpec.makeMeasureSpec(1080, View.MeasureSpec.EXACTLY),
                View.MeasureSpec.makeMeasureSpec(2400, View.MeasureSpec.EXACTLY));
        root.layout(0, 0, 1080, 2400);
        texture.layout(40, 60, 280, 380); label.layout(70, 80, 230, 128);
        label.setTranslationX(1.5f); label.setTranslationY(-1.25f);
        label.setRotationX(.35f); label.setRotationY(-.35f);
        try (LiquidGlassBackdrop backdrop = new LiquidGlassBackdrop(root, ignored -> {});
             LiquidGlassDrawable glass = new LiquidGlassDrawable(label, true, backdrop)) {
            backdrop.setSource(texture); backdrop.refresh(); assertNotNull(backdrop.frame());
            glass.setBounds(0, 0, 160, 48);
            ShaderCanvas canvas = new ShaderCanvas(); glass.draw(canvas);
            assertNotNull("Default 3D tilt must retain real refraction", canvas.program);
            java.lang.reflect.Field transform = LiquidGlassDrawable.class.getDeclaredField("anchorTransform");
            transform.setAccessible(true);
            Matrix actual = (Matrix) transform.get(glass);
            assertFalse("The regression must exercise camera perspective", actual.isAffine());
            Matrix expected = new Matrix(), rootGlobal = new Matrix();
            label.transformMatrixToGlobal(expected); root.transformMatrixToGlobal(rootGlobal);
            float[] origin = {0, 0}; rootGlobal.mapPoints(origin);
            expected.postTranslate(-origin[0], -origin[1]);
            float[] wanted = {0, 0, 160, 48, 80, 24}, mapped = wanted.clone();
            expected.mapPoints(wanted); actual.mapPoints(mapped);
            assertArrayEquals("Keep perspective and account for the window origin", wanted, mapped, 1.1f);
        } finally { activity.finish(); }
        assertBudgetAvailable();
    }

    private static final class ShaderCanvas extends Canvas {
        Shader program;
        @Override public boolean isHardwareAccelerated() { return true; }
        @Override public void drawRoundRect(RectF rect, float rx, float ry, Paint paint) {
            // Native compilation/input ownership stays real; only the unavailable GPU submission is omitted.
            if (paint.getShader() instanceof RuntimeShader) program = paint.getShader();
        }
    }

    private static void assertBudgetAvailable() {
        MediaMemoryBudget.Reservation all = MediaMemoryBudget.tryAcquire(MediaMemoryBudget.CAPACITY_BYTES);
        assertNotNull("All sampled buffers must release their reservations", all);
        all.close();
    }

    private static final class Copy implements LiquidGlassBackdrop.Copier {
        final List<Request> requests = new ArrayList<>();
        @Override public void request(Surface source, Bitmap bitmap,
                                      PixelCopy.OnPixelCopyFinishedListener listener, Handler handler) {
            requests.add(new Request(source, bitmap, listener));
        }
        void complete(int index, int result) {
            Request request = requests.get(index);
            if (!request.bitmap.isRecycled()) request.bitmap.eraseColor(Color.BLUE);
            request.listener.onPixelCopyFinished(result);
        }
    }
    private static final class Request {
        final Surface source;
        final Bitmap bitmap;
        final PixelCopy.OnPixelCopyFinishedListener listener;
        Request(Surface source, Bitmap bitmap, PixelCopy.OnPixelCopyFinishedListener listener) {
            this.source = source; this.bitmap = bitmap; this.listener = listener;
        }
    }
    private static final class ValidSurface extends Surface {
        ValidSurface() { super(new SurfaceTexture(0)); }
        @Override public boolean isValid() { return true; }
    }
    private static final class VideoSurface extends SurfaceView {
        final Surface validSurface = new ValidSurface();
        Surface currentSurface = validSurface;
        final SurfaceHolder holder = (SurfaceHolder) Proxy.newProxyInstance(SurfaceHolder.class.getClassLoader(),
                new Class<?>[]{SurfaceHolder.class}, (proxy, method, args) -> {
                    if ("getSurface".equals(method.getName())) return currentSurface;
                    if ("getSurfaceFrame".equals(method.getName())) return new Rect(0, 0, getWidth(), getHeight());
                    if ("isCreating".equals(method.getName())) return false;
                    return null;
                });
        VideoSurface(Activity activity) { super(activity); }
        @Override public SurfaceHolder getHolder() { return holder; }
    }
    private static final class VideoTexture extends TextureView {
        int reads;
        boolean cropped;
        VideoTexture(Activity activity) { super(activity); }
        @Override public boolean isAvailable() { return true; }
        @Override public Bitmap getBitmap(Bitmap bitmap) { reads++; bitmap.eraseColor(Color.CYAN); return bitmap; }
        @Override public Matrix getTransform(Matrix matrix) {
            matrix.reset(); if (cropped) matrix.setScale(1.5f, 1.5f); return matrix;
        }
    }
    private static final class Fixture implements AutoCloseable {
        final Activity activity = Robolectric.buildActivity(Activity.class).setup().get();
        final FrameLayout root = new FrameLayout(activity);
        final VideoSurface surface = new VideoSurface(activity);
        final Foreground label = new Foreground(activity);
        final Copy copy = new Copy();
        long now;
        Fixture() {
            root.addView(surface, new FrameLayout.LayoutParams(240, 320));
            root.addView(label, new FrameLayout.LayoutParams(160, 48));
            label.setText("Foreground");
            activity.setContentView(root);
            root.measure(View.MeasureSpec.makeMeasureSpec(1080, View.MeasureSpec.EXACTLY),
                    View.MeasureSpec.makeMeasureSpec(2400, View.MeasureSpec.EXACTLY));
            root.layout(0, 0, 1080, 2400);
            surface.layout(40, 60, 280, 380);
            label.layout(70, 80, 230, 128);
        }
        LiquidGlassBackdrop backdrop() { return new LiquidGlassBackdrop(root, ignored -> {}, copy, () -> now); }
        @Override public void close() {
            activity.finish(); surface.validSurface.release(); ShadowLooper.shadowMainLooper().idle();
        }
    }
    private static final class Foreground extends TextView {
        int effectChanges;
        Foreground(Activity activity) { super(activity); }
        @Override public void setRenderEffect(RenderEffect effect) {
            effectChanges++; super.setRenderEffect(effect);
        }
    }
}
