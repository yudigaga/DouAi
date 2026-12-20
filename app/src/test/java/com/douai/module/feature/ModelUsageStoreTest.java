package com.douai.module.feature;

import android.content.Context;

import com.douai.module.config.AiModelConfig;
import com.douai.module.config.AiModelSettings;
import okhttp3.mockwebserver.MockResponse;
import okhttp3.mockwebserver.MockWebServer;
import org.json.JSONObject;
import org.junit.Before;
import org.junit.Test;
import org.junit.runner.RunWith;
import org.robolectric.RobolectricTestRunner;
import org.robolectric.RuntimeEnvironment;
import org.robolectric.annotation.Config;

import java.math.BigDecimal;
import java.util.List;

import static org.junit.Assert.*;

@RunWith(RobolectricTestRunner.class)
@Config(manifest = Config.NONE, sdk = 35)
public final class ModelUsageStoreTest {
    private Context context;
    private ModelUsageStore store;

    @Before public void prepare() {
        context = RuntimeEnvironment.getApplication();
        context.getSharedPreferences("douai_model_usage", Context.MODE_PRIVATE).edit().clear().commit();
        ModelUsageStore.initialize(context);
        store = new ModelUsageStore(context);
    }

    @Test public void streamingCountsOneWireRequestAndSeparatesFailuresWithMissingUsage() throws Exception {
        try (MockWebServer server = new MockWebServer()) {
            server.start();
            AiModelConfig profile = profile(server);
            AiModelSettings settings = new AiModelSettings(List.of(profile), profile.id);
            String answer = "{\"choices\":[{\"index\":0,\"delta\":{\"content\":\"hello\"},\"finish_reason\":\"stop\"}]}";
            String interim = "{\"usage\":{\"prompt_tokens\":40,\"completion_tokens\":1}}";
            String usage = "{\"usage\":{\"prompt_tokens\":42,\"completion_tokens\":5},\"choices\":[]}";
            server.enqueue(new MockResponse().setHeader("Content-Type", "text/event-stream")
                    .setBody(event(interim) + event(answer) + event(usage) + event(usage) + event("[DONE]")));
            server.enqueue(new MockResponse().setResponseCode(429).setBody("private-server-response"));
            ChatCompletionClient client = new ChatCompletionClient();
            assertEquals("hello", client.reply("model-test", "private-prompt", settings));
            ModelUsageStore.Row first = store.rows().get(0);
            assertEquals(1, first.count());
            assertEquals(42, first.input());
            assertEquals(5, first.output());
            store.savePrice(first, "CNY", "1", "2");
            assertEquals(0, new BigDecimal("0.000052").compareTo(store.price(first).estimate(first)));
            assertThrows(ChatCompletionClient.ReplyFailure.class, () -> client.reply("model-test", "private-prompt", settings));
            ModelUsageStore.Row total = store.rows().get(0);
            assertEquals(2, total.count());
            assertEquals(1, total.failures());
            assertEquals(1, total.inputReported());
            assertEquals(1, total.outputReported());
            assertNull(store.price(total).estimate(total));
            String persisted = context.getSharedPreferences("douai_model_usage", Context.MODE_PRIVATE).getAll().toString();
            assertFalse(persisted.contains("private-api-key"));
            assertFalse(persisted.contains("private-prompt"));
            assertFalse(persisted.contains("private-server-response"));
        }
    }

    @Test public void protocolFramesUseReportedTotalsAndClearFencesRunningRequests() throws Exception {
        ModelTokenUsage claude = new ModelTokenUsage();
        claude.accept(AiModelConfig.ANTHROPIC, new JSONObject("{\"message\":{\"usage\":{\"input_tokens\":50,\"output_tokens\":1}}}"));
        claude.accept(AiModelConfig.ANTHROPIC, new JSONObject("{\"usage\":{\"output_tokens\":27}}"));
        assertEquals(new ModelTokenUsage.Counts(50, 27), claude.snapshot());

        ModelTokenUsage responses = new ModelTokenUsage();
        responses.accept(AiModelConfig.RESPONSES, new JSONObject("{\"response\":{\"usage\":{\"input_tokens\":20,\"output_tokens\":7}}}"));
        assertEquals(new ModelTokenUsage.Counts(20, 7), responses.snapshot());

        ModelTokenUsage gemini = new ModelTokenUsage();
        gemini.accept(AiModelConfig.GEMINI, new JSONObject("{\"usageMetadata\":{\"promptTokenCount\":13,\"candidatesTokenCount\":16,\"thoughtsTokenCount\":9}}"));
        assertEquals(new ModelTokenUsage.Counts(13, 25), gemini.snapshot());

        try (MockWebServer server = new MockWebServer()) {
            server.start();
            ModelUsageStore.Attempt attempt = ModelUsageStore.start(profile(server), "model_test");
            store.clear();
            attempt.finish(true);
            assertTrue(store.rows().isEmpty());
        }
    }

    private static AiModelConfig profile(MockWebServer server) throws Exception {
        return AiModelConfig.fromJson(new JSONObject().put("id", "profile").put("name", "测试")
                .put("apiEndpoint", server.url("/v1").toString()).put("apiKey", "private-api-key")
                .put("modelName", "test-model").put("allowInsecureHttp", true)
                .put("protocol", AiModelConfig.CHAT).put("responseMode", AiModelConfig.RESPONSE_STREAM));
    }

    private static String event(String data) { return "data: " + data + "\n\n"; }
}
