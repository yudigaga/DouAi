package com.douai.module.ui.miuix

import android.app.AlertDialog
import android.graphics.Bitmap
import android.graphics.Canvas
import androidx.activity.ComponentActivity
import androidx.compose.ui.test.assertIsDisplayed
import androidx.compose.ui.test.assertIsOff
import androidx.compose.ui.test.assertIsOn
import androidx.compose.ui.test.junit4.createAndroidComposeRule
import androidx.compose.ui.test.onNodeWithTag
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.performClick
import androidx.compose.ui.test.performScrollToIndex
import androidx.compose.ui.test.performTextReplacement
import java.io.File
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config
import org.robolectric.annotation.GraphicsMode

@RunWith(RobolectricTestRunner::class)
@Config(sdk = [35], qualifiers = "w360dp-h720dp-mdpi")
@GraphicsMode(GraphicsMode.Mode.NATIVE)
class MiuixCommentQuestionTest {
    @get:Rule val compose = createAndroidComposeRule<ComponentActivity>()
    private lateinit var dialog: AlertDialog

    @After fun close() {
        if (::dialog.isInitialized) compose.runOnUiThread { dialog.dismiss() }
    }

    @Test fun clippedCommentsShowTheExactPreviewLength() {
        compose.runOnUiThread {
            val preview = MiuixCommentQuestion.Preview("命中 1 条，本次发送 1 条正文。", mapOf(0 to "c1"))
            val form = MiuixCommentQuestion(compose.activity, "测试模型", "全部评论", listOf("字".repeat(1023)),
                "", preview, setOf(0)) { preview }
            dialog = MiuixDialogBuilder(compose.activity, true).setTitle("问这些评论").setView(form.view).show()
        }
        compose.onNodeWithText("c1 · 仅取前 1023 个字符").assertIsDisplayed()
    }

    @Test @Config(sdk = [28, 35])
    fun deselectingAnExcerptRetainsTheQuestionAndUpdatesCoverageBeforeConfirmation() {
        val prompts = mutableListOf<String>()
        compose.runOnUiThread {
            val form = MiuixCommentQuestion(
                compose.activity, "测试模型", "“参数” · 作者发布 · 原顺序",
                listOf("白天的参数写在视频开头。", "蓝调时刻的参数是 ISO 100，光圈 f/8，快门 1/4 秒。"), "",
                MiuixCommentQuestion.Preview("命中 2 条，本次发送 2 条正文。", mapOf(0 to "c1", 1 to "c2")),
            ) { index ->
                assertEquals(0, index)
                MiuixCommentQuestion.Preview("命中 2 条，本次发送 1 条正文。未勾选 1 条。", mapOf(1 to "c1"))
            }
            dialog = MiuixDialogBuilder(compose.activity, true).setTitle("问这些评论").setView(form.view)
                .setPositiveButton("确认发送", null).setNegativeButton("取消", null).show()
            dialog.getButton(AlertDialog.BUTTON_POSITIVE).setOnClickListener { prompts.add(form.question()) }
        }
        compose.onNodeWithTag("comment.question.input").performTextReplacement(" 蓝调时刻推荐什么参数？ ")
        compose.onNodeWithTag("comment.question.row.0").assertIsOn().performClick()
        compose.onNodeWithTag("comment.question.row.0").assertIsOff()
        compose.onNodeWithTag("comment.question.row.1").assertIsOn()
        compose.onNodeWithText("命中 2 条，本次发送 1 条正文。未勾选 1 条。").assertIsDisplayed()
        savePreview()
        compose.runOnIdle { assertEquals(emptyList<String>(), prompts) }
        compose.onNodeWithTag("miuix.dialog.button.-1").performClick()
        compose.runOnIdle { assertEquals(listOf("蓝调时刻推荐什么参数？"), prompts) }
    }

    private fun savePreview() {
        if (android.os.Build.VERSION.SDK_INT >= 33) return
        val directory = System.getenv("DOUAI_CHAT_SCREENSHOTS")?.let(::File) ?: return
        compose.waitForIdle()
        compose.runOnUiThread {
            assertTrue(directory.isDirectory || directory.mkdirs())
            val view = dialog.window!!.decorView
            val bitmap = Bitmap.createBitmap(view.width, view.height, Bitmap.Config.ARGB_8888)
            view.draw(Canvas(bitmap))
            File(directory, "comment-question.png").outputStream().use {
                assertTrue(bitmap.compress(Bitmap.CompressFormat.PNG, 100, it))
            }
            bitmap.recycle()
        }
    }

    @Test @Config(qualifiers = "w360dp-h480dp-mdpi")
    fun aLongAnswerKeepsVerifiedReferencesReachable() {
        var selected = -1
        compose.runOnUiThread {
            dialog = MiuixCommentQuestion.showAnswer(compose.activity, "评论回答", "回答内容。".repeat(200),
                listOf("c2 · 原评论")) { _, position -> selected = position }
        }
        compose.onNodeWithTag("comment.question.answer").performScrollToIndex(2)
        compose.onNodeWithTag("comment.question.reference.0").assertIsDisplayed().performClick()
        compose.runOnIdle { assertEquals(0, selected) }
    }
}
