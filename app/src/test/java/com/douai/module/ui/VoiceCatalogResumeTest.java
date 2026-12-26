package com.douai.module.ui;

import android.app.Activity;
import android.app.AlertDialog;
import android.app.Dialog;
import android.content.SharedPreferences;
import android.view.View;
import android.widget.EditText;
import android.widget.TextView;

import com.douai.module.feature.VoiceCatalog;
import com.douai.module.config.BreezeSpeechSettings;
import com.douai.module.config.FishSpeechSettings;
import com.douai.module.config.LocalOptions;
import com.douai.module.config.SettingsRepository;
import com.douai.module.config.SpeechSettings;
import com.douai.module.feature.VoiceCatalogCache;
import com.douai.module.feature.VoiceCatalogLabels;

import org.json.JSONArray;
import org.json.JSONObject;
import org.junit.After;
import org.junit.Before;
import org.junit.Test;
import org.junit.runner.RunWith;
import org.robolectric.Robolectric;
import org.robolectric.RobolectricTestRunner;
import org.robolectric.annotation.Config;
import org.robolectric.shadows.ShadowLooper;

import java.util.ArrayList;
import java.util.List;
import java.util.concurrent.TimeUnit;
import java.util.concurrent.locks.LockSupport;
import java.util.function.BooleanSupplier;

import okhttp3.mockwebserver.MockResponse;
import okhttp3.mockwebserver.MockWebServer;
import okhttp3.mockwebserver.RecordedRequest;

import static org.junit.Assert.*;

@RunWith(RobolectricTestRunner.class)
@Config(manifest = Config.NONE, sdk = 35, packageName = "com.douai.module")
public final class VoiceCatalogResumeTest {
    private final List<Dialog> children = new ArrayList<>();
    private Activity activity;
    private SharedPreferences preferences;
    private MockWebServer server;
    private SpeechSettingsDialog page;

    @Before public void setup() throws Exception {
        server = new MockWebServer();
        server.start();
        activity = Robolectric.buildActivity(Activity.class).setup().get();
        preferences = activity.getSharedPreferences("voice-resume", Activity.MODE_PRIVATE);
        preferences.edit().clear().putString(FishSpeechSettings.BASE_URL, server.url("/").toString())
                .putString(BreezeSpeechSettings.BASE_URL, server.url("/").toString())
                .putString(BreezeSpeechSettings.API_KEY, "test-breeze").apply();
    }

    private void closeScreen() {
        if (page != null) {
            page.close();
            page.dialog().dismiss();
            for (Dialog child : children) child.dismiss();
            children.clear();
            ShadowLooper.idleMainLooper();
        }
    }

    @After public void close() throws Exception {
        closeScreen();
        activity.finish();
        server.shutdown();
    }

    private Dialog reopen(String source) {
        closeScreen();
        preferences.edit().putString(SpeechSettings.PROVIDER, source).apply();
        page = new SpeechSettingsDialog(activity, new SettingsRepository(preferences), false, (dialog, cleanup) -> {
            children.add(dialog);
            if (cleanup != null) dialog.setOnDismissListener(ignored -> cleanup.run());
            dialog.setOwnerActivity(activity);
            dialog.show();
        });
        page.dialog().setOwnerActivity(activity);
        page.dialog().show();
        return page.dialog();
    }

    private AlertDialog option(Dialog dialog, String name) {
        View row = dialog.getWindow().getDecorView().findViewWithTag("settings.option." + name);
        assertNotNull(name, row);
        assertTrue(row.performClick());
        return latest();
    }

    private AlertDialog latest() { return (AlertDialog) children.get(children.size() - 1); }

    private AlertDialog library(String source) {
        Dialog root = reopen(source);
        AlertDialog filters = source.equals(SpeechSettings.FISH)
                ? option(option(root, "音色"), "音色库") : option(option(root, "Breeze Blue 高级设置"), "音色列表");
        assertTrue(filters.getButton(Dialog.BUTTON_POSITIVE).performClick());
        return latest();
    }

    private static void await(BooleanSupplier ready) {
        long end = System.nanoTime() + TimeUnit.SECONDS.toNanos(6);
        while (!ready.getAsBoolean() && System.nanoTime() < end) {
            ShadowLooper.idleMainLooper();
            LockSupport.parkNanos(5_000_000L);
        }
        assertTrue(ready.getAsBoolean());
    }

    private static void loaded(AlertDialog picker, int count, String button) {
        await(() -> picker.isShowing() && picker.getListView().getCount() == count
                && picker.getButton(Dialog.BUTTON_POSITIVE).isEnabled()
                && button.contentEquals(picker.getButton(Dialog.BUTTON_POSITIVE).getText()));
    }

    private RecordedRequest next(AlertDialog picker) throws Exception {
        assertTrue(picker.getButton(Dialog.BUTTON_POSITIVE).performClick());
        RecordedRequest request = server.takeRequest(4, TimeUnit.SECONDS);
        assertNotNull(request);
        return request;
    }

    private MockResponse fish(int total, String... ids) throws Exception {
        JSONArray items = new JSONArray();
        for (String id : ids) items.put(new JSONObject().put("_id", id).put("title", "Name " + id)
                .put("state", id.startsWith("busy") ? "training" : "trained").put("type", "tts"));
        return new MockResponse().setBody(new JSONObject().put("total", total).put("items", items).toString());
    }

    private MockResponse breeze(String id, int pageNumber, String token) throws Exception {
        JSONObject item = new JSONObject().put("voice_id", id).put("name", "Name " + id);
        JSONObject body = new JSONObject().put("voices", new JSONArray().put(item))
                .put("page", pageNumber).put("has_more", true).put("total", 20);
        if (!token.isEmpty()) body.put("next_page_token", token);
        return new MockResponse().setBody(body.toString());
    }

    @Test public void fishRestoresRawProgressAcrossFilteredAndOverlappingPages() throws Exception {
        server.enqueue(fish(5, "busy-1", "one"));
        server.enqueue(fish(5, "one", "two"));
        server.enqueue(fish(5, "three"));
        AlertDialog first = library(SpeechSettings.FISH);
        loaded(first, 2, "加载更多");
        assertEquals("1", server.takeRequest().getRequestUrl().queryParameter("page_number"));
        assertEquals("2", next(first).getRequestUrl().queryParameter("page_number"));
        loaded(first, 3, "加载更多");
        LocalOptions original = new LocalOptions(preferences.getAll());

        AlertDialog again = library(SpeechSettings.FISH);
        loaded(again, 3, "加载更多");
        assertEquals(2, server.getRequestCount());
        assertEquals("3", next(again).getRequestUrl().queryParameter("page_number"));
        loaded(again, 4, "刷新");
        assertTrue(original.samePrefix(new LocalOptions(preferences.getAll()), "tts_"));
        assertFalse(original.samePrefix(original.withOverrides(java.util.Map.of(FishSpeechSettings.SPEED,"1.5")), "tts_"));

        AlertDialog offline = option(option(reopen(SpeechSettings.FISH), "音色"), "单音色");
        loaded(offline, 4, "刷新");
        assertEquals(3, server.getRequestCount());
        offline.getListView().performItemClick(null, 3, 3);
        assertEquals("three", preferences.getString(FishSpeechSettings.REFERENCE_ID, ""));
    }

    @Test public void breezeKeepsCursorOnFailureAndRejectsPreviouslySeenCursorsAfterRestart() throws Exception {
        server.enqueue(breeze("first", 1, "cursor 1&/"));
        server.enqueue(new MockResponse().setResponseCode(503));
        server.enqueue(breeze("second", 2, "cursor-2"));
        server.enqueue(breeze("stall", 3, "cursor 1&/"));
        AlertDialog first = library(SpeechSettings.BREEZE);
        loaded(first, 1, "加载更多");
        server.takeRequest();
        String ref = preferences.getString(BreezeSpeechSettings.VOICE_SAMPLE, "");
        AlertDialog again = option(reopen(SpeechSettings.BREEZE), "音色");
        loaded(again, 1, "加载更多");
        assertEquals("cursor 1&/", next(again).getRequestUrl().queryParameter("next_page_token"));
        TextView status = again.getWindow().getDecorView().findViewWithTag("voice.catalog.status");
        await(() -> status.getText().toString().contains("保留"));
        assertEquals(ref, preferences.getString(BreezeSpeechSettings.VOICE_SAMPLE, ""));

        AlertDialog retry = library(SpeechSettings.BREEZE);
        loaded(retry, 1, "加载更多");
        assertEquals("cursor 1&/", next(retry).getRequestUrl().queryParameter("next_page_token"));
        loaded(retry, 2, "加载更多");
        String good = preferences.getString(BreezeSpeechSettings.VOICE_SAMPLE, "");
        AlertDialog resumed = library(SpeechSettings.BREEZE);
        loaded(resumed, 2, "加载更多");
        assertEquals("cursor-2", next(resumed).getRequestUrl().queryParameter("next_page_token"));
        loaded(resumed, 2, "刷新");
        assertEquals(good, preferences.getString(BreezeSpeechSettings.VOICE_SAMPLE, ""));
    }

    @Test public void breezeUsesReturnedOffsetAndAnUnchangedFilterKeepsItsReference() throws Exception {
        server.enqueue(breeze("first", 7, ""));
        server.enqueue(breeze("second", 8, ""));
        AlertDialog first = library(SpeechSettings.BREEZE);
        loaded(first, 1, "加载更多");
        server.takeRequest();
        AlertDialog filters = option(option(reopen(SpeechSettings.BREEZE), "Breeze Blue 高级设置"), "音色列表");
        filters.getButton(Dialog.BUTTON_NEUTRAL).performClick();
        filters.getButton(Dialog.BUTTON_POSITIVE).performClick();
        AlertDialog picker = latest();
        loaded(picker, 1, "加载更多");
        assertEquals("8", next(picker).getRequestUrl().queryParameter("page"));
        loaded(picker, 2, "加载更多");
        assertEquals(2, server.getRequestCount());
        String reference = preferences.getString(BreezeSpeechSettings.VOICE_SAMPLE, "");
        assertThrows(IllegalArgumentException.class, () -> VoiceCatalogCache.readEntries(activity, "wrong-scope", reference));
    }

    @Test public void globalRefreshMergesTheNewHeadAndRetainsTheNextPage() throws Exception {
        preferences.edit().putString(FishSpeechSettings.API_KEY, "test-fish")
                .putString(SpeechSettings.RANDOM_MODE, SpeechSettings.RANDOM_ALL)
                .putString(SpeechSettings.RANDOM_SOURCES, "[\"fish\"]").apply();
        server.enqueue(fish(4, "one"));
        server.enqueue(fish(4, "two"));
        server.enqueue(fish(5, "new-head"));
        server.enqueue(fish(4, "three", "four"));
        AlertDialog first = library(SpeechSettings.FISH);
        loaded(first, 2, "加载更多");
        server.takeRequest();
        next(first);
        loaded(first, 3, "加载更多");
        String previous = preferences.getString(FishSpeechSettings.VOICE_SAMPLE, "");
        AlertDialog manager = option(reopen(SpeechSettings.FISH), "音色列表管理");
        next(manager);
        await(() -> !previous.equals(preferences.getString(FishSpeechSettings.VOICE_SAMPLE, "")));
        AlertDialog restored = library(SpeechSettings.FISH);
        loaded(restored, 4, "加载更多");
        assertEquals("3", next(restored).getRequestUrl().queryParameter("page_number"));
        loaded(restored, 6, "刷新");
        assertEquals(4, server.getRequestCount());
    }

    @Test public void largeLocalListReopensOfflineAndContinuesAtTheFirstUnreadPage() throws Exception {
        preferences.edit().putString(SpeechSettings.PROVIDER, SpeechSettings.FISH).apply();
        String key = VoiceCatalogLabels.queryKey(new SpeechSettings(new LocalOptions(preferences.getAll())));
        String reference = "";
        List<String> labels = new ArrayList<>();
        for (int i = 0; i < 8; i++) labels.add("音".repeat(44) + i);
        for (int pageNumber = 1; pageNumber <= 103; pageNumber++) {
            List<VoiceCatalog.Entry> voices = new ArrayList<>();
            List<String> ids = new ArrayList<>();
            for (int i = 1; i <= 20; i++) {
                String id = "voice" + ((pageNumber - 1) * 20 + i);
                ids.add(id);
                voices.add(new VoiceCatalog.Entry(id, "Test " + id, labels));
            }
            reference = VoiceCatalogCache.writePage(activity, key, reference,
                    new VoiceCatalogCache.Page(voices, ids, 20, true, true, 2061, true, false, pageNumber + 1, ""));
        }
        preferences.edit().putString(VoiceCatalogLabels.FISH_QUERY_KEY, key)
                .putString(FishSpeechSettings.VOICE_SAMPLE, reference).apply();
        AlertDialog picker = library(SpeechSettings.FISH);
        loaded(picker, 2061, "加载更多");
        assertEquals(0, server.getRequestCount());
        server.enqueue(fish(2061, "voice2061"));
        assertEquals("104", next(picker).getRequestUrl().queryParameter("page_number"));
        loaded(picker, 2062, "刷新");
        AlertDialog again = option(option(reopen(SpeechSettings.FISH), "音色"), "单音色");
        loaded(again, 2062, "刷新");
        EditText search = again.getWindow().getDecorView().findViewWithTag("voice.catalog.search");
        search.setText("voice2061");
        ShadowLooper.idleMainLooper(200, TimeUnit.MILLISECONDS);
        assertEquals(1, again.getListView().getCount());
        again.getListView().performItemClick(null, 0, 0);
        assertEquals("voice2061", preferences.getString(FishSpeechSettings.REFERENCE_ID, ""));
        assertEquals(1, server.getRequestCount());
    }

    @Test public void multiSpeakerEditorCanUseTheRestoredFishLibrary() throws Exception {
        server.enqueue(fish(2, "one", "two"));
        loaded(library(SpeechSettings.FISH), 3, "刷新");
        preferences.edit().putString(FishSpeechSettings.VOICE_MODE, "multi")
                .putString(FishSpeechSettings.REFERENCE_IDS, "[\"one\"]").apply();
        AlertDialog speakers = option(option(reopen(SpeechSettings.FISH), "音色"), "说话人列表");
        View add = speakers.getWindow().getDecorView().findViewWithTag("speech.fish.speaker.add");
        await(add::isEnabled);
        assertTrue(add.performClick());
        assertEquals(2, latest().getListView().getCount());
        latest().getListView().performItemClick(null, 1, 1);
        speakers.getButton(Dialog.BUTTON_POSITIVE).performClick();
        assertEquals("[\"one\",\"two\"]", preferences.getString(FishSpeechSettings.REFERENCE_IDS, ""));
        assertEquals(1, server.getRequestCount());
    }
}
