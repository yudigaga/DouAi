package com.douai.module.feature;

import android.app.Activity;
import android.app.AlertDialog;
import android.content.DialogInterface;
import java.lang.reflect.Field;
import java.util.List;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.TimeUnit;
import java.util.concurrent.atomic.AtomicInteger;
import org.junit.Rule;
import org.junit.Test;
import org.junit.rules.TemporaryFolder;
import org.junit.runner.RunWith;
import org.robolectric.Robolectric;
import org.robolectric.RobolectricTestRunner;
import org.robolectric.annotation.Config;
import org.robolectric.annotation.LooperMode;
import org.robolectric.shadows.ShadowAlertDialog;
import org.robolectric.shadows.ShadowLooper;

import static org.junit.Assert.*;

@RunWith(RobolectricTestRunner.class)
@Config(manifest = Config.NONE, sdk = 35)
@LooperMode(LooperMode.Mode.PAUSED)
public final class SavedPlacesTest {
    @Rule public TemporaryFolder folder = new TemporaryFolder();

    static class Anchor {
        int type = 2;
        String id = "poi-101";
        String extra = "{\"poi_id\":\"poi-101\"}";
    }
    static class Common { Anchor basicInfo = new Anchor(); }
    static class ListInfo { List<Anchor> anchorsInfo; }
    static class Address { String b = "海口市", e = "龙华区", f = "示例路 6 号"; }
    static class More { List<?> b; }
    static class Poi {
        String poiId = "poi-101", poiName = "海边书屋";
        boolean canJumpPoiListPage, isCandidate;
        More poiJsonStruct = new More();
        Address address = new Address();
    }
    static class Work {
        String desc = "周末逛书店";
        Anchor anchorInfo = new Anchor();
        Common commonAnchor;
        List<Anchor> anchors;
        ListInfo anchorList;
        Poi poiAnchorStruct = new Poi(), poiAnchorStructV2, poiStruct;
        public String getAid() { return "345"; }
        public Poi getPoiStruct() { return poiAnchorStruct; }
        public Poi getPoiAnchorStructV2() { return poiAnchorStructV2; }
    }

    @Test public void bothAnchorLayoutsRequireTheCurrentWorkAndExplicitPlaceIdentity() {
        Work work = new Work();
        SavedPlaces.Place expected = new SavedPlaces.Place("345", "poi-101", "海边书屋",
                "海口市", "龙华区", "示例路 6 号", "周末逛书店");
        assertEquals(expected, SavedPlaces.from(work, "345"));
        assertNull(SavedPlaces.from(work, "234"));
        work.anchorInfo = null;
        work.poiStruct = work.poiAnchorStruct;
        work.poiAnchorStruct = null;
        assertNull(SavedPlaces.from(work, "345"));
        work.commonAnchor = new Common();
        work.poiAnchorStructV2 = new Poi();
        assertEquals(expected, SavedPlaces.from(work, "345"));
        work.poiAnchorStructV2.address = null;
        assertEquals(expected, SavedPlaces.from(work, "345"));
        work.poiStruct = null;
        assertEquals("", SavedPlaces.from(work, "345").address());
        work.commonAnchor.basicInfo.extra = "{\"poi_id\":\"other\"}";
        assertNull(SavedPlaces.from(work, "345"));
        work.commonAnchor.basicInfo.extra = "broken";
        assertNull(SavedPlaces.from(work, "345"));
        work.commonAnchor.basicInfo = new Anchor();
        work.commonAnchor.basicInfo.type = 99;
        assertNull(SavedPlaces.from(work, "345"));
    }

    @Test public void ambiguityIsExcludedBeforeShowingAnySaveAction() {
        Work work = new Work();
        work.commonAnchor = new Common();
        work.poiAnchorStructV2 = new Poi();
        assertNotNull(SavedPlaces.from(work, "345"));
        work.poiAnchorStructV2.poiId = "poi-102";
        assertNull(SavedPlaces.from(work, "345"));
        work.poiAnchorStructV2 = new Poi();
        work.poiAnchorStructV2.address.f = "另一条街";
        assertNull(SavedPlaces.from(work, "345"));
        work.commonAnchor = null;
        work.poiAnchorStructV2 = null;
        work.poiStruct = new Poi();
        work.poiStruct.poiId = "poi-102";
        assertNull(SavedPlaces.from(work, "345"));
        work.poiStruct = null;
        work.poiAnchorStruct.canJumpPoiListPage = true;
        assertNull(SavedPlaces.from(work, "345"));
        work.poiAnchorStruct.canJumpPoiListPage = false;
        work.poiAnchorStruct.poiJsonStruct.b = List.of(new Object());
        assertNull(SavedPlaces.from(work, "345"));
        work.poiAnchorStruct.poiJsonStruct.b = null;
        work.anchors = List.of(new Anchor(), new Anchor());
        assertNull(SavedPlaces.from(work, "345"));
        work.anchors = List.of(new Anchor());
        work.anchorList = new ListInfo();
        work.anchorList.anchorsInfo = List.of(new Anchor());
        assertNotNull(SavedPlaces.from(work, "345"));
        work.anchorList.anchorsInfo.get(0).id = "poi-999";
        assertNull(SavedPlaces.from(work, "345"));
        work.anchorList = null;
        work.poiAnchorStruct.poiName = " ";
        assertNull(SavedPlaces.from(work, "345"));
    }

    @Test public void sameIdCachedPoiCannotHideNewMultiStoreOrChangedAnchorDetails() {
        Work work = new Work();
        work.commonAnchor = new Common();
        work.poiAnchorStructV2 = new Poi();
        String valid = "{\"poi_id\":\"poi-101\",\"poi_name\":\"海边书屋\",\"address_info\":{\"city\":\"海口市\","
                + "\"district\":\"龙华区\",\"address\":\"示例路 6 号\"},\"ext_json\":{\"indirect_poi_list\":[]}}";
        for (Anchor anchor : List.of(work.anchorInfo, work.commonAnchor.basicInfo)) {
            anchor.extra = valid.replace("\"示例路 6 号\"", "null");
            assertNotNull(SavedPlaces.from(work, "345"));
            anchor.extra = valid;
            assertNotNull(SavedPlaces.from(work, "345"));
            for (String changed : List.of(valid.replace("[]", "[{\"poi_id\":\"poi-102\"}]"),
                    valid.replace("海边书屋", "另一家店"), valid.replace("海口市", "三亚市"),
                    valid.replace("龙华区", "秀英区"), valid.replace("6 号", "7 号"))) {
                anchor.extra = changed;
                assertNull(SavedPlaces.from(work, "345"));
            }
            anchor.extra = valid;
        }
    }

    @Test public void mergeByPlaceIdRetainsNotesAndDistinctKnownWorksWithAccountIsolation() {
        SavedPlaces.Place first = SavedPlaces.from(new Work(), "345");
        SavedPlaces.Place second = new SavedPlaces.Place("456", "poi-101", "海边书屋", "", "", "", "新书到店");
        SavedPlaces.Place other = new SavedPlaces.Place("567", "poi-102", "海边书屋", "三亚市", "", "", "同名书店");
        try (SavedPlaceStore store = new SavedPlaceStore(folder.getRoot(), "42")) {
            assertTrue(store.save(first, () -> true));
            assertTrue(store.note("poi-101", "二楼有露台", () -> true));
            assertTrue(store.save(second, () -> true));
            assertTrue(store.save(second, () -> true));
            assertTrue(store.save(other, () -> true));
            assertEquals(2, store.list().size());
            assertEquals(2, store.list().get(1).count());
            assertEquals("二楼有露台", store.list().get(1).note());
            assertEquals(first.address(), store.list().get(1).address());
        }
        try (SavedPlaceStore account = new SavedPlaceStore(folder.getRoot(), "43");
             SavedPlaceStore original = new SavedPlaceStore(folder.getRoot(), "42")) {
            assertTrue(account.list().isEmpty());
            assertTrue(account.save(first, () -> true));
            assertEquals("", account.list().get(0).note());
            assertEquals(List.of("456", "345"), original.sources("poi-101").stream()
                    .map(SavedPlaceStore.Source::aid).toList());
            AtomicInteger checks = new AtomicInteger();
            assertFalse(original.delete("poi-101", () -> checks.incrementAndGet() == 1));
            assertEquals(2, original.sources("poi-101").size());
            assertTrue(original.delete("poi-101", () -> true));
            assertTrue(original.sources("poi-101").isEmpty());
            assertEquals("poi-102", original.list().get(0).id());
            assertEquals(1, account.sources("poi-101").size());
        }
    }

    @Test public void confirmationRechecksTheDisplayedWorkAndAccountBeforeAnyWrite() throws Exception {
        Activity owner = Robolectric.buildActivity(Activity.class).setup().visible().get();
        Field active = HostTargets.field(NativeFollowLists.class, "active");
        Object original = active.get(null);
        String[] uid = {"321"};
        NativeFollowLists accounts = new NativeFollowLists(() -> new NativeFollowLists.Account(uid[0], "sec"),
                (kind, query) -> { throw new IllegalStateException(); }, null);
        active.set(null, accounts);
        ExecutorService executor = (ExecutorService) HostTargets.field(SavedPlaces.class, "IO").get(null);
        Work work = new Work();
        SavedPlaces.Place snapshot = SavedPlaces.from(work, "345");
        java.io.File directory = new java.io.File(owner.getNoBackupFilesDir(), "douai-places");
        try (SavedPlaceStore store = new SavedPlaceStore(directory, uid[0])) {
            for (int i = 0; i < 3; i++) {
                SavedPlaces.confirm(owner, snapshot, () -> snapshot.equals(SavedPlaces.from(work, "345")));
                AlertDialog dialog = ShadowAlertDialog.getLatestAlertDialog();
                assertTrue(dialog.isShowing());
                if (i == 0) work.anchorInfo.type = 5;
                if (i == 1) uid[0] = "654";
                dialog.getButton(DialogInterface.BUTTON_POSITIVE).performClick();
                ShadowLooper.idleMainLooper();
                executor.submit(() -> { }).get(5, TimeUnit.SECONDS);
                ShadowLooper.idleMainLooper();
                assertEquals(i == 2 ? 1 : 0, store.list().size());
                work.anchorInfo.type = 2;
                uid[0] = "321";
            }
        } finally {
            accounts.close();
            active.set(null, original);
            owner.finish();
        }
    }
}
