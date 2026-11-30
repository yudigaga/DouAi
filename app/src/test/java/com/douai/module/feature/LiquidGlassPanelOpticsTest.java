package com.douai.module.feature;

import android.app.Activity;
import android.content.Context;
import android.graphics.Bitmap;
import android.graphics.BitmapShader;
import android.graphics.Canvas;
import android.graphics.Color;
import android.graphics.LinearGradient;
import android.graphics.Matrix;
import android.graphics.Paint;
import android.graphics.Path;
import android.graphics.RectF;
import android.graphics.RuntimeShader;
import android.view.TextureView;
import android.view.View;
import android.widget.FrameLayout;
import android.widget.LinearLayout;
import android.widget.RelativeLayout;
import android.widget.TextView;

import androidx.constraintlayout.widget.ConstraintLayout;
import androidx.core.graphics.ColorUtils;

import com.ss.android.ugc.aweme.profile.ui.ProfileBannerLayout;
import com.ss.android.ugc.aweme.profile.widgets.NoticeConstraintLayout;

import java.lang.reflect.Field;
import java.util.ArrayList;
import java.util.Map;

import org.junit.Test;
import org.junit.runner.RunWith;
import org.robolectric.Robolectric;
import org.robolectric.RobolectricTestRunner;
import org.robolectric.annotation.Config;
import org.robolectric.annotation.GraphicsMode;
import org.robolectric.annotation.LooperMode;

import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertFalse;
import static org.junit.Assert.assertNotNull;
import static org.junit.Assert.assertNotSame;
import static org.junit.Assert.assertNull;
import static org.junit.Assert.assertSame;
import static org.junit.Assert.assertTrue;
import static org.junit.Assert.fail;

@RunWith(RobolectricTestRunner.class)
@Config(manifest = Config.NONE, sdk = 35)
@LooperMode(LooperMode.Mode.PAUSED)
public final class LiquidGlassPanelOpticsTest {
    @Test public void profileCoverTintKeepsNearBlackCoverReadableAndRetainsPinkChroma() {
        int darkCover = accentOver(0xff100505, 0xffdce8f6, 1f);
        int pinkCover = accentOver(0xfff8b7d2, 0xffdce8f6, 1f);

        assertTrue(ColorUtils.calculateContrast(0xff161823, darkCover) >= 4.5);
        assertTrue("Faint pink remains distinguishable inside the lens",
                Color.red(pinkCover) > Color.green(pinkCover) + 16);
    }

    @Test public void darkProfileTintKeepsLightNativeTextReadableEvenOnWhiteCover() {
        int whiteCover = accentOver(Color.WHITE, 0xff28384a, LiquidGlassDrawable.DARK_PANEL_EXPOSURE);
        // White is the brightest possible input. The body sheen is capped to 8 alpha on this tone.
        int illuminatedBody = ColorUtils.compositeColors(0x08ffffff, whiteCover);

        assertTrue(ColorUtils.calculateContrast(0xfff5f5f5, illuminatedBody) >= 4.5);
    }

    private static int accentOver(int sample, int body, float exposure) {
        int accent = Color.argb(LiquidGlassDrawable.PANEL_REFRACTION_ALPHA, (int) (Color.red(sample) * exposure),
                (int) (Color.green(sample) * exposure), (int) (Color.blue(sample) * exposure));
        return ColorUtils.compositeColors(accent, body);
    }

    @Test public void centerCropUsesUniformPixelScaleAndReservesBothOpticalKernels() {
        RectF bounds = new RectF(28, 12, 908, 376);
        float margin = 38;
        float[] mapping = new float[4];
        assertTrue(LiquidGlassDrawable.centerCropSample(bounds, 219, 380, margin, mapping));

        assertEquals(mapping[0], mapping[1], 0f);
        assertEquals(219 * .5f, bounds.centerX() * mapping[0] + mapping[2], .001f);
        assertEquals(380 * .5f, bounds.centerY() * mapping[1] + mapping[3], .001f);
        assertTrue((bounds.left - margin) * mapping[0] + mapping[2] >= .499f);
        assertTrue((bounds.right + margin) * mapping[0] + mapping[2] <= 218.501f);
        assertTrue((bounds.top - margin) * mapping[1] + mapping[3] >= .499f);
        assertTrue((bounds.bottom + margin) * mapping[1] + mapping[3] <= 379.501f);
        assertFalse(LiquidGlassDrawable.centerCropSample(bounds, 1, 380, margin, mapping));
    }

    @Test @GraphicsMode(GraphicsMode.Mode.NATIVE)
    public void partialMediaRebindsThePanelShaderAndKeepsNavigationOnStrictMapping() throws Exception {
        Activity activity = Robolectric.buildActivity(Activity.class).setup().get();
        FrameLayout root = new FrameLayout(activity);
        VideoTexture source = new VideoTexture(activity);
        View target = new View(activity);
        root.addView(source, new FrameLayout.LayoutParams(75, 110));
        root.addView(target, new FrameLayout.LayoutParams(190, 130));
        activity.setContentView(root);
        root.measure(View.MeasureSpec.makeMeasureSpec(360, View.MeasureSpec.EXACTLY),
                View.MeasureSpec.makeMeasureSpec(680, View.MeasureSpec.EXACTLY));
        root.layout(0, 0, 360, 680);
        source.layout(0, 0, 75, 110);
        target.layout(90, 30, 280, 160);
        long[] now = {0};
        try (LiquidGlassBackdrop backdrop = new LiquidGlassBackdrop(root, ignored -> { },
                (s, b, l, h) -> fail("A texture never uses PixelCopy"), () -> now[0]);
             LiquidGlassDrawable panel = new LiquidGlassDrawable(target, false, backdrop);
             LiquidGlassDrawable dock = new LiquidGlassDrawable(target, true, backdrop)) {
            backdrop.setSource(source);
            backdrop.refresh();
            panel.setBounds(0, 0, 190, 130);
            dock.setBounds(0, 0, 190, 130);
            ShaderProbe first = new ShaderProbe();
            panel.draw(first);
            assertNotNull("Partial media must attach an actual shader to the panel draw", first.program);
            assertNotNull("The opaque body precedes the optical overlay", first.baseBeforeOptics);
            assertEquals(255, first.bodyAlpha);
            assertEquals(LiquidGlassDrawable.PANEL_REFRACTION_ALPHA, first.programAlpha);
            Bitmap red = shaderBitmap(first.program);
            assertSame(backdrop.frame(), red);
            assertEquals("First bound input pixel", Color.RED, red.getPixel(red.getWidth() / 2, red.getHeight() / 2));

            now[0] = 150;
            source.color = Color.BLUE;
            backdrop.refresh();
            ShaderProbe second = new ShaderProbe();
            panel.draw(second);
            assertSame("The compiled program can be reused for another sample", first.program, second.program);
            Bitmap blue = shaderBitmap(second.program);
            assertNotSame(red, blue);
            assertTrue(red.isRecycled());
            assertSame(backdrop.frame(), blue);
            assertEquals("Replacement bound input pixel", Color.BLUE, blue.getPixel(blue.getWidth() / 2, blue.getHeight() / 2));

            ShaderProbe navigation = new ShaderProbe();
            dock.draw(navigation);
            assertNull("Partial media must not select the navigation shader", navigation.program);

            backdrop.setSource(null);
            ShaderProbe sourceLost = new ShaderProbe();
            panel.draw(sourceLost);
            assertNull(sourceLost.program);
            assertSame("The same opaque panel base stays in place after loss of a sample",
                    first.baseBeforeOptics, sourceLost.baseBeforeOptics);
            assertEquals(255, sourceLost.bodyAlpha);
        } finally {
            activity.finish();
        }
    }

    private static Bitmap shaderBitmap(RuntimeShader program) throws ReflectiveOperationException {
        // This assertion is pinned to Android 15 and inspects the actual compiled shader's child.
        Field uniforms = RuntimeShader.class.getDeclaredField("mShaderUniforms");
        uniforms.setAccessible(true);
        Object input = ((Map<?, ?>) uniforms.get(program)).get("image");
        assertTrue(input instanceof BitmapShader);
        assertEquals("The AGSL child must interpolate the downsampled bitmap",
                BitmapShader.FILTER_MODE_LINEAR, ((BitmapShader) input).getFilterMode());
        Field bitmap = BitmapShader.class.getDeclaredField("mBitmap");
        bitmap.setAccessible(true);
        return (Bitmap) bitmap.get(input);
    }

    @Test @GraphicsMode(GraphicsMode.Mode.NATIVE) @Config(qualifiers = "notnight-mdpi")
    public void actualProfileLabelsSetMaterialToneIndependentlyOfTheDarkCover() {
        Activity activity = Robolectric.buildActivity(Activity.class).setup().get();
        FrameLayout root = new FrameLayout(activity);
        VideoTexture unrelatedMedia = new VideoTexture(activity);
        root.addView(unrelatedMedia, new FrameLayout.LayoutParams(320, 200));
        FrameLayout cover = new FrameLayout(activity);
        cover.setId(0x7f0a938e);
        root.addView(cover, new FrameLayout.LayoutParams(-1, 200));
        ConstraintLayout bannerMount = new ConstraintLayout(activity);
        bannerMount.setId(0x7f0a2b3a);
        cover.addView(bannerMount, new FrameLayout.LayoutParams(-1, -1));
        ProfileBannerLayout banner = new ProfileBannerLayout(activity);
        banner.setId(0x7f0a938b);
        bannerMount.addView(banner, new ConstraintLayout.LayoutParams(-1, -1));
        RelativeLayout navigation = new RelativeLayout(activity);
        navigation.setId(0x7f0ab955);
        root.addView(navigation, new FrameLayout.LayoutParams(-1, 80));
        LinearLayout scrollHost = new LinearLayout(activity);
        scrollHost.setId(0x7f0a7032);
        root.addView(scrollHost, new FrameLayout.LayoutParams(-1, -1));
        FrameLayout scroll = new FrameLayout(activity);
        scroll.setId(0x7f0aa102);
        scrollHost.addView(scroll, new LinearLayout.LayoutParams(-1, -1));
        NoticeConstraintLayout header = new NoticeConstraintLayout(activity);
        header.setId(0x7f0a942c);
        scroll.addView(header, new FrameLayout.LayoutParams(-1, 240));
        View background = new View(activity);
        background.setId(0x7f0a8688);
        background.setBackgroundColor(0xff19232f);
        header.addView(background, new FrameLayout.LayoutParams(-1, -1));
        LinearLayout details = new LinearLayout(activity);
        details.setId(0x7f0a8695);
        header.addView(details, new FrameLayout.LayoutParams(-1, -1));
        TextView label = new TextView(activity);
        label.setText("原生个人资料文字");
        label.setTextColor(Color.BLACK);
        details.addView(label);
        activity.setContentView(root);
        root.measure(View.MeasureSpec.makeMeasureSpec(320, View.MeasureSpec.EXACTLY),
                View.MeasureSpec.makeMeasureSpec(600, View.MeasureSpec.EXACTLY));
        root.layout(0, 0, 320, 600);

        ArrayList<String> events = new ArrayList<>();
        try (LiquidGlassBackdrop backdrop = new LiquidGlassBackdrop(root, events::add);
             LiquidGlassDrawable glass = new LiquidGlassDrawable(background, false, backdrop)) {
            assertEquals(details, LiquidGlassProfileSurfaces.foregroundScope(background));
            glass.setBounds(0, 0, 180, 120);
            Bitmap pixels = Bitmap.createBitmap(180, 120, Bitmap.Config.ARGB_8888);
            try {
                glass.draw(new Canvas(pixels));
                assertTrue(Color.red(pixels.getPixel(90, 60)) > 175);
                label.setTextColor(Color.WHITE);
                glass.refreshTone();
                glass.draw(new Canvas(pixels));
                assertTrue(Color.red(pixels.getPixel(90, 60)) < 130);
                assertEquals(Color.WHITE, label.getCurrentTextColor());

                backdrop.setSource(unrelatedMedia);
                backdrop.refresh();
                assertNotNull("The unrelated media is genuinely available to this window", backdrop.frame());
                ShaderProbe rejected = new ShaderProbe();
                glass.draw(rejected);
                assertNull("An exact profile surface must never sample a video frame", rejected.program);
                assertTrue(events.stream().anyMatch(line -> line.contains("mode=profile_static_lens")));
            } finally {
                pixels.recycle();
            }
        } finally {
            activity.finish();
        }
    }

    @Test @GraphicsMode(GraphicsMode.Mode.NATIVE)
    public void layeredCardTransmitsItsAncestorEvenWithoutAnOpticalSample() {
        Activity activity = Robolectric.buildActivity(Activity.class).setup().get();
        FrameLayout root = new FrameLayout(activity);
        View target = new View(activity);
        root.addView(target, new FrameLayout.LayoutParams(200, 120));
        activity.setContentView(root);
        try (LiquidGlassBackdrop backdrop = new LiquidGlassBackdrop(root, ignored -> { });
             LiquidGlassDrawable glass = new LiquidGlassDrawable(target, false, backdrop)) {
            Bitmap pixels = Bitmap.createBitmap(200, 120, Bitmap.Config.ARGB_8888);
            try {
                glass.setBounds(0, 0, 200, 120);
                pixels.eraseColor(Color.RED);
                glass.draw(new Canvas(pixels));
                int standalone = pixels.getPixel(100, 60);
                pixels.eraseColor(Color.BLUE);
                glass.draw(new Canvas(pixels));
                assertEquals("A standalone fallback still masks the sharp page",
                        standalone, pixels.getPixel(100, 60));

                glass.setLayeredPanel(true);
                pixels.eraseColor(Color.RED);
                glass.draw(new Canvas(pixels));
                int red = pixels.getPixel(100, 60);
                pixels.eraseColor(Color.BLUE);
                glass.draw(new Canvas(pixels));
                int blue = pixels.getPixel(100, 60);
                assertTrue(Color.red(red) > Color.blue(red) + 80);
                assertTrue(Color.blue(blue) > Color.red(blue) + 80);

                glass.setLayeredPanel(false);
                glass.draw(new Canvas(pixels));
                assertEquals(standalone, pixels.getPixel(100, 60));
            } finally {
                pixels.recycle();
            }
        } finally {
            activity.finish();
        }
    }

    private static final class VideoTexture extends TextureView {
        int color = Color.RED;
        VideoTexture(Context context) { super(context); }
        @Override public boolean isAvailable() { return true; }
        @Override public Matrix getTransform(Matrix transform) { transform.reset(); return transform; }
        @Override public Bitmap getBitmap(Bitmap output) { output.eraseColor(color); return output; }
    }

    private static final class ShaderProbe extends Canvas {
        RuntimeShader program;
        LinearGradient baseBeforeOptics;
        int bodyAlpha, programAlpha;
        @Override public boolean isHardwareAccelerated() { return true; }
        @Override public void drawRoundRect(RectF rect, float rx, float ry, Paint paint) { record(paint); }
        @Override public void drawPath(Path path, Paint paint) { record(paint); }
        private void record(Paint paint) {
            // Robolectric can compile/bind AGSL here. It cannot submit a hardware render pass.
            if (paint.getShader() instanceof RuntimeShader shader) {
                program = shader;
                programAlpha = paint.getAlpha();
            } else if (program == null && baseBeforeOptics == null && paint.getShader() instanceof LinearGradient gradient) {
                baseBeforeOptics = gradient;
                bodyAlpha = paint.getAlpha();
            }
        }
    }
}
