package com.douai.module.feature

import android.graphics.Bitmap
import android.graphics.Canvas
import androidx.activity.ComponentActivity
import androidx.compose.ui.test.*
import androidx.compose.ui.test.junit4.createAndroidComposeRule
import com.douai.module.scan.HostAdaptation
import org.junit.*
import org.junit.Assert.*
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config
import org.robolectric.annotation.GraphicsMode
import org.robolectric.shadows.ShadowAlertDialog
import java.io.File

@RunWith(RobolectricTestRunner::class)
@GraphicsMode(GraphicsMode.Mode.NATIVE)
@Config(sdk = [28, 35], qualifiers = "w390dp-h800dp-mdpi")
class CommentDiscussionMiuixTest {
    @get:Rule val compose = createAndroidComposeRule<ComponentActivity>()
    private val original = HostAdaptation.currentProfile()
    private val fixture = CommentSearchLaunchTest()
    private lateinit var hook: LoadedCommentSearchHook
    private lateinit var panel: CommentSearchLaunchTest.Native413
    private lateinit var reply: CommentSearchLaunchTest.Cell

    private fun comment(id: Int, name: String, text: String, root: String? = null, parent: String? = null) =
        CommentSearchLaunchTest.Cell(id, text).apply {
            comment.user = CommentSearchLaunchTest.DisplayUser(id.toString(), name)
            comment.replyId = root
            comment.replyToReplyId = parent
        }

    @Before fun setup() {
        compose.runOnUiThread {
            HostAdaptation.setCurrentProfile(HostAdaptation.PROFILE_413)
            LoadedCommentSearchHook.setWorkAuthor("11", "22", "12")
            hook = LoadedCommentSearchHook.install(fixture.api, CommentSearchLaunchTest::nativeTranslationType, null, true)
            hook.setOptions(true, false)
            panel = CommentSearchLaunchTest.Native413(compose.activity)
            compose.activity.setContentView(panel.recycler)
            reply = comment(12, "山行", "Meter for the sky first.", "11")
            reply.comment.rootCommentId = "90"
            reply.m.text = "先对天空测光。"
            reply.m.translateStatus = CommentSearchLaunchTest.TranslationStatus.TRANSLATED_SHOW
            panel.recycler.rows.data.addAll(listOf(
                comment(11, "林野", "海边日落怎么保留高光？"),
                reply,
                comment(13, "阿禾", "逆光时也可以吗？", "11", "12"),
                comment(14, "小北", "我也想知道。", "11", "85"),
                comment(90, "路人", "另一楼的评论"),
            ))
            fixture.fire(panel, panel.javaClass.getMethod("onShow"))
            LoadedCommentSearchHook.request(compose.activity, "22", { true }, { false })
        }
    }

    @After fun close() {
        compose.runOnUiThread {
            if (::hook.isInitialized) hook.close()
            LoadedCommentSearchHook.setWorkAuthor("","","")
            HostAdaptation.setCurrentProfile(original)
        }
    }

    private fun searchTranslation() {
        compose.onNodeWithTag("comment.search.query").performTextReplacement("天空")
        compose.onNodeWithText("译文命中", substring = true).assertIsDisplayed()
        compose.onNodeWithText("先对天空测光。").assertIsDisplayed()
    }

    @Test fun translationSwitchDoesNotNavigateAndHidingItDropsTheHitWithoutChangingRowCount() {
        searchTranslation()
        compose.onNodeWithTag("comment.search.ask").assertIsNotEnabled()
        compose.onNodeWithText("仅命中译文，无法用原文提问", substring = true).assertIsDisplayed()
        save("translation-search")
        compose.onNodeWithTag("comment.search.toggle.12").performClick()
        compose.onNodeWithText("Meter for the sky first.").assertIsDisplayed()
        compose.onNodeWithTag("comment.search.toggle.12").performClick()
        compose.onNodeWithText("先对天空测光。").assertIsDisplayed()
        compose.runOnIdle {
            assertEquals(-1, panel.recycler.position)
            val hidden = CommentSearchLaunchTest.TranslationStatus.TRANSLATED_HIDE
            reply.m.LJIILL(hidden)
            fixture.fire(reply.m, reply.m.javaClass.getMethod("LJIILL", hidden.javaClass), hidden)
        }
        compose.onNodeWithTag("comment.search.empty").assertIsDisplayed()
        compose.onNodeWithTag("comment.search.query").performTextReplacement("sky")
        compose.onNodeWithTag("comment.search.toggle.12").assertDoesNotExist()
        compose.onNodeWithTag("comment.search.row.12").assertIsDisplayed()
    }

    @Test fun aRealParentWithTheMissingContextLabelAsNicknameStillHasAReplyLink() {
        searchTranslation()
        compose.runOnIdle { reply.comment.user = CommentSearchLaunchTest.DisplayUser("12", "上文未加载") }
        compose.onNodeWithTag("comment.search.thread.12").performClick()
        compose.onNodeWithText("阿禾 回复 上文未加载", substring = true).assertIsDisplayed()
        compose.onNodeWithText("小北 · 上文未加载", substring = true).assertIsDisplayed()
    }

    @Test fun oneThreadShowsAncestorsAndRepliesOutsideTheFilterThenRestoresTheSameQuery() {
        searchTranslation()
        compose.onNodeWithTag("comment.search.thread.12").performClick()
        compose.onNodeWithText("本串已加载 4 条").assertIsDisplayed()
        compose.onNodeWithText("海边日落怎么保留高光？").assertIsDisplayed()
        compose.onNodeWithText("作品作者", substring = true).assertIsDisplayed()
        compose.onNodeWithText("阿禾 回复 山行", substring = true).assertIsDisplayed()
        compose.onNodeWithText("上文未加载", substring = true).assertIsDisplayed()
        compose.onNodeWithText("另一楼的评论").assertDoesNotExist()
        compose.onNodeWithTag("comment.search.ask").assertDoesNotExist()
        save("comment-thread")
        compose.onNodeWithTag("comment.thread.back").performClick()
        compose.onNodeWithTag("comment.search.query").assertTextContains("天空")
        compose.onNodeWithTag("comment.search.row.11").assertDoesNotExist()
        compose.onNodeWithTag("comment.search.thread.12").performClick()
        compose.runOnIdle { panel.recycler.rows.data.add(0, comment(91,"新人","新插入的评论")) }
        compose.onNodeWithTag("comment.thread.row.13").performClick()
        compose.runOnIdle { assertEquals(3,panel.recycler.position) }
    }

    private fun save(name: String) {
        if (android.os.Build.VERSION.SDK_INT != 28) return
        val dir = System.getenv("DOUAI_CHAT_SCREENSHOTS")?.let(::File) ?: return
        compose.runOnIdle {
            val root = ShadowAlertDialog.getLatestAlertDialog().window!!.decorView
            val bitmap = Bitmap.createBitmap(root.width, root.height, Bitmap.Config.ARGB_8888)
            root.draw(Canvas(bitmap))
            File(dir,"$name.png").apply { parentFile?.mkdirs() }.outputStream().use {
                assertTrue(bitmap.compress(Bitmap.CompressFormat.PNG, 100, it))
            }
            bitmap.recycle()
        }
    }
}
