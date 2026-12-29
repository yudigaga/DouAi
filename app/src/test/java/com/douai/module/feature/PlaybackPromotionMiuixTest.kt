package com.douai.module.feature

import android.graphics.Bitmap
import android.graphics.Canvas
import androidx.activity.ComponentActivity
import androidx.compose.ui.test.*
import androidx.compose.ui.test.junit4.createAndroidComposeRule
import com.douai.module.scan.HostAdaptation
import java.io.File
import org.junit.After
import org.junit.Assert.*
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config
import org.robolectric.annotation.GraphicsMode
import org.robolectric.shadows.ShadowDialog

@RunWith(RobolectricTestRunner::class)
@Config(sdk = [35], qualifiers = "w420dp-h900dp-mdpi")
@GraphicsMode(GraphicsMode.Mode.NATIVE)
class PlaybackPromotionMiuixTest {
    @get:Rule val compose = createAndroidComposeRule<ComponentActivity>()
    private val previous = HostAdaptation.currentProfile()
    private val work = Work()
    private val jumps = mutableListOf<Long>()

    class Point(val desc: String, val detail: String)
    class Chapter(val desc: String, var timestamp: Int, val points: List<Point> = emptyList()) {
        val addByClient = false
    }
    class Data(var adChapterIndexList: List<Int> = listOf(0, 1))
    class Work {
        val duration = 240_000
        val chapterData = Data()
        var sections = listOf(
            Chapter("器材展示", 102_000, listOf(Point("三脚架", "选择稳定的支撑点"))),
            Chapter("实拍体验", 118_000),
            Chapter("蓝调时刻的曝光设置", 135_000),
        )
        fun getAid() = "23"
        fun getMoreChapterList() = sections
    }

    private fun show() {
        compose.runOnUiThread {
            HostAdaptation.setCurrentProfile(HostAdaptation.PROFILE_417)
            PlaybackReadingDialog.show(compose.activity, work, { true }, { ms -> jumps.add(ms) })
        }
        compose.waitForIdle()
    }

    @After fun close() {
        compose.runOnUiThread {
            PlaybackReadingDialog.dismiss()
            HostAdaptation.setCurrentProfile(previous)
        }
    }

    @Test @Config(sdk = [28, 35])
    fun filteredPointRetainsOneExplicitActionForTheWholePromotedRun() {
        show()
        compose.onAllNodesWithText("平台标注推广").assertCountEquals(1)
        compose.onNodeWithText("01:42–02:15").assertExists()
        compose.onNodeWithTag("reading.nextChapter.0").assertIsDisplayed()
        savePreview()
        compose.onNodeWithTag("reading.search").performTextReplacement("稳定")
        compose.onNodeWithTag("reading.nextChapter.0").assertDoesNotExist()
        compose.runOnIdle { assertTrue(jumps.isEmpty()) }
        compose.onNodeWithTag("reading.nextChapter.1").performScrollTo().performClick()
        compose.runOnIdle { assertEquals(listOf(135_000L), jumps) }
    }

    @Test fun entirelyUntitledPromotionHasOneActionWithoutAnEmptyChapterRow() {
        work.sections = listOf(Chapter("", 0), Chapter("", 9000), Chapter("正片", 18000))
        show()
        compose.onAllNodesWithText("平台标注推广").assertCountEquals(1)
        compose.onNodeWithText("00:00–00:18").assertExists()
        compose.onNodeWithTag("reading.row.0").assertDoesNotExist()
        compose.onNodeWithTag("reading.nextChapter.0").performClick()
        compose.runOnIdle { assertEquals(listOf(18000L), jumps) }
    }

    @Test fun changedChapterStartCannotSeekFromTheOpenDetail() {
        show()
        compose.onNodeWithTag("reading.row.0").performClick()
        compose.runOnIdle { work.sections[0].timestamp = 103_000 }
        compose.onNodeWithText("跳到本章").performClick()
        compose.runOnIdle { assertTrue(jumps.isEmpty()) }
    }

    @Test fun staleBoundaryAndTerminalPromotionCannotIssueASeek() {
        show()
        compose.runOnIdle { work.sections.last().timestamp = 140_000 }
        compose.onNodeWithTag("reading.nextChapter.0").performClick()
        compose.runOnIdle {
            assertTrue(jumps.isEmpty())
            work.chapterData.adChapterIndexList = listOf(0, 1, 2)
        }
        show()
        compose.onNodeWithText("01:42–04:00").assertExists()
        compose.onNodeWithText("看下一章").assertDoesNotExist()
    }

    private fun savePreview() {
        if (android.os.Build.VERSION.SDK_INT != 28) return
        val folder = System.getenv("DOUAI_CHAT_SCREENSHOTS")?.let(::File) ?: return
        compose.runOnIdle {
            assertTrue(folder.isDirectory || folder.mkdirs())
            val root = ShadowDialog.getLatestDialog().window!!.decorView
            val image = Bitmap.createBitmap(root.width, root.height, Bitmap.Config.ARGB_8888)
            root.draw(Canvas(image))
            File(folder, "chapter-promotion.png").outputStream().use {
                assertTrue(image.compress(Bitmap.CompressFormat.PNG, 100, it))
            }
            image.recycle()
        }
    }
}
