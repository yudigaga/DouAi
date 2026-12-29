package com.douai.module.feature;

import static com.douai.module.feature.FeedAdFilterHookTest.*;
import static org.junit.Assert.*;

import com.douai.module.config.ConfigurationCatalog;
import com.douai.module.config.LocalOptions;
import com.douai.module.scan.HostAdaptation;

import org.junit.After;
import org.junit.Before;
import org.junit.Test;
import org.junit.runner.RunWith;
import org.robolectric.RobolectricTestRunner;
import org.robolectric.annotation.Config;

import java.lang.reflect.Proxy;
import java.util.EnumSet;
import java.util.List;
import java.util.Map;
import java.util.concurrent.atomic.AtomicReference;

import io.github.libxposed.api.XposedInterface;

@RunWith(RobolectricTestRunner.class)
@Config(sdk = 35, manifest = Config.NONE)
public class FilteredWorksTest {
    private String uid = "1";
    private NativeFollowLists accounts;
    private Object previousAccounts;
    private HostAdaptation.Profile previousProfile;
    private final AtomicReference<XposedInterface.Hooker> installed = new AtomicReference<>();
    private final ApiResponseFixture main = new ApiResponseFixture("https://api.example/aweme/v1/feed/");
    private FeedAdFilterHook hook;

    @Before public void setup() throws Exception {
        previousProfile = HostAdaptation.currentProfile();
        HostAdaptation.setCurrentProfile(HostAdaptation.PROFILE_417);
        var active = HostTargets.field(NativeFollowLists.class, "active");
        previousAccounts = active.get(null);
        accounts = new NativeFollowLists(() -> new NativeFollowLists.Account(uid, "sec"),
                (kind, page) -> { throw new AssertionError("Unexpected fetch"); }, null);
        active.set(null, accounts);
        hook = FeedAdFilterHook.install(createFramework(installed), createReport(), getClass().getClassLoader(),
                filterSettings(false,false,false,false,true,"过滤",false,0,true,100), ignored -> {});
    }

    @After public void close() throws Exception {
        hook.close();
        accounts.close();
        HostTargets.field(NativeFollowLists.class,"active").set(null, previousAccounts);
        HostAdaptation.setCurrentProfile(previousProfile);
    }

    private void enable() {
        hook.setOptions(new LocalOptions(Map.of(LocalOptions.FILTER_RECOVERY, true)));
    }

    private static AwemeFixture work(int id, String desc, long likes) {
        var item = new AwemeFixture(false,false,false,null,desc,10000,likes);
        item.aid = Integer.toString(id);
        item.author = Map.of("nickname", "作者" + id);
        return item;
    }

    private FeedItemListFixture page(int id) {
        return new FeedItemListFixture(List.of(work(id,"普通视频",1),work(9000,"保留",200)));
    }

    private void forward(FeedItemListFixture page, Runnable after) throws Throwable {
        XposedInterface.Chain chain = (XposedInterface.Chain) Proxy.newProxyInstance(
                XposedInterface.Chain.class.getClassLoader(),new Class<?>[]{XposedInterface.Chain.class},
                (proxy, method, args) -> switch (method.getName()) {
                    case "getArg" -> args[0].equals(0) ? page : main;
                    case "proceed" -> { after.run(); yield page; }
                    default -> throw new UnsupportedOperationException(method.getName());
                });
        installed.get().intercept(chain);
    }

    @Test public void onlyExplicitlyEnabledConfirmedOrdinaryRemovalsHaveAReason() throws Throwable {
        assertFalse(ConfigurationCatalog.settings().get(LocalOptions.FILTER_RECOVERY).transferable());
        assertEquals(EnumSet.of(ConfigurationCatalog.Feature.FEED_FILTER),
                ConfigurationCatalog.settings().get(LocalOptions.FILTER_RECOVERY).consumers);
        installed.get().intercept(createChain(page(1),main));
        enable();
        assertTrue(FilteredWorks.snapshot().isEmpty());
        var ad = new AwemeFixture(true,false,false,null,"广告",1000,2); ad.aid = "21";
        var live = new AwemeFixture(false,true,false,null,"直播",1000,2); live.aid = "22";
        var picture = new AwemeFixture(false,false,true,null,"图集",1000,2); picture.aid = "23";
        var motion = work(24,"实况照片",1);
        motion.isLivePhoto = 1;
        var keep = work(4,"保留",300);
        var filtered = new FeedItemListFixture(List.of(work(2,"过滤这条",1),ad,live,picture,motion,
                work(3,"新内容",1),keep));
        filtered.preloadAds = List.of(work(5,"预载",1));
        filtered.preloadAwemes = List.of(work(3,"重复预载",1),work(6,"仅预载",1));
        installed.get().intercept(createChain(filtered,main));
        assertEquals(List.of(keep),filtered.items);
        assertEquals(List.of(
                new FilteredWorks.Entry("2","作者2","过滤这条",FeedFilterPolicy.Reason.KEYWORD),
                new FilteredWorks.Entry("3","作者3","新内容",FeedFilterPolicy.Reason.MINIMUM_LIKES)),
                FilteredWorks.snapshot());
    }

    @Test public void guardFailureAndAReinsertedWorkNeverBecomeRecoveryEntries() throws Throwable {
        enable();
        var guarded = new FeedItemListFixture(List.of(work(1,"整页保护",1)));
        guarded.preloadAwemes = List.of(work(2,"仅预载",1));
        installed.get().intercept(createChain(guarded,main));
        assertEquals(1,guarded.items.size());
        assertTrue(guarded.preloadAwemes.isEmpty());
        var rejected = page(3);
        var original = rejected.items;
        assertThrows(IllegalStateException.class, () -> forward(rejected, () -> { throw new IllegalStateException(); }));
        assertSame(original,rejected.items);
        var replaced = page(4);
        forward(replaced,() -> replaced.items = List.of());
        var reinserted = page(5);
        forward(reinserted,() -> reinserted.items.add(work(5,"返回原列表",300)));
        var duplicate = new FeedItemListFixture(List.of(work(6,"旧数据",1),work(6,"新数据",150)));
        installed.get().intercept(createChain(duplicate,main));
        assertTrue(FilteredWorks.snapshot().isEmpty());
    }

    @Test public void onlyTheMainListReadbackDecidesWhetherAWorkCanBeRecovered() throws Throwable {
        enable();
        var filtered = page(3);
        filtered.preloadAwemes = List.of(work(5,"预载",1));
        forward(filtered, () -> filtered.preloadAwemes = List.of(work(9,"替换",100)));
        assertEquals(1,FilteredWorks.snapshot().size());
        assertEquals("3",FilteredWorks.snapshot().get(0).aid());
        assertEquals(Map.of(FeedFilterPolicy.Reason.MINIMUM_LIKES,1),
                FeedFilterPreview.recentBatches().get(0).ruleMatches);
    }

    @Test public void accountChangeClearAndDisableInvalidateInFlightResponses() throws Throwable {
        enable();
        installed.get().intercept(createChain(page(1),main));
        assertEquals(1,FilteredWorks.snapshot().size());
        forward(page(2),() -> uid="2");
        assertTrue(FilteredWorks.snapshot().isEmpty());
        forward(page(3),FilteredWorks::clear);
        forward(page(4),() -> { hook.setOptions(null); enable(); });
        assertTrue(FilteredWorks.snapshot().isEmpty());
        for (int id=10;id<33;id++) installed.get().intercept(createChain(page(id),main));
        installed.get().intercept(createChain(page(25),main));
        assertEquals(20,FilteredWorks.snapshot().size());
        assertEquals("25",FilteredWorks.snapshot().get(0).aid());
        assertEquals(20,FilteredWorks.snapshot().stream().map(FilteredWorks.Entry::aid).distinct().count());
        hook.setEnabled(false);
        hook.setEnabled(true);
        assertTrue(FilteredWorks.snapshot().isEmpty());
        uid="";
        installed.get().intercept(createChain(page(111),main));
        uid="1";
        assertTrue(FilteredWorks.snapshot().isEmpty());
    }

    @Test public void duplicateThatSurvivedCannotConsumeOneOfTheTwentyPlaces() throws Throwable {
        enable();
        var works = new java.util.ArrayList<AwemeFixture>();
        for (int i=1;i<=21;i++) works.add(work(i,"视频 "+i,1));
        works.add(work(1,"同一作品",150));
        installed.get().intercept(createChain(new FeedItemListFixture(works),main));
        var history = FilteredWorks.snapshot();
        assertEquals(20,history.size());
        assertEquals("2",history.get(0).aid());
        assertEquals("21",history.get(19).aid());
    }

    @Test public void onlyMainFeedIsTrackedAndGraceDoesNotInventARecoveryRecord() throws Throwable {
        hook.setOptions(new LocalOptions(Map.of(LocalOptions.FILTER_RECOVERY,true,LocalOptions.MINIMUM_LIKES_GRACE_HOURS,"6")));
        installed.get().intercept(createChain(page(3), new ApiResponseFixture("https://api.example/aweme/v1/follow/feed/")));
        var fresh = work(8,"新作品",0);
        fresh.createTime = System.currentTimeMillis()/1000-60;
        var page = new FeedItemListFixture(List.of(fresh,work(9,"保留",300)));
        installed.get().intercept(createChain(page,main));
        assertEquals(2,page.items.size());
        assertTrue(FilteredWorks.snapshot().isEmpty());
    }
}
