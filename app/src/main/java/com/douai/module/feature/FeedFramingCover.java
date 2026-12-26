package com.douai.module.feature;

import android.graphics.Bitmap;
import android.graphics.drawable.BitmapDrawable;
import android.graphics.drawable.Drawable;
import android.net.Uri;
import android.os.Handler;
import android.os.Looper;
import android.view.View;
import android.widget.ImageView;

import com.douai.module.diagnostics.DouAiLog;
import com.douai.module.scan.HostAdaptation;
import io.github.libxposed.api.XposedInterface;

import java.lang.ref.WeakReference;
import java.lang.reflect.Field;
import java.lang.reflect.Method;
import java.lang.reflect.Modifier;
import java.util.WeakHashMap;
import java.util.function.BooleanSupplier;
import java.util.function.Consumer;

/** Retains an independently verified native cover for a bounded renderer handoff. */
final class FeedFramingCover implements AutoCloseable {
    private static final int COVER_ID = 0x7f0a257b;
    private static final long MAX_HOLD_MS = 1_000;
    private final Handler main = new Handler(Looper.getMainLooper());
    private final BehaviorHookGroup hooks;
    private final Consumer<View> requestPredraw;
    private final Method hide, paramsWork;
    private final Field presenterCover, presenterWork, presenterParams, loaded, forceDismiss;
    private final Field requestCover, requestPresenter, hidePresenter;
    private final WeakHashMap<Object, Load> requests = new WeakHashMap<>();
    private final WeakHashMap<ImageView, Load> loads = new WeakHashMap<>();
    private PhotoAccess photoAccess;
    private Binding current;
    private boolean replaying;
    private volatile boolean closed;

    private FeedFramingCover(Class<?> presenter, Class<?> observer, Class<?> listener,
                            Consumer<View> requestPredraw, Consumer<String> log) throws ReflectiveOperationException {
        this.requestPredraw = requestPredraw;
        hooks = new BehaviorHookGroup("feed_framing_cover", log);
        presenterCover = HostTargets.field(presenter, "mCoverView");
        presenterWork = HostTargets.field(presenter, "mAweme");
        presenterParams = HostTargets.field(presenter, "videoItemParams");
        Class<?> params = presenterParams.getType();
        paramsWork = instanceMethod(params, "getAweme", presenterWork.getType());
        loaded = instanceField(params, "isVideoCoverLoaded", boolean.class);
        forceDismiss = instanceField(params, "forceDismissCover", boolean.class);
        requestCover = instanceField(listener, "a", WeakReference.class);
        requestPresenter = instanceField(listener, "d", WeakReference.class);
        hidePresenter = instanceField(observer, "a", presenter);
        hide = instanceMethod(observer, "onChanged", void.class, Object.class);
        if (!ImageView.class.isAssignableFrom(presenterCover.getType())) {
            throw new NoSuchFieldException("Feed cover view type changed");
        }
    }

    static FeedFramingCover install(XposedInterface api, ClassLoader loader, Consumer<View> requestPredraw,
                                    Consumer<String> log) throws ReflectiveOperationException {
        if (!HostAdaptation.is413Or417()) {
            throw new IllegalStateException("Feed cover handoff requires a verified host");
        }
        String presenterName = "com.ss.android.ugc.aweme.feed.quick.presenter.FeedCoverPresenter";
        Class<?> presenter = load(loader, presenterName);
        Class<?> observer = load(loader, presenterName + "$observeVM$5");
        Class<?> listener = load(loader, HostAdaptation.currentProfile() == HostAdaptation.PROFILE_417 ? "X.10wE" : "X.16CC");
        Class<?> rendererCover = load(loader, "com.ss.android.ugc.aweme.feed.widget.CoverImageView");
        Class<?> model = load(loader, "com.ss.android.ugc.aweme.kiwi.model.QModel");
        Class<?> imageRequest = load(loader, "com.bytedance.lighten.core.LightenImageRequestBuilder");
        Class<?> displayListener = load(loader, "com.bytedance.lighten.core.listener.ImageDisplayListener");
        Class<?> imageInfo = load(loader, "com.bytedance.lighten.core.ImageInfo");
        FeedFramingCover handoff = new FeedFramingCover(presenter, observer, listener, requestPredraw,
                log == null ? message -> { } : log);
        handoff.photoAccess = photoAccess(loader);
        Method bind = instanceMethod(presenter, "onBindSafe", void.class, model);
        Method unbind = instanceMethod(presenter, "mustUnbind", void.class);
        Method unbindSafe = instanceMethod(presenter, "unBindSafe", void.class);
        Method display = instanceMethod(imageRequest, "display", void.class, displayListener);
        Method complete = instanceMethod(listener, "onComplete", void.class, Uri.class, View.class,
                imageInfo, android.graphics.drawable.Animatable.class);
        Method failed = instanceMethod(listener, "onFailed", void.class, Uri.class, View.class, Throwable.class);
        if (handoff.presenterCover.getType() != rendererCover || !displayListener.isAssignableFrom(listener)) {
            throw new NoSuchMethodException("Feed cover listener type changed");
        }
        try {
            for (Method lifecycle : new Method[]{bind, unbind, unbindSafe}) {
                handoff.hooks.add(api, lifecycle, chain -> {
                    if (handoff.onMain()) handoff.invalidatePresenter(chain.getThisObject());
                    return chain.proceed();
                });
            }
            handoff.hooks.add(api, display, chain -> {
                Object callback = chain.getArg(0);
                if (callback != null && callback.getClass() == listener && handoff.onMain()) {
                    handoff.capture(callback);
                }
                return chain.proceed();
            });
            handoff.hooks.add(api, complete, chain -> {
                Object result = chain.proceed();
                if (handoff.onMain() && chain.getArg(2) != null) {
                    handoff.completed(chain.getThisObject(), chain.getArg(1));
                }
                return result;
            });
            handoff.hooks.add(api, failed, chain -> {
                if (handoff.onMain()) handoff.failed(chain.getThisObject());
                return chain.proceed();
            });
            handoff.hooks.add(api, handoff.hide, handoff::onNativeHide);
            return handoff;
        } catch (RuntimeException | LinkageError failure) {
            handoff.close();
            throw failure;
        }
    }

    @android.annotation.SuppressLint("ResourceType") // Exact selected card and cover resource IDs.
    void sync(View card, View render, Object params, Object work, Object dispatcher,
              boolean rendererTransformOwned, Alignment alignment, BooleanSupplier stillCurrent) {
        if (!onMain()) return;
        if (card == null || render == null || card.getId() != FeedVideoFraming.ordinaryCardId() || params == null
                || dispatcher == null || work == null || !safe(stillCurrent)) {
            release();
            alignment.restore();
            return;
        }
        if (current == null || !current.matches(card, render, params, work, dispatcher, alignment)) {
            release();
            Object value = HostTargets.invoke(work, "getAid");
            if (!(value instanceof String aid) || aid.isEmpty()) return;
            current = new Binding(card, render, params, work, dispatcher, aid, alignment);
        }
        Binding binding = current;
        binding.stillCurrent = stillCurrent;
        if ((binding.rendererReady || binding.holdFinished) && binding.observer == null) {
            return;
        }
        View cover = card.findViewById(COVER_ID);
        Load load = cover instanceof ImageView image ? loads.get(image) : null;
        if (!usable(card, render, params, work, load)) {
            finishHold(binding, true);
            return;
        }
        ImageView image = load.cover.get();
        load.use(alignment);
        if (!binding.geometry.matches(card, image, render, rendererTransformOwned)) {
            finishHold(binding, true);
            return;
        }
        if (binding.rendererReady && binding.observer != null && binding.handoff == null) {
            binding.handoff = () -> {
                if (current == binding) finishHold(binding, true);
            };
            card.postOnAnimation(binding.handoff);
        }
    }

    @android.annotation.SuppressLint("ResourceType") // Adjacent previews use the same checked native cover.
    boolean alignPreview(View card, View render, Object params, Object work,
                         boolean rendererTransformOwned, Alignment alignment) {
        if (!onMain() || card == null || render == null || card.getId() != FeedVideoFraming.ordinaryCardId()) return false;
        View cover = card.findViewById(COVER_ID);
        Load load = cover instanceof ImageView image ? loads.get(image) : null;
        if (!usable(card, render, params, work, load)) {
            alignment.restore();
            return false;
        }
        load.use(alignment);
        return alignment.matches(card, load.cover.get(), render, rendererTransformOwned);
    }

    void rendererReady(Object dispatcher, String aid) {
        if (!onMain()) return;
        Binding binding = current;
        if (binding == null || binding.dispatcher != dispatcher || !binding.aid.equals(aid)
                || !safe(binding.stillCurrent) || binding.rendererReady) return;
        binding.rendererReady = true;
        requestFrame(binding.card);
    }

    void release() {
        Binding previous = current;
        current = null;
        if (previous != null && previous.observer != null) finishHold(previous, true);
    }

    private Object onNativeHide(XposedInterface.Chain chain) throws Throwable {
        if (!onMain() || replaying) return chain.proceed();
        Binding binding = current;
        if (binding == null) return chain.proceed();
        Object observer = chain.getThisObject();
        Object presenter = read(hidePresenter, observer);
        Object cover = read(presenterCover, presenter);
        Load load = cover instanceof ImageView image ? loads.get(image) : null;
        if (load == null || load.presenter.get() != presenter || binding.params != load.params.get()
                || binding.work != load.work.get()) return chain.proceed();
        Object reason = chain.getArg(0);
        if (!playbackHide(reason) || binding.rendererReady || binding.holdFinished || !safe(binding.stillCurrent)
                || !usable(binding.card, binding.render, binding.params, binding.work, load)
                || !FeedCoverGeometry.matches(binding.card, load.cover.get(), binding.render)) {
            try { return chain.proceed(); }
            finally { finishHold(binding, false); }
        }
        if (binding.observer == null) {
            binding.observer = observer;
            binding.reason = reason;
            binding.heldLoad = load;
            binding.timeout = () -> finishHold(binding, true);
            main.postDelayed(binding.timeout, MAX_HOLD_MS);
            DouAiLog.event("hide_video_black_edges", "native_cover_handoff", "deferred",
                    "work_ref=" + DouAiLog.reference(binding.aid) + ";presentation=unverified");
        }
        return null;
    }

    private void capture(Object callback) {
        Object presenter = referent(read(requestPresenter, callback));
        Object cover = referent(read(requestCover, callback));
        if (!(cover instanceof ImageView image) || read(presenterCover, presenter) != image) return;
        Object params = read(presenterParams, presenter);
        Object work = read(presenterWork, presenter);
        if (params == null || work == null || itemWork(params) != work) return;
        invalidatePresenter(presenter);
        Load load = new Load(presenter, params, work, image);
        requests.put(callback, load);
        loads.put(image, load);
    }

    private void completed(Object callback, Object cover) {
        Load load = requests.remove(callback);
        if (load == null || load.cover.get() != cover || !stillBound(load)
                || !Boolean.TRUE.equals(read(loaded, load.params.get()))) return;
        load.completed = true;
        load.photo = new WeakReference<>(photo(load.cover.get()));
        requestFrame(load.cover.get());
    }

    @android.annotation.SuppressLint("ResourceType") // Exact original card and presenter-owned image.
    GlassPoster glassPoster(View card, View render, Object params, Object work) {
        if (closed || !onMain() || card == null || render == null || card.getId() != FeedVideoFraming.ordinaryCardId()
                || !(card.findViewById(COVER_ID) instanceof ImageView image)) return null;
        Load load = loads.get(image);
        if (load == null || !load.completed || load.params.get() != params || load.work.get() != work
                || !stillBound(load) || !Boolean.TRUE.equals(read(loaded, params))
                || !Boolean.FALSE.equals(read(forceDismiss, params)) || !image.isAttachedToWindow()
                || image.getWindowToken() == null || image.getWindowToken() != card.getWindowToken()
                || image.getWindowToken() != render.getWindowToken()) return null;
        BitmapDrawable original = load.photo.get();
        return original != null && original == photo(image) ? new GlassPoster(image, original) : null;
    }

    private BitmapDrawable photo(ImageView image) {
        if (image == null) return null;
        Drawable drawable = image.getDrawable();
        if (!(drawable instanceof BitmapDrawable) && photoAccess != null) {
            drawable = photoAccess.actualImage(HostTargets.invoke(image, "getHierarchy"));
        }
        if (drawable == null || drawable.getClass() != BitmapDrawable.class) return null;
        BitmapDrawable picture = (BitmapDrawable) drawable;
        Bitmap bitmap = picture.getBitmap();
        return bitmap != null && !bitmap.isRecycled() && bitmap.getWidth() > 1 && bitmap.getHeight() > 1 ? picture : null;
    }

    private static PhotoAccess photoAccess(ClassLoader loader) {
        try {
            Class<?> hierarchy = load(loader, "com.facebook.drawee.generic.GenericDraweeHierarchy");
            Class<?> forwarding = load(loader, "com.facebook.drawee.drawable.ForwardingDrawable");
            return new PhotoAccess(instanceField(hierarchy, "LJI", forwarding),
                    instanceMethod(forwarding, "getCurrent", Drawable.class));
        } catch (ReflectiveOperationException | RuntimeException | LinkageError unavailable) {
            return null;
        }
    }

    record GlassPoster(ImageView view, BitmapDrawable drawable) { }

    private record PhotoAccess(Field actualWrapper, Method currentDrawable) {
        Drawable actualImage(Object hierarchy) {
            Object layer = read(actualWrapper, hierarchy);
            try {
                for (int depth = 0; depth < 5 && currentDrawable.getDeclaringClass().isInstance(layer); depth++) {
                    Object next = currentDrawable.invoke(layer);
                    if (next == layer) return null;
                    layer = next;
                }
                return layer instanceof Drawable drawable ? drawable : null;
            } catch (ReflectiveOperationException | RuntimeException | LinkageError unavailable) {
                return null;
            }
        }
    }

    private void failed(Object callback) {
        Load load = requests.remove(callback);
        if (load != null && stillBound(load)) invalidatePresenter(load.presenter.get());
    }

    private void invalidatePresenter(Object presenter) {
        Object cover = read(presenterCover, presenter);
        if (!(cover instanceof ImageView image)) return;
        Load previous = loads.get(image);
        if (previous == null || previous.presenter.get() != presenter) return;
        loads.remove(image);
        previous.restore();
        Binding binding = current;
        if (binding != null && binding.params == previous.params.get() && binding.work == previous.work.get()) {
            current = null;
            finishHold(binding, false);
        }
    }

    private boolean usable(View card, View render, Object params, Object work, Load load) {
        if (load == null || !load.completed || load.params.get() != params
                || load.work.get() != work || !stillBound(load)
                || !Boolean.TRUE.equals(read(loaded, params))
                || !Boolean.FALSE.equals(read(forceDismiss, params))) return false;
        ImageView image = load.cover.get();
        return image != null && image.isShown() && image.getVisibility() == View.VISIBLE && image.getAlpha() > 0f
                && image.getWindowToken() != null && image.getWindowToken() == card.getWindowToken()
                && image.getWindowToken() == render.getWindowToken() && card.hasWindowFocus()
                && image.getAnimation() == null;
    }

    private boolean stillBound(Load load) {
        Object presenter = load.presenter.get();
        Object params = load.params.get();
        Object work = load.work.get();
        ImageView image = load.cover.get();
        return presenter != null && params != null && work != null && image != null && loads.get(image) == load
                && read(presenterCover, presenter) == image && read(presenterParams, presenter) == params
                && read(presenterWork, presenter) == work && itemWork(params) == work;
    }

    private void finishHold(Binding binding, boolean forward) {
        if (binding.timeout != null) main.removeCallbacks(binding.timeout);
        if (binding.handoff != null) binding.card.removeCallbacks(binding.handoff);
        Object observer = binding.observer;
        if (observer != null) binding.holdFinished = true;
        Object reason = binding.reason;
        Load held = binding.heldLoad;
        binding.timeout = binding.handoff = null;
        binding.observer = binding.reason = null;
        binding.heldLoad = null;
        if (!forward || observer == null || held == null || !stillBound(held)
                || read(hidePresenter, observer) != held.presenter.get()) {
            binding.geometry.restore();
            return;
        }
        try {
            replaying = true;
            hide.invoke(observer, reason);
        } catch (ReflectiveOperationException | RuntimeException | LinkageError failure) {
            DouAiLog.failure("hide_video_black_edges", "native_cover_handoff", failure);
        } finally {
            replaying = false;
            binding.geometry.restore();
        }
    }

    private Object itemWork(Object params) {
        try { return paramsWork.invoke(params); }
        catch (ReflectiveOperationException | RuntimeException | LinkageError ignored) { return null; }
    }

    private void requestFrame(View view) {
        try { requestPredraw.accept(view); }
        catch (RuntimeException | LinkageError ignored) { /* Native cover timers still release. */ }
    }

    private boolean onMain() {
        return !closed && Looper.myLooper() == main.getLooper();
    }

    private static boolean safe(BooleanSupplier predicate) {
        try { return predicate != null && predicate.getAsBoolean(); }
        catch (RuntimeException | LinkageError ignored) { return false; }
    }

    private static boolean playbackHide(Object reason) {
        return "HideCover when Playing".equals(reason) || "HideCover when PreRender".equals(reason)
                || "HideCover when Progress".equals(reason);
    }

    private static Object read(Field field, Object owner) {
        if (owner == null) return null;
        try { return field.get(owner); }
        catch (IllegalAccessException | RuntimeException | LinkageError ignored) { return null; }
    }

    private static Object referent(Object value) {
        return value instanceof WeakReference<?> reference ? reference.get() : null;
    }

    private static Class<?> load(ClassLoader loader, String name) throws ClassNotFoundException {
        return Class.forName(name, false, loader);
    }

    private static Method instanceMethod(Class<?> type, String name, Class<?> result,
                                         Class<?>... params) throws NoSuchMethodException {
        Method method = type.getDeclaredMethod(name, params);
        if (method.getReturnType() != result || Modifier.isStatic(method.getModifiers())) {
            throw new NoSuchMethodException(type.getName() + "." + name);
        }
        return method;
    }

    private static Field instanceField(Class<?> owner, String name, Class<?> type) throws NoSuchFieldException {
        Field field = HostTargets.field(owner, name);
        if (field.getType() != type || Modifier.isStatic(field.getModifiers())) {
            throw new NoSuchFieldException(owner.getName() + "." + name);
        }
        return field;
    }

    @Override public void close() {
        closed = true;
        hooks.close();
        Runnable cleanup = () -> {
            release();
            for (Load load : loads.values()) load.restore();
            loads.clear();
            requests.clear();
        };
        if (Looper.myLooper() == main.getLooper()) cleanup.run();
        else main.post(cleanup);
    }

    private static final class Load {
        final WeakReference<Object> presenter, params, work;
        final WeakReference<ImageView> cover;
        WeakReference<BitmapDrawable> photo = new WeakReference<>(null);
        WeakReference<Alignment> alignment = new WeakReference<>(null);
        boolean completed;

        Load(Object presenter, Object params, Object work, ImageView cover) {
            this.presenter = new WeakReference<>(presenter);
            this.params = new WeakReference<>(params);
            this.work = new WeakReference<>(work);
            this.cover = new WeakReference<>(cover);
        }

        void use(Alignment next) {
            Alignment previous = alignment.get();
            if (previous == next) return;
            if (previous != null) previous.restore();
            alignment = new WeakReference<>(next);
        }

        void restore() {
            Alignment previous = alignment.get();
            alignment.clear();
            if (previous != null) previous.restore();
        }
    }

    private static final class Binding {
        final View card, render;
        final Object params, work, dispatcher;
        final String aid;
        final Alignment geometry;
        BooleanSupplier stillCurrent;
        boolean rendererReady, holdFinished;
        Object observer, reason;
        Load heldLoad;
        Runnable timeout, handoff;

        Binding(View card, View render, Object params, Object work, Object dispatcher, String aid, Alignment alignment) {
            this.card = card;
            this.render = render;
            this.params = params;
            this.work = work;
            this.dispatcher = dispatcher;
            this.aid = aid;
            this.geometry = alignment;
        }

        boolean matches(View card, View render, Object params, Object work, Object dispatcher, Alignment alignment) {
            return this.card == card && this.render == render && this.params == params
                    && this.work == work && this.dispatcher == dispatcher && this.geometry == alignment;
        }
    }

    /** Copies only the module-owned uniform local transform of a verified sibling video plane. */
    static final class Alignment {
        private ImageView aligned;
        private float scale, x, y;

        boolean matches(View card, ImageView cover, View render, boolean rendererTransformOwned) {
            if (aligned != null && (aligned != cover || !owned())) restore();
            if (FeedCoverGeometry.matches(card, cover, render)) return true;
            restore();
            if (!rendererTransformOwned || cover.getParent() != render.getParent()
                    || cover.getLeft() != render.getLeft() || cover.getTop() != render.getTop()
                    || cover.getWidth() != render.getWidth() || cover.getHeight() != render.getHeight()
                    || !cover.getMatrix().isIdentity() || !sameImageAspect(cover, render)) return false;
            float next = render.getScaleX();
            float dx = render.getTranslationX() + (1f - next) * (render.getPivotX() - cover.getPivotX());
            float dy = render.getTranslationY() + (1f - next) * (render.getPivotY() - cover.getPivotY());
            if (!Float.isFinite(next) || next <= 0f || next != render.getScaleY()
                    || !Float.isFinite(dx) || !Float.isFinite(dy)) return false;
            aligned = cover;
            scale = next;
            x = dx;
            y = dy;
            cover.setScaleX(next);
            cover.setScaleY(next);
            cover.setTranslationX(dx);
            cover.setTranslationY(dy);
            if (FeedCoverGeometry.matches(card, cover, render)) return true;
            restore();
            return false;
        }

        private static boolean sameImageAspect(ImageView cover, View render) {
            Drawable image = cover.getDrawable();
            if (image == null || image.getIntrinsicWidth() <= 0 || image.getIntrinsicHeight() <= 0
                    || render.getWidth() <= 0 || render.getHeight() <= 0) return false;
            double dx = image.getIntrinsicWidth() * (double) render.getHeight();
            double dy = image.getIntrinsicHeight() * (double) render.getWidth();
            return Math.abs(dx - dy) <= Math.max(dx, dy) * .01d;
        }

        private boolean owned() {
            return aligned.getScaleX() == scale && aligned.getScaleY() == scale
                    && aligned.getTranslationX() == x && aligned.getTranslationY() == y;
        }

        void restore() {
            ImageView image = aligned;
            aligned = null;
            if (image == null) return;
            if (image.getScaleX() == scale) image.setScaleX(1f);
            if (image.getScaleY() == scale) image.setScaleY(1f);
            if (image.getTranslationX() == x) image.setTranslationX(0f);
            if (image.getTranslationY() == y) image.setTranslationY(0f);
        }
    }
}
