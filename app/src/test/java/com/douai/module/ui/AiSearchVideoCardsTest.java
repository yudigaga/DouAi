package com.douai.module.ui;

import android.app.Activity;
import android.graphics.Bitmap;
import android.graphics.drawable.BitmapDrawable;
import android.view.View;
import android.widget.ImageView;
import android.widget.LinearLayout;
import android.widget.TextView;
import com.douai.module.feature.DouyinSearch;
import com.douai.module.feature.VideoCoverLoader;
import org.junit.Test;
import org.junit.runner.RunWith;
import org.robolectric.Robolectric;
import org.robolectric.RobolectricTestRunner;
import org.robolectric.annotation.Config;
import org.robolectric.annotation.GraphicsMode;
import org.robolectric.shadows.ShadowLooper;
import java.util.ArrayList;
import java.util.List;
import java.util.concurrent.AbstractExecutorService;
import java.util.concurrent.TimeUnit;
import java.util.concurrent.RejectedExecutionException;
import java.util.function.BooleanSupplier;
import static org.junit.Assert.*;

@RunWith(RobolectricTestRunner.class)
@Config(manifest = Config.NONE, sdk = 35)
public final class AiSearchVideoCardsTest {
    private static DouyinSearch.Item tutorial(String id) {
        return new DouyinSearch.Item(id, "蓝调时刻教程", "摄影师", "https://www.douyin.com/video/123",
                "视频摘要", "", List.of(), List.of(new DouyinSearch.Segment("曝光", "蓝调时刻的曝光", 78020, -1),
                new DouyinSearch.Segment("构图", "蓝调时刻的构图", 12500, 18000)));
    }

    @Test @GraphicsMode(GraphicsMode.Mode.NATIVE)
    public void expandingAndSelectingSectionsNeverRunsSearchAndOnlyTheLatestTargetStaysCurrent() throws Exception {
        Activity activity = Robolectric.buildActivity(Activity.class).setup().get();
        ManualExecutor worker = new ManualExecutor();
        AiSearchVideoCards cards = new AiSearchVideoCards(activity, worker, worker);
        List<Long> positions = new ArrayList<>();
        List<BooleanSupplier> tickets = new ArrayList<>();
        boolean[] active = {true};
        var query = new AiSearchVideoCards.Query("91", () -> active[0], (uid, aid, ms, current) -> {
            assertEquals("91", uid);
            assertEquals("123", aid);
            positions.add(ms);
            tickets.add(current);
            return true;
        });
        try {
            var pages = AiSearchVideoCards.snapshot(List.of(new DouyinSearch.Result("蓝调",
                    List.of(tutorial("123"), item("456", "只有摘要")))));
            assertEquals("", pages.get(0).items.get(0).summary);
            var group = cards.group(pages, null, null, query);
            LinearLayout host = new LinearLayout(activity);
            host.setOrientation(LinearLayout.VERTICAL);
            host.setPadding(16, 12, 16, 12);
            host.setBackgroundColor(android.graphics.Color.WHITE);
            cards.bind(host, group);
            assertNull(host.getChildAt(1).findViewWithTag("ai.chat.segments.toggle"));
            TextView toggle = host.findViewWithTag("ai.chat.segments.toggle");
            assertEquals("展开 2 个匹配片段", toggle.getText().toString());
            toggle.performClick();
            assertEquals("收起匹配片段", toggle.getText().toString());
            assertTrue(positions.isEmpty());
            cards.bind(host, group);
            toggle = host.findViewWithTag("ai.chat.segments.toggle");
            assertEquals("收起匹配片段", toggle.getText().toString());
            saveSegments(host);
            TextView first = host.findViewWithTag("ai.chat.segment.78020");
            assertEquals("01:18", first.getText().toString());
            first.performClick();
            assertTrue(tickets.get(0).getAsBoolean());
            host.findViewWithTag("ai.chat.segment.12500").performClick();
            assertEquals(List.of(78020L, 12500L), positions);
            assertFalse(tickets.get(0).getAsBoolean());
            assertTrue(tickets.get(1).getAsBoolean());
            host.findViewWithTag("ai.chat.video.card").performClick();
            assertFalse(tickets.get(1).getAsBoolean());
            assertEquals(2, positions.size());
            first.performClick();
            AiSearchVideoCards.beginQuery(query.opener());
            assertFalse(tickets.get(2).getAsBoolean());
            first.performClick();
            cards.close();
            assertTrue(tickets.get(3).getAsBoolean());
            active[0] = false;
            assertFalse(tickets.get(3).getAsBoolean());
            assertTrue(worker.tasks.isEmpty());
        } finally { cards.close(); activity.finish(); }
    }

    private static void saveSegments(LinearLayout card) throws java.io.IOException {
        String output = System.getenv("DOUAI_CHAT_SCREENSHOTS");
        if (output == null) return;
        java.io.File folder = new java.io.File(output);
        assertTrue(folder.isDirectory() || folder.mkdirs());
        int width = Math.round(360 * card.getResources().getDisplayMetrics().density);
        card.measure(View.MeasureSpec.makeMeasureSpec(width, View.MeasureSpec.EXACTLY),
                View.MeasureSpec.makeMeasureSpec(0, View.MeasureSpec.UNSPECIFIED));
        card.layout(0, 0, width, card.getMeasuredHeight());
        Bitmap bitmap = Bitmap.createBitmap(width, card.getHeight(), Bitmap.Config.ARGB_8888);
        try (var stream = new java.io.FileOutputStream(new java.io.File(folder, "search-segments.png"))) {
            card.draw(new android.graphics.Canvas(bitmap));
            assertTrue(bitmap.compress(Bitmap.CompressFormat.PNG, 100, stream));
        } finally { bitmap.recycle(); }
    }

    @Test public void missingOwnerExternalLinksAndChangedAccountsDoNotSupplySegmentJumps() {
        Activity activity = Robolectric.buildActivity(Activity.class).setup().get();
        ManualExecutor worker = new ManualExecutor();
        AiSearchVideoCards cards = new AiSearchVideoCards(activity, worker, worker);
        boolean[] active = {true};
        var query = new AiSearchVideoCards.Query("91", () -> active[0], (uid, aid, ms, current) -> {
            throw new AssertionError("Unexpected playback request");
        });
        try {
            List<DouyinSearch.Result> page = List.of(new DouyinSearch.Result("蓝调",
                    List.of(tutorial("123"), tutorial("link"))));
            LinearLayout host = new LinearLayout(activity);
            cards.bind(host, cards.group(page, null, null, new AiSearchVideoCards.Query("", () -> true, query.opener())));
            assertNull(host.findViewWithTag("ai.chat.segments.toggle"));
            var group = cards.group(page, null, null, query);
            cards.bind(host, group);
            assertNull(host.getChildAt(1).findViewWithTag("ai.chat.segments.toggle"));
            host.findViewWithTag("ai.chat.segments.toggle").performClick();
            active[0] = false;
            host.findViewWithTag("ai.chat.segment.78020").performClick();
            assertEquals(0, group.itemCount());
            assertNull(cards.group(page, null, null, query));
        } finally { cards.close(); activity.finish(); }
    }

    @Test public void aSecondSearchCanSupplySectionsForAnExistingCard() {
        Activity activity = Robolectric.buildActivity(Activity.class).setup().get();
        ManualExecutor worker = new ManualExecutor();
        AiSearchVideoCards cards = new AiSearchVideoCards(activity, worker, worker);
        List<String> opened = new ArrayList<>();
        var query = new AiSearchVideoCards.Query("91", () -> true,
                (uid, aid, ms, current) -> opened.add(aid + "-" + ms));
        try {
            var group = cards.group(List.of(new DouyinSearch.Result("教程", List.of(item("123", "只有摘要"))),
                    new DouyinSearch.Result("蓝调", List.of(tutorial("123")))), null, null, query);
            assertEquals(1, group.itemCount());
            LinearLayout host = new LinearLayout(activity);
            cards.bind(host, group);
            host.findViewWithTag("ai.chat.segments.toggle").performClick();
            host.findViewWithTag("ai.chat.segment.12500").performClick();
            assertEquals(List.of("123-12500"), opened);
        } finally { cards.close(); activity.finish(); }
    }

    @Test public void twoSearchesKeepDistinctTimesForOneWorkAndDeduplicateSharedBoundaries() {
        Activity activity = Robolectric.buildActivity(Activity.class).setup().get();
        ManualExecutor worker = new ManualExecutor();
        AiSearchVideoCards cards = new AiSearchVideoCards(activity, worker, worker);
        List<Long> clicks = new ArrayList<>();
        var query = new AiSearchVideoCards.Query("91", () -> true,
                (uid, aid, ms, current) -> clicks.add(ms));
        try {
            var other = new DouyinSearch.Item("123","曝光","","","", "",List.of(),List.of(
                    new DouyinSearch.Segment("机位","构图",12500,-1),
                    new DouyinSearch.Segment("测光","快门",59000,-1)));
            var group = cards.group(List.of(new DouyinSearch.Result("蓝调",List.of(tutorial("123"))),
                    new DouyinSearch.Result("测光",List.of(other))),null,null,query);
            assertEquals(1,group.itemCount());
            LinearLayout host = new LinearLayout(activity);
            cards.bind(host,group);
            TextView toggle = host.findViewWithTag("ai.chat.segments.toggle");
            assertTrue(toggle.getText().toString().contains("3 个"));
            toggle.performClick();
            host.findViewWithTag("ai.chat.segment.78020").performClick();
            host.findViewWithTag("ai.chat.segment.59000").performClick();
            assertEquals(List.of(78020L,59000L),clicks);
        } finally {cards.close();activity.finish();}
    }

    @Test public void queuedPageDoesNotSendThePreviousAccountsQueryAfterSwitching() {
        Activity activity = Robolectric.buildActivity(Activity.class).setup().get();
        ManualExecutor worker = new ManualExecutor();
        AiSearchVideoCards cards = new AiSearchVideoCards(activity, worker, worker);
        boolean[] active = {true};
        int[] requests = {0};
        var query = new AiSearchVideoCards.Query("91", () -> active[0], (uid, aid, ms, current) -> false);
        DouyinSearch bridge = new DouyinSearch() {
            @Override public Request prepare(String query, int limit) { throw new AssertionError(); }
            @Override public Request preparePage(String query, int limit, long offset, String searchId) {
                requests[0]++;
                return null;
            }
        };
        try {
            var group = cards.group(List.of(new DouyinSearch.Result("蓝调", List.of(tutorial("123")),
                    5, true, "sid")), bridge, null, query);
            group.loadMore();
            assertEquals(1, worker.tasks.size());
            active[0] = false;
            worker.runNext();
            ShadowLooper.idleMainLooper();
            assertEquals(0, requests[0]);
            assertEquals(0, group.itemCount());
        } finally { cards.close(); activity.finish(); }
    }

    @Test public void aNewPageCarriesItsOwnMatchingSectionsWithoutAnExtraQuery() {
        Activity activity = Robolectric.buildActivity(Activity.class).setup().get();
        ManualExecutor worker = new ManualExecutor();
        AiSearchVideoCards cards = new AiSearchVideoCards(activity, worker, worker);
        List<String> opened = new ArrayList<>();
        List<BooleanSupplier> tickets = new ArrayList<>();
        var query = new AiSearchVideoCards.Query("91", () -> true, (uid, aid, ms, current) -> {
            opened.add(aid + "-" + ms);
            tickets.add(current);
            return true;
        });
        DouyinSearch bridge = new DouyinSearch() {
            @Override public Request prepare(String query, int limit) { throw new AssertionError(); }
            @Override public Request preparePage(String query, int limit, long offset, String searchId) {
                assertEquals(5, offset);
                return new Request() {
                    @Override public Result run(long deadline) { return new Result(query, List.of(tutorial("456"))); }
                    @Override public void cancel() { }
                };
            }
        };
        try {
            var group = cards.group(List.of(new DouyinSearch.Result("蓝调", List.of(item("123", "第一条")),
                    5, true, "sid")), bridge, null, query);
            group.loadMore();
            worker.runNext();
            ShadowLooper.idleMainLooper();
            LinearLayout host = new LinearLayout(activity);
            cards.bind(host, group);
            host.findViewWithTag("ai.chat.segments.toggle").performClick();
            host.findViewWithTag("ai.chat.segment.12500").performClick();
            assertEquals(List.of("456-12500"), opened);
            assertTrue(tickets.get(0).getAsBoolean());
            group.close();
            assertFalse(tickets.get(0).getAsBoolean());
            assertTrue(worker.tasks.isEmpty());
        } finally { cards.close(); activity.finish(); }
    }

    @Test public void explicitNullAttributionNeverCapturesTheCurrentGeneration() throws Exception {
        Activity activity=Robolectric.buildActivity(Activity.class).setup().get();
        com.douai.module.analytics.LocalAnalytics store=com.douai.module.analytics.LocalAnalytics.get(activity);
        boolean before=store.isEnabled();store.setEnabled(true);
        ManualExecutor worker=new ManualExecutor();AiSearchVideoCards cards=new AiSearchVideoCards(activity,worker,worker);
        try {
            AiSearchVideoCards.Group group=cards.group(List.of(new DouyinSearch.Result("q",List.of(item("1","video")))),null,null);
            java.lang.reflect.Field attribution=group.getClass().getDeclaredField("analytics");attribution.setAccessible(true);
            assertNull(attribution.get(group));
        } finally {cards.close();store.setEnabled(before);activity.finish();}
    }    @Test public void aReboundFailedCoverStillOffersManualRetryAndCanRecover() {
        Activity activity = Robolectric.buildActivity(Activity.class).setup().get();
        ManualExecutor worker = new ManualExecutor();
        boolean[] available = {false};
        AiSearchVideoCards cards = new AiSearchVideoCards(activity, worker, worker, () -> new VideoCoverLoader.Request() {
            @Override public Bitmap load(List<String> urls) {
                if (!available[0]) throw new IllegalStateException("cover unavailable");
                return Bitmap.createBitmap(2, 2, Bitmap.Config.ARGB_8888);
            }
        });
        LinearLayout row = new LinearLayout(activity);
        activity.setContentView(row);
        try {
            DouyinSearch.Item item = new DouyinSearch.Item("1", "视频", "作者", "", "", "https://p.byteimg.com/a.jpg");
            AiSearchVideoCards.Group group = cards.group(List.of(new DouyinSearch.Result("q", List.of(item))), null);
            cards.bind(row, group);
            for (int attempt = 0; attempt < 2; attempt++) {
                worker.runNext(); ShadowLooper.idleMainLooper();
                ShadowLooper.idleMainLooper(1, TimeUnit.SECONDS);
            }
            cards.bind(row, group);
            ImageView rebound = (ImageView) ((LinearLayout) row.getChildAt(0)).getChildAt(0);
            assertTrue(rebound.hasOnClickListeners());
            assertEquals("封面加载失败，点按重试", rebound.getContentDescription());
            available[0] = true;
            assertTrue(rebound.performClick());
            worker.runNext(); ShadowLooper.idleMainLooper();
            assertTrue(rebound.getDrawable() instanceof BitmapDrawable);
            assertFalse(rebound.hasOnClickListeners());
            assertEquals("视频封面", rebound.getContentDescription());
        } finally { cards.close(); activity.finish(); }
    }

    @Test public void staggeredCoverFailuresKeepASeparateWakeupForTheLaterRetry() {
        Activity activity = Robolectric.buildActivity(Activity.class).setup().get();
        ManualExecutor worker = new ManualExecutor();
        java.util.Map<String, Integer> attempts = new java.util.HashMap<>();
        AiSearchVideoCards cards = new AiSearchVideoCards(activity, worker, worker, () -> new VideoCoverLoader.Request() {
            @Override public Bitmap load(List<String> urls) {
                int count = attempts.merge(urls.get(0), 1, Integer::sum);
                if (count == 1) throw new IllegalStateException("first attempt");
                return Bitmap.createBitmap(2, 2, Bitmap.Config.ARGB_8888);
            }
        });
        LinearLayout row = new LinearLayout(activity);
        activity.setContentView(row);
        try {
            List<DouyinSearch.Item> items = new ArrayList<>();
            for (int index = 0; index < 2; index++) items.add(new DouyinSearch.Item("" + index, "视频", "作者", "", "",
                    "https://p.byteimg.com/" + index + ".jpg"));
            cards.bind(row, cards.group(List.of(new DouyinSearch.Result("q", items)), null));
            worker.runNext(); ShadowLooper.idleMainLooper();
            ShadowLooper.idleMainLooper(100, TimeUnit.MILLISECONDS);
            worker.runNext(); ShadowLooper.idleMainLooper();
            ShadowLooper.idleMainLooper(700, TimeUnit.MILLISECONDS);
            worker.runNext(); ShadowLooper.idleMainLooper();
            ShadowLooper.idleMainLooper(100, TimeUnit.MILLISECONDS);
            worker.runNext(); ShadowLooper.idleMainLooper();
            assertEquals(2, attempts.get("https://p.byteimg.com/0.jpg").intValue());
            assertEquals(2, attempts.get("https://p.byteimg.com/1.jpg").intValue());
            for (int index = 0; index < 2; index++) {
                ImageView target = (ImageView) ((LinearLayout) row.getChildAt(index)).getChildAt(0);
                assertTrue(target.getDrawable() instanceof BitmapDrawable);
            }
        } finally { cards.close(); activity.finish(); }
    }

    @Test public void aBusyCoverExecutorRetainsDemandAndDrainsEveryVisibleRequest() {
        Activity activity = Robolectric.buildActivity(Activity.class).setup().get();
        ManualExecutor pages = new ManualExecutor();
        ManualExecutor covers = new ManualExecutor();
        int[] loads = {0};
        AiSearchVideoCards cards = new AiSearchVideoCards(activity, pages, covers, () -> new VideoCoverLoader.Request() {
            @Override public Bitmap load(List<String> urls) { loads[0]++; return Bitmap.createBitmap(2, 2, Bitmap.Config.ARGB_8888); }
        });
        LinearLayout host = new LinearLayout(activity);
        host.setOrientation(LinearLayout.VERTICAL);
        activity.setContentView(host);
        try {
            covers.rejectNext = true;
            List<LinearLayout> rows = new ArrayList<>();
            for (int index = 0; index < 8; index++) {
                LinearLayout row = new LinearLayout(activity);
                host.addView(row);
                rows.add(row);
                DouyinSearch.Item item = new DouyinSearch.Item(Integer.toString(index + 1), "视频", "作者", "", "",
                        "https://p.byteimg.com/" + index + ".jpg");
                cards.bind(row, cards.group(List.of(new DouyinSearch.Result("q", List.of(item))), null));
            }
            for (int round = 0; round < 30; round++) {
                covers.runNext();
                ShadowLooper.idleMainLooper();
                ShadowLooper.idleMainLooper(300, TimeUnit.MILLISECONDS);
            }
            assertEquals(8, loads[0]);
            for (LinearLayout row : rows) {
                ImageView cover = (ImageView) ((LinearLayout) row.getChildAt(0)).getChildAt(0);
                assertTrue(cover.getDrawable() instanceof BitmapDrawable);
            }
        } finally { cards.close(); activity.finish(); }
    }

    @Test public void stoppingPageRequestsKeepsOldCoversAndClearingRejectsTheirLateResults() {
        Activity activity = Robolectric.buildActivity(Activity.class).setup().get();
        ManualExecutor worker = new ManualExecutor();
        int[] loads = {0};
        AiSearchVideoCards cards = new AiSearchVideoCards(activity, worker, worker, () -> new VideoCoverLoader.Request() {
            @Override public Bitmap load(List<String> urls) { loads[0]++; return Bitmap.createBitmap(2, 2, Bitmap.Config.ARGB_8888); }
        });
        LinearLayout row = new LinearLayout(activity);
        activity.setContentView(row);
        try {
            DouyinSearch.Item item = new DouyinSearch.Item("1", "视频", "作者", "", "", "https://p.byteimg.com/a.jpg");
            cards.bind(row, cards.group(List.of(new DouyinSearch.Result("q", List.of(item))), null));
            ImageView target = (ImageView) ((LinearLayout) row.getChildAt(0)).getChildAt(0);
            cards.cancelPages();
            worker.runNext(); ShadowLooper.idleMainLooper();
            assertEquals(1, loads[0]);
            assertTrue(target.getDrawable() instanceof BitmapDrawable);
            cards.clear();
            assertNull(target.getDrawable());
        } finally { cards.close(); activity.finish(); }
    }
    @Test public void resultsRenderAfterTheAnswerAndOnlySafeVideoLinksAreClickable() {
        Activity activity = Robolectric.buildActivity(Activity.class).setup().get();
        ManualExecutor worker = new ManualExecutor();
        AiSearchVideoCards cards = new AiSearchVideoCards(activity, worker, worker);
        try {
            AiSearchVideoCards.Group group = cards.group(List.of(new DouyinSearch.Result("舞蹈", List.of(
                    item("123", "真实视频"), new DouyinSearch.Item("not-an-id", "坏地址", "作者", "javascript:alert(1)", "")))), null);
            LinearLayout row = new LinearLayout(activity);
            cards.bind(row, group);
            assertEquals(3, row.getChildCount());
            assertTrue(row.getChildAt(0).isClickable());
            assertFalse(row.getChildAt(1).isClickable());
            assertNotNull(row.findViewWithTag("ai.chat.videos.more"));
            assertEquals(0, worker.tasks.size());
        } finally { cards.close(); activity.finish(); }
    }

    @Test public void nextPageUsesItsReturnedCursorAndCancellationRejectsLateResults() throws Exception {
        Activity activity = Robolectric.buildActivity(Activity.class).setup().get();
        ManualExecutor worker = new ManualExecutor();
        AiSearchVideoCards cards = new AiSearchVideoCards(activity, worker, worker);
        List<Long> offsets = new ArrayList<>();
        DouyinSearch bridge = new DouyinSearch() {
            @Override public Request prepare(String query, int limit) { throw new AssertionError("Use pagination"); }
            @Override public Request preparePage(String query, int limit, long offset, String searchId) {
                offsets.add(offset);
                assertEquals("sid", searchId);
                return new Request() {
                    @Override public Result run(long deadline) { return new Result("舞蹈", List.of(item("2", "下一页")), 20, true, "sid"); }
                    @Override public void cancel() { }
                };
            }
        };
        try {
            AiSearchVideoCards.Group group = cards.group(List.of(new DouyinSearch.Result("舞蹈", List.of(item("1", "首屏")), 10, true, "sid")), bridge);
            group.loadMore();
            group.loadMore();
            assertEquals(1, worker.tasks.size());
            worker.runNext();
            ShadowLooper.idleMainLooper();
            assertEquals(List.of(10L), offsets);
            assertEquals(2, group.itemCount());
            group.loadMore();
            cards.cancelPending();
            worker.runNext();
            ShadowLooper.idleMainLooper();
            assertEquals(2, group.itemCount());
        } finally { cards.close(); activity.finish(); }
    }

    @Test public void snapshotDoesNotKeepUnboundedResultsOrUnsafeCovers() {
        DouyinSearch.Item unsafe = new DouyinSearch.Item("1", "标题", "作者", "https://www.douyin.com/video/1", "", "http://localhost/private");
        List<DouyinSearch.Result> source = new ArrayList<>();
        for (int index = 0; index < 3; index++) source.add(new DouyinSearch.Result("query" + index, List.of(unsafe)));
        List<DouyinSearch.Result> copied = AiSearchVideoCards.snapshot(source);
        assertEquals(2, copied.size());
        assertEquals("", copied.get(0).items.get(0).coverUrl);
        source.clear();
        assertEquals(2, copied.size());
        assertThrows(UnsupportedOperationException.class, () -> copied.clear());
    }

    @Test public void aServerPageKeepsAllReturnedItemsBeforeAdvancingItsCursor() {
        List<DouyinSearch.Item> items = new ArrayList<>();
        for (int index = 0; index < 17; index++) items.add(item(Integer.toString(index + 1), "视频" + index));
        DouyinSearch.Result page = new DouyinSearch.Result("query", items, 17, true, "sid");
        DouyinSearch.Result copy = AiSearchVideoCards.snapshot(List.of(page)).get(0);
        assertEquals(17, copy.items.size());
        assertEquals(17, copy.nextOffset);
        assertEquals("sid", copy.searchId);
        assertTrue(copy.hasMore);
        assertNotSame(page.items, copy.items);
    }

    @Test public void preservesTheFullSearchIdAndStopsRepeatedEmptyPages() {
        String searchId = "s".repeat(256);
        assertEquals(searchId, AiSearchVideoCards.snapshot(List.of(new DouyinSearch.Result(
                "query", List.of(item("1", "首屏")), 5, true, searchId))).get(0).searchId);
        Activity activity = Robolectric.buildActivity(Activity.class).setup().get();
        ManualExecutor worker = new ManualExecutor();
        AiSearchVideoCards cards = new AiSearchVideoCards(activity, worker, worker);
        int[] requests = {0};
        DouyinSearch bridge = new DouyinSearch() {
            @Override public Request prepare(String query, int limit) { throw new AssertionError("Use pagination"); }
            @Override public Request preparePage(String query, int limit, long offset, String sid) {
                requests[0]++;
                return new Request() {
                    @Override public Result run(long deadline) {
                        return new Result(query, List.of(item("1", "重复首屏")), offset + 5, true, sid);
                    }
                    @Override public void cancel() { }
                };
            }
        };
        try {
            AiSearchVideoCards.Group group = cards.group(List.of(new DouyinSearch.Result(
                    "query", List.of(item("1", "首屏")), 5, true, searchId)), bridge);
            for (int index = 0; index < 3; index++) {
                group.loadMore(); worker.runNext(); ShadowLooper.idleMainLooper();
            }
            assertEquals(2, requests[0]);
            assertEquals(1, group.itemCount());
            AiSearchVideoCards.Group unavailable = cards.group(List.of(new DouyinSearch.Result(
                    "query", List.of(item("2", "没有续页ID")), 5, true, "")), bridge);
            unavailable.loadMore();
            assertEquals(0, worker.tasks.size());
        } finally { cards.close(); activity.finish(); }
    }

    @Test public void aMismatchedResponseDoesNotAdvanceTheCurrentQueryCursor() {
        Activity activity = Robolectric.buildActivity(Activity.class).setup().get();
        ManualExecutor worker = new ManualExecutor();
        AiSearchVideoCards cards = new AiSearchVideoCards(activity, worker, worker);
        List<Long> offsets = new ArrayList<>();
        DouyinSearch bridge = new DouyinSearch() {
            @Override public Request prepare(String query, int limit) { throw new AssertionError("Use pagination"); }
            @Override public Request preparePage(String query, int limit, long offset, String sid) {
                offsets.add(offset);
                return new Request() {
                    @Override public Result run(long deadline) { return new Result("unrelated", List.of(item("2", "错误查询")), 99, true, sid); }
                    @Override public void cancel() { }
                };
            }
        };
        try {
            AiSearchVideoCards.Group group = cards.group(List.of(new DouyinSearch.Result(
                    "query", List.of(item("1", "首屏")), 5, true, "sid")), bridge);
            for (int index = 0; index < 2; index++) {
                group.loadMore(); worker.runNext(); ShadowLooper.idleMainLooper();
            }
            assertEquals(List.of(5L, 5L), offsets);
            assertEquals(1, group.itemCount());
        } finally { cards.close(); activity.finish(); }
    }

    private static DouyinSearch.Item item(String id, String title) {
        return new DouyinSearch.Item(id, title, "作者", "https://www.douyin.com/video/" + id, "");
    }
    private static final class ManualExecutor extends AbstractExecutorService {
        final List<Runnable> tasks = new ArrayList<>();
        boolean shutdown;
        boolean rejectNext;
        @Override public void execute(Runnable task) {
            if (rejectNext) { rejectNext = false; throw new RejectedExecutionException(); }
            tasks.add(task);
        }
        void runNext() { if (!tasks.isEmpty()) tasks.remove(0).run(); }
        @Override public void shutdown() { shutdown = true; }
        @Override public List<Runnable> shutdownNow() { shutdown = true; return List.of(); }
        @Override public boolean isShutdown() { return shutdown; }
        @Override public boolean isTerminated() { return shutdown; }
        @Override public boolean awaitTermination(long timeout, TimeUnit unit) { return shutdown; }
    }
}
