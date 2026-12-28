package com.douai.module.feature;

import android.database.Cursor;
import android.database.sqlite.SQLiteDatabase;
import android.view.View;

import com.douai.module.analytics.LocalAnalytics;

import org.junit.After;
import org.junit.Before;
import org.junit.Test;
import org.junit.runner.RunWith;
import org.robolectric.RobolectricTestRunner;
import org.robolectric.RuntimeEnvironment;
import org.robolectric.annotation.Config;

import java.io.File;
import java.util.ArrayList;
import java.util.List;

import static org.junit.Assert.*;

@RunWith(RobolectricTestRunner.class)
@Config(manifest = Config.NONE, sdk = 35)
public final class AnalyticsCollectHookTest {
    private LocalAnalytics store;
    private AnalyticsCollectHook hook;
    private final Data data = new Data("first");
    private final Requester sender = new Requester(data);
    private String first;

    @Before public void setup() {
        store = LocalAnalytics.get(RuntimeEnvironment.getApplication());
        store.clear();
        store.setEnabled(true);
        store.reactionAvailable("collect");
        hook = new AnalyticsCollectHook(store);
        first = visit("first");
    }

    @After public void close() {
        store.setEnabled(false);
        store.clear();
        store.close();
    }

    @Test public void onlyTheBoundFeedCollectIconSuppliesAnExplicitClick() {
        View icon = new View(RuntimeEnvironment.getApplication());
        icon.setId(0x7f0a204e);
        Listener listener = new Listener();
        listener.l0 = icon;
        listener.l2.LJIIIZ = data.aweme;
        assertSame(data.aweme, AnalyticsCollectHook.clickedWork(listener, icon, Icon.class));
        assertNull(AnalyticsCollectHook.clickedWork(listener, icon, Data.class));
        listener.$t = 2;
        assertNull(AnalyticsCollectHook.clickedWork(listener, icon, Icon.class));
        listener.$t = 3;
        View other = new View(icon.getContext());
        other.setId(icon.getId());
        assertNull(AnalyticsCollectHook.clickedWork(listener, other, Icon.class));
        icon.setId(View.NO_ID);
        assertNull(AnalyticsCollectHook.clickedWork(listener, icon, Icon.class));
    }

    @Test public void resultUsesTheOriginalVisitAndOnlyAnExactIconClickIsManual() {
        Callback ok = new Callback(sender, data);
        Callback failed = new Callback(sender, data);
        hook.stage(sender, data, true, data.aweme);
        hook.dispatch(sender, data, true, ok, failed);
        sender.LIZLLL.l0.LJIIJ = new Data("second");
        store.finishVisit(first, 1500, "selection_changed");
        visit("second");
        hook.success(ok, true, 0);
        hook.success(ok, true, 0);
        hook.failure(failed);
        assertEquals(List.of(first + ":work_collect:manual"), recorded());
    }

    @Test public void independentRequestsDoNotCollideOnEqualKotlinCallbackObjects() {
        Callback rejected = new Callback(sender, data);
        Callback error = new Callback(sender, data);
        hook.stage(sender, data, true, data.aweme);
        hook.dispatch(sender, data, true, rejected, error);
        Requester other = new Requester(data);
        Callback ok = new Callback(other, data);
        Callback otherError = new Callback(other, data);
        hook.stage(other, data, true, new Work("first"));
        hook.dispatch(other, data, true, ok, otherError);
        hook.failure(error);
        hook.success(rejected, true, 0);
        hook.success(ok, true, 0);
        assertEquals(List.of(first + ":work_collect:unknown"), recorded());
    }

    @Test public void queuedOppositeRequestRetainsTheClickAcrossAChangeOfCard() {
        Callback collect = new Callback(sender, data);
        Callback cancel = new Callback(sender, data);
        hook.stage(sender, data, true, data.aweme);
        hook.dispatch(sender, data, true, collect, new Callback(sender, data));
        hook.stage(sender, data, false, data.aweme);
        store.finishVisit(first, 1500, "selection_changed");
        visit("second");
        var pending = hook.success(collect, true, 0);
        hook.dispatch(sender, data, false, cancel, new Callback(sender, data));
        hook.discard(pending);
        hook.success(cancel, false, 0);
        assertEquals(List.of(first + ":work_collect:manual", first + ":work_uncollect:manual"), recorded());
    }

    @Test public void duplicateSuccessCannotEraseTheNextRequestsQueuedReversal() {
        Callback firstClick = new Callback(sender, data);
        hook.stage(sender, data, true, data.aweme);
        hook.dispatch(sender, data, true, firstClick, new Callback(sender, data));
        hook.success(firstClick, true, 0);
        Callback cancel = new Callback(sender, data);
        hook.stage(sender, data, false, data.aweme);
        hook.dispatch(sender, data, false, cancel, new Callback(sender, data));
        hook.stage(sender, data, true, data.aweme);
        hook.discard(hook.success(firstClick, true, 0));
        var pending = hook.success(cancel, false, 0);
        Callback again = new Callback(sender, data);
        hook.dispatch(sender, data, true, again, new Callback(sender, data));
        hook.discard(pending);
        hook.success(again, true, 0);
        assertEquals(List.of(first + ":work_collect:manual", first + ":work_uncollect:manual",
                first + ":work_collect:manual"), recorded());
    }

    @Test public void cleanupDoesNotDiscardAReplacementCreatedInsideTheCallback() {
        Callback firstClick = new Callback(sender, data);
        hook.stage(sender, data, true, data.aweme);
        hook.dispatch(sender, data, true, firstClick, new Callback(sender, data));
        hook.stage(sender, data, false, data.aweme);
        var pending = hook.success(firstClick, true, 0);
        hook.stage(sender, data, false, null);
        hook.discard(pending);
        Callback replacement = new Callback(sender, data);
        hook.dispatch(sender, data, false, replacement, new Callback(sender, data));
        hook.success(replacement, false, 0);
        assertEquals(List.of(first + ":work_collect:manual", first + ":work_uncollect:unknown"), recorded());
    }

    @Test public void unreturnedCallbacksAreBoundedAndCannotClaimNewerClicks() {
        List<Callback> callbacks = new ArrayList<>();
        for (int i = 0; i <= AnalyticsCollectHook.MAX_PENDING; i++) {
            Requester owner = new Requester(data);
            Callback callback = new Callback(owner, data);
            callbacks.add(callback);
            hook.stage(owner, data, true, data.aweme);
            hook.dispatch(owner, data, true, callback, new Callback(owner, data));
        }
        hook.success(callbacks.get(0), true, 0);
        assertTrue(recorded().isEmpty());
        hook.success(callbacks.get(callbacks.size() - 1), true, 0);
        assertEquals(List.of(first + ":work_collect:manual"), recorded());
    }

    @Test public void undeliveredClicksAreBoundedIndependentlyOfNetworkCallbacks() {
        List<Requester> owners = new ArrayList<>();
        for (int i = 0; i <= AnalyticsCollectHook.MAX_PENDING; i++) {
            Requester owner = new Requester(data);
            owners.add(owner);
            hook.stage(owner, data, true, data.aweme);
        }
        Requester expired = owners.get(0);
        Callback stale = new Callback(expired, data);
        hook.dispatch(expired, data, true, stale, new Callback(expired, data));
        hook.success(stale, true, 0);
        assertTrue(recorded().isEmpty());
        Requester latest = owners.get(owners.size() - 1);
        Callback ok = new Callback(latest, data);
        hook.dispatch(latest, data, true, ok, new Callback(latest, data));
        hook.success(ok, true, 0);
        assertEquals(List.of(first + ":work_collect:manual"), recorded());
    }

    @Test public void onlyTheLatestQueuedTargetSurvivesAndFailuresAreNotSuccess() {
        Callback bad = new Callback(sender, data);
        hook.stage(sender, data, true, data.aweme);
        hook.dispatch(sender, data, true, bad, new Callback(sender, data));
        hook.stage(sender, data, false, data.aweme);
        hook.stage(sender, data, true, data.aweme);
        hook.success(bad, true, 7);
        Callback stale = new Callback(sender, data);
        hook.dispatch(sender, data, false, stale, new Callback(sender, data));
        hook.success(stale, false, 0);
        Callback missingStatus = new Callback(sender, data);
        hook.stage(sender, data, true, data.aweme);
        hook.dispatch(sender, data, true, missingStatus, new Callback(sender, data));
        hook.success(missingStatus, true, null);
        assertTrue(recorded().isEmpty());
    }

    @Test public void mismatchedCallbackOrReboundResponseCannotConfirmCollection() {
        Callback wrong = new Callback(sender, data);
        hook.stage(sender, data, true, data.aweme);
        hook.dispatch(sender, data, true, wrong, new Callback(sender, data));
        hook.success(wrong, false, 0);
        Callback rebound = new Callback(sender, data);
        hook.stage(sender, data, true, data.aweme);
        hook.dispatch(sender, data, true, rebound, new Callback(sender, data));
        data.aweme = new Work("other");
        hook.success(rebound, true, 0);
        assertTrue(recorded().isEmpty());
    }

    @Test public void aFailedRequestDropsItsQueuedReversal() {
        Callback failed = new Callback(sender, data);
        hook.stage(sender, data, true, data.aweme);
        hook.dispatch(sender, data, true, new Callback(sender, data), failed);
        hook.stage(sender, data, false, data.aweme);
        hook.failure(failed);
        Callback cancel = new Callback(sender, data);
        hook.dispatch(sender, data, false, cancel, new Callback(sender, data));
        hook.success(cancel, false, 0);
        assertTrue(recorded().isEmpty());
    }

    @Test public void otherSurfacesParentEpisodesAndMismatchedDataNeverCount() {
        sender.LIZLLL.l0.LJIILIIL = "other";
        submit();
        sender.LIZLLL.l0.LJIILIIL = "feed_button";
        data.aweme.seriesHighlight = new Object();
        submit();
        data.aweme.seriesHighlight = null;
        data.aweme.lvideoBrief = new Brief();
        submit();
        data.aweme.lvideoBrief = null;
        sender.LIZLLL.l0.LJIIJ = new Data("first");
        submit();
        assertTrue(recorded().isEmpty());
    }

    private void submit() {
        Callback ok = new Callback(sender, data);
        hook.stage(sender, data, true, data.aweme);
        hook.dispatch(sender, data, true, ok, new Callback(sender, data));
        hook.success(ok, true, 0);
    }

    private String visit(String aid) {
        return store.beginVisit(store.generation(), aid, "short_video", "author", "作者",
                List.of("摄影"), false, 2000, "manual");
    }

    private List<String> recorded() {
        store.snapshot(7);
        File file = new File(RuntimeEnvironment.getApplication().getNoBackupFilesDir(), "douai-analytics/usage.db");
        List<String> records = new ArrayList<>();
        try (SQLiteDatabase db = SQLiteDatabase.openDatabase(file.getPath(), null, SQLiteDatabase.OPEN_READONLY);
             Cursor rows = db.rawQuery("SELECT token,feature,source FROM actions WHERE stage='success' ORDER BY id", null)) {
            while (rows.moveToNext()) records.add(rows.getString(0) + ":" + rows.getString(1) + ":" + rows.getString(2));
        }
        return records;
    }

    static final class Work {
        final String aid;
        Object seriesHighlight;
        Brief lvideoBrief;
        Work(String aid) { this.aid = aid; }
    }
    static final class Brief { final Object highLightInfo = new Object(); }
    static final class Icon { Work LJIIIZ; }
    static final class Listener {
        int $t = 3;
        View l0;
        final Icon l2 = new Icon();
    }
    public static final class Data {
        Work aweme;
        Data(String aid) { aweme = new Work(aid); }
        public String id() { return aweme.aid; }
    }
    static final class Client {
        String LJIILIIL = "feed_button";
        Data LJIIJ;
    }
    static final class Reference { final Client l0 = new Client(); }
    static final class Requester {
        final Reference LIZLLL = new Reference();
        Requester(Data data) { LIZLLL.l0.LJIIJ = data; }
    }
    static final class Callback {
        final Requester a;
        final Data b;
        Callback(Requester sender, Data data) { a = sender; b = data; }
        @Override public boolean equals(Object other) { return other instanceof Callback; }
        @Override public int hashCode() { return 0; }
    }
}
