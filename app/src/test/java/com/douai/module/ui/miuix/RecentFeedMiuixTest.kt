package com.douai.module.ui.miuix

import android.app.AlertDialog
import android.graphics.Bitmap
import android.graphics.Canvas
import android.os.SystemClock
import androidx.activity.ComponentActivity
import androidx.compose.ui.test.assertIsDisplayed
import androidx.compose.ui.test.junit4.createAndroidComposeRule
import androidx.compose.ui.test.onNodeWithTag
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.performClick
import org.junit.Assert.assertEquals
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config
import org.robolectric.annotation.GraphicsMode
import java.io.File

@RunWith(RobolectricTestRunner::class)
@Config(sdk = [28, 35], qualifiers = "w360dp-h720dp-mdpi")
@GraphicsMode(GraphicsMode.Mode.NATIVE)
class RecentFeedMiuixTest {
    @get:Rule val compose = createAndroidComposeRule<ComponentActivity>()

    @Test fun removingRowsDoesNotOpenThemAndLeavesAnEmptyState() {
        lateinit var dialog: AlertDialog
        lateinit var body: MiuixRecentFeed
        val opened = mutableListOf<String>()
        val removed = mutableListOf<String>()
        compose.runOnUiThread {
            val now = SystemClock.elapsedRealtime()
            body = MiuixRecentFeed(compose.activity, listOf(
                MiuixRecentFeed.Row("123", "林野", "蓝调时刻", now, null),
                MiuixRecentFeed.Row("456", "山行", "海边路线", now - 120_000, null)
            ), { opened.add(it) }, { removed.add(it) })
            dialog = MiuixDialogBuilder(compose.activity, true).setTitle("刚刚刷过").setView(body.view)
                .setNegativeButton("关闭", null).setNeutralButton("清空", null).create()
            dialog.show()
        }
        try {
            compose.onNodeWithText("蓝调时刻").assertIsDisplayed()
            compose.onNodeWithText("2 分钟前 · @山行").assertIsDisplayed()
            if (android.os.Build.VERSION.SDK_INT == 28) System.getenv("DOUAI_CHAT_SCREENSHOTS")?.let { directory ->
                compose.runOnIdle {
                    val root = dialog.window!!.decorView
                    val bitmap = Bitmap.createBitmap(root.width, root.height, Bitmap.Config.ARGB_8888)
                    root.draw(Canvas(bitmap))
                    File(directory, "recent-feed.png").apply { parentFile?.mkdirs() }.outputStream().use {
                        bitmap.compress(Bitmap.CompressFormat.PNG, 100, it)
                    }
                    bitmap.recycle()
                }
            }
            compose.onNodeWithTag("recent.feed.remove.123").performClick()
            compose.onNodeWithTag("recent.feed.open.456").performClick()
            compose.onNodeWithTag("recent.feed.remove.456").performClick()
            compose.onNodeWithText("还没有记录，去首页推荐看看吧").assertIsDisplayed()
            compose.runOnIdle {
                assertEquals(listOf("456"), opened)
                assertEquals(listOf("123", "456"), removed)
            }
        } finally {
            compose.runOnUiThread { dialog.dismiss(); body.close() }
        }
    }
}
