package com.douai.module.feature;

import android.graphics.Bitmap;
import android.graphics.Canvas;
import android.graphics.Color;
import android.graphics.ColorFilter;
import android.graphics.LinearGradient;
import android.graphics.Matrix;
import android.graphics.Outline;
import android.graphics.Paint;
import android.graphics.Path;
import android.graphics.PixelFormat;
import android.graphics.Rect;
import android.graphics.RectF;
import android.graphics.RuntimeShader;
import android.graphics.Shader;
import android.graphics.drawable.Drawable;
import android.graphics.drawable.ColorDrawable;
import android.graphics.drawable.GradientDrawable;
import android.os.Build;
import android.view.View;
import android.view.ViewGroup;
import android.widget.TextView;

import java.util.Arrays;

/** Draws the navigation background; host content, touch and accessibility stay on the anchor. */
public final class LiquidGlassDrawable extends Drawable implements AutoCloseable {
    private static final float[] IDENTITY_MATRIX = {1,0,0,0,1,0,0,0,1};
    static final int PANEL_REFRACTION_ALPHA = 96;
    static final float DARK_PANEL_EXPOSURE = .60f;
    private final View anchor;
    private final LiquidGlassBackdrop backdrop;
    private final float density;
    private final boolean floating;
    private final boolean sidebarPanel;
    private final boolean darkPanel;
    private boolean currentPanelDark;
    private boolean profileSurface;
    private boolean layeredPanel;
    private final float panelRadius;
    private final float[] panelCorners;
    private final float originalOutlineAlpha;
    private final Paint paint = new Paint(Paint.ANTI_ALIAS_FLAG | Paint.FILTER_BITMAP_FLAG);
    private final RectF shape = new RectF();
    private final RectF footprint = new RectF();
    private final Rect sampleBounds = new Rect();
    private final Rect sampleVisible = new Rect();
    private final Rect drawVisibility = new Rect();
    private final Path outlinePath = new Path();
    private final float[] insetCorners = new float[8];
    private final Matrix anchorTransform = new Matrix();
    private final float[] matrixValues = new float[9];
    private final float[] sampleMapping = new float[4];
    private final RectF lastOpticalBounds = new RectF();
    private final float[] lastOpticalMapping = new float[4];
    private final float[] lastOpticalMatrix = new float[9];
    private float lastRadius, lastBend, lastBlur, lastEdge, lastExposure;
    private boolean opticalUniformsSet;
    private final int[] offset = new int[2];
    private final Runnable resourcesChanged = this::onSampleChanged;
    private Shader sampled;
    private Shader compatibilityFill;
    private boolean compatibilityDark;
    private Shader specular;
    private Shader profileRim;
    private boolean profileRimDark;
    private Bitmap sampledBitmap;
    private boolean shaderUnavailable;
    private boolean closed;
    private float lightX, lightY;
    private int alpha = 255;
    private ColorFilter colorFilter;
    private String lastDrawMode;
    private ToneReader tone;

    public LiquidGlassDrawable(View anchor, boolean floating, LiquidGlassBackdrop backdrop) {
        this.anchor = java.util.Objects.requireNonNull(anchor);
        this.backdrop = java.util.Objects.requireNonNull(backdrop);
        this.floating = floating;
        sidebarPanel = !floating && LiquidGlassSidebarSurfaces.isPanel(anchor);
        density = anchor.getResources().getDisplayMetrics().density;
        Drawable background=anchor.getBackground();
        Outline original = originalOutline(background);
        originalOutlineAlpha = original.getAlpha();
        GradientDrawable gradient=background instanceof GradientDrawable ? (GradientDrawable)background : null;
        panelRadius=gradient!=null?Math.max(0,gradient.getCornerRadius()):Math.max(0,original.getRadius());
        float[] corners=!floating && gradient!=null?gradient.getCornerRadii():null;
        if(corners==null && !floating && LiquidGlassProfileSurfaces.isProfileCard(anchor)){
            // PandaHeader rounds only the top of its white information card.
            float top=12*density;
            corners=new float[]{top,top,top,top,0,0,0,0};
        }
        panelCorners=corners;
        darkPanel=panelTone(anchor,background);
        currentPanelDark=darkPanel;
        refreshTone();
        backdrop.addObserver(resourcesChanged);
    }

    public void setLight(float x, float y) {
        x = Float.isFinite(x) ? Math.max(-1, Math.min(1, x)) : 0;
        y = Float.isFinite(y) ? Math.max(-1, Math.min(1, y)) : 0;
        if (lightX == x && lightY == y) return;
        lightX = x; lightY = y;
        specular = null;
        profileRim = null;
        invalidateMaterial();
    }

    void refreshTone() {
        if (closed || floating) return;
        View nativeForeground = LiquidGlassProfileSurfaces.foregroundScope(anchor);
        boolean dark = nativeForeground == null ? darkPanel : darkMaterial(nativeForeground, themeNight(nativeForeground));
        boolean profile = nativeForeground != null;
        if (currentPanelDark == dark && profileSurface == profile) return;
        profileSurface = profile;
        currentPanelDark = dark;
        invalidateMaterial();
    }

    /** An already-painted ancestor supplies this card's optical backdrop. */
    void setLayeredPanel(boolean layered) {
        if (closed || floating || layeredPanel == layered) return;
        layeredPanel = layered;
        if (layered) clearSample();
        else invalidateMaterial();
    }

    @Override public void draw(Canvas canvas) {
        if (closed || getBounds().isEmpty() || alpha == 0) return;
        backdrop.counts.draws++;
        shape.set(getBounds());
        float radius = radius(shape.width(),shape.height());
        boolean dark = floating ? darkMaterial(anchor, true) : currentPanelDark;
        paint.setStyle(Paint.Style.FILL);
        paint.setColorFilter(colorFilter);
        paint.setAlpha(alpha);
        boolean panel = !floating && !layeredPanel;
        boolean profileLens = profileSurface && panel;
        if (panel) {
            // The same opaque body protects sharp edges and survives loss of an optical sample.
            if(compatibilityFill==null || compatibilityDark!=dark){
                compatibilityDark=dark;
                compatibilityFill=new LinearGradient(shape.left,shape.top,shape.right,shape.bottom,
                        dark?0xff28384a:0xfff5faff,dark?0xff172230:0xffdce8f6,Shader.TileMode.CLAMP);
            }
            paint.setShader(compatibilityFill);
            drawShape(canvas, radius, 0);
        }
        String opticalMode = layeredPanel ? null : drawRefraction(canvas, radius, dark);
        boolean refracted = opticalMode != null;
        if (!panel) {
            paint.setShader(null);
            int tint = layeredPanel ? (dark ? 50 : 72) : (refracted ? 48 : 96);
            paint.setColor(dark ? Color.argb(tint, 18, 22, 29) : Color.argb(tint, 247, 249, 252));
            paint.setAlpha(modulatedAlpha(Color.alpha(paint.getColor())));
            drawShape(canvas, radius, 0);
        }

        if (specular == null) {
            float dx = shape.width() * (.22f + .16f * lightX);
            float dy = shape.height() * (.15f + .18f * lightY);
            specular = new LinearGradient(shape.left + dx, shape.top + dy, shape.right - dx, shape.bottom - dy,
                    new int[]{Color.argb(32, 255, 255, 255), Color.TRANSPARENT, Color.argb(12, 255, 255, 255)},
                    new float[]{0, .48f, 1}, Shader.TileMode.CLAMP);
        }
        paint.setShader(specular);
        paint.setAlpha(profileLens && dark ? modulatedAlpha(64) : alpha);
        drawShape(canvas,radius,0);
        paint.setShader(null);
        paint.setStyle(Paint.Style.STROKE);
        if (profileLens) {
            paint.setShader(profileRim(dark));
            paint.setStrokeWidth(Math.max(1, 1.6f * density));
            paint.setAlpha(alpha);
        } else {
            paint.setStrokeWidth(Math.max(1, .7f * density));
            paint.setColor(Color.argb(48, 255, 255, 255));
            paint.setAlpha(modulatedAlpha(Color.alpha(paint.getColor())));
        }
        float inset = paint.getStrokeWidth() / 2;
        shape.inset(inset, inset);
        drawShape(canvas,Math.max(0,radius-inset),inset);
        paint.setShader(null);
        paint.setStyle(Paint.Style.FILL);
        paint.setColorFilter(null);

        String mode = layeredPanel ? "layered" : refracted ? opticalMode : profileLens ? "profile_static_lens" : "compatibility";
        if (!mode.equals(lastDrawMode) && anchor.isAttachedToWindow() && anchor.isShown()
                && anchor.getGlobalVisibleRect(drawVisibility)) {
            lastDrawMode = mode;
            backdrop.reportDraw(anchor, mode);
        }
    }

    private String drawRefraction(Canvas canvas, float radius, boolean dark) {
        if (Build.VERSION.SDK_INT < 33 || !canvas.isHardwareAccelerated() || shaderUnavailable) return null;
        if (floating && !backdrop.isScreenMapped()) return null;
        LiquidGlassBackdrop.Sample sample = backdrop.sampleForDraw();
        if (sample == null || sample.bitmap.isRecycled()) return null;
        Bitmap frame = sample.bitmap;
        boolean profileGradient = backdrop.isProfileGradientSample();
        boolean poster = backdrop.isPosterSample();
        boolean decorative = backdrop.isDecorativeSample() || profileGradient;
        if (profileSurface && (poster || !decorative || !backdrop.isProfileSourceFor(anchor))) return null;
        if (profileGradient && !profileSurface && !sidebarPanel) return null;
        boolean profileOptics = profileSurface && decorative;
        float refraction = floating ? 2.5f : (profileOptics ? 5.7f : 4.2f) * density;
        float blur = (floating ? 3.5f : 6f) * density;
        float edgeWidth = floating ? 12f : Math.max(2f,
                Math.min((profileOptics ? 22f : 18f) * density, Math.min(shape.width(), shape.height()) * .2f));
        boolean screenSpace = !poster && !decorative && backdrop.isScreenMapped() && mapScreenSample(frame, refraction, blur);
        if (!screenSpace && (floating || !centerCropSample(shape, frame.getWidth(), frame.getHeight(),
                refraction + blur, sampleMapping))) return null;
        try {
            if(sampled==null){
                sampled=Api33.create(sample.inputShader());
                opticalUniformsSet=false;
            }else if(sampledBitmap!=frame)Api33.bind(sampled,sample.inputShader());
            sampledBitmap = frame;
            float exposure = !floating && dark ? DARK_PANEL_EXPOSURE : 1f;
            syncOpticalUniforms(radius,screenSpace?matrixValues:IDENTITY_MATRIX,refraction,blur,edgeWidth,exposure);
            paint.setShader(sampled);
            paint.setAlpha(floating ? alpha : modulatedAlpha(PANEL_REFRACTION_ALPHA));
            drawShape(canvas, radius, 0);
            if (screenSpace) return "refraction_screen";
            if (profileGradient) return "profile_gradient_lens";
            if (poster) return "refraction_cropped_poster";
            return decorative ? "refraction_cropped_decorative" : "refraction_cropped_media";
        } catch (RuntimeException | LinkageError unavailable) {
            shaderUnavailable = true;
            clearSample();
            return null;
        }
    }

    /** Flat backgrounds still show a directional highlight and a darker underside of the lens. */
    private Shader profileRim(boolean dark) {
        if (profileRim == null || profileRimDark != dark) {
            profileRimDark = dark;
            float x = shape.width() * (.14f + .07f * lightX);
            float y = shape.height() * (.10f + .06f * lightY);
            profileRim = new LinearGradient(shape.left + x, shape.top + y, shape.right - x, shape.bottom - y,
                    new int[]{Color.argb(dark ? 94 : 176, 255, 255, 255), Color.TRANSPARENT,
                            Color.argb(dark ? 104 : 68, 8, 24, 47)},
                    new float[]{0, .53f, 1}, Shader.TileMode.CLAMP);
        }
        return profileRim;
    }

    @androidx.annotation.RequiresApi(33)
    private void syncOpticalUniforms(float radius,float[] matrix,float bend,float blur,float edge,float exposure) {
        if(opticalUniformsSet && shape.equals(lastOpticalBounds) && radius==lastRadius && bend==lastBend
                && blur==lastBlur && edge==lastEdge && exposure==lastExposure
                && java.util.Arrays.equals(sampleMapping,lastOpticalMapping)
                && java.util.Arrays.equals(matrix,lastOpticalMatrix))return;
        Api33.update(sampled,shape,radius,sampleMapping,matrix,bend,blur,edge,exposure,floating);
        lastOpticalBounds.set(shape);
        System.arraycopy(sampleMapping,0,lastOpticalMapping,0,sampleMapping.length);
        System.arraycopy(matrix,0,lastOpticalMatrix,0,matrix.length);
        lastRadius=radius;lastBend=bend;lastBlur=blur;lastEdge=edge;lastExposure=exposure;
        opticalUniformsSet=true;
    }

    @androidx.annotation.RequiresApi(33)
    private boolean mapScreenSample(Bitmap frame, float refraction, float blur) {
        backdrop.sampleGeometry(sampleBounds, sampleVisible);
        Rect source = sampleBounds;
        Rect visible = sampleVisible;
        if (source.isEmpty() || visible.isEmpty()) return false;
        backdrop.anchorOffset(anchor, offset);
        if (!mapAnchor(floating ? 0 : refraction)) return false;
        if (!floating) footprint.inset(-blur, -blur);
        if (footprint.left < visible.left || footprint.top < visible.top
                || footprint.right > visible.right || footprint.bottom > visible.bottom) return false;
        sampleMapping[0] = (float) frame.getWidth() / source.width();
        sampleMapping[1] = (float) frame.getHeight() / source.height();
        sampleMapping[2] = -source.left * sampleMapping[0];
        sampleMapping[3] = -source.top * sampleMapping[1];
        return true;
    }

    /** Center crop with room for both its displacement and blur taps inside the real bitmap. */
    static boolean centerCropSample(RectF bounds, int width, int height, float margin, float[] mapping) {
        if (bounds.isEmpty() || width <= 1 || height <= 1 || !Float.isFinite(margin) || margin < 0) return false;
        float availableWidth = bounds.width() + 2 * margin;
        float availableHeight = bounds.height() + 2 * margin;
        float scale = Math.min((width - 1f) / availableWidth, (height - 1f) / availableHeight);
        float biasX = width * .5f - bounds.centerX() * scale;
        float biasY = height * .5f - bounds.centerY() * scale;
        if (!(scale > 0) || !Float.isFinite(scale) || !Float.isFinite(biasX) || !Float.isFinite(biasY)) return false;
        mapping[0] = mapping[1] = scale;
        mapping[2] = biasX;
        mapping[3] = biasY;
        return true;
    }

    private float radius(float width,float height) {
        float half=Math.max(0,Math.min(width,height)/2f);
        return floating?half:Math.min(half,panelRadius);
    }

    private void drawShape(Canvas canvas,float radius,float inset) {
        if(panelCorners==null){
            canvas.drawRoundRect(shape,radius,radius,paint);
            return;
        }
        preparePath(shape,inset);
        canvas.drawPath(outlinePath,paint);
    }

    private void preparePath(RectF bounds,float inset) {
        outlinePath.rewind();
        for(int i=0;i<insetCorners.length;i++)insetCorners[i]=Math.max(0,panelCorners[i]-inset);
        outlinePath.addRoundRect(bounds,insetCorners,Path.Direction.CW);
    }

    private static boolean panelTone(View view,Drawable background) {
        int color=surfaceColor(background);
        if(Color.alpha(color)<192)color=surfaceColor(LiquidGlassProfileSurfaces.toneBackground(view));
        View owner=view.getParent() instanceof View parent?parent:null;
        for(int depth=0;Color.alpha(color)<192 && owner!=null && depth<3;depth++){
            color=surfaceColor(owner.getBackground());
            owner=owner.getParent() instanceof View parent?parent:null;
        }
        if(Color.alpha(color)>=192)
            return Color.red(color)*.2126f+Color.green(color)*.7152f+Color.blue(color)*.0722f<128;
        return themeNight(view);
    }

    private static boolean themeNight(View view) {
        int mode = view.getResources().getConfiguration().uiMode;
        return (mode & android.content.res.Configuration.UI_MODE_NIGHT_MASK) == android.content.res.Configuration.UI_MODE_NIGHT_YES;
    }

    private static int surfaceColor(Drawable candidate) {
        if(candidate instanceof ColorDrawable solid)return solid.getColor();
        android.content.res.ColorStateList colors=candidate instanceof GradientDrawable gradient?gradient.getColor():null;
        return colors==null?0:colors.getDefaultColor();
    }

    @Override protected void onBoundsChange(Rect bounds) {
        super.onBoundsChange(bounds);
        compatibilityFill=null;
        specular=null;
        profileRim=null;
    }

    private boolean darkMaterial(View scope, boolean fallback) {
        if (tone == null) tone = new ToneReader();
        return tone.dark(scope, fallback, backdrop.counts);
    }

    private static final class LabelWidth {
        final Paint measured = new Paint();
        String text;
        float width;
    }

    /** The raw glyph width is stable across colour changes. Visibility and weights are live. */
    private static final class ToneReader {
        private final View[] nodes = new View[96];
        private final LabelWidth[] labels = new LabelWidth[nodes.length];

        private float width(TextView label, int index, LiquidGlassCounters counts) {
            CharSequence text = label.getText();
            Paint paint = label.getPaint();
            if (!(text instanceof String plain)) {
                counts.measurements++;
                return paint.measureText(text.toString());
            }
            LabelWidth entry = labels[index];
            if (entry == null) entry = labels[index] = new LabelWidth();
            if (!plain.equals(entry.text) || !paint.equalsForTextMeasurement(entry.measured)) {
                counts.measurements++;
                entry.width = paint.measureText(plain);
                entry.measured.set(paint);
                entry.text = plain;
            }
            return entry.width;
        }

        boolean dark(View scope, boolean fallback, LiquidGlassCounters counts) {
            float foreground = 0, total = 0;
            int cursor = 0, end = 1, label = 0;
            nodes[0] = scope;
            try {
                for (int depth = 0; depth <= 8 && cursor < end; depth++) {
                    int levelEnd = end;
                    while (cursor < levelEnd) {
                        View view = nodes[cursor++];
                        if (view.getVisibility() != View.VISIBLE || view.getAlpha() <= 0) continue;
                        if (view instanceof ViewGroup group && depth < 8) {
                            for (int child = 0; child < group.getChildCount() && end < nodes.length; child++) {
                                nodes[end++] = group.getChildAt(child);
                            }
                        }
                        if (!(view instanceof TextView text) || text.length() == 0) continue;
                        int color = text.getCurrentTextColor();
                        float width = width(text, label++, counts);
                        float height = text.getLineHeight() * Math.max(1, text.getLineCount());
                        if (text.getWidth() > 0) width = Math.min(width,
                                Math.max(0, text.getWidth() - text.getCompoundPaddingLeft() - text.getCompoundPaddingRight()));
                        if (text.getHeight() > 0) height = Math.min(height,
                                Math.max(0, text.getHeight() - text.getCompoundPaddingTop() - text.getCompoundPaddingBottom()));
                        float opacity = 1;
                        for (View current = view; current != scope && current != null;
                             current = current.getParent() instanceof View ? (View) current.getParent() : null) opacity *= current.getAlpha();
                        float weight = width * height * opacity * Color.alpha(color) / 255f;
                        float brightness = Color.red(color) * .2126f + Color.green(color) * .7152f + Color.blue(color) * .0722f;
                        foreground += (brightness > 160 ? 1 : -1) * weight;
                        total += weight;
                    }
                }
                return total > 0 ? foreground > 0 : fallback;
            } finally {
                Arrays.fill(nodes, 0, end, null);
            }
        }
    }

    @androidx.annotation.RequiresApi(33)
    private boolean mapAnchor(float deformation) {
        anchorTransform.reset();
        anchor.transformMatrixToGlobal(anchorTransform);
        anchorTransform.getValues(matrixValues);
        for (float value : matrixValues) if (!Float.isFinite(value)) return false;
        if (matrixValues[Matrix.MPERSP_2] <= .05f) return false;
        float globalX = matrixValues[Matrix.MTRANS_X] / matrixValues[Matrix.MPERSP_2];
        float globalY = matrixValues[Matrix.MTRANS_Y] / matrixValues[Matrix.MPERSP_2];
        // Left-multiply the full homography by the window offset; replacing tx/ty loses perspective.
        anchorTransform.postTranslate(offset[0] - globalX, offset[1] - globalY);
        anchorTransform.getValues(matrixValues);
        for (float value : matrixValues) if (!Float.isFinite(value)) return false;
        float margin = Math.max(3 * density, deformation);
        for (int corner = 0; corner < 4; corner++) {
            float x = (corner & 1) == 0 ? shape.left - margin : shape.right + margin;
            float y = (corner & 2) == 0 ? shape.top - margin : shape.bottom + margin;
            float w = matrixValues[6] * x + matrixValues[7] * y + matrixValues[8];
            if (!Float.isFinite(w) || w < .05f) return false;
        }
        footprint.set(shape);
        if (deformation > 0) footprint.inset(-deformation, -deformation);
        anchorTransform.mapRect(footprint);
        return Float.isFinite(footprint.left) && Float.isFinite(footprint.top)
                && Float.isFinite(footprint.right) && Float.isFinite(footprint.bottom) && !footprint.isEmpty();
    }

    private static Outline originalOutline(Drawable background) {
        Outline outline = new Outline();
        if (background != null) try { background.getOutline(outline); }
        catch (RuntimeException | LinkageError unavailable) { outline.setEmpty(); outline.setAlpha(0); }
        return outline;
    }

    private int modulatedAlpha(int original) { return (original * alpha + 127) / 255; }

    private void invalidateMaterial() {
        backdrop.counts.invalidations++;
        invalidateSelf();
    }

    private void onSampleChanged() {
        if (!layeredPanel) clearSample();
    }

    private void clearSample() {
        paint.setShader(null);
        if (sampled != null && Build.VERSION.SDK_INT >= 33) {
            try { Api33.detach(sampled); }
            catch (RuntimeException | LinkageError unavailable) { sampled = null; shaderUnavailable = true; }
        }
        sampledBitmap = null;
        invalidateMaterial();
        backdrop.counts.invalidations++;
        anchor.invalidate();
    }

    @Override public void setAlpha(int alpha) {
        int value = Math.max(0, Math.min(255, alpha));
        if (this.alpha == value) return;
        this.alpha = value;
        invalidateMaterial();
    }
    @Override public int getAlpha() { return alpha; }
    @Override public void setColorFilter(ColorFilter filter) { colorFilter = filter; invalidateMaterial(); }
    @Override public int getOpacity() { return PixelFormat.TRANSLUCENT; }
    @SuppressWarnings("deprecation") // Outline.setPath is available from Android 11.
    @Override public void getOutline(Outline outline) {
        if(panelCorners!=null && !getBounds().isEmpty()){
            shape.set(getBounds());
            preparePath(shape,0);
            if(Build.VERSION.SDK_INT>=30)outline.setPath(outlinePath);
            else outline.setConvexPath(outlinePath);
        }else outline.setRoundRect(getBounds(),radius(getBounds().width(),getBounds().height()));
        outline.setAlpha(floating?Math.min(originalOutlineAlpha,.45f):originalOutlineAlpha);
    }

    @Override public void close() {
        if (closed) return;
        closed = true;
        tone = null;
        backdrop.removeObserver(resourcesChanged);
        clearSample();
        sampled = null;
    }

    /** Isolated so older Android versions never resolve RuntimeShader while loading the drawable. */
    @androidx.annotation.RequiresApi(33)
    private static final class Api33 {
        private static final Shader EMPTY = new LinearGradient(0, 0, 1, 1,
                Color.TRANSPARENT, Color.TRANSPARENT, Shader.TileMode.CLAMP);
        private static final String PROGRAM = """
                uniform shader image;
                uniform float2 origin;
                uniform float2 size;
                uniform float radius;
                uniform float2 sourceScale;
                uniform float2 sourceBias;
                uniform float3 row0;
                uniform float3 row1;
                uniform float3 row2;
                uniform float blur;
                uniform float refraction;
                uniform float edgeWidth;
                uniform float navigation;
                uniform float exposure;
                half4 main(float2 p) {
                    float2 q = p - origin - size * 0.5;
                    float2 d = abs(q) - (size * 0.5 - radius);
                    float distance = length(max(d, float2(0))) + min(max(d.x,d.y),0.0) - radius;
                    float edge = smoothstep(-edgeWidth, -1.0, distance);
                    float2 direction = q / max(length(q), 1.0);
                    float2 refracted = p + direction * edge * refraction;
                    float3 local = float3(refracted, 1.0);
                    float w = dot(row2, local);
                    if (w < 0.0001) return half4(0);
                    float2 screen = float2(dot(row0, local), dot(row1, local)) / w;
                    float2 uv = screen * sourceScale + sourceBias;
                    float2 delta = float2(blur, blur) * sourceScale;
                    if (navigation < 0.5) {
                        float2 soft = delta * 0.72;
                        half4 filtered = (image.eval(uv + soft) + image.eval(uv - soft)
                              + image.eval(uv + float2(soft.x, -soft.y))
                              + image.eval(uv + float2(-soft.x, soft.y))) * 0.25;
                        return half4(filtered.rgb * exposure, filtered.a);
                    }
                    half4 c = image.eval(uv) * 0.28;
                    c += image.eval(uv + float2(delta.x,0)) * 0.12;
                    c += image.eval(uv - float2(delta.x,0)) * 0.12;
                    c += image.eval(uv + float2(0,delta.y)) * 0.12;
                    c += image.eval(uv - float2(0,delta.y)) * 0.12;
                    c += image.eval(uv + delta) * 0.055;
                    c += image.eval(uv - delta) * 0.055;
                    c += image.eval(uv + float2(delta.x,-delta.y)) * 0.055;
                    c += image.eval(uv + float2(-delta.x,delta.y)) * 0.055;
                    return c;
                }
                """;

        static Shader create(Shader input) {
            RuntimeShader shader = new RuntimeShader(PROGRAM);
            bind(shader, input);
            return shader;
        }

        static void bind(Shader shader, Shader input) {
            ((RuntimeShader) shader).setInputShader("image", input);
        }

        static void detach(Shader shader) { ((RuntimeShader) shader).setInputShader("image", EMPTY); }

        static void update(Shader value, RectF shape, float radius, float[] mapping, float[] matrix,
                           float refraction, float blur, float edgeWidth, float exposure, boolean floating) {
            RuntimeShader shader = (RuntimeShader) value;
            shader.setFloatUniform("origin", shape.left, shape.top);
            shader.setFloatUniform("size", shape.width(), shape.height());
            shader.setFloatUniform("radius", radius);
            shader.setFloatUniform("sourceScale", mapping[0], mapping[1]);
            shader.setFloatUniform("sourceBias", mapping[2], mapping[3]);
            shader.setFloatUniform("row0", matrix[0], matrix[1], matrix[2]);
            shader.setFloatUniform("row1", matrix[3], matrix[4], matrix[5]);
            shader.setFloatUniform("row2", matrix[6], matrix[7], matrix[8]);
            shader.setFloatUniform("blur", blur);
            shader.setFloatUniform("refraction", refraction);
            shader.setFloatUniform("edgeWidth", edgeWidth);
            shader.setFloatUniform("exposure", exposure);
            shader.setFloatUniform("navigation", floating ? 1f : 0f);
        }
    }
}
