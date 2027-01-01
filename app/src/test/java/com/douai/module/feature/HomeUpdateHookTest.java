package com.douai.module.feature;

import static com.douai.module.config.HotUpdatePolicy.*;
import static org.junit.Assert.*;

import android.content.Context;
import com.douai.module.config.HotUpdatePolicy;
import com.douai.module.config.LocalOptions;
import com.douai.module.scan.HostAdaptation;

import java.util.ArrayList;
import java.util.Collections;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.concurrent.atomic.AtomicBoolean;

import org.junit.After;
import org.junit.Before;
import org.junit.Test;
import org.junit.runner.RunWith;
import org.robolectric.RobolectricTestRunner;
import org.robolectric.RuntimeEnvironment;
import org.robolectric.annotation.Config;

@RunWith(RobolectricTestRunner.class)
@Config(manifest = Config.NONE, sdk = 35)
public final class HomeUpdateHookTest {
    private static final String PREFIX = "com.ss.android.ugc.aweme.homepage.";
    private static final String SERVICE = PREFIX + "tab.data.service.HomeDataServiceImpl";
    private static final String DRAMA = "homepage_playlet_stream";
    private final VideoPageEntryHookTest.Harness harness = new VideoPageEntryHookTest.Harness();
    private final HotUpdateHookTest.Gate gate = new HotUpdateHookTest.Gate();
    private final Source source = new Source();
    private final Context context = RuntimeEnvironment.getApplication();
    private HotUpdateHook hook;

    public enum Drag { FIXED, LIMITED, FREE }
    public record Details(Info LIZJ) {}
    public record Info(List<?> LIZ) {}
    public record Tab(String key) {
        public String LIZLLL() { return key; }
        public String LJ() { return DRAMA.equals(key) ? "短剧" : "频道"; }
        public String LJFF() { return "xtab".equals(key) ? "xtab_container" : "channel"; }
        public boolean LJI() { return !"unusable".equals(key); }
        public boolean LJIIZILJ() { return !"user-added".equals(key); }
        public Drag LJIILJJIL() {
            return "fixed".equals(key) ? Drag.FIXED : DRAMA.equals(key) ? Drag.LIMITED : Drag.FREE;
        }
        public Details LJIILL() {
            return switch (key) {
                case "container" -> new Details(new Info(List.of("child")));
                case "metadata" -> new Details(new Info(null));
                default -> null;
            };
        }
    }
    public final class Source {
        List<String> ids = new ArrayList<>(List.of("primary", DRAMA, "landing", "other", "fixed", "container",
                "replaceable", "homepage_hot", "homepage_hot_container", "unusable", "user-added", "unknown"));
        boolean nested;
        public List<String> LJJLIIIJLJLI() { return ids; }
        public String LJJIJIIJI(String name, boolean fallback) throws Throwable {
            if (nested) assertSame(ids, visible());
            return "primary";
        }
        public String LJ(String name) { return "landing"; }
        public List<String> LJIIJ() { return List.of("replaceable"); }
        public Tab LJIIIIZZ(String id) { return "unknown".equals(id) ? null : new Tab(id); }
    }
    public final class V1 {
        public AtomicBoolean LJ = new AtomicBoolean();
        public void LJJIIZI(boolean value) { LJ.set(value); }
        public void LJIILIIL(HotUpdateHookTest.Request request) {}
        public void LJIILL(Object data, List<?> removed) throws Throwable {
            assertSame(source.ids, visible());
            assertFalse(visible().contains(DRAMA));
        }
    }
    public final class V2 {
        public AtomicBoolean LIZJ = new AtomicBoolean();
        boolean loadCachedTabs;
        int releases;
        public void LJJIIZI(boolean value) {
            LIZJ.set(value);
            if (!value) releases++;
        }
        public String LIZLLL(HotUpdateHookTest.Request request, boolean force) throws Throwable {
            if (loadCachedTabs) assertFalse(intercepted());
            if (!force) return null;
            LJJIIZI(true);
            if (intercepted()) return null;
            return "home_tab";
        }
        public void LJIILLIIL(Object data, List<?> removed) throws Throwable {
            assertSame(source.ids, visible());
            assertFalse(visible().contains(DRAMA));
        }
    }

    private void install(String value) {
        if (hook != null) hook.close();
        ClassLoader loader = new ClassLoader(getClass().getClassLoader()) {
            @Override public Class<?> loadClass(String name) throws ClassNotFoundException {
                return switch (name) {
                    case "X.0BNI" -> HotUpdateHookTest.Manager.class;
                    case "X.0BNJ" -> HotUpdateHookTest.PatchTask.class;
                    case "com.bytedance.reparo.model.PatchFetchInfo" -> HotUpdateHookTest.Patch.class;
                    case "X.1HPv" -> HotUpdateHookTest.Resource.class;
                    case "X.1HQp" -> HotUpdateHookTest.Reason.class;
                    case "X.1HPb" -> HotUpdateHookTest.Worker.class;
                    case "X.1HPa" -> HotUpdateHookTest.Failure.class;
                    case PREFIX + "api.HomeDataRequestInterceptor" -> HotUpdateHookTest.Gate.class;
                    case SERVICE -> V1.class;
                    case SERVICE + "V2" -> V2.class;
                    case "X.0h8c" -> HotUpdateHookTest.Request.class;
                    case "kotlin.Pair" -> String.class;
                    case "X.0geB" -> Source.class;
                    case "X.0gdi" -> Object.class;
                    case "X.0geV" -> Info.class;
                    case "X.0gdf" -> Details.class;
                    case PREFIX + "tab.data.model.HomeTopTabItem" -> Tab.class;
                    case PREFIX + "multitabs.ui.maintabconfig.DragType" -> Drag.class;
                    default -> super.loadClass(name);
                };
            }
        };
        hook = HotUpdateHook.install(harness.framework, loader, HostAdaptation.PROFILE_417, context, value, ignored -> {});
        assertTrue(HotUpdateHook.tabsAvailable());
        assertTrue(HotUpdateHook.available(HOME));
        assertTrue(hook.complete());
    }

    @Before public void prepare() {
        context.getSharedPreferences("douai_update_catalog", Context.MODE_PRIVATE).edit().clear().commit();
        install(FOLLOW);
    }
    @After public void close() { hook.close(); }

    private boolean intercepted() throws Throwable {
        return (boolean) harness.invoke(HotUpdateHookTest.Gate.class.getMethod("sg"), gate);
    }
    private List<?> visible() throws Throwable {
        return (List<?>) harness.invoke(Source.class.getMethod("LJJLIIIJLJLI"), source);
    }
    private String hideDrama() throws Throwable {
        assertSame(source.ids, visible());
        Map<String, String> items = HotUpdateHook.items(context);
        assertEquals(2, items.size());
        String drama = items.entrySet().stream().filter(e -> e.getValue().contains("短剧"))
                .map(Map.Entry::getKey).findFirst().orElseThrow();
        assertTrue(HotUpdatePolicy.isTab(drama));
        return new HotUpdatePolicy(EXCEPT, Set.of(), Set.of(drama)).encode();
    }

    @Test public void filteredOrderFollowsNativeEditsAndKeepsHostDataAndRequiredTabsIntact() throws Throwable {
        String hidden = hideDrama();
        hook.setOptions(new LocalOptions(Map.of(KEY, hidden)));
        assertSame(source.ids, visible());
        install(hidden);
        source.nested = true;
        List<String> expected = new ArrayList<>(source.ids);
        expected.remove(DRAMA);
        List<?> result = visible();
        assertEquals(expected, result);
        assertEquals(DRAMA, source.ids.get(1));
        result.clear();
        assertEquals(expected, visible());
        Collections.reverse(source.ids);
        Collections.reverse(expected);
        assertEquals(expected, visible());
        source.ids = new ArrayList<>(List.of("landing", DRAMA));
        assertSame(source.ids, visible());
        source.ids = new ArrayList<>(List.of("landing", DRAMA, "primary"));
        assertEquals(List.of("landing", "primary"), visible());
        install(BLOCK);
        assertSame(source.ids, visible());
        install(FOLLOW);
        assertSame(source.ids, visible());
    }

    @Test public void offlineRemovalReadsOriginalOnceThenRebuildsTheFilteredPager() throws Throwable {
        install(hideDrama());
        harness.invoke(V1.class.getMethod("LJIILL", Object.class, List.class), new V1(), new Object(), List.of());
        harness.invoke(V2.class.getMethod("LJIILLIIL", Object.class, List.class), new V2(), new Object(), List.of());
        assertFalse(visible().contains(DRAMA));
        hook.close();
        assertTrue(harness.hooks.isEmpty());
        assertSame(source.ids, visible());
    }

    @Test public void nativeOrderMayOmitTheConfiguredLandingTab() throws Throwable {
        install(hideDrama());
        source.ids.remove("landing");
        assertFalse(visible().contains(DRAMA));
        assertTrue(visible().contains("primary"));
        assertTrue(source.ids.contains(DRAMA));
    }

    @Test public void tabInfoWithoutChildrenIsOptionalButGroupsAndContainersArePreserved() throws Throwable {
        source.ids = List.of("primary", "landing", "metadata", "container", "xtab");
        assertSame(source.ids, visible());
        Map<String, String> items = HotUpdateHook.items(context);
        assertEquals(1, items.size());
        assertTrue(items.values().iterator().next().endsWith("metadata"));
        install(new HotUpdatePolicy(SELECTED, Set.of(HOME), items.keySet()).encode());
        assertEquals(List.of("primary", "landing", "container", "xtab"), visible());
    }

    @Test public void combinedRequestChecksLocalDataBeforeEnteringTheNetworkGate() throws Throwable {
        V2 service = new V2();
        service.loadCachedTabs = true;
        var fetch = V2.class.getMethod("LIZLLL", HotUpdateHookTest.Request.class, boolean.class);
        var request = new HotUpdateHookTest.Request();
        hook.setOptions(new LocalOptions(Map.of(KEY, SELECTED)));
        assertNull(harness.invoke(fetch, service, request, true));
        assertEquals(1, service.releases);
        assertFalse(service.LIZJ.get());
        hook.setOptions(new LocalOptions(Map.of(KEY, new HotUpdatePolicy(SELECTED, Set.of(HOME)).encode())));
        assertEquals("home_tab", harness.invoke(fetch, service, request, true));
        assertEquals(1, service.releases);
    }

    @Test public void combinedGateOwnsOnlyItsRequestAndRespectsNativeAborts() throws Throwable {
        V2 service = new V2();
        var fetch = V2.class.getMethod("LIZLLL", HotUpdateHookTest.Request.class, boolean.class);
        var request = new HotUpdateHookTest.Request();
        assertEquals("home_tab", harness.invoke(fetch, service, request, true));
        hook.setOptions(new LocalOptions(Map.of(KEY, BLOCK)));
        assertNull(harness.invoke(fetch, service, request, true));
        assertTrue(service.LIZJ.get());
        assertEquals(0, service.releases);
        service.LIZJ.set(false);
        assertNull(harness.invoke(fetch, service, request, false));
        assertFalse(intercepted());
        assertNull(harness.invoke(fetch, service, request, true));
        assertFalse(service.LIZJ.get());
        assertEquals(1, service.releases);
        gate.denied = true;
        assertNull(harness.invoke(fetch, service, request, true));
        assertEquals(1, service.releases);
        gate.denied = false;
        assertFalse(intercepted());
    }
}
