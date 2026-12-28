package com.douai.module.feature;

import android.database.Cursor;
import android.database.sqlite.SQLiteDatabase;
import android.os.Bundle;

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
import java.util.Map;
import java.util.UUID;

import static org.junit.Assert.*;

@RunWith(RobolectricTestRunner.class)
@Config(manifest = Config.NONE, sdk = 35)
public final class AnalyticsImShareHookTest {
    private LocalAnalytics store;
    private AnalyticsImShareHook hook;
    private final SharePackage pkg = new SharePackage("101");
    private final Object friend = new Object(), group = new Object();
    private final List<Object> targets = List.of(friend, group);
    private final Widget widget = new Widget(pkg);
    private final Session session = new Session(pkg, targets);
    private String token;

    @Before public void setup() throws Exception {
        store = LocalAnalytics.get(RuntimeEnvironment.getApplication());
        store.clear();
        store.setEnabled(true);
        store.reactionAvailable("share_im");
        hook = new AnalyticsImShareHook(store, ShareContent.class, Message.class.getMethod("session", Message.class));
        token = visit("101");
    }

    @After public void close() {
        store.setEnabled(false);
        store.clear();
        store.close();
    }

    @Test public void panelConfirmationAloneDoesNotCountAndLaterDispatchKeepsTheOriginalVisit() throws Exception {
        hook.confirm(widget, targets);
        assertTrue(rows().isEmpty());
        store.finishVisit(token, 1000, "selection_changed");
        visit("202");
        hook.begin(pkg, session, new Send(widget, targets));
        assertTrue(rows().isEmpty());
        Ordinary callback = new Ordinary(pkg, friend);
        hook.result(callback, new Message(session, 21, 1), false, true);
        hook.result(callback, new Message(session, 22, 1), false, true);
        assertCounts("manual", 1, 1);
    }

    @Test public void multipleTargetsAndAppendedTextUseOneSessionAndOnlyActualWorkReceipts() throws Exception {
        start();
        Ordinary first = new Ordinary(pkg, friend);
        Mixed second = new Mixed(session, group);
        Message text = new Message(session, 101, 1);
        text.contentObj = new Object();
        hook.result(first, text, false, false);
        hook.result(second, text, true, true);
        assertTrue(rows().isEmpty());
        hook.result(first, new Message(session, 102, 1), false, true);
        hook.result(second, new Message(session, 103, 2), true, true);
        hook.result(second, new Message(session, 103, 2), true, false);
        assertCounts("manual", 1, 2);
    }

    @Test public void localStatusSelfOnlyAndMissingServerIdDoNotQualify() throws Exception {
        for (String code : List.of("4", "3", "1", "")) {
            Message message = new Message(new Session(pkg, targets), 1, 1);
            message.localExt = code.isEmpty() ? Map.of() : Map.of("s:send_response_extra_code", code);
            assertUnconfirmed(message);
        }
        Message local = new Message(new Session(pkg, targets), 2, 1);
        local.msgStatus = 1;
        assertUnconfirmed(local);
        assertUnconfirmed(new Message(new Session(pkg, targets), 0, 1));
        assertUnconfirmed(new Message(new Session(pkg, targets), 3, 3));
    }

    private void assertUnconfirmed(Message message) {
        hook.begin(pkg, message.context, null);
        hook.result(new Ordinary(pkg, friend), message, false, true);
        assertTrue(rows().isEmpty());
    }

    @Test public void panelFocusLossAndDuplicateRecipientDoNotChangeMessageOwnership() {
        store.finishVisit(token, 900, "window_covered");
        List<Object> duplicate = List.of(friend, friend);
        Session current = new Session(pkg, duplicate);
        hook.confirm(widget, duplicate);
        hook.begin(pkg, current, new Send(widget, duplicate));
        Ordinary callback = new Ordinary(pkg, friend);
        hook.result(callback, new Message(current, 53, 1), false, true);
        hook.result(callback, new Message(current, 54, 1), false, true);
        assertCounts("manual", 1, 1);
    }

    @Test public void aSecondConfirmedShareOfTheSameWorkHasItsOwnSession() {
        start();
        Session next = new Session(pkg, targets);
        hook.confirm(widget, targets);
        hook.begin(pkg, next, new Send(widget, targets));
        hook.result(new Ordinary(pkg, friend), new Message(next, 100, 1), false, true);
        hook.result(new Ordinary(pkg, friend), new Message(session, 101, 1), false, true);
        assertCounts("manual", 2, 2);
    }

    @Test public void failedWorkDoesNotConsumeAnotherTargetsSuccess() throws Exception {
        start();
        Mixed failed = new Mixed(session, friend);
        hook.result(failed, new Message(session, 25, 1), true, false);
        hook.result(failed, new Message(session, 25, 1), true, true);
        assertTrue(rows().isEmpty());
        hook.result(new Ordinary(pkg, group), new Message(session, 26, 2), false, true);
        assertCounts("manual", 1, 1);
    }

    @Test public void anotherPackageTargetSessionOrParentEpisodeCannotSupplyAttribution() throws Exception {
        start();
        Session other = new Session(pkg, targets);
        Ordinary callback = new Ordinary(pkg, friend);
        hook.result(new Ordinary(new SharePackage("101"), friend), new Message(session, 1, 1), false, true);
        hook.result(new Ordinary(pkg, new Object()), new Message(session, 2, 1), false, true);
        hook.result(new Mixed(other, friend), new Message(session, 3, 1), true, true);
        hook.result(callback, new Message(other, 4, 1), false, true);
        Message parent = new Message(session, 5, 1);
        parent.contentObj = new ShareContent("999");
        hook.result(callback, parent, false, true);
        pkg.extras.putString("item_id_string", "101:1");
        hook.result(callback, new Message(session, 6, 1), false, true);
        assertTrue(rows().isEmpty());
    }

    @Test public void directDispatchHasUnknownSourceAndDuplicateServerIdIsNotAnotherTarget() throws Exception {
        hook.begin(pkg, session, null);
        hook.result(new Ordinary(pkg, friend), new Message(session, 200, 1), false, true);
        hook.result(new Ordinary(pkg, group), new Message(session, 200, 2), false, true);
        assertCounts("unknown", 1, 1);
    }

    @Test public void twoSelectionsResolvingToOneConversationAreOneAcceptedTarget() throws Exception {
        start();
        Message first = new Message(session, 211, 1);
        Message second = new Message(session, 212, 1);
        first.conversationId = second.conversationId = "temporary-conversation";
        hook.result(new Ordinary(pkg, friend), first, false, true);
        hook.result(new Ordinary(pkg, group), second, false, true);
        assertCounts("manual", 1, 1);
    }

    @Test public void taggedWireIdRequiresBothRawIdsAndTheExactSharedItem() throws Exception {
        pkg.extras.putString("a:share_item_id", "101");
        pkg.extras.putString("item_id_string", "101:1");
        start();
        Message item = new Message(session, 413, 1);
        hook.result(new Ordinary(pkg, friend), item, false, true);
        assertTrue(rows().isEmpty());
        item.contentObj = new ShareContent("101:1");
        hook.result(new Ordinary(pkg, friend), item, false, true);
        assertCounts("manual", 1, 1);
    }

    @Test public void restartingRecordingInvalidatesAnOutstandingPanelConfirmation() throws Exception {
        hook.confirm(widget, targets);
        store.setEnabled(false);
        store.setEnabled(true);
        visit("101");
        hook.begin(pkg, session, new Send(widget, targets));
        hook.result(new Ordinary(pkg, friend), new Message(session, 900, 1), false, true);
        assertTrue(rows().isEmpty());
    }

    @Test public void panelCommandCannotBorrowASelectionFromAnotherShare() throws Exception {
        hook.confirm(widget, targets);
        hook.begin(pkg, session, new Send(widget, new ArrayList<>(targets)));
        hook.result(new Ordinary(pkg, friend), new Message(session, 99, 1), false, true);
        assertTrue(rows().isEmpty());
    }

    @Test public void evictedSessionOnlyAcceptsTheOriginalCallbackAndMessageUuid() throws Exception {
        start();
        Ordinary callback = new Ordinary(pkg, friend);
        Message message = new Message(session, 300, 1);
        hook.sending(callback, message, false);
        assertTrue(rows().isEmpty());
        message.evicted = true;
        hook.result(new Ordinary(pkg, friend), message, false, true);
        Message unrelated = new Message(session, 301, 1);
        unrelated.evicted = true;
        hook.result(callback, unrelated, false, true);
        hook.result(new Ordinary(pkg, group), unrelated, false, true);
        assertTrue(rows().isEmpty());
        visit("202");
        hook.result(callback, message, false, true);
        assertCounts("manual", 1, 1);
    }

    private void start() {
        hook.confirm(widget, targets);
        hook.begin(pkg, session, new Send(widget, targets));
    }

    private String visit(String aid) {
        return store.beginVisit(store.generation(), aid, "short_video", "author", "作者",
                List.of("摄影"), false, 2500, "manual");
    }

    private void assertCounts(String source, int sessions, int successes) {
        List<String> rows = rows();
        assertEquals(rows.toString(), sessions + successes, rows.size());
        assertEquals(sessions, rows.stream().filter(r -> r.equals(token + ":work_share_im:" + source)).count());
        assertEquals(successes, rows.stream().filter(r -> r.equals(token + ":work_share_target:" + source)).count());
    }

    private List<String> rows() {
        store.snapshot(7);
        File file = new File(RuntimeEnvironment.getApplication().getNoBackupFilesDir(), "douai-analytics/usage.db");
        List<String> records = new ArrayList<>();
        try (SQLiteDatabase db = SQLiteDatabase.openDatabase(file.getPath(), null, SQLiteDatabase.OPEN_READONLY);
             Cursor cursor = db.rawQuery("SELECT token,feature,source FROM actions WHERE stage='success' ORDER BY id", null)) {
            while (cursor.moveToNext()) records.add(cursor.getString(0) + ":" + cursor.getString(1) + ":" + cursor.getString(2));
        }
        return records;
    }

    static final class SharePackage {
        String itemType = "aweme";
        final Bundle extras = new Bundle();
        SharePackage(String aid) {
            extras.putString("platform", "chat_head");
            extras.putString("aid", aid);
            extras.putString("item_id_string", aid);
        }
    }
    static final class Session {
        final String z = UUID.randomUUID().toString();
        final SharePackage A;
        final List<Object> C;
        Session(SharePackage pkg, List<Object> targets) { A = pkg; C = new ArrayList<>(targets); }
    }
    static final class Widget {
        final Binding b;
        Widget(SharePackage pkg) { b = new Binding(pkg); }
    }
    static final class Binding {
        final SharePackage LIZ;
        Binding(SharePackage pkg) { LIZ = pkg; }
    }
    static final class Send {
        final Widget l0;
        final List<Object> l1;
        Send(Widget widget, List<Object> targets) { l0 = widget; l1 = targets; }
    }
    static final class ShareContent {
        final String itemId;
        ShareContent(String aid) { itemId = aid; }
    }
    public static final class Message {
        String conversationId;
        String uuid = UUID.randomUUID().toString();
        final long msgId;
        final int conversationType;
        int msgStatus = 2;
        Map<String, String> localExt = Map.of("s:send_response_extra_code", "0");
        Object contentObj = new ShareContent("101");
        final Session context;
        Message(Session context, long id, int conversationType) {
            this.context = context;
            this.msgId = id;
            this.conversationType = conversationType;
        }
        boolean evicted;
        public static String session(Message message) { return message.evicted ? null : message.context.z; }
    }
    static final class Ordinary {
        final SharePackage d;
        final Object e;
        Ordinary(SharePackage pkg, Object contact) { d = pkg; e = contact; }
    }
    static final class Mixed {
        final Session a;
        final SharePackage b;
        final Object d;
        Mixed(Session context, Object contact) { a = context; b = context.A; d = contact; }
    }
}
