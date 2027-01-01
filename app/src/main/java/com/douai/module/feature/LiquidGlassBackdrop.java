package com.douai.module.feature;

import android.graphics.Bitmap;
import android.graphics.BitmapShader;
import android.graphics.Canvas;
import android.graphics.Color;
import android.graphics.Matrix;
import android.graphics.Paint;
import android.graphics.Point;
import android.graphics.Rect;
import android.graphics.RectF;
import android.graphics.Shader;
import android.graphics.drawable.BitmapDrawable;
import android.graphics.drawable.ColorDrawable;
import android.graphics.drawable.Drawable;
import android.os.Handler;
import android.os.Build;
import android.os.Looper;
import android.os.SystemClock;
import android.view.PixelCopy;
import android.view.Surface;
import android.view.SurfaceHolder;
import android.view.SurfaceView;
import android.view.TextureView;
import android.view.View;
import android.widget.ImageView;

import java.util.ArrayList;
import java.util.Map;
import java.util.WeakHashMap;
import java.util.concurrent.atomic.AtomicBoolean;
import java.util.function.Consumer;
import java.util.function.LongSupplier;

/** Window-owned sampling of a clean video buffer or a verified native decorative image. */
public final class LiquidGlassBackdrop implements AutoCloseable {
    private static final Map<View, Object> IN_FLIGHT = new WeakHashMap<>();
    private static final long FRAME_INTERVAL_MS = 67;
    static final long POLL_MS = 80;
    private static final long PAUSED_POLL_MS = 240;
    private static final long IMAGE_INTERVAL_MS = 600;
    private static final long MEDIA_RETENTION_MS = 350;
    final LiquidGlassCounters counts;
    private final View windowRoot;
    private final Consumer<String> log;
    private final Copier copier;
    private final LongSupplier clock;
    // This handler deliberately survives owner close: PixelCopy's callback owns pending cleanup.
    private final Handler results = new Handler(Looper.getMainLooper());
    private final ArrayList<Runnable> observers = new ArrayList<>();
    private final Map<View,String> lastDraw = new WeakHashMap<>();
    private final float[] transformValues = new float[9];
    private final Matrix textureTransform = new Matrix();
    private final int[] sourceLocation = new int[2], rootLocation = new int[2];
    private final Point globalOffset = new Point();
    private final View.OnAttachStateChangeListener sourceAttachment = new View.OnAttachStateChangeListener() {
        @Override public void onViewAttachedToWindow(View view) { }
        @Override public void onViewDetachedFromWindow(View view) { if (source == view) setSource(null); }
    };
    private final View.OnAttachStateChangeListener rootAttachment = new View.OnAttachStateChangeListener() {
        @Override public void onViewAttachedToWindow(View view) { }
        @Override public void onViewDetachedFromWindow(View view) { close(); }
    };
    private final View.OnLayoutChangeListener sourceLayout = (view, l, t, r, b, ol, ot, or, ob) -> {
        if(l==ol && t==ot && r==or && b==ob)return;
        this.preparedForDraw=false;
        if(r-l!=or-ol || b-t!=ob-ot){this.generation++;clearFrame();}
    };
    private final SurfaceHolder.Callback bufferLifetime=new SurfaceHolder.Callback(){
        @Override public void surfaceCreated(SurfaceHolder holder){invalidateSurface(holder);}
        @Override public void surfaceChanged(SurfaceHolder holder,int format,int width,int height){invalidateSurface(holder);}
        @Override public void surfaceDestroyed(SurfaceHolder holder){invalidateSurface(holder);}
    };
    private View source;
    private View profilePhoto;
    private SurfaceHolder watchedHolder;
    private Sample displayed;
    private Snapshot displayedGeometry;
    private Object displayedPause;
    private boolean pausedCopyPending;
    private Snapshot attemptedGeometry;
    private long generation;
    private long lastAttempt = Long.MIN_VALUE;
    private long capturedAt;
    private int failures;
    private String lastReason;
    private boolean closed;
    private boolean preparedForDraw;

    interface Copier {
        void request(Surface source, Bitmap target, PixelCopy.OnPixelCopyFinishedListener listener, Handler handler);
    }

    public LiquidGlassBackdrop(View windowRoot, Consumer<String> log) {
        this(windowRoot, log, new LiquidGlassCounters());
    }

    LiquidGlassBackdrop(View windowRoot, Consumer<String> log, LiquidGlassCounters counts) {
        this(windowRoot, log, PixelCopy::request, SystemClock::uptimeMillis, counts);
    }

    LiquidGlassBackdrop(View windowRoot, Consumer<String> log, Copier copier, LongSupplier clock) {
        this(windowRoot, log, copier, clock, new LiquidGlassCounters());
    }

    private LiquidGlassBackdrop(View windowRoot, Consumer<String> log, Copier copier, LongSupplier clock, LiquidGlassCounters counts) {
        this.counts = counts;
        this.windowRoot = java.util.Objects.requireNonNull(windowRoot);
        this.log = log;
        this.copier = copier;
        this.clock = clock;
        windowRoot.addOnAttachStateChangeListener(rootAttachment);
    }

    /** Capture eligibility is checked again when acquiring the snapshot. */
    public void setSource(View next) {
        if (closed || source == next) return;
        if(watchedHolder!=null){watchedHolder.removeCallback(bufferLifetime);watchedHolder=null;}
        if (source != null) {
            source.removeOnAttachStateChangeListener(sourceAttachment);
            source.removeOnLayoutChangeListener(sourceLayout);
        }
        source = next;
        profilePhoto=null;
        generation++;
        preparedForDraw=false;
        failures = 0;
        lastAttempt = Long.MIN_VALUE;
        lastReason = null;
        attemptedGeometry = null;
        clearFrame();
        if (next != null) {
            next.addOnAttachStateChangeListener(sourceAttachment);
            next.addOnLayoutChangeListener(sourceLayout);
            if(next instanceof SurfaceView media){
                watchedHolder=media.getHolder();
                if(watchedHolder!=null)watchedHolder.addCallback(bufferLifetime);
            }
        }
    }

    boolean owns(View view) {
        return source==view;
    }

    boolean setProfilePhoto(View photo) {
        if(profilePhoto==photo)return false;
        profilePhoto=photo;
        lastAttempt=Long.MIN_VALUE;
        preparedForDraw=false;
        return true;
    }

    private void invalidateSurface(SurfaceHolder holder) {
        if(watchedHolder!=holder)return;
        generation++;
        preparedForDraw=false;
        lastAttempt=Long.MIN_VALUE;
        failures=0;
        if(displayed==null || !displayed.poster)clearFrame();
    }

    void invalidatePausedSample() {
        // A seek can start and finish while PixelCopy still owns the pre-seek frame.
        displayedPause = null;
        if (pausedCopyPending) generation++;
    }

    Object pausedSample() { return displayedPause; }

    long nextPollMillis() {
        if (displayedPause != null) return PAUSED_POLL_MS;
        if (isDecorativeSample() && lastAttempt != Long.MIN_VALUE) {
            // Skip the intervening polls without increasing the rate of image allocations.
            long remaining = IMAGE_INTERVAL_MS - (clock.getAsLong() - lastAttempt);
            return Math.max(1L, (remaining + POLL_MS - 1) / POLL_MS) * POLL_MS;
        }
        return POLL_MS;
    }

    public void refresh() {
        refresh(null);
    }

    void refresh(java.util.function.Function<View,Object> pausedFrame) {
        refresh(pausedFrame, null);
    }

    void refresh(java.util.function.Function<View,Object> pausedFrame, FeedVideoFraming.GlassFeed selected) {
        if (closed) return;
        if (Build.VERSION.SDK_INT < 33) { clearFrame(); report("compat_api"); return; }
        if (!windowRoot.isAttachedToWindow() || !windowRoot.isShown()) {
            generation++; clearFrame(); return;
        }
        Snapshot geometry = snapshot(selected);
        if (geometry == null) { clearFrame(); return; }
        Object pause = geometry.profile == null && pausedFrame != null ? pausedFrame.apply(source) : null;
        if (pause != null && pause == displayedPause && displayedGeometry.same(geometry)) return;
        displayedPause = null;
        syncDisplayedGeometry(geometry);
        if(attemptedGeometry!=null && !attemptedGeometry.sameCaptureSource(geometry)){
            failures=0;
            lastAttempt=Long.MIN_VALUE;
            lastReason=null;
        }
        long now = clock.getAsLong();
        long interval=failures>=3?1000:geometry.profile!=null?IMAGE_INTERVAL_MS:
                displayed!=null && displayed.poster?200:FRAME_INTERVAL_MS;
        if (lastAttempt != Long.MIN_VALUE && now - lastAttempt < interval) return;
        Object flight = new Object();
        synchronized (IN_FLIGHT) {
            if (IN_FLIGHT.containsKey(windowRoot)) return;
            IN_FLIGHT.put(windowRoot, flight);
        }
        lastAttempt = now;
        attemptedGeometry=geometry;
        int[] size = captureSize(geometry.width, geometry.height);
        // Admit both the CPU pixels and their possible GPU upload before creating either.
        MediaMemoryBudget.Reservation memory = MediaMemoryBudget.tryAcquire((long) size[0] * size[1] * 8);
        if (memory == null) { releaseFlight(flight); failed("memory_budget"); return; }
        Bitmap bitmap;
        try { bitmap = Bitmap.createBitmap(size[0], size[1], Bitmap.Config.ARGB_8888); }
        catch (RuntimeException | OutOfMemoryError unavailable) {
            memory.close(); releaseFlight(flight); failed("allocation"); return;
        }
        Sample pending = new Sample(bitmap, memory);
        long requestGeneration = generation;
        pausedCopyPending = pause != null;
        AtomicBoolean delivered = new AtomicBoolean();
        PixelCopy.OnPixelCopyFinishedListener complete = result -> {
            if (!delivered.compareAndSet(false, true)) return;
            pausedCopyPending = false;
            releaseFlight(flight);
            Snapshot current = closed ? null : snapshot();
            if (closed || generation != requestGeneration || !geometry.same(current)
                    || geometry.profile == null && pausedFrame != null && pause != pausedFrame.apply(source)) {
                pending.close(); return;
            }
            if(result!=PixelCopy.SUCCESS){
                boolean retainVideo=displayed!=null && !displayed.poster && recentFrame()
                        && displayedGeometry.samePixels(geometry);
                boolean sourcePending=result==PixelCopy.ERROR_SOURCE_NO_DATA || result==PixelCopy.ERROR_SOURCE_INVALID;
                if(!sourcePending || retainVideo || !samplePoster(geometry,pending)){
                    pending.close();failed("capture_"+result);return;
                }
            }
            Sample old = displayed;
            capturedAt=clock.getAsLong();
            if((geometry.profile!=null || pending.poster) && old!=null && old.poster==pending.poster
                    && old.profilePaint==pending.profilePaint
                    && displayedGeometry.samePixels(geometry)
                    && old.bitmap.sameAs(pending.bitmap)){
                pending.close();
                displayedGeometry=geometry;
                failures=0;
                return;
            }
            displayed = pending;
            displayedGeometry = geometry;
            displayedPause = pending.poster ? null : pause;
            failures = 0;
            report(pending.poster?"feed_poster_sample":geometry.profile==null
                    ?(geometry.surface!=geometry.outerSurface?"media_sample_child":"media_sample")
                    :pending.profilePaint==ProfilePaint.BACKGROUND?"decorative_background_sample":"decorative_sample");
            changed(); // Observers drop bitmap shaders before the previous bitmap is recycled.
            if (old != null) old.close();
        };
        try {
            if(geometry.profile!=null){
                ProfileTexture profile=geometry.profile;
                pending.profilePaint=drawProfileCover(profile.photoView,profile.photo,profile.gradient,profile.base,bitmap);
                complete.onPixelCopyFinished(pending.profilePaint!=ProfilePaint.NONE
                        ?PixelCopy.SUCCESS:PixelCopy.ERROR_SOURCE_NO_DATA);
            }else if(!geometry.canCopy){
                complete.onPixelCopyFinished(PixelCopy.ERROR_SOURCE_NO_DATA);
            }else if (geometry.surface!=null) {
                counts.copies++;
                copier.request(geometry.surface, bitmap, complete, results);
            } else {
                Bitmap copied = ((TextureView) source).getBitmap(bitmap);
                complete.onPixelCopyFinished(copied == bitmap ? PixelCopy.SUCCESS : PixelCopy.ERROR_SOURCE_NO_DATA);
            }
        } catch (RuntimeException | LinkageError failure) {
            complete.onPixelCopyFinished(PixelCopy.ERROR_SOURCE_INVALID);
        }
    }

    private boolean samplePoster(Snapshot geometry,Sample pending) {
        if(geometry.profile!=null || geometry.work==null || FeedVideoFraming.glassWork(geometry.source)!=geometry.work)
            return false;
        Drawable drawable=FeedVideoFraming.glassPosterDrawable(geometry.source);
        if(!(drawable instanceof BitmapDrawable verified))return false;
        Bitmap photo=verified.getBitmap();
        if(photo==null || photo.isRecycled())return false;
        try{
            pending.bitmap.eraseColor(Color.TRANSPARENT);
            float scale=Math.max(pending.bitmap.getWidth()/(float)photo.getWidth(),
                    pending.bitmap.getHeight()/(float)photo.getHeight());
            float width=photo.getWidth()*scale,height=photo.getHeight()*scale;
            float left=(pending.bitmap.getWidth()-width)/2f,top=(pending.bitmap.getHeight()-height)/2f;
            Canvas canvas=new Canvas(pending.bitmap);
            canvas.drawBitmap(photo,null,new RectF(left,top,left+width,top+height),
                    new Paint(Paint.FILTER_BITMAP_FLAG));
            pending.poster=hasCoverDetail(pending.bitmap);
            return pending.poster;
        }catch(RuntimeException | LinkageError unavailable){return false;}
    }

    /** Borrowed until the next resource notification; callers must neither mutate nor recycle it. */
    public Bitmap frame() {
        if(displayedGeometry!=null)syncDisplayedGeometry(snapshot());
        return displayed == null ? null : displayed.bitmap;
    }

    /** Share source validation across all the drawables in this window's current traversal. */
    void prepareForDraw() {
        preparedForDraw=true;
        if(displayedGeometry!=null)syncDisplayedGeometry(snapshot());
    }

    Sample sampleForDraw() {
        if(!preparedForDraw && displayedGeometry!=null)syncDisplayedGeometry(snapshot());
        return displayed;
    }

    boolean isScreenMapped() {
        return displayedGeometry!=null && displayed!=null && !displayed.poster
                && displayedGeometry.profile==null && !displayedGeometry.bounds.isEmpty();
    }

    boolean isDecorativeSample() {
        return displayedGeometry!=null && displayedGeometry.profile!=null;
    }

    boolean isProfileGradientSample() {
        return displayed!=null && displayed.profilePaint==ProfilePaint.BACKGROUND;
    }

    boolean isPosterSample() {
        return displayed!=null && displayed.poster;
    }

    boolean isProfileSourceFor(View anchor) {
        return displayedGeometry!=null && displayedGeometry.profile!=null
                && displayedGeometry.profile.owner!=null
                && displayedGeometry.profile.owner==LiquidGlassProfileSurfaces.profileOwner(anchor);
    }

    /** Full source bounds in this window root's coordinates, including any offscreen portion. */
    public Rect sourceBounds() {
        return frame() == null ? new Rect() : new Rect(displayedGeometry.bounds);
    }

    Rect visibleBounds() {
        return frame() == null ? new Rect() : new Rect(displayedGeometry.visible);
    }

    /** Read both rectangles after the caller validated the current bitmap with frame(). */
    void sampleGeometry(Rect bounds,Rect visible) {
        Snapshot geometry=displayedGeometry;
        if(geometry==null){bounds.setEmpty();visible.setEmpty();return;}
        bounds.set(geometry.bounds);
        visible.set(geometry.visible);
    }

    void anchorOffset(View anchor, int[] out) {
        anchor.getLocationOnScreen(out);
        windowRoot.getLocationOnScreen(rootLocation);
        out[0] -= rootLocation[0]; out[1] -= rootLocation[1];
    }

    void addObserver(Runnable observer) { if (!closed) observers.add(observer); }
    void removeObserver(Runnable observer) { observers.remove(observer); }

    void reportDraw(View anchor,String mode) {
        if(closed || log==null || mode.equals(lastDraw.get(anchor)) || !anchor.isShown()
                || !anchor.getGlobalVisibleRect(new Rect()))return;
        lastDraw.put(anchor,mode);
        try{
            log.accept("liquid_glass: material_draw;id="+Integer.toHexString(anchor.getId())
                    +";class="+anchor.getClass().getSimpleName()+";mode="+mode);
        }catch(RuntimeException ignored){/* Rendering continues if a diagnostic cannot be written. */}
    }

    private Snapshot snapshot() {
        return snapshot(null);
    }

    private Snapshot snapshot(FeedVideoFraming.GlassFeed selected) {
        View view = source;
        boolean profileImage=view!=null && LiquidGlassProfileSurfaces.isBackdropImage(view);
        boolean profileGradient=view!=null && LiquidGlassProfileSurfaces.isBackdropGradient(view);
        boolean decorative=profileImage || profileGradient;
        if (closed || !(view instanceof SurfaceView || view instanceof TextureView || decorative)) {
            report("compat_no_independent_source"); return null;
        }
        if (!windowRoot.isAttachedToWindow() || !windowRoot.isShown()
                || !view.isAttachedToWindow() || !view.isShown() || view.getWidth() <= 0 || view.getHeight() <= 0) return null;
        // A raw SurfaceView copy is still useful for cropped panel glass under finite, uneven zoom.
        // Only the uniform transform may be used as a direct screen-space sample.
        float scale=decorative?0f:viewScale(view,true);
        if(!decorative && (Float.isNaN(scale) || !(viewScale(windowRoot,false)>0)
                || scale==0 && !(view instanceof SurfaceView))){
            report("compat_transform");return null;
        }
        Rect buffer = new Rect(0, 0, view.getWidth(), view.getHeight());
        try {
            ProfileTexture profile=null;
            Object work = decorative ? null : selected != null && selected.render() == view
                    ? selected.work() : FeedVideoFraming.glassWork(view);
            boolean canCopy=true;
            Surface outerSurface=null,captureSurface=null;
            if (view instanceof SurfaceView) {
                SurfaceView surface = (SurfaceView) view;
                SurfaceHolder holder=surface.getHolder();
                outerSurface=holder==null?null:holder.getSurface();
                Rect frame=holder==null?null:holder.getSurfaceFrame();
                FeedPlaybackSurface.Buffer child=work==null?null:FeedVideoFraming.glassBuffer(surface,outerSurface);
                captureSurface=child==null?outerSurface:child.surface();
                canCopy=captureSurface!=null && captureSurface.isValid() && frame!=null && !frame.isEmpty();
                if(canCopy){
                    if(child==null)buffer.set(frame);
                    else if(child.width()>0 && child.height()>0)buffer.set(0,0,child.width(),child.height());
                    else canCopy=false;
                }
                if(canCopy && Math.abs((double) buffer.width() * view.getHeight()
                        / (buffer.height() * (double) view.getWidth()) - 1) > .01) {
                    if(child==null){report("compat_surface_crop");return null;}
                    scale=0;
                }
            }else if(view instanceof TextureView){
                TextureView texture = (TextureView) view;
                canCopy=texture.isAvailable();
                if (canCopy && !texture.getTransform(textureTransform).isIdentity()) {
                    report("compat_texture_transform"); return null;
                }
            }else if(decorative){
                View owner=LiquidGlassProfileSurfaces.profileOwner(view);
                Object person=LiquidGlassProfileSurfaces.profileBinding(owner);
                View candidate=profileImage?view:profilePhoto;
                ImageView photo=person!=null && candidate instanceof ImageView imageView && candidate.isAttachedToWindow()
                        && candidate.isShown() && LiquidGlassProfileSurfaces.isBackdropImage(candidate)
                        && LiquidGlassProfileSurfaces.profileOwner(candidate)==owner?imageView:null;
                Drawable image=photo==null?null:readyDrawable(photo.getDrawable());
                View gradientView=profileGradient?view:LiquidGlassProfileSurfaces.gradientForImage(view);
                Drawable gradient=gradientView==null?null:readyDrawable(gradientView.getBackground());
                Drawable base=gradientView==null?null:LiquidGlassProfileSurfaces.backdropBase(gradientView);
                if(image==null && gradient==null){
                    report("compat_decorative_pending");return null;
                }
                profile=new ProfileTexture(owner,person,photo,image,gradient,base);
                buffer.set((gradient==null?image:gradient).getBounds());
            }
            if(!canCopy && work==null)return null;
            view.getLocationOnScreen(sourceLocation); windowRoot.getLocationOnScreen(rootLocation);
            Rect visible = new Rect();
            Rect bounds=new Rect();
            if(!decorative){
                if(!view.getGlobalVisibleRect(visible,globalOffset) || visible.isEmpty())return null;
                if(scale>0){
                    int x=sourceLocation[0]-rootLocation[0],y=sourceLocation[1]-rootLocation[1];
                    visible.offset(x-globalOffset.x,y-globalOffset.y);
                    bounds.set(x,y,x+Math.round(scale*view.getWidth()),y+Math.round(scale*view.getHeight()));
                    if(!visible.intersect(bounds))return null;
                }else visible.setEmpty();
            }
            return new Snapshot(view,profile,work,outerSurface,captureSurface,canCopy,view.getWindowToken(),windowRoot.getWindowToken(),bounds,visible,buffer,
                    rootLocation[0], rootLocation[1], view.getWidth(), view.getHeight());
        } catch (RuntimeException | LinkageError unavailable) { report("compat_source_unavailable"); return null; }
    }

    /** Positive is screen-mapped, zero is raw-buffer only, and NaN is an unsafe transform. */
    private float viewScale(View view,boolean allowScale) {
        float scale=1f;
        boolean uniform=true;
        for (View current = view; current != null; current = current.getParent() instanceof View ? (View) current.getParent() : null) {
            if(current.getAnimation()!=null)uniform=false;
            Matrix matrix=current.getMatrix();
            if(matrix.isIdentity())continue;
            if(!matrix.isAffine())return Float.NaN;
            matrix.getValues(transformValues);
            float x=transformValues[Matrix.MSCALE_X],y=transformValues[Matrix.MSCALE_Y];
            if(!Float.isFinite(x) || !Float.isFinite(y) || x<=0 || y<=0
                    || !Float.isFinite(transformValues[Matrix.MTRANS_X]) || !Float.isFinite(transformValues[Matrix.MTRANS_Y])
                    || Math.abs(transformValues[Matrix.MSKEW_X])>.001f || Math.abs(transformValues[Matrix.MSKEW_Y])>.001f
                    || !allowScale && (Math.abs(x-1f)>.001f || Math.abs(y-1f)>.001f))return Float.NaN;
            if(Math.abs(x-y)>.001f)uniform=false;
            scale*=x;
        }
        if(!Float.isFinite(scale) || scale<.05f || scale>8f)return Float.NaN;
        return uniform?scale:0f;
    }

    private static Drawable readyDrawable(Drawable drawable) {
        return drawable!=null && !drawable.getBounds().isEmpty()?drawable:null;
    }

    enum ProfilePaint { NONE, PHOTO, BACKGROUND }

    static ProfilePaint drawProfileCover(View source,Drawable image,Drawable gradient,Drawable base,Bitmap bitmap) {
        if(source instanceof ImageView photo && image!=null && !(image instanceof ColorDrawable)){
            try{if(drawCover(photo,image,bitmap))return ProfilePaint.PHOTO;}
            catch(RuntimeException | LinkageError unavailable){/* A hardware-only photo can still use its native gradient. */}
        }
        bitmap.eraseColor(Color.TRANSPARENT);
        Canvas canvas=new Canvas(bitmap);
        if(image instanceof ColorDrawable solid)canvas.drawColor(solid.getColor());
        else if(base instanceof ColorDrawable solid)canvas.drawColor(solid.getColor());
        if(gradient!=null && !gradient.getBounds().isEmpty()){
            Rect bounds=gradient.getBounds();
            canvas.save();
            canvas.scale(bitmap.getWidth()/(float)bounds.width(),bitmap.getHeight()/(float)bounds.height());
            canvas.translate(-bounds.left,-bounds.top);
            gradient.draw(canvas);
            canvas.restore();
        }
        for(int y=1;y<8;y++)for(int x=1;x<8;x++){
            int color=bitmap.getPixel(x*bitmap.getWidth()/8,y*bitmap.getHeight()/8);
            if(Color.alpha(color)<64)continue;
            // Fill transparent portions of the native gradient with its own palette.
            canvas.drawColor(color|0xff000000,android.graphics.PorterDuff.Mode.DST_OVER);
            return ProfilePaint.BACKGROUND;
        }
        return ProfilePaint.NONE;
    }

    static boolean drawCover(ImageView view,Drawable image,Bitmap bitmap) {
        if(view.getDrawable()!=image || view.getWidth()<=0 || view.getHeight()<=0 || image.getBounds().isEmpty())
            return false;
        Canvas canvas=new Canvas(bitmap);
        canvas.scale(bitmap.getWidth()/(float)view.getWidth(),bitmap.getHeight()/(float)view.getHeight());
        canvas.translate(view.getPaddingLeft(),view.getPaddingTop());
        canvas.concat(view.getImageMatrix());
        image.draw(canvas);
        return hasCoverDetail(bitmap);
    }

    private static boolean hasCoverDetail(Bitmap bitmap) {
        // A near-flat placeholder can contain compression noise but no useful cover detail.
        int lowRed=255,lowGreen=255,lowBlue=255,highRed=0,highGreen=0,highBlue=0;
        for(int y=1;y<8;y++)for(int x=1;x<8;x++){
            int pixel=bitmap.getPixel(x*bitmap.getWidth()/8,y*bitmap.getHeight()/8);
            if(Color.alpha(pixel)<128)continue;
            int red=Color.red(pixel),green=Color.green(pixel),blue=Color.blue(pixel);
            lowRed=Math.min(lowRed,red);highRed=Math.max(highRed,red);
            lowGreen=Math.min(lowGreen,green);highGreen=Math.max(highGreen,green);
            lowBlue=Math.min(lowBlue,blue);highBlue=Math.max(highBlue,blue);
            if(highRed-lowRed>=12 || highGreen-lowGreen>=12 || highBlue-lowBlue>=12)return true;
        }
        return false;
    }

    static int[] captureSize(int width, int height) {
        if (width <= 0 || height <= 0) throw new IllegalArgumentException("Invalid media dimensions");
        double scale = Math.min(1, 512d / Math.max(width, height));
        return new int[]{Math.max(1, (int) Math.floor(width * scale)), Math.max(1, (int) Math.floor(height * scale))};
    }

    private void syncDisplayedGeometry(Snapshot current) {
        if(displayedGeometry==null)return;
        if(!displayedGeometry.samePixels(current)){
            if(displayed.poster && displayedGeometry.samePoster(current)
                    || displayed.profilePaint==ProfilePaint.BACKGROUND && displayedGeometry.sameProfileBackground(current)){
                displayedGeometry=current;
                return;
            }
            clearFrame();
        }else if(!displayedGeometry.same(current)){
            displayedPause=null;
            if(recentFrame())displayedGeometry=current;
            else clearFrame();
        }else if(failures>0 && !recentFrame()){
            clearFrame();
        }
    }

    private boolean recentFrame() {
        if(displayedGeometry==null)return false;
        long limit=displayedGeometry.profile==null?MEDIA_RETENTION_MS:IMAGE_INTERVAL_MS*2;
        return clock.getAsLong()-capturedAt<=limit;
    }

    private void failed(String reason) {
        failures++;
        Snapshot current=snapshot();
        boolean retained=recentFrame() && displayedGeometry.samePixels(current);
        if(!retained)clearFrame();
        report((retained?"retained_":"compat_")+reason);
    }

    private void clearFrame() {
        Sample old = displayed;
        displayedPause = null;
        displayed = null; displayedGeometry = null;
        if (old != null) { changed(); old.close(); }
    }

    private void changed() {
        for (Runnable observer : new ArrayList<>(observers)) {
            try { observer.run(); } catch (RuntimeException | LinkageError ignored) { }
        }
    }

    private void report(String reason) {
        if (reason.equals(lastReason)) return;
        lastReason = reason;
        if (log != null) try { log.accept("liquid_glass backdrop=" + reason); } catch (RuntimeException ignored) { }
    }

    private void releaseFlight(Object flight) {
        synchronized (IN_FLIGHT) { if (IN_FLIGHT.get(windowRoot) == flight) IN_FLIGHT.remove(windowRoot); }
    }

    @Override public void close() {
        if (closed) return;
        setSource(null);
        closed = true;
        windowRoot.removeOnAttachStateChangeListener(rootAttachment);
        changed(); observers.clear();
        lastDraw.clear();
        // An in-flight copy retains its reservation until its independent platform callback returns.
    }

    static final class Sample implements AutoCloseable {
        final Bitmap bitmap;
        private final MediaMemoryBudget.Reservation memory;
        private ProfilePaint profilePaint=ProfilePaint.NONE;
        private boolean poster;
        private BitmapShader input;
        Sample(Bitmap bitmap, MediaMemoryBudget.Reservation memory) { this.bitmap = bitmap; this.memory = memory; }

        @androidx.annotation.RequiresApi(33)
        BitmapShader inputShader() {
            if (input == null) {
                BitmapShader shader = new BitmapShader(bitmap, Shader.TileMode.CLAMP, Shader.TileMode.CLAMP);
                shader.setFilterMode(BitmapShader.FILTER_MODE_LINEAR);
                input = shader;
            }
            return input;
        }
        @Override public void close() { input=null; if (!bitmap.isRecycled()) bitmap.recycle(); memory.close(); }
    }

    private record ProfileTexture(View owner,Object person,ImageView photoView,Drawable photo,Drawable gradient,Drawable base) {
        boolean same(ProfileTexture other){
            return sameBackground(other) && photoView==other.photoView && photo==other.photo;
        }
        boolean sameBackground(ProfileTexture other){
            return other!=null && owner==other.owner && person==other.person && gradient==other.gradient && base==other.base;
        }
    }

    private static final class Snapshot {
        final View source;
        final ProfileTexture profile;
        final Object work;
        final Surface outerSurface, surface;
        final boolean canCopy;
        final Object sourceWindow, rootWindow;
        final Rect bounds, visible, buffer;
        final int rootX, rootY, width, height;
        Snapshot(View source, ProfileTexture profile, Object work, Surface outerSurface, Surface surface,
                 boolean canCopy, Object sourceWindow, Object rootWindow,
                 Rect bounds, Rect visible, Rect buffer,
                 int rootX, int rootY, int width, int height) {
            this.source = source; this.profile=profile; this.work=work; this.outerSurface=outerSurface;
            this.surface=surface; this.canCopy=canCopy;
            this.sourceWindow = sourceWindow; this.rootWindow = rootWindow;
            this.bounds = bounds; this.visible = visible; this.buffer = buffer;
            this.rootX = rootX; this.rootY = rootY; this.width = width; this.height = height;
        }
        boolean sameCaptureSource(Snapshot other){
            return other!=null && source==other.source && work==other.work && outerSurface==other.outerSurface
                    && surface==other.surface && canCopy==other.canCopy && sourceWindow==other.sourceWindow
                    && rootWindow==other.rootWindow;
        }
        boolean samePixels(Snapshot other) {
            return sameCaptureSource(other)
                    && (profile==null?other.profile==null:profile.same(other.profile))
                    && rootX == other.rootX && rootY == other.rootY
                    && width == other.width && height == other.height && buffer.equals(other.buffer);
        }

        boolean samePoster(Snapshot other){
            return other!=null && work!=null && work==other.work && source==other.source
                    && sourceWindow==other.sourceWindow && rootWindow==other.rootWindow
                    && width==other.width && height==other.height;
        }

        boolean sameProfileBackground(Snapshot other){
            return other!=null && profile!=null && profile.person!=null && profile.sameBackground(other.profile)
                    && source==other.source && sourceWindow==other.sourceWindow && rootWindow==other.rootWindow
                    && width==other.width && height==other.height && buffer.equals(other.buffer);
        }

        boolean same(Snapshot other) {
            return samePixels(other) && bounds.equals(other.bounds) && visible.equals(other.visible);
        }
    }
}
