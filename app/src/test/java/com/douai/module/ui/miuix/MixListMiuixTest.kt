package com.douai.module.ui.miuix

import android.app.AlertDialog
import android.graphics.Bitmap
import android.graphics.Canvas
import androidx.activity.ComponentActivity
import androidx.compose.ui.test.assertIsDisplayed
import androidx.compose.ui.test.junit4.createAndroidComposeRule
import androidx.compose.ui.test.onNodeWithTag
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.performClick
import java.io.File
import org.junit.Assert.*
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config
import org.robolectric.annotation.GraphicsMode

@RunWith(RobolectricTestRunner::class)
@Config(sdk = [28], qualifiers = "w360dp-h720dp-xhdpi")
@GraphicsMode(GraphicsMode.Mode.NATIVE)
class MixListMiuixTest {
    @get:Rule val compose = createAndroidComposeRule<ComponentActivity>()

    @Test fun resumeAndEpisodeSelectionAreDistinct() {
        lateinit var dialog: AlertDialog
        val selected = mutableListOf<Pair<Int, Boolean>>()
        compose.runOnUiThread {
            val body = MiuixMixList(compose.activity, listOf(
                MiuixMixList.Item("12", "海边的蓝调时刻", "第 4 集 · 01:16", 8),
                MiuixMixList.Item("23", "街头摄影练习", "第 2 集 · 00:32", 0),
                MiuixMixList.Item("35", "零基础学剪辑", "第 5 集", 12)
            )) { index, choose -> selected.add(index to choose) }
            dialog = MiuixDialogBuilder(compose.activity, true).setTitle("在看的合集")
                .setView(body.view).setNegativeButton("关闭", null).show()
        }
        try {
            compose.onNodeWithText("海边的蓝调时刻").assertIsDisplayed()
            compose.onNodeWithText("上次看到第 4 集 · 01:16\n当时更新至第 8 集").assertIsDisplayed()
            compose.onNodeWithText("上次看到第 2 集 · 00:32").assertIsDisplayed()
            System.getenv("DOUAI_CHAT_SCREENSHOTS")?.let { path ->
                compose.runOnUiThread {
                    val folder = File(path)
                    assertTrue(folder.isDirectory || folder.mkdirs())
                    val view = dialog.window!!.decorView
                    val bitmap = Bitmap.createBitmap(view.width, view.height, Bitmap.Config.ARGB_8888)
                    view.draw(Canvas(bitmap))
                    File(folder, "mix-list.png").outputStream().use {
                        assertTrue(bitmap.compress(Bitmap.CompressFormat.PNG, 100, it))
                    }
                    bitmap.recycle()
                }
            }
            compose.onNodeWithTag("mix.open.12").performClick()
            compose.onNodeWithTag("mix.pick.23").performClick()
            compose.runOnIdle { assertEquals(listOf(0 to false, 1 to true), selected) }
        } finally { compose.runOnUiThread { dialog.dismiss() } }
    }
}
