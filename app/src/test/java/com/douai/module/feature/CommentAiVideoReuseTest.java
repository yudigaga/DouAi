package com.douai.module.feature;

import android.graphics.Bitmap;
import android.graphics.Color;
import android.media.MediaMetadataRetriever;

import com.douai.module.config.AiModelConfig;
import com.douai.module.config.AiModelSettings;
import com.google.gson.Gson;

import org.json.JSONArray;
import org.json.JSONObject;
import org.junit.Before;
import org.junit.Test;
import org.junit.runner.RunWith;
import org.robolectric.RobolectricTestRunner;
import org.robolectric.RuntimeEnvironment;
import org.robolectric.annotation.Config;
import org.robolectric.annotation.GraphicsMode;
import org.robolectric.annotation.Implementation;
import org.robolectric.annotation.Implements;
import org.robolectric.shadows.ShadowMediaMetadataRetriever;

import java.io.ByteArrayInputStream;
import java.io.InputStream;
import java.net.HttpURLConnection;
import java.util.List;
import java.util.concurrent.CancellationException;
import java.util.concurrent.TimeUnit;
import java.util.concurrent.atomic.AtomicInteger;

import okhttp3.mockwebserver.MockResponse;
import okhttp3.mockwebserver.MockWebServer;
import okhttp3.mockwebserver.RecordedRequest;

import static org.junit.Assert.*;

@RunWith(RobolectricTestRunner.class)
@Config(manifest = Config.NONE, sdk = 35, shadows = CommentAiVideoReuseTest.Video.class)
@GraphicsMode(GraphicsMode.Mode.NATIVE)
public final class CommentAiVideoReuseTest {
    private final AtomicInteger downloads = new AtomicInteger();
    private final CommentAiAnalysisMedia.Source source = CommentAiAnalysisMedia.capture(new Gson().fromJson("""
            {"video":{"play_addr":{"url_list":["https://v.douyinvod.com/work.mp4"]}}}
            """, CommentAiAnalysisMediaTest.Work.class));

    @Implements(MediaMetadataRetriever.class)
    public static final class Video extends ShadowMediaMetadataRetriever {
        static int frames;

        @Implementation @Override protected String extractMetadata(int key) {
            if (key == MediaMetadataRetriever.METADATA_KEY_HAS_VIDEO) return "yes";
            if (key == MediaMetadataRetriever.METADATA_KEY_DURATION) return "8000";
            if (key == MediaMetadataRetriever.METADATA_KEY_VIDEO_WIDTH) return "16";
            if (key == MediaMetadataRetriever.METADATA_KEY_VIDEO_HEIGHT) return "8";
            return null;
        }

        @Implementation protected Bitmap getScaledFrameAtTime(long time, int option, int width, int height) {
            frames++;
            Bitmap bitmap = Bitmap.createBitmap(width, height, Bitmap.Config.ARGB_8888);
            bitmap.eraseColor(Color.rgb((int) (time / 40000), 80, 10));
            return bitmap;
        }
    }

    @Before public void reset() { Video.frames = 0; }

    @Test public void threeQuestionsUseOneExtractionAndKeepOnlyOneGroupOnTheWire() throws Exception {
        for (boolean searchEnabled : new boolean[]{false, true}) {
            try (MockWebServer server = new MockWebServer()) {
                server.start();
                AiModelSettings settings = settings(server);
                DouyinSearch search = searchEnabled ? (query, limit) -> { throw new AssertionError(query); } : null;
                HistoryImageBudget budget = new HistoryImageBudget(1024 * 1024);
                ChatCompletionClient client = new ChatCompletionClient(null, null, budget);
                ChatCompletionClient ordinary = new ChatCompletionClient(null, null, new HistoryImageBudget(1024 * 1024));
                ChatImage unrelated = new ChatImage("image/png", new byte[]{9, 8, 7});
                client.rememberReply("thread", "picture", List.of(unrelated), settings, "", "its answer");
                ordinary.rememberReply("thread", "picture", List.of(unrelated), settings, "", "its answer");
                int beforeDownloads = downloads.get(), beforeFrames = Video.frames;
                for (int round = 1; round <= 3; round++) {
                    CommentAiAnalysisMedia.Read read = new CommentAiAnalysisMedia.Read();
                    CommentAiAnalysisMedia.Result media = load(client, read);
                    assertEquals(round > 1, read.reused);
                    assertEquals(round == 1 ? 1 : 0, read.downloads);
                    assertEquals(read.downloads, read.extractions);
                    String question = "question-" + round;
                    server.enqueue(reply());
                    server.enqueue(reply());
                    client.replyCommentAnalysis("thread", round, question, "description", media, !read.reused,
                        settings, "分步骤解析", search, ignored -> { }, () -> { }).accept().run();
                    assertSame(media, client.commentFrames());
                    RecordedRequest current = request(server);
                    JSONArray messages = new JSONObject(current.getBody().readUtf8()).getJSONArray("messages");
                    assertEquals(5, imageCount(messages));
                    assertTrue(messages.toString().contains("its answer"));
                    assertTrue(messages.toString().contains("question-1"));
                assertTrue(messages.getJSONObject(messages.length() - 1).toString().contains("分步骤解析"));
                    assertEquals(4, imageCount(new JSONArray().put(messages.getJSONObject(messages.length() - 1))));
                    if (round > 1) {
                        assertTrue(messages.getJSONObject(messages.length() - 3).getString("content").contains("description"));
                        assertEquals("answer", messages.getJSONObject(messages.length() - 2).getString("content"));
                    }
                ordinary.replyWithSearch("thread", question, media.images, settings, "分步骤解析", true,
                            "description\n" + media.document, search, ignored -> { });
                    RecordedRequest previous = request(server);
                    assertEquals(1 + round * 4, imageCount(new JSONObject(previous.getBody().readUtf8()).getJSONArray("messages")));
                    if (round == 1) assertEquals(previous.getBodySize(), current.getBodySize());
                    else assertTrue(current.getBodySize() < previous.getBodySize());
                    System.out.println("comment_ai_replay search=" + searchEnabled + " round=" + round
                            + " ordinary_bytes=" + previous.getBodySize() + " comment_bytes=" + current.getBodySize());
                }
                assertEquals(1, downloads.get() - beforeDownloads);
                assertEquals(4, Video.frames - beforeFrames);
                assertEquals(2, budget.retainedTurns());
                client.clearHistory();
                assertEquals(0, budget.usedBytes());
                assertNull(client.commentFrames());
            }
        }
    }

    @Test public void onlyDisplayedAnswersBecomeContextAndRetryReplacesItsOwnRank() throws Exception {
        try (MockWebServer server = new MockWebServer()) {
            server.start();
            var settings = settings(server);
            var client = new ChatCompletionClient();
            var media = CommentAiAnalysisMedia.load(RuntimeEnvironment.getApplication(), null, new MediaReadCancellation());
            for (int i = 0; i < 5; i++) server.enqueue(reply());
            var first = client.replyCommentAnalysis("thread", 1, "first", "doc", media, false,
                    settings, "", null, ignored -> {}, () -> {});
            request(server);
            first.accept().run();
            client.replyCommentAnalysis("thread", 2, "discarded", "doc", media, false,
                    settings, "", null, ignored -> {}, () -> {});
            request(server);
            client.replyCommentAnalysis("thread", 3, "original", "doc", media, false,
                    settings, "", null, ignored -> {}, () -> {}).accept().run();
            String body = request(server).getBody().readUtf8();
            assertTrue(body.contains("first"));
            assertFalse(body.contains("discarded"));
            client.replyCommentAnalysis("thread", 3, "replacement", "doc", media, false,
                    settings, "", null, ignored -> {}, () -> {}).accept().run();
            String retry = request(server).getBody().readUtf8();
            assertTrue(retry.contains("first"));
            assertFalse(retry.contains("original"));
            client.replyCommentAnalysis("thread", 4, "follow-up", "doc", media, false,
                    settings, "", null, ignored -> {}, () -> {});
            String followup = request(server).getBody().readUtf8();
            assertTrue(followup.contains("replacement"));
            assertFalse(followup.contains("original"));
            assertFalse(followup.contains("discarded"));
        }
    }

    @Test public void budgetEvictionRequiresFreshFramesWithoutDiscardingTheConversationText() throws Exception {
        try (MockWebServer server = new MockWebServer()) {
            server.start();
            AiModelSettings settings = settings(server);
            HistoryImageBudget budget = new HistoryImageBudget(32 * 1024);
            ChatCompletionClient client = new ChatCompletionClient(null, null, budget);
            CommentAiAnalysisMedia.Result first = load(client, new CommentAiAnalysisMedia.Read());
            server.enqueue(reply());
            client.replyCommentAnalysis("thread", 1, "first", "document", first, true, settings, "", null, ignored -> { }, () -> { }).accept().run();
            request(server);
            assertSame(first, client.commentFrames());
            ChatCompletionClient other = new ChatCompletionClient(null, null, budget);
            other.rememberReply("other", "image", List.of(new ChatImage("image/png", new byte[12 * 1024])), settings, "", "answer");
            assertNull(client.commentFrames());
            CommentAiAnalysisMedia.Result next = load(client, new CommentAiAnalysisMedia.Read());
            assertNotSame(first, next);
            assertEquals(2, downloads.get());
            server.enqueue(reply());
            client.replyCommentAnalysis("thread", 2, "second", "document", next, true, settings, "", null, ignored -> { }, () -> { }).accept().run();
            String body = request(server).getBody().readUtf8();
            assertTrue(body.contains("first"));
            assertEquals(4, imageCount(new JSONObject(body).getJSONArray("messages")));
            client.clearHistory();
            assertEquals(0, budget.usedBytes());
        }
    }

    @Test public void cancellationAndHistoryClearCannotRestoreFramesOrPreviousText() throws Exception {
        try (MockWebServer server = new MockWebServer()) {
            server.start();
            AiModelSettings settings = settings(server);
            HistoryImageBudget budget = new HistoryImageBudget(1024 * 1024);
            ChatCompletionClient client = new ChatCompletionClient(null, null, budget);
            CommentAiAnalysisMedia.Result media = load(client, new CommentAiAnalysisMedia.Read());
            server.enqueue(reply());
            server.enqueue(reply());
            assertThrows(CancellationException.class, () -> client.replyCommentAnalysis("thread", 1, "cancelled", "doc",
                    media, true, settings, "", null, ignored -> { }, () -> { throw new CancellationException(); }));
            request(server);
            assertNull(client.commentFrames());
            assertThrows(CancellationException.class, () -> client.replyCommentAnalysis("thread", 1, "cleared", "doc",
                    media, true, settings, "", null, ignored -> client.clearHistory(), () -> { }));
            assertFalse(request(server).getBody().readUtf8().contains("cancelled"));
            assertNull(client.commentFrames());
            assertEquals(0, budget.usedBytes());
            MediaReadCancellation cancellation = new MediaReadCancellation();
            cancellation.cancel();
            assertThrows(CancellationException.class, () -> CommentAiAnalysisMedia.load(
                    RuntimeEnvironment.getApplication(), source, cancellation, media, new CommentAiAnalysisMedia.Read()));
        }
    }

    @Test public void accountEpochAndHostConversationArePartOfTheReuseScope() {
        FollowListSnapshot.State first = FollowListSnapshot.activateAccount("100");
        try {
            CommentAiAnalysisHook.Conversation owner = new CommentAiAnalysisHook.Conversation("work", "model", "one", first);
            assertTrue(owner.matches("work", "model", "one", first));
            assertFalse(owner.matches("work", "model", "two", first));
            assertFalse(owner.matches("other", "model", "one", first));
            assertFalse(owner.matches("work", "other", "one", first));
            assertFalse(owner.matches("work", "model", "one", FollowListSnapshot.activateAccount("200")));
            assertFalse(owner.currentAccount());
            assertFalse(owner.matches("work", "model", "one", FollowListSnapshot.activateAccount("100")));
            FollowListSnapshot.State guest = FollowListSnapshot.activateAccount("");
            CommentAiAnalysisHook.Conversation guestOwner = new CommentAiAnalysisHook.Conversation("work", "model", "one", guest);
            assertTrue(guestOwner.matches("work", "model", "one", guest));
            assertFalse(guestOwner.canRetainFrames);
            assertTrue(owner.canRetainFrames);
        } finally { FollowListSnapshot.reset(); }
    }

    private CommentAiAnalysisMedia.Result load(ChatCompletionClient client, CommentAiAnalysisMedia.Read read) throws Exception {
        MediaReadCancellation cancellation = new MediaReadCancellation(60_000, System::nanoTime, uri -> {
            downloads.incrementAndGet();
            return new HttpURLConnection(uri.toURL()) {
                @Override public int getResponseCode() { return 200; }
                @Override public long getContentLengthLong() { return 1; }
                @Override public InputStream getInputStream() { return new ByteArrayInputStream(new byte[]{1}); }
                @Override public void disconnect() { }
                @Override public boolean usingProxy() { return false; }
                @Override public void connect() { }
            };
        });
        CommentAiAnalysisMedia.Result media = CommentAiAnalysisMedia.load(RuntimeEnvironment.getApplication(),
                source, cancellation, client.commentFrames(), read);
        assertTrue(media.failure, media.videoFrames());
        return media;
    }

    private static int imageCount(JSONArray messages) throws Exception {
        int images = 0;
        for (int i = 0; i < messages.length(); i++) {
            JSONArray parts = messages.getJSONObject(i).optJSONArray("content");
            if (parts == null) continue;
            for (int j = 0; j < parts.length(); j++) {
                if ("image_url".equals(parts.getJSONObject(j).optString("type"))) images++;
            }
        }
        return images;
    }

    private static RecordedRequest request(MockWebServer server) throws Exception {
        RecordedRequest result = server.takeRequest(3, TimeUnit.SECONDS);
        assertNotNull(result);
        return result;
    }

    private static MockResponse reply() {
        return new MockResponse().addHeader("Content-Type", "application/json").setBody("""
                {"choices":[{"message":{"role":"assistant","content":"answer"},"finish_reason":"stop"}]}
                """);
    }

    private static AiModelSettings settings(MockWebServer server) throws Exception {
        AiModelConfig model = AiModelConfig.fromJson(new JSONObject().put("id", "model").put("name", "Test")
                .put("provider", "test").put("protocol", AiModelConfig.CHAT).put("modelName", "model")
                .put("apiEndpoint", server.url("/v1").toString()).put("allowInsecureHttp", true)
                .put("apiKey", "fixture").put("contextRounds", 5));
        return new AiModelSettings(List.of(model), model.id);
    }
}
