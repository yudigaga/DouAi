package com.douai.module.feature

import android.graphics.Bitmap
import android.graphics.Canvas
import androidx.activity.ComponentActivity
import androidx.compose.ui.test.assertIsDisplayed
import androidx.compose.ui.test.junit4.createAndroidComposeRule
import androidx.compose.ui.test.onAllNodesWithTag
import androidx.compose.ui.test.onNodeWithTag
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.performClick
import androidx.compose.ui.test.performTextReplacement
import com.douai.module.scan.HostAdaptation
import org.junit.After
import org.junit.Assert.*
import org.junit.Before
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config
import org.robolectric.annotation.GraphicsMode
import org.robolectric.shadows.ShadowAlertDialog
import java.io.File

@RunWith(RobolectricTestRunner::class)
@Config(sdk = [28, 35], qualifiers = "w360dp-h720dp-mdpi")
@GraphicsMode(GraphicsMode.Mode.NATIVE)
class MiuixReadingNoteTest {
    @get:Rule val compose = createAndroidComposeRule<ComponentActivity>()
    private lateinit var accounts: NativeFollowLists
    private lateinit var store: PlaybackBookmarkStore
    private val uid = "987654"
    private val initial = HostAdaptation.currentProfile()

    class Work {
        @JvmField val duration = 99000
        fun getAid() = "1001"
        fun getMoreChapterList() = listOf(Chapter())
    }
    class Chapter {
        @JvmField val timestamp = 42000
        @JvmField val desc = "蓝调时刻"
        @JvmField val points = listOf(Point())
    }
    class Point {
        @JvmField val desc = "保留天空的颜色"
        @JvmField val detail = "先对亮部测光，再调整前景。"
    }

    @Before fun setup() {
        compose.runOnUiThread {
            HostAdaptation.setCurrentProfile(HostAdaptation.PROFILE_417)
            accounts = NativeFollowLists({ NativeFollowLists.Account(uid, "sec") },
                { _, _ -> error("Unexpected fetch") }, null)
            HostTargets.field(NativeFollowLists::class.java, "active").set(null, accounts)
            assertEquals(uid, PlaybackBookmarks.account())
            store = PlaybackBookmarkStore(File(compose.activity.noBackupFilesDir, "douai-playback-bookmarks"))
        }
    }

    @After fun close() {
        compose.runOnUiThread {
            PlaybackReadingDialog.dismiss()
            accounts.close()
            HostTargets.field(NativeFollowLists::class.java, "active").set(null, null)
            HostAdaptation.setCurrentProfile(initial)
        }
    }

    private fun awaitTag(tag: String) {
        compose.waitUntil(5000) { compose.onAllNodesWithTag(tag).fetchSemanticsNodes().isNotEmpty() }
    }

    @Test fun chapterPointSavesSourceAndPersonalNoteAndRemainsSearchable() {
        compose.runOnUiThread {
            PlaybackReadingDialog.show(compose.activity, Work(), { true }, { error("Unexpected seek") })
        }
        compose.onNodeWithTag("reading.search").performTextReplacement("亮部")
        compose.onNodeWithTag("reading.row.1").assertIsDisplayed().performClick()
        compose.onNodeWithText("存为笔记").performClick()
        compose.onNodeWithTag("reading.note.edit").performTextReplacement("傍晚去海边试试")
        compose.onNodeWithText("章节要点 · 蓝调时刻").assertIsDisplayed()
        compose.onNodeWithTag("reading.note.excerpt").assertIsDisplayed()
        if (android.os.Build.VERSION.SDK_INT == 28) System.getenv("DOUAI_CHAT_SCREENSHOTS")?.let { path ->
            compose.runOnIdle {
                val root = ShadowAlertDialog.getLatestAlertDialog().window!!.decorView
                val image = Bitmap.createBitmap(root.width,root.height,Bitmap.Config.ARGB_8888)
                root.draw(Canvas(image))
                File(path,"chapter-note.png").apply { parentFile?.mkdirs() }.outputStream().use {
                    assertTrue(image.compress(Bitmap.CompressFormat.PNG,100,it))
                }
                image.recycle()
            }
        }
        compose.onNodeWithText("保存").performClick()
        compose.waitUntil(5000) { store.readings(uid).size == 1 }
        val saved = store.readings(uid).single()
        assertEquals(42000L, saved.start())
        assertEquals(-1L, saved.end())
        assertEquals("保留天空的颜色\n先对亮部测光，再调整前景。", saved.excerpt())
        assertEquals("傍晚去海边试试", saved.note())
        compose.runOnUiThread {
            PlaybackReadingDialog.dismiss()
            PlaybackBookmarks.show(compose.activity)
        }
        awaitTag("bookmark.query")
        compose.onNodeWithText("片段与笔记").performClick()
        awaitTag("bookmark.row." + saved.key())
        compose.onNodeWithTag("bookmark.query").performTextReplacement("亮部")
        compose.onNodeWithTag("bookmark.row." + saved.key()).performClick()
        compose.onNodeWithText("跳到本章").assertIsDisplayed()
        compose.onNodeWithText("傍晚去海边试试").assertIsDisplayed()
    }

    @Test fun staleClipSelectionDoesNotSaveWhenTheOriginalTrackIsGone() {
        var current = true
        compose.runOnUiThread {
            PlaybackBookmarks.saveClip(compose.activity, uid, "1001", 1040, 2900, "原句") { current }
        }
        compose.onNodeWithTag("reading.note.edit").performTextReplacement("旧轨道")
        compose.runOnIdle { current = false }
        compose.onNodeWithText("保存").performClick()
        compose.runOnIdle { assertTrue(store.readings(uid).isEmpty()) }
    }

    @Test fun returningToTheOriginalAccountDoesNotReviveAPhotoBookmarkEditor() {
        val row = store.addPhoto(uid, "1001", PhotoPageAccess.Page(1, 4, ""), "林野", "线路图")
        compose.runOnUiThread { PlaybackBookmarks.show(compose.activity) }
        awaitTag("bookmark.query")
        compose.onNodeWithText("图集").performClick()
        awaitTag("bookmark.manage." + row.key())
        compose.onNodeWithTag("bookmark.manage." + row.key()).performClick()
        compose.onNodeWithText("修改备注").performClick()
        compose.onNodeWithText("保存").assertIsDisplayed()
        compose.runOnIdle {
            FollowListSnapshot.activateAccount("123456")
            assertEquals(uid, PlaybackBookmarks.account())
        }
        org.robolectric.shadows.ShadowLooper.getShadowMainLooper().idleFor(java.time.Duration.ofMillis(600))
        compose.onNodeWithText("保存").assertDoesNotExist()
        assertEquals("", store.photos(uid).single().note())
    }
}
