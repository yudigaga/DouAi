package com.douai.module.feature;

import android.app.Activity;
import android.view.MotionEvent;
import android.view.View;
import android.widget.FrameLayout;

import com.douai.module.analytics.LocalAnalytics;
import com.douai.module.scan.HostCandidate;
import com.douai.module.scan.HostAdaptation;
import com.douai.module.scan.HostScanReport;
import com.douai.module.scan.RuleScanResult;

import org.junit.Test;
import org.junit.runner.RunWith;
import org.robolectric.Robolectric;
import org.robolectric.RobolectricTestRunner;
import org.robolectric.annotation.Config;
import org.robolectric.annotation.LooperMode;
import org.robolectric.shadows.ShadowLooper;

import java.lang.reflect.InvocationTargetException;
import java.lang.reflect.Field;
import java.lang.reflect.Method;
import java.lang.reflect.Proxy;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.Collections;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.time.Duration;

import io.github.libxposed.api.XposedInterface;

import static org.junit.Assert.*;

@RunWith(RobolectricTestRunner.class)
@Config(manifest = Config.NONE, sdk = 35)
@LooperMode(LooperMode.Mode.PAUSED)
public final class LocalAnalyticsHookTest {
    @org.junit.Before public void selectOriginalProfile() {
        HostAdaptation.setCurrentProfile(HostAdaptation.PROFILE_408);
    }
    @org.junit.After public void resetOriginalProfile() { HostAdaptation.setCurrentProfile(null); }
    public static class Holder {
        public FrameLayout w;
        public Params A2 = new Params();
        public String aid = "one";
        public Object work;
        public Object getAweme() { return work == null ? Map.of("aid", aid, "duration", 1000) : work; }
        public void pageSelected() { }
        public void selected(int index) { }
        public void bind() { }
    }
    public static final class ModernHolder extends Holder {
        public Object A2 = new Object();
        public Params B2 = new Params();
        @Override public Object getAweme() { return super.getAweme(); }
        @Override public void pageSelected() { }
        @Override public void selected(int index) { }
    }

    @Test public void modernHolderUsesB2ToRejectStaleSelectionAndEndStaleVisits() throws Throwable {
        HostAdaptation.setCurrentProfile(HostAdaptation.PROFILE_410);
        try (Fixture f = new Fixture(true)) {
            ModernHolder holder = (ModernHolder) f.holder;
            holder.B2.mFeedContext.current = new Holder();
            f.select();
            assertEquals(0, f.count());
            holder.B2.mFeedContext.current = holder;
            f.select();
            assertEquals(1, f.count());
            holder.B2.mFeedContext.current = new Holder();
            ShadowLooper.getShadowMainLooper().idleFor(Duration.ofMillis(750));
            assertNull(activeVisit(f.hook));
        }
    }
    public static final class Params { public Panel mFeedContext = new Panel(); }
    public static final class Panel {
        public Holder current;
        public Pager f;
        String eventType = "homepage_hot";
        public String getEventType() { return eventType; }
        public Object getCurrentViewHolderP() { return current; }
    }

    public static final class Video {
        final String aid;
        boolean ad, live, image, nearbyAd;
        int isLivePhoto;
        Object author = Map.of("nickname", "测试作者");
        Video(int id) { aid = Integer.toString(id); }
        public String getAid() { return aid; }
        public int getAwemeType() { return image ? 68 : 0; }
        public boolean getAd() { return ad; }
        public boolean isAdNearbyCard() { return nearbyAd; }
        public boolean isLive() { return live; }
        public boolean isImage() { return image; }
        public String getDesc() { return "视频 " + aid; }
        public Object getAuthor() { return author; }
    }

    private static final class Account implements AutoCloseable {
        String uid = "42";
        private final Field active = HostTargets.field(NativeFollowLists.class, "active");
        private final Object previous = active.get(null);
        private final NativeFollowLists service = new NativeFollowLists(
                () -> new NativeFollowLists.Account(uid, "sec"), (kind, query) -> { throw new IllegalStateException(); }, null);
        Account() throws Exception { active.set(null, service); }
        @Override public void close() throws Exception {
            service.close();
            active.set(null, previous);
        }
    }
    public static final class Pager extends FrameLayout {
        int index;
        boolean accept = true;
        Pager(Activity owner) { super(owner); }
        public int getCurrentItem() { return index; }
        @Override public boolean dispatchTouchEvent(MotionEvent event) { return accept; }
    }
    public static final class ImageHolder {
        public FrameLayout f;
        public Object getAweme() { return Map.of("aid", "photo", "is_live_photo", 1); }
        public void pageSelected() { }
    }
    private static final class FeedRoot extends FrameLayout {
        // Robolectric 4.14 does not dispatch a visible window on API 35; model that window signal
        // explicitly while retaining the actual attached, laid-out view tree and visibility checks.
        int windowVisibility = View.VISIBLE;
        boolean focused = true;
        FeedRoot(Activity activity) { super(activity); }
        @Override public int getWindowVisibility() { return windowVisibility; }
        @Override public boolean hasWindowFocus() { return focused; }
    }

    @Test public void installsSelectionAndPagerHooksAndDeduplicatesBothVideoCallbacks() throws Throwable {
        try (Fixture f = new Fixture()) {
            assertEquals(4, f.harness.interceptors.size());
            assertFalse(f.harness.interceptors.containsKey(Holder.class.getMethod("bind")));
            f.select();
            f.harness.invoke(Holder.class.getMethod("selected", int.class), f.holder, 1);
            assertEquals(1, f.count());
            f.holder.aid = "two"; f.select(); assertEquals(2, f.count());
            f.holder.aid = "one"; f.select(); assertEquals(3, f.count());
        }
    }

    @Test public void recentFeedKeepsTwentyDistinctVisibleVideosWithAnalyticsOff() throws Throwable {
        HostAdaptation.setCurrentProfile(HostAdaptation.PROFILE_410);
        try (Account account = new Account(); Fixture f = new Fixture(true)) {
            f.store.setEnabled(false);
            RecentFeed recent = f.hook.recentFeed;
            f.holder.work = new Video(99);
            f.select();
            assertEquals(-1, recent.session());
            recent.setEnabled(true);
            long token = recent.session();
            assertTrue(token >= 0);
            for (int i = 1; i <= 21; i++) {
                f.holder.work = new Video(i);
                f.select();
                ShadowLooper.idleMainLooper();
            }
            List<RecentFeed.Entry> rows = recent.snapshot(token);
            assertEquals(20, rows.size());
            assertEquals("视频 21", rows.get(0).description);
            assertEquals("测试作者", rows.get(0).author);
            assertEquals("2", rows.get(19).aid);
            assertEquals("20", recent.previousId(token, "21"));
            assertNull(recent.previousId(token, "20"));
            f.harness.invoke(f.holder.getClass().getMethod("selected", int.class), f.holder, 1);
            ShadowLooper.idleMainLooper();
            assertSame(rows.get(0), recent.snapshot(token).get(0));
            f.holder.work = new Video(18);
            f.select();
            assertEquals(0, f.count());
            assertEquals(20, recent.snapshot(token).size());
            assertEquals("21", recent.previousId(token, "18"));
            recent.remove(token, "21");
            assertEquals("20", recent.previousId(token, "18"));
            recent.clear();
            assertTrue(recent.snapshot(recent.session()).isEmpty());
        }
    }

    @Test public void recentFeedSkipsNearbyAdsFakeAuthorsAndLivePhotosWithVideoType() throws Throwable {
        HostAdaptation.setCurrentProfile(HostAdaptation.PROFILE_413);
        try (Account account = new Account(); Fixture f = new Fixture()) {
            RecentFeed recent = f.hook.recentFeed;
            recent.setEnabled(true);
            Video work = new Video(1);
            f.holder.work = work;
            work.nearbyAd = true;
            f.select(); ShadowLooper.idleMainLooper();
            work.nearbyAd = false;
            work.isLivePhoto = 1;
            f.select(); ShadowLooper.idleMainLooper();
            work.isLivePhoto = 0;
            work.author = new Object() { public final boolean isAdFake = true; };
            f.select(); ShadowLooper.idleMainLooper();
            assertTrue(recent.snapshot(recent.session()).isEmpty());
            assertEquals(1, f.count());
        }
    }

    @Test public void recentFeedRejectsNeighboursOtherPagesAndStaleSessions() throws Throwable {
        HostAdaptation.setCurrentProfile(HostAdaptation.PROFILE_410);
        try (Account account = new Account(); Fixture f = new Fixture(true)) {
            f.store.setEnabled(false);
            RecentFeed recent = f.hook.recentFeed;
            recent.setEnabled(true);
            Panel panel = ((ModernHolder) f.holder).B2.mFeedContext;
            Video work = new Video(1);
            f.holder.work = work;
            panel.eventType = "homepage_follow";
            f.select(); ShadowLooper.idleMainLooper();
            panel.eventType = "homepage_hot";
            panel.current = new Holder();
            f.select(); ShadowLooper.idleMainLooper();
            panel.current = f.holder;
            f.root.focused = false;
            f.select(); ShadowLooper.idleMainLooper();
            f.root.focused = true;
            work.ad = true;
            f.select(); ShadowLooper.idleMainLooper();
            work.ad = false; work.live = true;
            f.select(); ShadowLooper.idleMainLooper();
            work.live = false; work.image = true;
            f.select(); ShadowLooper.idleMainLooper();
            work.image = false;
            f.select(); f.holder.work = new Video(2);
            ShadowLooper.idleMainLooper();
            assertTrue(recent.snapshot(recent.session()).isEmpty());

            f.select(); ShadowLooper.idleMainLooper();
            long first = recent.session();
            assertEquals(1, recent.snapshot(first).size());
            f.holder.work = new Video(3);
            f.select(); account.uid = "43";
            ShadowLooper.idleMainLooper();
            assertTrue(recent.snapshot(recent.session()).isEmpty());
            account.uid = "42";
            assertNotEquals(first, recent.session());
            f.select(); recent.clear();
            ShadowLooper.idleMainLooper();
            assertTrue(recent.snapshot(recent.session()).isEmpty());
            f.select(); recent.setEnabled(false); recent.setEnabled(true);
            assertEquals(0, f.count());
            assertTrue(recent.snapshot(recent.session()).isEmpty());
        }
    }

    @Test public void samePagerGesturePairsOnceInEitherDirectionAfterAutomaticAdvance() throws Throwable {
        try (Fixture f = new Fixture()) {
            f.select(); f.count();
            Panel panel = f.holder.A2.mFeedContext;
            LocalAnalytics.markAutomaticAdvance(panel, panel.f, 1);
            f.page(1, "automatic");
            f.swipe(800, 200);
            f.page(2, "next");
            f.select(); f.count();
            f.swipe(150, 700);
            f.page(1, "automatic");
            f.page(2, "jump");
            f.focus(false); f.focus(true); f.count();
            var behavior = f.store.snapshot(7).portrait.evidence.behavior;
            assertEquals(2, behavior.manual);
            assertEquals(1, behavior.automatic);
            assertEquals(1, behavior.system);
            assertEquals(2, behavior.unknown);
            assertEquals(5, f.count());
        }
    }

    @Test public void staleUnmatchedCancelledAndInterruptedGesturesDoNotMarkSelections() throws Throwable {
        try (Fixture f = new Fixture()) {
            f.select(); f.count();
            f.swipe(800, 200);
            f.page(2, "jump");
            f.swipe(800, 200);
            ShadowLooper.getShadowMainLooper().idleFor(Duration.ofMillis(1501));
            f.page(3, "expired");
            f.touch(MotionEvent.ACTION_DOWN, 800);
            f.touch(MotionEvent.ACTION_CANCEL, 200);
            f.page(4, "cancel");
            f.swipe(800, 200);
            f.holder.A2.mFeedContext.f = new Pager(f.activity);
            f.page(5, "other-pager");
            f.swipe(800, 200);
            Panel replacement = new Panel();
            replacement.f = f.holder.A2.mFeedContext.f;
            replacement.current = f.holder;
            f.holder.A2.mFeedContext = replacement;
            f.page(6, "other-panel");
            f.swipe(600, 600);
            f.page(7, "tap");
            f.swipe(600, 800);
            f.page(8, "wrong-way");
            replacement.f.accept = false;
            f.swipe(800, 200);
            f.page(9, "rejected");
            replacement.f.accept = true;
            f.swipe(800, 200);
            f.focus(false); f.focus(true); f.count();
            f.page(10, "after-resume");
            var behavior = f.store.snapshot(7).portrait.evidence.behavior;
            assertEquals(0, behavior.manual);
            assertEquals(1, behavior.system);
            assertEquals(10, behavior.unknown);
        }
    }

    @Test public void duplicateSelectionDoesNotReparseMetadataButRecycledIdentityDoes() throws Throwable {
        try (Fixture f = new Fixture()) {
            CountingWork work = new CountingWork();
            f.holder.work = work;
            f.select(); assertEquals(1, f.count());
            assertEquals(1, work.authorReads);
            for (int i = 0; i < 100; i++) {
                f.harness.invoke(Holder.class.getMethod("selected", int.class), f.holder, i);
            }
            assertEquals(1, f.count());
            assertEquals("metadata is decoded once for one uninterrupted visit", 1, work.authorReads);
            work.aid = "next";
            f.select(); assertEquals(2, f.count());
            assertEquals(2, work.authorReads);
        }
    }

    public static final class CountingWork {
        String aid = "counted";
        int authorReads;
        public String getAid() { return aid; }
        public long getDuration() { return 1000; }
        public Object getAuthor() { authorReads++; return Map.of("uid", "author"); }
    }

    @Test public void collectsLivePhotoThroughImageSelection() throws Throwable {
        try (Fixture f = new Fixture()) {
            ImageHolder image = new ImageHolder(); image.f = f.root;
            f.harness.invoke(ImageHolder.class.getMethod("pageSelected"), image);
            assertEquals(1, f.count());
            assertEquals("实况图集", f.store.snapshot(0).types.get(0).label);
        }
    }

    @Test public void rejectsHiddenDetachedAndBackgroundRoots() throws Throwable {
        try (Fixture f = new Fixture()) {
            f.root.setVisibility(View.GONE); f.select(); assertEquals(0, f.count());
            f.root.setVisibility(View.VISIBLE);
            f.root.windowVisibility = View.GONE; f.select(); assertEquals(0, f.count());
            f.root.windowVisibility = View.VISIBLE;
            f.hook.onActivityPaused(f.activity); f.select(); assertEquals(0, f.count());
            f.hook.onActivityResumed(f.activity);
            f.activity.setContentView(new FrameLayout(f.activity)); f.select(); assertEquals(0, f.count());
        }
    }

    @Test public void rejectsStaleNeighborAndRecycledHolder() throws Throwable {
        try (Fixture f = new Fixture()) {
            f.holder.A2.mFeedContext.current = new Holder(); f.select(); assertEquals(0, f.count());
            f.holder.A2.mFeedContext.current = f.holder;
            f.select();
            f.holder.aid = "recycled-before-main-callback";
            assertEquals(0, f.count());
            f.select(); assertEquals(1, f.count());
        }
    }

    @Test public void pauseInvalidatesQueuedSelectionEvenAfterResume() throws Throwable {
        try (Fixture f = new Fixture()) {
            f.select();
            f.hook.onActivityPaused(f.activity);
            f.hook.onActivityResumed(f.activity);
            assertEquals(0, f.count());
        }
    }

    @Test public void disabledCollectionAndClearInvalidateQueuedSelections() throws Throwable {
        try (Fixture f = new Fixture()) {
            f.store.setEnabled(false); f.select(); f.store.setEnabled(true); assertEquals(0, f.count());
            f.select(); f.store.setEnabled(false); f.store.setEnabled(true); assertEquals(0, f.count());
            f.select(); f.store.clear(); assertEquals(0, f.count());
            f.select(); assertEquals(1, f.count());
        }
    }

    @Test public void closeRevokesHooksAndQueuedSelection() throws Throwable {
        try (Fixture f = new Fixture()) {
            f.select(); f.hook.close();
            assertEquals(0, f.count());
            assertTrue(f.harness.interceptors.isEmpty());
        }
    }

    @Test public void focusLossEndsVisitAndCoveredWindowCannotStartOne() throws Throwable {
        try (Fixture f = new Fixture()) {
            f.select(); assertEquals(1, f.count());
            Object visit = activeVisit(f.hook);
            ShadowLooper.getShadowMainLooper().idleFor(Duration.ofMillis(750));
            assertEquals(750, visibleMillis(visit));
            f.root.focused = false;
            ShadowLooper.getShadowMainLooper().idleFor(Duration.ofMillis(750));
            assertNull(activeVisit(f.hook));
            assertEquals(750, visibleMillis(visit));
            f.holder.aid = "covered";
            f.select(); assertEquals(1, f.count());
        }
    }

    @Test public void repeatedSelectionDoesNotRestartVisibleVisit() throws Throwable {
        try (Fixture f = new Fixture()) {
            f.select(); assertEquals(1, f.count());
            Object first = activeVisit(f.hook);
            ShadowLooper.getShadowMainLooper().idleFor(Duration.ofMillis(750));
            f.select(); f.count();
            assertSame(first, activeVisit(f.hook));
            ShadowLooper.getShadowMainLooper().idleFor(Duration.ofMillis(750));
            assertEquals(1500, visibleMillis(first));
        }
    }

    @Test public void focusRegainStartsNewSegmentWithoutRepeatingWorkCount() throws Throwable {
        try (Fixture f = new Fixture()) {
            f.select(); assertEquals(1, f.count());
            Object first = activeVisit(f.hook);
            ShadowLooper.getShadowMainLooper().idleFor(Duration.ofMillis(750));
            f.focus(false);
            assertNull(activeVisit(f.hook));
            ShadowLooper.getShadowMainLooper().idleFor(Duration.ofSeconds(10));
            assertNull(activeVisit(f.hook));
            f.focus(true);
            assertEquals(1, f.count());
            Object second = activeVisit(f.hook);
            assertNotNull(second);
            assertNotSame(first, second);
            assertEquals(0, visibleMillis(second));
            ShadowLooper.getShadowMainLooper().idleFor(Duration.ofMillis(750));
            assertEquals(750, visibleMillis(first));
            assertEquals(750, visibleMillis(second));
            assertEquals(2, f.store.snapshot(0).portrait.capturedVisits);
        }
    }

    @Test public void foregroundResumeDoesNotCreditBackgroundOrRequireAnotherSelection() throws Throwable {
        try (Fixture f = new Fixture()) {
            f.select(); f.count();
            Object first = activeVisit(f.hook);
            ShadowLooper.getShadowMainLooper().idleFor(Duration.ofMillis(750));
            f.hook.onActivityPaused(f.activity);
            ShadowLooper.getShadowMainLooper().idleFor(Duration.ofSeconds(30));
            assertNull(activeVisit(f.hook));
            assertEquals(750, visibleMillis(first));
            f.hook.onActivityResumed(f.activity);
            assertEquals(1, f.count());
            Object resumed = activeVisit(f.hook);
            assertNotNull(resumed);
            assertEquals(0, visibleMillis(resumed));
            ShadowLooper.getShadowMainLooper().idleFor(Duration.ofMillis(750));
            assertEquals(750, visibleMillis(resumed));
            assertEquals(2, f.store.snapshot(0).portrait.capturedVisits);
        }
    }

    @Test public void recycledOrClearedCandidateCannotResumeAndCloseRemovesListeners() throws Throwable {
        try (Fixture f = new Fixture()) {
            f.select(); f.count();
            f.focus(false);
            f.holder.aid = "recycled";
            f.focus(true);
            assertEquals(1, f.count());
            assertNull(activeVisit(f.hook));
            f.select(); f.count();
            f.focus(false);
            f.store.clear();
            f.focus(true);
            assertEquals(0, f.count());
            assertNull(activeVisit(f.hook));
            f.select(); f.count();
            f.hook.close();
            f.focus(false); f.focus(true);
            f.count();
            assertNull(activeVisit(f.hook));
        }
    }

    @Test public void backgroundStaleCardAndRecordingGenerationCloseVisits() throws Throwable {
        try (Fixture f = new Fixture()) {
            f.select(); f.count();
            f.hook.onActivityPaused(f.activity);
            assertNull(activeVisit(f.hook));
            f.hook.onActivityResumed(f.activity);
            f.holder.aid = "second"; f.select(); f.count();
            f.holder.A2.mFeedContext.current = new Holder();
            ShadowLooper.getShadowMainLooper().idleFor(Duration.ofMillis(750));
            assertNull(activeVisit(f.hook));
            f.holder.A2.mFeedContext.current = f.holder;
            f.holder.aid = "third"; f.select(); f.count();
            f.store.clear();
            ShadowLooper.getShadowMainLooper().idleFor(Duration.ofMillis(750));
            assertNull(activeVisit(f.hook));
            assertEquals(0, f.count());
        }
    }

    @Test public void sleepingOrStalledIntervalsAreNeverCreditedAsVisibleTime() {
        assertEquals(750, LocalAnalyticsHook.observedInterval(1000, 1750));
        assertEquals(1500, LocalAnalyticsHook.observedInterval(1000, 2500));
        assertEquals(0, LocalAnalyticsHook.observedInterval(1000, 2501));
        assertEquals(0, LocalAnalyticsHook.observedInterval(1000, 3_601_000));
        assertEquals(0, LocalAnalyticsHook.observedInterval(1000, 999));
    }

    private static Object activeVisit(LocalAnalyticsHook hook) throws Exception {
        Field field = LocalAnalyticsHook.class.getDeclaredField("currentVisit");
        field.setAccessible(true);
        return field.get(hook);
    }

    private static long visibleMillis(Object visit) throws Exception {
        assertNotNull(visit);
        Field field = visit.getClass().getDeclaredField("visibleMillis");
        field.setAccessible(true);
        return field.getLong(visit);
    }

    private static final class Fixture implements AutoCloseable {
        final Activity activity = Robolectric.buildActivity(Activity.class).setup().visible().get();
        final FeedRoot root = new FeedRoot(activity);
        final Holder holder;
        final Harness harness = new Harness();
        final LocalAnalytics store = LocalAnalytics.get(activity);
        final LocalAnalyticsHook hook;

        Fixture() throws Exception {
            this(false);
        }
        Fixture(boolean modern) throws Exception {
            holder = modern ? new ModernHolder() : new Holder();
            store.clear(); store.setEnabled(true);
            activity.setContentView(root);
            View decor = activity.getWindow().getDecorView();
            decor.measure(View.MeasureSpec.makeMeasureSpec(500, View.MeasureSpec.EXACTLY),
                    View.MeasureSpec.makeMeasureSpec(1000, View.MeasureSpec.EXACTLY));
            decor.layout(0, 0, 500, 1000);
            holder.w = root; holder.A2.mFeedContext.current = holder;
            holder.A2.mFeedContext.f = new Pager(activity);
            if (modern) ((ModernHolder) holder).B2.mFeedContext.current = holder;
            hook = LocalAnalyticsHook.install(harness.framework, report(holder.getClass()), getClass().getClassLoader(),
                    activity, ignored -> { });
            hook.onActivityResumed(activity);
            assertTrue("fixture root attached", root.isAttachedToWindow());
            assertTrue("fixture root shown", root.isShown());
            assertEquals("fixture window visible", View.VISIBLE, root.getWindowVisibility());
            assertTrue("fixture root has screen area: " + root.getWidth() + "x" + root.getHeight(),
                    LocalAnalyticsHook.visible(root, activity));
        }
        void select() throws Throwable { harness.invoke(holder.getClass().getMethod("pageSelected"), holder); }
        void touch(int action, int y) throws Throwable {
            MotionEvent event = MotionEvent.obtain(0, 0, action, 50, y, 0);
            try {
                harness.invoke(Pager.class.getMethod("dispatchTouchEvent", MotionEvent.class), holder.A2.mFeedContext.f, event);
            } finally { event.recycle(); }
        }
        void swipe(int down, int up) throws Throwable {
            touch(MotionEvent.ACTION_DOWN, down);
            touch(MotionEvent.ACTION_UP, up);
        }
        void page(int index, String id) throws Throwable {
            holder.A2.mFeedContext.f.index = index;
            holder.aid = id;
            select(); count();
        }
        void focus(boolean focused) throws Exception {
            root.focused = focused;
            Method dispatch = android.view.ViewTreeObserver.class.getDeclaredMethod("dispatchOnWindowFocusChange", boolean.class);
            dispatch.setAccessible(true);
            dispatch.invoke(root.getViewTreeObserver(), focused);
        }
        long count() { ShadowLooper.idleMainLooper(); return store.snapshot(0).totalViews; }
        @Override public void close() {
            hook.close(); store.setEnabled(false); store.clear(); store.close(); activity.finish();
        }
    }

    private static HostScanReport report(Class<? extends Holder> holderType) throws Exception {
        List<RuleScanResult> results = new ArrayList<>();
        add(results, "feed_holder_page_selected", holderType.getMethod("pageSelected"));
        add(results, "feed_holder_selected", holderType.getMethod("selected", int.class));
        addType(results, "feed_holder_main_root", holderType);
        add(results, "image_holder_page_selected", ImageHolder.class.getMethod("pageSelected"));
        addType(results, "image_holder_main_root", ImageHolder.class);
        add(results, "auto_slide_pager_touch", Pager.class.getMethod("dispatchTouchEvent", MotionEvent.class));
        return new HostScanReport("fixture", results, false);
    }
    private static void add(List<RuleScanResult> results, String id, Method target) {
        results.add(new RuleScanResult(id, "fixture", Collections.singletonList(new HostCandidate(
                "fixture", "classes.dex", HostTargets.descriptor(target.getDeclaringClass()),
                target.getName(), HostTargets.descriptor(target)))));
    }
    private static void addType(List<RuleScanResult> results, String id, Class<?> type) {
        results.add(new RuleScanResult(id, "fixture", Collections.singletonList(new HostCandidate(
                "fixture", "classes.dex", HostTargets.descriptor(type), "", ""))));
    }

    private static final class Harness {
        final Map<Method, XposedInterface.Hooker> interceptors = new HashMap<>();
        final XposedInterface framework = (XposedInterface) Proxy.newProxyInstance(getClass().getClassLoader(),
                new Class<?>[] { XposedInterface.class }, (proxy, operation, values) -> {
                    if (!operation.getName().equals("hook")) return null;
                    Method target = (Method) values[0];
                    return Proxy.newProxyInstance(getClass().getClassLoader(),
                            new Class<?>[] { XposedInterface.HookBuilder.class }, (builder, action, arguments) -> {
                                if (!action.getName().equals("intercept")) return builder;
                                interceptors.put(target, (XposedInterface.Hooker) arguments[0]);
                                return Proxy.newProxyInstance(getClass().getClassLoader(),
                                        new Class<?>[] { XposedInterface.HookHandle.class }, (handle, call, args) -> {
                                            if (call.getName().equals("unhook")) interceptors.remove(target);
                                            return null;
                                        });
                            });
                });
        Object invoke(Method target, Object owner, Object... arguments) throws Throwable {
            XposedInterface.Hooker hook = interceptors.get(target);
            assertNotNull(hook);
            XposedInterface.Chain chain = (XposedInterface.Chain) Proxy.newProxyInstance(getClass().getClassLoader(),
                    new Class<?>[] { XposedInterface.Chain.class }, (proxy, operation, values) -> {
                        switch (operation.getName()) {
                            case "getThisObject": return owner;
                            case "getArg": return arguments[(Integer) values[0]];
                            case "getArgs": return Arrays.asList(arguments);
                            case "proceed":
                                try { return target.invoke(owner, values == null ? arguments : (Object[]) values[0]); }
                                catch (InvocationTargetException failure) { throw failure.getCause(); }
                            default: return null;
                        }
                    });
            return hook.intercept(chain);
        }
    }
}
