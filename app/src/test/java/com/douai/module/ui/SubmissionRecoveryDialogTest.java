package com.douai.module.ui;

import android.app.Activity;
import android.app.AlertDialog;
import android.content.Context;
import android.content.SharedPreferences;
import android.view.View;
import android.view.ViewGroup;
import android.widget.ListView;
import android.widget.TextView;
import com.douai.module.config.AutomationHistoryStore;
import com.douai.module.config.SubmissionLedger;
import org.json.JSONObject;
import org.junit.After;
import org.junit.Before;
import org.junit.Test;
import org.junit.runner.RunWith;
import org.robolectric.Robolectric;
import org.robolectric.RobolectricTestRunner;
import org.robolectric.annotation.Config;
import org.robolectric.shadows.ShadowDialog;
import org.robolectric.shadows.ShadowLooper;
import java.util.Arrays;
import java.util.Collections;
import java.util.Map;
import java.util.concurrent.CountDownLatch;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;
import java.util.concurrent.TimeUnit;
import java.util.concurrent.atomic.AtomicInteger;
import java.util.concurrent.atomic.AtomicReference;
import static org.junit.Assert.*;

@RunWith(RobolectricTestRunner.class)
@Config(manifest = Config.NONE, sdk = 35)
public final class SubmissionRecoveryDialogTest {
    private Activity activity;
    private ExecutorService worker;
    private SubmissionRecoveryDialog page;
    private SharedPreferences preferences;
    private SubmissionLedger ledger;
    private final AtomicReference<String> account = new AtomicReference<>("1");
    private final String id = SubmissionLedger.identity("comment:1:video");

    @Before public void setUp() {
        activity = Robolectric.buildActivity(Activity.class).setup().get();
        worker = Executors.newSingleThreadExecutor();
        preferences = activity.getSharedPreferences(SubmissionLedger.COMMENT_FILE, Context.MODE_PRIVATE);
        preferences.edit().clear().commit();
        ledger = new SubmissionLedger(preferences, SubmissionLedger.DEFAULT_CAPACITY);
        new AutomationHistoryStore(activity).clear(AutomationHistoryStore.COMMENT);
        for (String name : Arrays.asList(SubmissionLedger.REPLY_FILE, "douai_comment_reply_ledger", "douai_danmaku_reply_ledger"))
            activity.getSharedPreferences(name, Context.MODE_PRIVATE).edit().clear().commit();
    }
    @After public void tearDown() {
        if (page != null) { page.close(); page.dialog().dismiss(); }
        worker.shutdownNow(); activity.finish();
    }

    @Test public void openingOnlyReadsAndRequiresTwoExplicitConfirmationsToRelease() throws Exception {
        previousReservation();
        SharedPreferences legacy = activity.getSharedPreferences("douai_comment_state", 0);
        legacy.edit().clear().putBoolean("comment:1:video", true).putBoolean("comment:2:video", true).commit();
        open();
        assertTrue(ledger.contains(id));
        ListView list = page.dialog().getWindow().getDecorView().findViewWithTag("submission.records");
        assertEquals(1, list.getAdapter().getCount());
        list.getAdapter().getView(0, null, list).performClick();
        AlertDialog choice = (AlertDialog) ShadowDialog.getLatestDialog();
        choice.getButton(AlertDialog.BUTTON_NEUTRAL).performClick();
        ShadowLooper.idleMainLooper();
        assertTrue(ledger.contains(id));
        AlertDialog confirmation = (AlertDialog) ShadowDialog.getLatestDialog();
        confirmation.getButton(AlertDialog.BUTTON_POSITIVE).performClick(); drain();
        assertFalse(ledger.contains(id));
        assertFalse(legacy.contains("comment:1:video"));
        assertTrue(legacy.contains("comment:2:video"));
        assertTrue(text(page.dialog().getWindow().getDecorView()).contains("未补发"));
    }

    @Test public void accountChangeAfterPreviewCannotModifyTheOldAccount() throws Exception {
        previousReservation(); open();
        ListView list = page.dialog().getWindow().getDecorView().findViewWithTag("submission.records");
        list.getAdapter().getView(0, null, list).performClick();
        AlertDialog choice = (AlertDialog) ShadowDialog.getLatestDialog();
        account.set("2"); choice.getButton(AlertDialog.BUTTON_NEUTRAL).performClick(); drain();
        assertTrue(ledger.contains(id));
    }

    @Test public void activeProcessReservationHasNoRecoveryAction() throws Exception {
        ledger.reserve(id, "one", System.currentTimeMillis() - 500_000, SubmissionLedger.accountScope("1"));
        open();
        ListView list = page.dialog().getWindow().getDecorView().findViewWithTag("submission.records");
        View row = list.getAdapter().getView(0, null, list);
        assertTrue(text(row).contains("保留防重")); row.performClick();
        assertSame(page.dialog(), ShadowDialog.getLatestDialog()); assertTrue(ledger.contains(id));
    }

    @Test public void legacyAttributionDoesNotAcceptOtherAccountsOrCommentReplies() {
        AutomationHistoryStore.Entry own = history("comment:1:video:uuid", "comment", "video");
        AutomationHistoryStore.Entry other = history("comment:2:video:uuid", "comment", "video");
        AutomationHistoryStore.Entry unrelated = history("comment:1:video:uuid", "comment_reply", "video");
        Map<String, String> matches = SubmissionRecoveryDialog.historyNames(Arrays.asList(own, other, unrelated), "comment", "1");
        assertEquals(Collections.singleton(id), matches.keySet());
        assertTrue(SubmissionRecoveryDialog.historyNames(Collections.singletonList(own), "comment", "2").isEmpty());
    }

    @Test public void aPageCreatedInDarkModeCanReturnToLightWithoutKeepingWhiteText() throws Exception {
        org.robolectric.RuntimeEnvironment.setQualifiers("+night");
        open();
        TextView summary = page.dialog().getWindow().getDecorView().findViewWithTag("submission.summary");
        ModuleTheme.bind(summary);
        assertEquals(0xFFF2F2F2, summary.getCurrentTextColor());
        org.robolectric.RuntimeEnvironment.setQualifiers("+notnight");
        ModuleTheme.bind(summary);
        assertEquals(android.graphics.Color.rgb(31, 39, 45), summary.getCurrentTextColor());
    }

    @Test public void replyTabsFilterAllFourSourcesAndKeepOnlyAccountCheckedNames() throws Exception {
        SubmissionLedger messages = new SubmissionLedger(activity.getSharedPreferences(SubmissionLedger.REPLY_FILE, 0), 10);
        String scope = SubmissionLedger.accountScope("1");
        messages.reserve(SubmissionLedger.identity("1:room:101"), "one", 1000, scope, 0);
        messages.reserve(SubmissionLedger.identity("1:chat:102"), "two", 2000, scope);
        messages.reserve(SubmissionLedger.identity("1:unlisted:103"), "three", 3000, scope);
        messages.reserve(SubmissionLedger.identity("2:else:104"), "four", 4000, SubmissionLedger.accountScope("2"), 1);
        var store = new AutomationHistoryStore(activity);
        store.upsert(history("1:chat:102", "reply", "chat")
                .withLocation(new AutomationHistoryStore.Location("1", "", "", "", "chat", "102", 1)));
        seedNotice("comment", "1", "701", 5000, "unknown");
        seedNotice("danmaku", "1", "702", 6000, "submitted");
        seedNotice("danmaku", "2", "703", 7000, "unknown");
        store.upsert(history("try-701", "comment_reply", "work")
                .withLocation(new AutomationHistoryStore.Location("1", "work", "701", "parent", "", "701")));
        store.upsert(history("try-702", "danmaku_reply", "work")
                .withLocation(new AutomationHistoryStore.Location("2", "work", "", "", "", "702")));
        openReplies();
        assertEquals(5, records().getAdapter().getCount());
        assertTrue(row(0).contains("弹幕回复"));
        assertFalse(row(0).contains("作者"));
        assertTrue(row(1).contains("评论回复 · 作者"));
        assertTrue(row(2).contains("类型未记录"));
        for (String channel : Arrays.asList("PRIVATE", "GROUP", "COMMENT", "DANMAKU")) {
            filter(channel);
            assertEquals(1, records().getAdapter().getCount());
        }
        filter("GROUP");
        assertTrue(row(0).contains("群聊 · 作者"));
        filter("ALL");
        assertEquals(5, records().getAdapter().getCount());
        store.clear(AutomationHistoryStore.REPLY);
        page.dialog().getButton(AlertDialog.BUTTON_NEUTRAL).performClick();
        drain();
        assertEquals(5, records().getAdapter().getCount());
        assertFalse(row(1).contains("作者"));
    }

    @Test public void danmakuAndCommentReconciliationAreSeparateAndRefreshTheSelectedTab() throws Exception {
        SharedPreferences comments = seedNotice("comment", "1", "700", 1000, "unknown");
        SharedPreferences bullets = seedNotice("danmaku", "1", "700", 2000, "submitted");
        openReplies();
        filter("DANMAKU");
        chooseNotice(AlertDialog.BUTTON_NEUTRAL);
        assertTrue(bullets.contains("incoming.1.700"));
        confirmNotice();
        assertEquals(0, records().getAdapter().getCount());
        assertFalse(bullets.contains("incoming.1.700"));
        assertTrue(comments.contains("incoming.1.700"));
        filter("COMMENT");
        chooseNotice(AlertDialog.BUTTON_POSITIVE);
        confirmNotice();
        assertEquals(1, records().getAdapter().getCount());
        assertTrue(row(0).contains("发送成功"));
        assertTrue(row(0).contains("保留防重"));
        assertEquals("sent", new JSONObject(comments.getString("incoming.1.700", "")).getString("status"));
    }

    @Test public void replySecondConfirmationRejectsAccountSwitchOrChangedDelivery() throws Exception {
        SharedPreferences bullets = seedNotice("danmaku", "1", "709", 1000, "unknown");
        openReplies();
        chooseNotice(AlertDialog.BUTTON_NEUTRAL);
        account.set("2");
        confirmNotice();
        assertTrue(bullets.contains("incoming.1.709"));
        assertEquals(0, records().getAdapter().getCount());
        account.set("1");
        page.dialog().getButton(AlertDialog.BUTTON_NEUTRAL).performClick();
        drain();
        chooseNotice(AlertDialog.BUTTON_NEUTRAL);
        seedNotice("danmaku", "1", "709", 2000, "sent");
        confirmNotice();
        assertTrue(row(0).contains("发送成功"));
    }

    @Test public void wideAccountIdentityCanStillReadItsScopedPrivateMessageStatuses() throws Exception {
        String uid = "18446744073709551615";
        account.set(uid);
        SubmissionLedger messages = new SubmissionLedger(activity.getSharedPreferences(SubmissionLedger.REPLY_FILE, 0), 10);
        messages.reserve(SubmissionLedger.identity(uid + ":chat:1"), "one", 1000, SubmissionLedger.accountScope(uid), 0);
        seedNotice("comment", "1", "700", 1000, "unknown");
        openReplies();
        assertEquals(1, records().getAdapter().getCount());
        assertTrue(row(0).contains("私聊"));
        filter("COMMENT");
        assertEquals(0, records().getAdapter().getCount());
    }

    @Test public void closingDuringFinalAccountLookupCannotReleaseAClaimOrInterruptTheLedgerWorker() throws Exception {
        SharedPreferences bullets = seedNotice("danmaku", "1", "700", 1000, "unknown");
        CountDownLatch checking = new CountDownLatch(1), release = new CountDownLatch(1);
        AtomicInteger reads = new AtomicInteger(), interrupted = new AtomicInteger();
        Thread mainThread = Thread.currentThread();
        page = new SubmissionRecoveryDialog(activity, AutomationHistoryStore.REPLY, false, worker, () -> {
            if (Thread.currentThread() != mainThread && reads.incrementAndGet() == 3) {
                checking.countDown();
                try { release.await(5, TimeUnit.SECONDS); }
                catch (InterruptedException cancelled) { interrupted.incrementAndGet(); }
            }
            return account.get();
        });
        page.dialog().show();
        drain();
        chooseNotice(AlertDialog.BUTTON_NEUTRAL);
        AlertDialog confirmation = (AlertDialog) ShadowDialog.getLatestDialog();
        confirmation.getButton(AlertDialog.BUTTON_POSITIVE).performClick();
        ShadowLooper.idleMainLooper();
        try {
            assertTrue(checking.await(5, TimeUnit.SECONDS));
            page.close();
        } finally { release.countDown(); }
        drain();
        assertTrue(bullets.contains("incoming.1.700"));
        assertEquals(0, interrupted.get());
    }

    private SharedPreferences seedNotice(String channel, String uid, String incoming, long at, String status) throws Exception {
        SharedPreferences prefs = activity.getSharedPreferences("douai_" + channel + "_reply_ledger", Context.MODE_PRIVATE);
        assertTrue(prefs.edit().putString("incoming." + uid + "." + incoming,
                new JSONObject().put("root", "parent").put("attempt", "try-" + incoming)
                        .put("status", status).put("attempts", 1).put("at", at).toString()).commit());
        return prefs;
    }

    private void openReplies() throws Exception {
        page = new SubmissionRecoveryDialog(activity, AutomationHistoryStore.REPLY, false, worker, account::get);
        page.dialog().show();
        drain();
    }

    private ListView records() {
        return page.dialog().getWindow().getDecorView().findViewWithTag("submission.records");
    }

    private String row(int position) {
        return text(records().getAdapter().getView(position, null, records()));
    }

    private void filter(String name) {
        page.dialog().getWindow().getDecorView().findViewWithTag("submission.filter." + name).performClick();
    }

    private void chooseNotice(int button) {
        records().getAdapter().getView(0, null, records()).performClick();
        AlertDialog choice = (AlertDialog) ShadowDialog.getLatestDialog();
        assertNotSame(page.dialog(), choice);
        choice.getButton(button).performClick();
        ShadowLooper.idleMainLooper();
    }

    private void confirmNotice() throws Exception {
        AlertDialog confirmation = (AlertDialog) ShadowDialog.getLatestDialog();
        assertNotSame(page.dialog(), confirmation);
        confirmation.getButton(AlertDialog.BUTTON_POSITIVE).performClick();
        drain();
    }

    private AutomationHistoryStore.Entry history(String identity, String kind, String target) {
        return new AutomationHistoryStore.Entry(identity, kind, target, "作者", "", "", "", "unknown", 1, 1);
    }
    private void previousReservation() throws Exception {
        ledger.reserve(id, "one", System.currentTimeMillis() - 500_000, SubmissionLedger.accountScope("1"));
        JSONObject value = new JSONObject(preferences.getString("send." + id, ""));
        preferences.edit().putString("send." + id, value.put("session", "previous-process").toString()).commit();
    }
    private void open() throws Exception {
        page = new SubmissionRecoveryDialog(activity, AutomationHistoryStore.COMMENT, false, worker, account::get);
        page.dialog().show(); drain();
    }
    private void drain() throws Exception {
        worker.submit(() -> {}).get(5, TimeUnit.SECONDS); ShadowLooper.idleMainLooper();
        worker.submit(() -> {}).get(5, TimeUnit.SECONDS); ShadowLooper.idleMainLooper();
    }
    private String text(View view) {
        StringBuilder out = new StringBuilder();
        if (view instanceof TextView) out.append(((TextView) view).getText());
        if (view instanceof ViewGroup) for (int i = 0; i < ((ViewGroup) view).getChildCount(); i++)
            out.append(text(((ViewGroup) view).getChildAt(i)));
        return out.toString();
    }
}
