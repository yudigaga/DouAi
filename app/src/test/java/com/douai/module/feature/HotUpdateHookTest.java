package com.douai.module.feature;

import android.content.Context;

import com.douai.module.config.HotUpdatePolicy;
import com.douai.module.config.LocalOptions;
import com.douai.module.scan.HostAdaptation;
import com.douai.module.scan.HostAdaptation.Profile;

import org.junit.After;
import org.junit.Before;
import org.junit.Test;
import org.junit.runner.RunWith;
import org.robolectric.RobolectricTestRunner;
import org.robolectric.RuntimeEnvironment;
import org.robolectric.annotation.Config;

import java.lang.reflect.Method;
import java.lang.reflect.Proxy;
import java.util.ArrayList;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.concurrent.atomic.AtomicBoolean;

import io.github.libxposed.api.XposedInterface;

import static com.douai.module.config.HotUpdatePolicy.*;
import static org.junit.Assert.*;

@RunWith(RobolectricTestRunner.class)
@Config(manifest = Config.NONE, sdk = 35)
public class HotUpdateHookTest {
    private final VideoPageEntryHookTest.Harness harness = new VideoPageEntryHookTest.Harness();
    private final Profile profile = HostAdaptation.PROFILE_417;
    private final Manager manager = new Manager();
    private final Gate gate = new Gate();
    private Context context;
    private HotUpdateHook hook;

    public static class Patch {
        public String hostAppVersion = "41709900";
        public String name = "功能修复", patchName;
        public String md5 = "a".repeat(32);
        public int patchId, versionCode;
        Patch(int id, int version) { patchId = id; versionCode = version; }
    }

    public static class Manager {
        int calls;
        public List<?> LJ(List<?> entries) { calls++; return entries; }
    }

    public static class PatchTask implements Runnable {
        public Patch a;
        int downloads;
        PatchTask(Patch patch) { a = patch; }
        @Override public void run() { downloads++; }
    }

    public enum Reason { LOW_STORAGE, REQUEST_BLOCK }

    public static class Resource {
        public String LIZ = "internal-key", LIZIZ = "video_ui";
        public Reason blockType;
        public long localVersion;
        long remote = 5;
        boolean storageLow, metadataFailure, inQueue;
        public boolean LJI() { return inQueue; }
        public void LJJIIJZLJL() { inQueue = true; }
        public void LJJJJ() { blockType = storageLow ? Reason.LOW_STORAGE : null; }
        public long LJIJJ() {
            if (metadataFailure) throw new IllegalStateException();
            return remote;
        }
    }

    public enum Failure { BLOCKED }

    public final class Worker {
        public Resource LJ = new Resource();
        int preparations, notifications;
        boolean local;
        public boolean LJI() throws Throwable {
            if (local) return false;
            return (boolean) harness.invoke(Worker.class.getMethod("LIZ"), this);
        }
        public boolean LIZ() { preparations++; return true; }
        public void LIZLLL(Resource item, Failure failure, String message) {
            assertSame(LJ, item);
            assertSame(Failure.BLOCKED, failure);
            notifications++;
        }
        boolean start() throws Throwable { return (boolean) harness.invoke(Worker.class.getMethod("LJI"), this); }
    }

    public static class Gate {
        boolean denied;
        public boolean sg() { return denied; }
    }

    public static class Request { }

    public final class HomeService {
        public final AtomicBoolean LJ = new AtomicBoolean();
        int refreshes, releases;
        public void LJJIIZI(boolean busy) {
            LJ.set(busy);
            if (!busy) releases++;
        }
        public void LJIILIIL(Request request) throws Throwable {
            LJJIIZI(true);
            if (intercepted()) return;
            refreshes++;
        }
    }

    private HotUpdateHook install(String initial, boolean includeResources) {
        return install(initial, includeResources, true);
    }

    private HotUpdateHook install(String initial, boolean includeResources, boolean includePatchTask) {
        ClassLoader loader = new ClassLoader(getClass().getClassLoader()) {
            @Override public Class<?> loadClass(String name) throws ClassNotFoundException {
                return switch (name) {
                    case "X.0BNI" -> Manager.class;
                    case "X.0BNJ" -> {
                        if (!includePatchTask) throw new ClassNotFoundException(name);
                        yield PatchTask.class;
                    }
                    case "com.bytedance.reparo.model.PatchFetchInfo" -> Patch.class;
                    case "X.1HPv" -> {
                        if (!includeResources) throw new ClassNotFoundException(name);
                        yield Resource.class;
                    }
                    case "X.1HQp" -> Reason.class;
                    case "X.1HPb" -> Worker.class;
                    case "X.1HPa" -> Failure.class;
                    case "com.ss.android.ugc.aweme.homepage.tab.data.service.HomeDataServiceImpl" -> HomeService.class;
                    case "com.ss.android.ugc.aweme.homepage.api.HomeDataRequestInterceptor" -> Gate.class;
                    case "X.0h8c" -> Request.class;
                    default -> super.loadClass(name);
                };
            }
        };
        return HotUpdateHook.install(harness.framework, loader, profile, context, initial, ignored -> { });
    }

    @Before public void prepare() {
        context = RuntimeEnvironment.getApplication();
        context.getSharedPreferences("douai_update_catalog", Context.MODE_PRIVATE).edit().clear().commit();
        hook = install(FOLLOW, true);
        assertTrue(hook.installed());
        assertFalse(hook.complete());
    }

    @After public void close() { hook.close(); }

    private void change(String mode, String... selected) {
        String encoded = new HotUpdatePolicy(mode, Set.of(selected)).encode();
        hook.setOptions(new LocalOptions(Map.of(KEY, encoded)));
    }

    private List<?> select(List<?> patches) throws Throwable {
        return (List<?>) harness.invoke(Manager.class.getMethod("LJ", List.class), manager, patches);
    }

    private void check(Resource resource) throws Throwable {
        harness.invoke(Resource.class.getMethod("LJJJJ"), resource);
    }

    private boolean intercepted() throws Throwable {
        return (boolean) harness.invoke(Gate.class.getMethod("sg"), gate);
    }

    private void fetch(HomeService service) throws Throwable {
        harness.invoke(HomeService.class.getMethod("LJIILIIL", Request.class), service, new Request());
    }

    @Test public void selectsOnlyTheExactPatchBuildAndNeverMutatesHostCandidates() throws Throwable {
        Patch a = new Patch(10, 5);
        Patch b = new Patch(11, 5);
        List<Patch> offered = new ArrayList<>(List.of(a, b));
        assertSame(offered, select(offered));
        String chosen = HotUpdateHook.items(context).entrySet().stream()
                .filter(e -> e.getValue().contains("#10 ")).findFirst().orElseThrow().getKey();
        change(SELECTED, chosen);
        List<?> approved = select(offered);
        assertTrue(approved instanceof ArrayList<?>);
        assertEquals(List.of(a), approved);
        assertEquals(List.of(a, b), offered);
        a.versionCode++;
        assertTrue(select(offered).isEmpty());
        a.versionCode--;
        a.hostAppVersion = "other";
        assertTrue(select(offered).isEmpty());
        change(SELECTED, PATCH);
        assertSame(offered, select(offered));
        change(BLOCK, PATCH);
        assertTrue(select(offered) instanceof ArrayList<?>);
        assertTrue(select(offered).isEmpty());
        assertEquals(7, manager.calls);
    }

    @Test public void exactPatchRuleDistinguishesReissuedFilesAndPreservesTheSeries() throws Throwable {
        Patch first = new Patch(12, 5);
        Patch replacement = new Patch(12, 5);
        replacement.md5 = "b".repeat(32);
        select(List.of(first));
        HotUpdateItem original = HotUpdateHook.entries().get(0);
        change(SELECTED, original.id());
        first.md5 = "A".repeat(32);
        List<Patch> both = List.of(first, replacement);
        assertEquals(List.of(first), select(both));
        HotUpdateItem updated = HotUpdateHook.entries().get(0);
        assertNotEquals(original.id(), updated.id());
        assertEquals(original.series(), updated.series());
        assertFalse(updated.toString().contains(replacement.md5));
        assertEquals(2, HotUpdateHook.entries().size());
        change(SELECTED, original.series());
        assertSame(both, select(both));
        HotUpdatePolicy except = new HotUpdatePolicy(EXCEPT, Set.of(), Set.of(updated.id()));
        hook.setOptions(new LocalOptions(Map.of(KEY, except.encode())));
        assertEquals(List.of(first), select(both));
    }

    @Test public void queuedPatchRechecksTheCurrentRuleBeforeDownload() throws Throwable {
        Patch patch = new Patch(11, 1);
        PatchTask task = new PatchTask((Patch) select(List.of(patch)).get(0));
        String id = HotUpdateHook.entries().get(0).id();
        var run = PatchTask.class.getMethod("run");
        change(BLOCK);
        harness.invoke(run, task);
        assertEquals(0, task.downloads);
        assertFalse(HotUpdateHook.entries().get(0).allowed());
        change(SELECTED, id);
        harness.invoke(run, task);
        assertEquals(1, task.downloads);
        task.a.md5 = "c".repeat(32);
        harness.invoke(run, task);
        assertEquals(1, task.downloads);
        change(FOLLOW);
        harness.invoke(run, task);
        assertEquals(2, task.downloads);
    }

    @Test public void legacyVersionRulesDoNotAuthorizeAReplacementAndCanStillRejectIt() throws Throwable {
        Patch patch = new Patch(11, 1);
        select(List.of(patch));
        String file = HotUpdateHook.entries().get(0).id();
        String version = file.substring(0, file.lastIndexOf(':'));
        change(SELECTED, version);
        assertTrue(select(List.of(patch)).isEmpty());
        hook.setOptions(new LocalOptions(Map.of(KEY, new HotUpdatePolicy(EXCEPT, Set.of(), Set.of(version)).encode())));
        assertTrue(select(List.of(patch)).isEmpty());
        hook.setOptions(new LocalOptions(Map.of(KEY, new HotUpdatePolicy(EXCEPT, Set.of(file), Set.of(version)).encode())));
        assertEquals(List.of(patch), select(List.of(patch)));
        patch.md5 = "b".repeat(32);
        assertTrue(select(List.of(patch)).isEmpty());
    }

    @Test public void missingPatchWorkerReportsPartialSupportAndKeepsCandidateFiltering() throws Throwable {
        hook.close();
        hook = install(BLOCK, true, false);
        assertFalse(HotUpdateHook.available(PATCH));
        assertTrue(HotUpdateHook.available(RESOURCE));
        assertTrue(select(List.of(new Patch(11, 1))).isEmpty());
    }

    @Test public void resourcesFollowTheRemoteVersionAndPreserveNativeRejectionsIncludingOnDelayedChecks() throws Throwable {
        Resource item = new Resource();
        change(BLOCK);
        check(item);
        assertSame(Reason.REQUEST_BLOCK, item.blockType);
        String chosen = HotUpdateHook.items(context).keySet().iterator().next();
        assertTrue(chosen.startsWith(RESOURCE + ":"));
        assertFalse(chosen.contains(item.LIZ));
        change(SELECTED, chosen);
        check(item);
        assertNull(item.blockType);
        item.LIZ = "different-app";
        check(item);
        assertSame(Reason.REQUEST_BLOCK, item.blockType);
        item.LIZ = "internal-key";
        item.remote++;
        check(item);
        assertSame(Reason.REQUEST_BLOCK, item.blockType);
        item.storageLow = true;
        check(item);
        assertSame(Reason.LOW_STORAGE, item.blockType);
        change(SELECTED, RESOURCE);
        item.storageLow = false;
        check(item);
        assertNull(item.blockType);
        change(FOLLOW);
        check(item);
        assertNull(item.blockType);
    }

    @Test public void directUpdatesRespectSelectionWithoutInterceptingLocalHitsOrFallbacks() throws Throwable {
        Worker worker = new Worker();
        change(BLOCK);
        worker.local = true;
        assertFalse(worker.start());
        assertEquals(0, worker.notifications);
        worker.local = false;
        assertFalse(worker.start());
        assertEquals(1, worker.notifications);
        assertEquals(0, worker.preparations);
        assertEquals(true, harness.invoke(Worker.class.getMethod("LIZ"), worker));
        String id = HotUpdateHook.items(context).keySet().iterator().next();
        change(SELECTED, id);
        assertTrue(worker.start());
        worker.LJ.remote++;
        assertFalse(worker.start());
        assertEquals(2, worker.preparations);
        assertEquals(2, worker.notifications);
        change(FOLLOW);
        assertTrue(worker.start());
    }

    @Test public void accessTriggeredUpdateCanRetryOnceAfterItsRuleAllowsIt() throws Throwable {
        Worker worker = new Worker();
        var queued = Resource.class.getMethod("LJI");
        var enqueue = Resource.class.getMethod("LJJIIJZLJL");
        change(BLOCK);
        harness.invoke(enqueue, worker.LJ);
        assertFalse(worker.start());
        assertEquals(true, harness.invoke(queued, worker.LJ));
        change(SELECTED, PATCH);
        assertEquals(true, harness.invoke(queued, worker.LJ));
        change(SELECTED, HotUpdateHook.entries().get(0).id());
        Resource other = new Resource();
        harness.invoke(enqueue, other);
        assertEquals(true, harness.invoke(queued, other));
        assertEquals(false, harness.invoke(queued, worker.LJ));
        assertEquals(true, harness.invoke(queued, worker.LJ));
        assertTrue(worker.LJ.inQueue);
        harness.invoke(enqueue, worker.LJ);
        assertTrue(worker.start());
        change(BLOCK);
        assertFalse(worker.start());
        harness.invoke(enqueue, worker.LJ);
        change(FOLLOW);
        assertEquals(true, harness.invoke(queued, worker.LJ));
    }

    @Test public void unavailableRetryRegistrationKeepsQueueAndDownloadFiltering() throws Throwable {
        hook.close();
        XposedInterface framework = harness.framework;
        harness.framework = (XposedInterface) Proxy.newProxyInstance(getClass().getClassLoader(),
                new Class<?>[]{XposedInterface.class}, (proxy, call, args) -> {
                    if (call.getName().equals("hook") && args[0] instanceof Method target
                            && target.getName().equals("LJJIIJZLJL")) throw new UnsupportedOperationException();
                    return call.invoke(framework, args);
                });
        hook = install(BLOCK, true);
        assertFalse(HotUpdateHook.available(RESOURCE));
        assertFalse(harness.hooks.containsKey(Resource.class.getMethod("LJI")));
        Worker worker = new Worker();
        check(worker.LJ);
        assertEquals(Reason.REQUEST_BLOCK, worker.LJ.blockType);
        assertFalse(worker.start());
        assertEquals(1, worker.notifications);
    }

    @Test public void metadataFailureRequiresAnExplicitCategoryOrFollowingTheHost() throws Throwable {
        Resource item = new Resource();
        item.metadataFailure = true;
        for (String mode : List.of(SELECTED, BLOCK)) {
            change(mode);
            check(item);
            assertEquals(Reason.REQUEST_BLOCK, item.blockType);
            assertTrue(select(List.of(new Patch(0, 0))).isEmpty());
        }
        change(SELECTED, RESOURCE);
        check(item);
        assertNull(item.blockType);
        assertTrue(HotUpdateHook.items(context).isEmpty());
    }

    @Test public void channelRuleSurvivesUnavailableVersionOnCheckAndDirectDownload() throws Throwable {
        Worker worker = new Worker();
        check(worker.LJ);
        HotUpdateItem known = HotUpdateHook.entries().get(0);
        HotUpdatePolicy denied = new HotUpdatePolicy(EXCEPT, Set.of(), Set.of(known.series()));
        hook.setOptions(new LocalOptions(Map.of(KEY, denied.encode())));
        worker.LJ.remote = 0;
        check(worker.LJ);
        assertEquals(Reason.REQUEST_BLOCK, worker.LJ.blockType);
        worker.LJ.metadataFailure = true;
        assertFalse(worker.start());
        assertEquals(1, worker.notifications);
        change(SELECTED, known.id());
        assertFalse(worker.start());
        change(SELECTED, known.series());
        assertTrue(worker.start());
        check(worker.LJ);
        assertNull(worker.LJ.blockType);
        assertEquals(List.of(known), HotUpdateHook.entries());
    }

    @Test public void blockingHomeUpdatesReleasesOnlyTheCurrentFetchAndCanBeReversed() throws Throwable {
        HomeService service = new HomeService();
        change(BLOCK);
        assertFalse(intercepted());
        fetch(service);
        assertFalse(service.LJ.get());
        assertEquals(1, service.releases);
        assertEquals(0, service.refreshes);
        service.LJ.set(true);
        fetch(service);
        assertTrue(service.LJ.get());
        assertEquals(1, service.releases);
        service.LJ.set(false);
        gate.denied = true;
        fetch(service);
        assertEquals(1, service.releases);
        assertEquals(0, service.refreshes);
        gate.denied = false;
        service.LJ.set(false);
        change(SELECTED, HOME);
        fetch(service);
        assertEquals(1, service.refreshes);
        assertTrue(service.LJ.get());
        assertFalse(intercepted());
    }

    @Test public void catalogPersistsOnlyBoundedLabelsAndStaysIndependentOfPolicy() throws Throwable {
        Patch unsafe = new Patch(17, 9);
        unsafe.patchName = "https://fixture.invalid/token";
        Resource item = new Resource();
        item.LIZIZ = "secret_key";
        check(item);
        select(List.of(unsafe));
        String state = HotUpdateHook.items(context).toString();
        assertFalse(state.contains("fixture"));
        assertFalse(state.contains(item.LIZIZ));
        assertFalse(state.contains(item.LIZ));
        hook.close();
        assertTrue(harness.hooks.isEmpty());
        hook = install(BLOCK, true);
        assertEquals(state, HotUpdateHook.items(context).toString());
        assertTrue(select(List.of(unsafe)).isEmpty());
        for (int i = 1; i <= HotUpdateCatalog.LIMIT + 2; i++) {
            item.remote = i;
            check(item);
        }
        assertEquals(HotUpdateCatalog.LIMIT, HotUpdateHook.items(context).size());
    }

    @Test public void missingResourceBindingLeavesTheOtherControlsOperational() throws Throwable {
        hook.close();
        hook = install(BLOCK, false);
        assertTrue(hook.installed());
        assertFalse(hook.complete());
        assertFalse(HotUpdateHook.available(RESOURCE));
        assertTrue(HotUpdateHook.available(PATCH));
        assertFalse(HotUpdateHook.available(HOME));
        assertTrue(select(List.of(new Patch(11, 1))).isEmpty());
        Resource item = new Resource();
        check(item);
        assertNull(item.blockType);
        hook.close();
        assertTrue(harness.hooks.isEmpty());
        assertEquals(1, select(List.of(new Patch(11, 1))).size());
    }
    @Test public void recordsDeferredPushesAndAppliesSeriesRulesOnlyToTheMatchingSource() throws Throwable {
        Resource record = new Resource();
        record.LIZIZ = "comment_block_keywords";
        record.localVersion = 4;
        record.storageLow = true;
        check(record);
        assertSame(Reason.LOW_STORAGE, record.blockType);
        HotUpdateItem first = HotUpdateHook.entries().get(0);
        assertTrue(first.seen() > 0);
        assertEquals(4, first.local());
        assertTrue(first.status().contains("空间不足"));
        assertEquals("评论关键词屏蔽", first.detail().title());
        assertTrue(first.detail().verified());
        assertFalse(first.toString().contains("internal-key"));
        assertTrue(isSeries(first.series()));
        HotUpdatePolicy except = new HotUpdatePolicy(EXCEPT, Set.of(), Set.of(first.series()));
        assertEquals(except.encode(), parse(except.encode()).encode());
        hook.setOptions(new LocalOptions(Map.of(KEY, except.encode())));
        record.storageLow = false;
        check(record);
        assertSame(Reason.REQUEST_BLOCK, record.blockType);
        assertFalse(HotUpdateHook.entries().get(0).allowed());
        record.remote++;
        check(record);
        assertSame(Reason.REQUEST_BLOCK, record.blockType);
        HotUpdateItem next = HotUpdateHook.entries().get(0);
        assertEquals(first.series(), next.series());
        assertNotEquals(first.id(), next.id());
        record.LIZ = "other-key";
        check(record);
        assertNull(record.blockType);
        assertNotEquals(first.series(), HotUpdateHook.entries().get(0).series());
        record.LIZ = "internal-key";
        HotUpdatePolicy exception = new HotUpdatePolicy(EXCEPT, Set.of(next.id()), Set.of(first.series()));
        hook.setOptions(new LocalOptions(Map.of(KEY, exception.encode())));
        check(record);
        assertNull(record.blockType);
        record.remote++;
        check(record);
        assertSame(Reason.REQUEST_BLOCK, record.blockType);
        change(SELECTED, first.series());
        check(record);
        assertNull(record.blockType);
        assertTrue(select(List.of(new Patch(7, 5))).isEmpty());
        List<HotUpdateItem> before = HotUpdateHook.entries();
        hook.close();
        hook = install(FOLLOW, true);
        assertEquals(before, HotUpdateHook.entries());
    }

    @Test public void patchSeriesKeepsHostAndPatchIdentityAndExplicitVersionWins() throws Throwable {
        Patch one = new Patch(12, 1);
        Patch two = new Patch(13, 1);
        select(List.of(one));
        HotUpdateItem item = HotUpdateHook.entries().get(0);
        assertTrue(item.detail().description().contains("整包"));
        assertTrue(item.detail().title().contains("功能修复"));
        HotUpdatePolicy selected = new HotUpdatePolicy(SELECTED, Set.of(item.series()), Set.of(item.id()));
        hook.setOptions(new LocalOptions(Map.of(KEY, selected.encode())));
        assertTrue(select(List.of(one, two)).isEmpty());
        one.versionCode++;
        assertEquals(List.of(one), select(List.of(one, two)));
        one.hostAppVersion = "41809900";
        assertTrue(select(List.of(one)).isEmpty());
        assertFalse(new HotUpdatePolicy(BLOCK, Set.of(item.series())).accepts(PATCH, item.id(), item.series()));
        assertTrue(new HotUpdatePolicy(FOLLOW, Set.of(), Set.of(item.series())).accepts(PATCH, item.id(), item.series()));
        assertThrows(IllegalArgumentException.class, () -> parse("except\n!" + item.series() + "\n" + item.series()));
        assertThrows(IllegalArgumentException.class, () -> parse("except\n!patch"));
    }

    @Test public void previousCatalogRemainsSelectableWithoutInventingAChannelIdentity() throws Throwable {
        hook.close();
        String old = "resource:" + profile.versionCode + ":" + "a".repeat(32);
        String value = "[[\"" + old + "\",\"danmu_manager · v9 · aaaaaa\"]]";
        context.getSharedPreferences("douai_update_catalog", Context.MODE_PRIVATE).edit().putString("items", value).commit();
        hook = install(FOLLOW, true);
        check(new Resource());
        List<HotUpdateItem> rows = HotUpdateHook.entries();
        assertEquals(2, rows.size());
        assertEquals(old, rows.get(1).id());
        assertEquals("弹幕管理", rows.get(1).detail().title());
        assertEquals("", rows.get(1).series());
        assertEquals(0, rows.get(1).seen());
    }
}
