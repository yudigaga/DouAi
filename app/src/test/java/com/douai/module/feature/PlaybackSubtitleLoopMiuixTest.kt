package com.douai.module.feature

import android.app.AlertDialog
import android.graphics.Bitmap
import android.graphics.Canvas
import androidx.activity.ComponentActivity
import androidx.compose.ui.test.*
import androidx.compose.ui.test.junit4.createAndroidComposeRule
import com.douai.module.ui.miuix.MiuixDialogBuilder
import com.douai.module.ui.miuix.MiuixPlaybackReading
import java.io.File
import org.junit.After
import org.junit.Assert.*
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config
import org.robolectric.annotation.GraphicsMode

@RunWith(RobolectricTestRunner::class)
@Config(sdk = [35], qualifiers = "w420dp-h900dp-mdpi")
@GraphicsMode(GraphicsMode.Mode.NATIVE)
class PlaybackSubtitleLoopMiuixTest {
    @get:Rule val compose = createAndroidComposeRule<ComponentActivity>()
    private lateinit var body: MiuixPlaybackReading
    private lateinit var dialog: AlertDialog
    private var looped: PlaybackSubtitleDocument.Clip? = null
    private var saved: PlaybackSubtitleDocument.Clip? = null
    private var stopped = false
    private val track = PlaybackSubtitleDocument("10", "11", "中文", 1, PlaybackReadingText.webvtt(
        "WEBVTT\n\n00:01.000 --> 00:02.300\n先选机位\n\n00:03.550 --> 00:05.100\n锁定曝光" +
                "\n\n00:05.200 --> 00:06.100\n对准天空测光\n\n00:06.400 --> 00:08.370\n再调低曝光" +
                "\n\n00:09.400 -->\n最后一句"
    ))
    private val actions = object : MiuixPlaybackReading.Actions, MiuixPlaybackReading.ClipActions {
        override fun chapters() {}
        override fun track() {}
        override fun model() {}
        override fun export() {}
        override fun ask(question: String, from: String, to: String) = error("Unexpected model request")
        override fun timeline(from: String, to: String) = error("Unexpected model request")
        override fun cancel() {}
        override fun row(index: Int) {}
        override fun citation(index: Int) {}
        override fun loopClip(clip: PlaybackSubtitleDocument.Clip) { looped = clip }
        override fun saveClip(clip: PlaybackSubtitleDocument.Clip) { saved = clip }
        override fun cancelLoop() { stopped = true }
    }

    private fun render(doc: PlaybackSubtitleDocument) {
        body.render("已读取「${doc.track}」共 ${doc.cues.size} 句", doc.cues.mapIndexed { index, cue ->
            MiuixPlaybackReading.Row("${index + 1} · ${PlaybackSubtitleDocument.clock(cue.startMs)}", cue.text)
        }, true, false, "选择模型", "", "", emptyList(), doc.generation.toInt(), doc)
    }

    private fun show() {
        compose.runOnUiThread {
            body = MiuixPlaybackReading(compose.activity, actions)
            body.setClipControls(actions, true)
            render(track)
            dialog = MiuixDialogBuilder(compose.activity, true).setTitle("章节与字幕")
                .setView(body.view).setNegativeButton("关闭", null).show()
        }
    }

    @After fun close() {
        compose.runOnUiThread {
            if (::dialog.isInitialized) dialog.dismiss()
            if (::body.isInitialized) body.close()
        }
    }

    @Test @Config(sdk = [28, 35])
    fun selectionUsesOriginalIndicesAcrossNonMatchingCuesAndNeverCallsAModel() {
        show()
        compose.onNodeWithTag("reading.search").performTextReplacement("曝光")
        compose.onNodeWithTag("reading.clip.choose").performClick()
        compose.onNodeWithTag("reading.clip.from").assertTextContains("2")
        compose.onNodeWithTag("reading.clip.loop").performScrollTo().performClick()
        compose.runOnIdle {
            assertSame(track, looped!!.document)
            assertEquals(3550L, looped!!.startMs)
            assertEquals(5100L, looped!!.endMs)
        }
        compose.onNodeWithTag("reading.clip.to").performTextReplacement("4")
        compose.onNodeWithTag("reading.clip.preview").assertTextContains("00:00:08.370", substring = true)
        compose.onNodeWithTag("reading.clip.save").performScrollTo().performClick()
        compose.runOnIdle { assertEquals("锁定曝光\n对准天空测光\n再调低曝光", saved!!.excerpt()) }
        savePreview()
        compose.onNodeWithTag("reading.clip.cancel").performScrollTo().performClick()
        compose.runOnIdle { assertTrue(stopped) }
    }

    @Test fun invalidEndsAndAChangedTrackCannotReuseThePreviousRange() {
        show()
        compose.runOnUiThread { body.focusClip(track, 4) }
        compose.onNodeWithTag("reading.clip.loop").assertIsNotEnabled()
        compose.onNodeWithTag("reading.clip.save").assertIsNotEnabled()
        compose.onNodeWithTag("reading.search").performTextReplacement("天空")
        compose.onNodeWithTag("reading.clip.from").assertDoesNotExist()
        compose.runOnUiThread { body.focusClip(track, 1); body.focusClip(track, 3, true) }
        compose.onNodeWithTag("reading.clip.to").assertTextContains("4")
        compose.runOnUiThread {
            render(PlaybackSubtitleDocument("10", "11", "英文", 2,
                PlaybackReadingText.webvtt("WEBVTT\n\n00:01.000 --> 00:02.500\nSky")))
            body.focusClip(track, 1)
        }
        compose.onNodeWithTag("reading.clip.save").assertDoesNotExist()
        compose.onNodeWithTag("reading.clip.choose").performClick()
        compose.onNodeWithTag("reading.clip.from").assertTextContains("1")
        compose.onNodeWithTag("reading.clip.to").assertTextContains("1")
        compose.onNodeWithTag("reading.clip.loop").performScrollTo().performClick()
        compose.runOnIdle { assertEquals("英文", looped!!.document.track) }
    }

    private fun savePreview() {
        if (android.os.Build.VERSION.SDK_INT >= 33) return
        val folder = System.getenv("DOUAI_CHAT_SCREENSHOTS")?.let(::File) ?: return
        compose.waitForIdle()
        compose.runOnUiThread {
            assertTrue(folder.isDirectory || folder.mkdirs())
            val view = dialog.window!!.decorView
            val bitmap = Bitmap.createBitmap(view.width, view.height, Bitmap.Config.ARGB_8888)
            view.draw(Canvas(bitmap))
            File(folder, "subtitle-loop.png").outputStream().use {
                assertTrue(bitmap.compress(Bitmap.CompressFormat.PNG, 100, it))
            }
            bitmap.recycle()
        }
    }
}
