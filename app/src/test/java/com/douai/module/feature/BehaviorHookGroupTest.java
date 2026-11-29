package com.douai.module.feature;

import com.douai.module.config.LocalOptions;
import com.douai.module.scan.HostAdaptation;
import com.douai.module.scan.HostCandidate;
import com.douai.module.scan.HostScanReport;
import com.douai.module.scan.RuleScanResult;

import org.junit.Test;
import org.junit.runner.RunWith;
import org.robolectric.RobolectricTestRunner;
import org.robolectric.annotation.Config;

import java.lang.reflect.Method;
import java.lang.reflect.Proxy;
import java.util.ArrayList;
import java.util.Collections;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;

import io.github.libxposed.api.XposedInterface;

import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertFalse;
import static org.junit.Assert.assertNull;
import static org.junit.Assert.assertTrue;

@RunWith(RobolectricTestRunner.class)
@Config(sdk = 34)
public final class BehaviorHookGroupTest {
    public static final class Fixture {
        int inserts;
        public boolean splash() { return true; }
        public void doubleTap() { }
        public void digg() { }
        public void pushedVideo(Object video) { inserts++; }
        public boolean rankedInsert(int position, Object video) { inserts++; return true; }
        public boolean rankedPanelInsert(int position, Object video) { inserts++; return true; }
        public void sharedInsert(int position, Object video) { inserts++; }
    }

    @Test public void partialRegistrationRollsBackOnlyThatFeature() throws Exception {
        FrameworkFixture fixture = new FrameworkFixture();
        fixture.rejected = Fixture.class.getMethod("digg");
        Map<String, RuleScanResult> results = new LinkedHashMap<>();
        add(results, "adv_ui_splash_gate", Fixture.class.getMethod("splash"));
        add(results, "adv_ui_double_tap", Fixture.class.getMethod("doubleTap"));
        add(results, "adv_ui_big_digg", Fixture.class.getMethod("digg"));
        HostBehaviorHooks hooks = HostBehaviorHooks.install(fixture.framework(), report(results),
                getClass().getClassLoader(), null, new LocalOptions(Collections.emptyMap()), ignored -> { });
        assertTrue(hooks.supports("remove_splash_ads"));
        assertFalse(hooks.supports("disable_double_tap_like"));
        assertEquals(1, fixture.active);
        assertEquals(1, fixture.revoked);
        hooks.close();
        assertEquals(0, fixture.active);
        hooks.close();
        assertEquals(2, fixture.revoked);
    }

    @Test public void ambiguousRuleInstallsNoHook() throws Exception {
        FrameworkFixture fixture = new FrameworkFixture();
        Method method = Fixture.class.getMethod("splash");
        HostCandidate candidate = candidate(method);
        Map<String, RuleScanResult> results = new LinkedHashMap<>();
        results.put("adv_ui_splash_gate", new RuleScanResult("adv_ui_splash_gate",
                "fixture", List.of(candidate, candidate)));
        HostBehaviorHooks hooks = HostBehaviorHooks.install(fixture.framework(), report(results),
                getClass().getClassLoader(), null, new LocalOptions(Collections.emptyMap()), ignored -> { });
        assertFalse(hooks.supports("remove_splash_ads"));
        assertEquals(0, fixture.active);
        hooks.close();
    }

    @Test public void douyin413SuppressesOnlyVerifiedRecommendationInsertions() throws Throwable {
        HostAdaptation.Profile previous = HostAdaptation.currentProfile();
        HostAdaptation.setCurrentProfile(HostAdaptation.PROFILE_413);
        try {
            FrameworkFixture fixture = new FrameworkFixture();
            Method push = Fixture.class.getMethod("pushedVideo", Object.class);
            Method ranked = Fixture.class.getMethod("rankedInsert", int.class, Object.class);
            Method rankedPanel = Fixture.class.getMethod("rankedPanelInsert", int.class, Object.class);
            Method shared = Fixture.class.getMethod("sharedInsert", int.class, Object.class);
            Map<String, RuleScanResult> results = new LinkedHashMap<>();
            add(results, "adv_ui_insert_recommend_push", push);
            add(results, "adv_ui_insert_rank_data", ranked);
            add(results, "adv_ui_insert_rank_panel", rankedPanel);
            add(results, "adv_ui_insert_single", shared);
            Fixture feed = new Fixture();
            Object video = new Object();
            try (HostBehaviorHooks hooks = HostBehaviorHooks.install(fixture.framework(), report(results),
                    getClass().getClassLoader(), null,
                    new LocalOptions(Map.of("prevent_insert_video", true)), ignored -> { })) {
                assertTrue(hooks.supports("prevent_insert_video"));
                assertFalse(fixture.hookers.containsKey(shared));
                assertNull(fixture.invoke(push, feed, video));
                assertEquals(Boolean.FALSE, fixture.invoke(ranked, feed, 1, video));
                assertEquals(Boolean.FALSE, fixture.invoke(rankedPanel, feed, 1, video));
                fixture.invoke(shared, feed, 1, video);
                assertEquals(1, feed.inserts);
            }
            try (HostBehaviorHooks hooks = HostBehaviorHooks.install(fixture.framework(), report(results),
                    getClass().getClassLoader(), null, new LocalOptions(Collections.emptyMap()), ignored -> { })) {
                assertTrue(hooks.supports("prevent_insert_video"));
                assertNull(fixture.invoke(push, feed, video));
                assertEquals(Boolean.TRUE, fixture.invoke(ranked, feed, 1, video));
                assertEquals(Boolean.TRUE, fixture.invoke(rankedPanel, feed, 1, video));
                assertEquals(4, feed.inserts);
            }
        } finally {
            HostAdaptation.setCurrentProfile(previous);
        }
    }

    @Test public void allLocalAdvancedOptionsDefaultOff() {
        LocalOptions defaults = new LocalOptions(Collections.emptyMap());
        for (String key : new String[] { "remove_splash_ads", "remove_update_dialog", "remove_teen_dialog",
                "hide_camera_plus", "hide_video_black_edges", "disable_double_tap_like",
                "prevent_skip_hidden", "prevent_insert_video", "block_long_press_speed", "auto_speed",
                "pause_auto_on_comments", "smart_swipe", "spoof_profile" }) assertFalse(defaults.enabled(key));
    }

    @Test public void playbackSpeedRejectsNonFiniteAndBoundsSupportedPresets() {
        assertEquals(2f, PlaybackBehaviorHooks.playbackSpeed(new LocalOptions(Map.of("playback_speed", "NaN"))), 0f);
        assertEquals(0.75f, PlaybackBehaviorHooks.playbackSpeed(new LocalOptions(Map.of("playback_speed", -1))), 0f);
        assertEquals(4f, PlaybackBehaviorHooks.playbackSpeed(new LocalOptions(Map.of("playback_speed", 20))), 0f);
        assertEquals(1.5f, PlaybackBehaviorHooks.playbackSpeed(new LocalOptions(Map.of("playback_speed", "1.5"))), 0f);
    }

    @Test public void profileDisplaySupportsLongCountsAndRejectsNegativeNumbers() {
        assertEquals("4000000000", ProfileSpoofHook.displayCount(
                new LocalOptions(Map.of("profile_like_count", "4000000000")), "profile_like_count"));
        assertEquals("0", ProfileSpoofHook.displayCount(
                new LocalOptions(Map.of("profile_follower_count", -7)), "profile_follower_count"));
        assertEquals("0", ProfileSpoofHook.displayCount(
                new LocalOptions(Map.of("profile_mutual_count", "invalid")), "profile_mutual_count"));
    }

    private static HostCandidate candidate(Method method) {
        return new HostCandidate("fixture", "classes.dex", HostTargets.descriptor(method.getDeclaringClass()),
                method.getName(), HostTargets.descriptor(method));
    }

    private static void add(Map<String, RuleScanResult> results, String id, Method method) {
        results.put(id, new RuleScanResult(id, "fixture", Collections.singletonList(candidate(method))));
    }

    private static HostScanReport report(Map<String, RuleScanResult> results) {
        return new HostScanReport("fixture", new ArrayList<>(results.values()), false);
    }

    private static final class FrameworkFixture {
        final Map<Method, XposedInterface.Hooker> hookers = new LinkedHashMap<>();
        int active;
        int revoked;
        Method rejected;

        XposedInterface framework() {
            return (XposedInterface) Proxy.newProxyInstance(getClass().getClassLoader(),
                    new Class<?>[] { XposedInterface.class }, (proxy, method, args) -> {
                        if (method.getName().equals("hook")) return builder((Method) args[0]);
                        return null;
                    });
        }

        private XposedInterface.HookBuilder builder(Method target) {
            return (XposedInterface.HookBuilder) Proxy.newProxyInstance(getClass().getClassLoader(),
                    new Class<?>[] { XposedInterface.HookBuilder.class }, (proxy, method, args) -> {
                        if (!method.getName().equals("intercept")) return proxy;
                        if (target.equals(rejected)) throw new IllegalStateException("fixture installation failure");
                        hookers.put(target, (XposedInterface.Hooker) args[0]);
                        active++;
                        return Proxy.newProxyInstance(getClass().getClassLoader(),
                                new Class<?>[] { XposedInterface.HookHandle.class }, (handle, operation, values) -> {
                                    if (operation.getName().equals("unhook")) {
                                        hookers.remove(target);
                                        active--;
                                        revoked++;
                                    }
                                    return null;
                                });
                    });
        }

        Object invoke(Method target, Object owner, Object... arguments) throws Throwable {
            XposedInterface.Hooker hooker = hookers.get(target);
            if (hooker == null) return target.invoke(owner, arguments);
            XposedInterface.Chain chain = (XposedInterface.Chain) Proxy.newProxyInstance(
                    getClass().getClassLoader(), new Class<?>[] { XposedInterface.Chain.class },
                    (proxy, method, args) -> method.getName().equals("proceed")
                            ? target.invoke(owner, arguments) : null);
            return hooker.intercept(chain);
        }
    }
}
