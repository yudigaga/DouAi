package com.douai.module.feature

import androidx.activity.ComponentActivity
import androidx.compose.ui.test.assertIsDisplayed
import androidx.compose.ui.test.junit4.createAndroidComposeRule
import androidx.compose.ui.test.onAllNodesWithTag
import androidx.compose.ui.test.onNodeWithTag
import androidx.compose.ui.test.performClick
import androidx.compose.ui.test.performTextReplacement
import com.douai.module.config.AiModelConfig
import com.douai.module.config.AiModelSettings
import com.douai.module.config.HostSettingsStore
import com.douai.module.config.LoadedCommentAiSettings
import okhttp3.mockwebserver.MockResponse
import okhttp3.mockwebserver.MockWebServer
import org.json.JSONArray
import org.json.JSONObject
import org.junit.Assert.*
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config
import java.util.concurrent.TimeUnit

@RunWith(RobolectricTestRunner::class)
@Config(sdk = [35], qualifiers = "w360dp-h720dp-mdpi")
class LoadedCommentQuestionFlowTest {
    @get:Rule val compose = createAndroidComposeRule<ComponentActivity>()

    @Test fun summaryUsesItsOwnProfileAndPromptAndRejectsStaleConfirmation() {
        MockWebServer().use { server ->
            server.start()
            val fixture = CommentSearchLaunchTest()
            val screen = compose.activity
            val panel = CommentSearchLaunchTest.NativePanel(screen)
            val model = AiModelConfig.fromJson(JSONObject().put("id", "summary").put("name", "评论专用")
                .put("provider", "test").put("protocol", AiModelConfig.CHAT)
                .put("apiEndpoint", server.url("/v1").toString()).put("modelName", "summary-model")
                .put("allowInsecureHttp", true).put("apiKey", "fixture"))
            val settings = HostSettingsStore(screen)
            val keys = listOf(AiModelSettings.KEY, LoadedCommentAiSettings.MODEL_ID,
                LoadedCommentAiSettings.SUMMARY_PROMPT, LoadedCommentAiSettings.QUESTION_PROMPT)
            val old = keys.associateWith { settings.getString(it, "") }
            server.enqueue(MockResponse().addHeader("Content-Type","application/json").setBody(
                JSONObject().put("choices", JSONArray().put(JSONObject().put("message",
                    JSONObject().put("content", """{"summary":"总结完成","references":[]}""")))).toString()))
            lateinit var hook: LoadedCommentSearchHook
            compose.runOnUiThread {
                AiModelSettings(listOf(model), "").save(settings)
                settings.putString(LoadedCommentAiSettings.MODEL_ID, model.id)
                settings.putString(LoadedCommentAiSettings.SUMMARY_PROMPT, "原总结要求")
                settings.putString(LoadedCommentAiSettings.QUESTION_PROMPT, "提问专用要求")
                hook = LoadedCommentSearchHook.install(fixture.api, { name ->
                    CommentSearchLaunchTest.TYPES[name] ?: throw ClassNotFoundException(name)
                }, null)
            }
            try {
                compose.runOnUiThread {
                    hook.setOptions(true, false)
                    panel.recycler.rows.data.add(CommentSearchLaunchTest.Cell(111,"快门速度"))
                    fixture.shown(panel)
                    LoadedCommentSearchHook.request(screen, "22", { true }, { false })
                }
                compose.onNodeWithTag("comment.search.summarize").performClick()
                compose.runOnIdle {
                    val preview = CommentSearchLaunchTest.field(hook, "summaryDialog") as android.app.AlertDialog
                    settings.putString(LoadedCommentAiSettings.SUMMARY_PROMPT, "归纳三点")
                    preview.getButton(android.app.AlertDialog.BUTTON_POSITIVE).performClick()
                    assertNull(CommentSearchLaunchTest.field(hook, "summaryTask"))
                }
                assertEquals(0,server.requestCount)
                compose.onNodeWithTag("comment.search.summarize").performClick()
                compose.onNodeWithTag("miuix.dialog.button.-1").performClick()
                val payload = requireNotNull(server.takeRequest(5,TimeUnit.SECONDS)).body.readUtf8()
                assertEquals("summary-model",JSONObject(payload).getString("model"))
                assertTrue(payload.contains("归纳三点"))
                assertTrue(payload.contains("references"))
                assertTrue(payload.contains("快门速度"))
                assertFalse(payload.contains("提问专用要求"))
                assertEquals(1,server.requestCount)
            } finally {
                compose.runOnUiThread {
                    hook.close()
                    settings.putStrings(old)
                }
            }
        }
    }

    @Test fun confirmationSendsOnlyPreviewedTextAndLinksOnlyVerifiedQuotes() {
        MockWebServer().use { server ->
            server.start()
            val fixture = CommentSearchLaunchTest()
            val screen = compose.activity
            val panel = CommentSearchLaunchTest.NativePanel(screen)
            val config = AiModelConfig.fromJson(JSONObject().put("id", "fixture").put("name", "本地测试")
                .put("provider", "test").put("protocol", AiModelConfig.CHAT)
                .put("apiEndpoint", server.url("/v1").toString()).put("modelName", "fixture")
                .put("allowInsecureHttp", true).put("apiKey", "fixture"))
            val settings = HostSettingsStore(screen)
            val original = settings.getString(AiModelSettings.KEY, "")
            val binding = settings.getString(LoadedCommentAiSettings.MODEL_ID, "")
            val task = settings.getString(LoadedCommentAiSettings.QUESTION_PROMPT, "")
            val source = "曝光参数为 ISO 100"
            val result = JSONObject().put("summary", "ISO 100").put("references", JSONArray()
                .put(JSONObject().put("id","c1").put("quote",source))
                .put(JSONObject().put("id","c2").put("quote","无效引用")))
            val response = JSONObject().put("choices", JSONArray().put(JSONObject()
                .put("message",JSONObject().put("content",result.toString()))))
            server.enqueue(MockResponse().addHeader("Content-Type","application/json").setBody(response.toString()))
            lateinit var hook: LoadedCommentSearchHook
            compose.runOnUiThread {
                val global=AiModelConfig.fromJson(config.toJson().put("id", "global")
                    .put("name", "全局").put("modelName", "global-model"))
                AiModelSettings(listOf(global, config),global.id).save(settings)
                settings.putString(LoadedCommentAiSettings.MODEL_ID,config.id)
                settings.putString(LoadedCommentAiSettings.QUESTION_PROMPT,"回答时标出参数")
                hook = LoadedCommentSearchHook.install(fixture.api, { name ->
                    CommentSearchLaunchTest.TYPES[name] ?: throw ClassNotFoundException(name)
                }, null)
            }
            try {
                compose.runOnUiThread {
                    hook.setOptions(true,false)
                    panel.recycler.rows.data.addAll(listOf(
                        CommentSearchLaunchTest.Cell(111,"无关内容"),
                        CommentSearchLaunchTest.Cell(222,"取消的参数"),
                        CommentSearchLaunchTest.Cell(333,source)))
                    fixture.shown(panel)
                    LoadedCommentSearchHook.request(screen,"22",{true},{false})
                }
                compose.onNodeWithTag("comment.search.query").performTextReplacement("参数")
                compose.onNodeWithTag("comment.search.ask").performClick()
                compose.onNodeWithTag("comment.question.input").performTextReplacement("如何曝光？")
                compose.onNodeWithTag("comment.question.row.0").performClick()
                compose.runOnIdle { panel.recycler.rows.data.add(CommentSearchLaunchTest.Cell(444,"下一页参数")) }
                assertEquals(0,server.requestCount)
                compose.onNodeWithTag("miuix.dialog.button.-1").performClick()
                val request = requireNotNull(server.takeRequest(5,TimeUnit.SECONDS))
                val payload = request.body.readUtf8()
                assertEquals("fixture",JSONObject(payload).getString("model"))
                assertEquals("global",AiModelSettings.read(settings).activeId)
                assertTrue(payload.contains("回答时标出参数"))
                assertTrue(payload.contains("references"))
                assertTrue(payload.contains("如何曝光？"))
                assertTrue(payload.contains(source))
                for (excluded in listOf("无关内容","取消的参数","下一页参数")) assertFalse(payload.contains(excluded))
                compose.waitUntil(8000) {
                    compose.onAllNodesWithTag("comment.question.reference.0").fetchSemanticsNodes().isNotEmpty()
                }
                compose.onNodeWithTag("comment.question.reference.1").assertDoesNotExist()
                compose.onNodeWithTag("comment.question.reference.0").assertIsDisplayed().performClick()
                compose.onNodeWithTag("comment.search.root").assertDoesNotExist()
                assertEquals(1,server.requestCount)
            } finally {
                compose.runOnUiThread {
                    hook.close()
                    settings.putString(AiModelSettings.KEY, original)
                    settings.putString(LoadedCommentAiSettings.MODEL_ID,binding)
                    settings.putString(LoadedCommentAiSettings.QUESTION_PROMPT,task)
                }
            }
        }
    }
}
