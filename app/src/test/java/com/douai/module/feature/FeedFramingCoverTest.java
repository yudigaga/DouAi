package com.douai.module.feature;

import android.app.Activity;
import android.content.Context;
import android.graphics.Bitmap;
import android.graphics.RectF;
import android.graphics.drawable.BitmapDrawable;
import android.view.SurfaceView;
import android.view.View;
import android.widget.FrameLayout;
import android.widget.ImageView;
import io.github.libxposed.api.XposedInterface;
import java.lang.ref.WeakReference;
import java.lang.reflect.Method;
import java.lang.reflect.Proxy;
import java.util.concurrent.TimeUnit;
import java.util.function.Consumer;
import org.junit.Test;
import org.junit.runner.RunWith;
import org.robolectric.Robolectric;
import org.robolectric.RobolectricTestRunner;
import org.robolectric.annotation.Config;
import org.robolectric.annotation.LooperMode;
import org.robolectric.shadows.ShadowLooper;
import static org.junit.Assert.*;

@RunWith(RobolectricTestRunner.class)
@Config(manifest = Config.NONE, sdk = 35)
@LooperMode(LooperMode.Mode.PAUSED)
public final class FeedFramingCoverTest {
    @Test public void hiddenPosterIsOnlyReturnedForTheCompletedBoundWorkAndPhoto() throws Exception {
        try (Fixture fixture = new Fixture()) {
            var params = fixture.presenter.videoItemParams;
            var work = fixture.presenter.mAweme;
            fixture.capture(fixture.listener);
            assertNull(fixture.handoff.glassPoster(fixture.card, fixture.renderer, params, work));
            fixture.complete(fixture.listener);
            fixture.cover.setVisibility(View.GONE);

            var poster = fixture.handoff.glassPoster(fixture.card, fixture.renderer, params, work);
            assertNotNull(poster);
            assertSame(fixture.cover, poster.view());
            assertSame(fixture.cover.getDrawable(), poster.drawable());
            assertNull(fixture.handoff.glassPoster(fixture.card, fixture.renderer, params, new Work("other")));

            fixture.cover.setImageDrawable(new android.graphics.drawable.ColorDrawable(android.graphics.Color.RED));
            assertNull(fixture.handoff.glassPoster(fixture.card, fixture.renderer, params, work));
        }
    }

    @Test public void sameWorkPreviewKeepsItsAlignmentThroughSelectionAndMatchingRendererHandoff() throws Exception {
        try (Fixture fixture = new Fixture()) {
            fixture.capture(fixture.listener);
            fixture.complete(fixture.listener);
            fixture.scaleRenderer();
            assertTrue(fixture.handoff.alignPreview(fixture.card, fixture.renderer, fixture.presenter.videoItemParams,
                    fixture.presenter.mAweme, true, fixture.alignment));
            assertEquals(1.2f, fixture.cover.getScaleX(), 0f);
            fixture.sync();
            fixture.nativeHide();
            assertEquals(0, fixture.observer.calls);

            fixture.handoff.rendererReady(fixture.dispatcher, "stale");
            fixture.sync();
            ShadowLooper.idleMainLooper(32, TimeUnit.MILLISECONDS);
            assertEquals(0, fixture.observer.calls);
            assertEquals(1.2f, fixture.cover.getScaleX(), 0f);

            fixture.handoff.rendererReady(fixture.dispatcher, "selected");
            fixture.sync();
            assertEquals(0, fixture.observer.calls);
            ShadowLooper.idleMainLooper(32, TimeUnit.MILLISECONDS);
            assertEquals(1, fixture.observer.calls);
            assertEquals(1f, fixture.cover.getScaleX(), 0f);
        }
    }

    @Test public void rendererReadyBeforeNativeHideDoesNotRevertTheVisibleCover() throws Exception {
        try (Fixture fixture = new Fixture()) {
            fixture.capture(fixture.listener);
            fixture.complete(fixture.listener);
            fixture.scaleRenderer();
            fixture.sync();
            assertEquals(1.2f, fixture.cover.getScaleX(), 0f);

            fixture.handoff.rendererReady(fixture.dispatcher, "selected");
            fixture.sync();
            assertEquals(View.VISIBLE, fixture.cover.getVisibility());
            assertEquals(1.2f, fixture.cover.getScaleX(), 0f);

            fixture.nativeHide();
            assertEquals(1, fixture.observer.calls);
            assertEquals(View.GONE, fixture.cover.getVisibility());
            assertEquals(1f, fixture.cover.getScaleX(), 0f);
        }
    }

    @Test public void aBoundCoverIsReleasedWhenTheRendererDoesNotReportInTime() throws Exception {
        try (Fixture fixture = new Fixture()) {
            fixture.capture(fixture.listener);
            fixture.complete(fixture.listener);
            fixture.sync();
            fixture.nativeHide();
            ShadowLooper.idleMainLooper(999, TimeUnit.MILLISECONDS);
            assertEquals(0, fixture.observer.calls);
            ShadowLooper.idleMainLooper(2, TimeUnit.MILLISECONDS);
            assertEquals(1, fixture.observer.calls);
        }
    }

    @Test public void aLateCompletionCannotAuthorizeTheReboundCover() throws Exception {
        try (Fixture fixture = new Fixture()) {
            fixture.capture(fixture.listener);
            fixture.presenter.videoItemParams = new Params(new Work("other"));
            fixture.presenter.mAweme = fixture.presenter.videoItemParams.work;
            fixture.capture(new Listener(fixture.presenter));
            fixture.complete(fixture.listener);
            fixture.sync();
            fixture.nativeHide();
            assertEquals(1, fixture.observer.calls);
        }
    }

    @Test public void unknownImageAspectCannotReceiveTheCopiedRendererTransform() throws Exception {
        try (Fixture fixture = new Fixture()) {
            fixture.capture(fixture.listener);
            fixture.cover.setImageDrawable(new BitmapDrawable(fixture.activity.getResources(),
                    Bitmap.createBitmap(100, 100, Bitmap.Config.ARGB_8888)));
            fixture.complete(fixture.listener);
            fixture.scaleRenderer();
            assertFalse(fixture.handoff.alignPreview(fixture.card, fixture.renderer, fixture.presenter.videoItemParams,
                    fixture.presenter.mAweme, true, fixture.alignment));
            assertEquals(1f, fixture.cover.getScaleX(), 0f);
        }
    }

    private static final class Fixture implements AutoCloseable {
        final Activity activity = Robolectric.buildActivity(Activity.class).setup().get();
        final FrameLayout card = new FrameLayout(activity) {
            @Override public boolean hasWindowFocus() { return true; }
        };
        final SurfaceView renderer = new SurfaceView(activity);
        final Cover cover = new Cover(activity);
        final Presenter presenter = new Presenter(cover);
        final Observer observer = new Observer(presenter);
        final Listener listener = new Listener(presenter);
        final Object dispatcher = new Object();
        final FeedFramingCover.Alignment alignment = new FeedFramingCover.Alignment();
        final FeedFramingCover handoff;

        Fixture() throws Exception {
            card.setId(0x7f0ad2c7);
            cover.setId(0x7f0a257b);
            card.addView(renderer, new FrameLayout.LayoutParams(180, 400));
            card.addView(cover, new FrameLayout.LayoutParams(180, 400));
            cover.setImageDrawable(new BitmapDrawable(activity.getResources(),
                    Bitmap.createBitmap(180, 400, Bitmap.Config.ARGB_8888)));
            activity.setContentView(card);
            card.layout(0, 0, 240, 500);
            renderer.layout(30, 50, 210, 450);
            cover.layout(30, 50, 210, 450);
            var constructor = FeedFramingCover.class.getDeclaredConstructor(Class.class, Class.class, Class.class,
                    Consumer.class, Consumer.class);
            constructor.setAccessible(true);
            handoff = constructor.newInstance(Presenter.class, Observer.class, Listener.class,
                    (Consumer<View>) view -> { }, (Consumer<String>) log -> { });
        }

        void capture(Listener value) throws Exception {
            invoke("capture", new Class<?>[]{Object.class}, value);
        }

        void complete(Listener value) throws Exception {
            presenter.videoItemParams.isVideoCoverLoaded = true;
            invoke("completed", new Class<?>[]{Object.class, Object.class}, value, cover);
        }

        void sync() {
            handoff.sync(card, renderer, presenter.videoItemParams, presenter.mAweme, dispatcher,
                    true, alignment, () -> true);
        }

        void scaleRenderer() {
            renderer.setScaleX(1.2f);
            renderer.setScaleY(1.2f);
        }

        void nativeHide() throws Exception {
            String reason = "HideCover when Playing";
            var chain = (XposedInterface.Chain) Proxy.newProxyInstance(XposedInterface.Chain.class.getClassLoader(),
                    new Class<?>[]{XposedInterface.Chain.class}, (proxy, method, args) -> switch (method.getName()) {
                        case "getThisObject" -> observer;
                        case "getArg" -> reason;
                        case "proceed" -> {
                            observer.onChanged(reason);
                            yield null;
                        }
                        default -> throw new AssertionError(method.getName());
                    });
            invoke("onNativeHide", new Class<?>[]{XposedInterface.Chain.class}, chain);
        }

        private void invoke(String name, Class<?>[] parameterTypes, Object... arguments) throws Exception {
            Method method = FeedFramingCover.class.getDeclaredMethod(name, parameterTypes);
            method.setAccessible(true);
            method.invoke(handoff, arguments);
        }

        @Override public void close() {
            handoff.close();
            activity.finish();
        }
    }

    public static final class Work {
        private final String id;
        Work(String id) { this.id = id; }
        public String getAid() { return id; }
    }

    public static final class Params {
        final Work work;
        public boolean isVideoCoverLoaded, forceDismissCover;
        Params(Work work) { this.work = work; }
        public Work getAweme() { return work; }
    }

    public static final class Presenter {
        public final Cover mCoverView;
        public Work mAweme = new Work("selected");
        public Params videoItemParams = new Params(mAweme);
        Presenter(Cover cover) { mCoverView = cover; }
    }

    public static final class Observer {
        public final Presenter a;
        int calls;
        Observer(Presenter presenter) { a = presenter; }
        public void onChanged(Object reason) {
            calls++;
            a.mCoverView.setVisibility(View.GONE);
        }
    }

    public static final class Listener {
        public final WeakReference<Cover> a;
        public final WeakReference<Presenter> d;
        Listener(Presenter presenter) {
            a = new WeakReference<>(presenter.mCoverView);
            d = new WeakReference<>(presenter);
        }
    }

    public static final class Cover extends ImageView {
        Cover(Context context) { super(context); }
        public Hierarchy getHierarchy() { return new Hierarchy(); }
    }

    public static final class Hierarchy {
        public void getActualImageBounds(RectF bounds) { bounds.set(0, 0, 180, 400); }
    }
}
