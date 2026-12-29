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
import androidx.compose.ui.test.performTextReplacement
import java.io.File
import org.junit.Assert.*
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config
import org.robolectric.annotation.GraphicsMode

@RunWith(RobolectricTestRunner::class)
@Config(sdk = [28], qualifiers = "w360dp-h760dp-xhdpi")
@GraphicsMode(GraphicsMode.Mode.NATIVE)
class SavedPlacesMiuixTest {
    @get:Rule val compose = createAndroidComposeRule<ComponentActivity>()
    private val rows = listOf(
        MiuixSavedPlaces.Item("101", "海边书屋", "海口市", "龙华区", "样例路 6 号", "二楼有露台，适合看日落。", 2),
        MiuixSavedPlaces.Item("102", "老街咖啡", "海口市", "美兰区", "示例街 12 号", "周六去试试椰子咖啡。", 1),
        MiuixSavedPlaces.Item("103", "灯塔栈道", "三亚市", "天涯区", "", "", 3)
    )

    private fun snapshot(name: String, dialog: AlertDialog) {
        System.getenv("DOUAI_CHAT_SCREENSHOTS")?.let { path ->
            compose.runOnUiThread {
                val dir = File(path)
                assertTrue(dir.isDirectory || dir.mkdirs())
                val view = dialog.window!!.decorView
                val image = Bitmap.createBitmap(view.width, view.height, Bitmap.Config.ARGB_8888)
                view.draw(Canvas(image))
                File(dir, name).outputStream().use { assertTrue(image.compress(Bitmap.CompressFormat.PNG, 100, it)) }
                image.recycle()
            }
        }
    }

    @Test fun cityAndTextFiltersCombineAndSurviveNotesUpdates() {
        lateinit var dialog: AlertDialog
        lateinit var body: MiuixSavedPlaces
        var selected = ""
        compose.runOnUiThread {
            body = MiuixSavedPlaces(compose.activity, rows)
            body.select = java.util.function.Consumer { selected = it.id }
            dialog = MiuixDialogBuilder(compose.activity, true).setTitle("想去清单")
                .setView(body.view).setNegativeButton("关闭", null).show()
        }
        try {
            compose.onNodeWithText("海边书屋").assertIsDisplayed()
            compose.onNodeWithText("三亚市 · 天涯区\n未提供详细地址").assertIsDisplayed()
            snapshot("saved-places.png", dialog)
            compose.onNodeWithText("海口市").performClick()
            compose.onNodeWithText("灯塔栈道").assertDoesNotExist()
            compose.onNodeWithTag("places.search").performTextReplacement("露台")
            compose.onNodeWithText("老街咖啡").assertDoesNotExist()
            compose.onNodeWithTag("places.item.101").performClick()
            compose.runOnIdle { assertEquals("101", selected) }
            compose.onNodeWithTag("places.search").performTextReplacement("示例街")
            compose.onNodeWithText("老街咖啡").assertIsDisplayed()
            compose.runOnUiThread { body.update(rows.filter { it.id != "102" }) }
            compose.onNodeWithText("没有匹配的地点").assertIsDisplayed()
        } finally { compose.runOnUiThread { dialog.dismiss() } }
    }

    @Test fun detailDisplaysRealFieldsAndOpensTheChosenSource() {
        lateinit var dialog: AlertDialog
        var selected = -1
        compose.runOnUiThread {
            val view = MiuixSavedPlaces.detail(compose.activity, rows.first(),
                listOf("周末逛书店，二楼的窗景很美", "书店新到的摄影画册")) { selected = it }
            dialog = MiuixDialogBuilder(compose.activity, true).setTitle(rows.first().name).setView(view)
                .setNegativeButton("返回", null).setPositiveButton("改笔记", null)
                .setNeutralButton("删除", null).show()
        }
        try {
            compose.onNodeWithText("海口市 · 龙华区\n样例路 6 号").assertIsDisplayed()
            compose.onNodeWithText("二楼有露台，适合看日落。").assertIsDisplayed()
            snapshot("saved-place-detail.png", dialog)
            compose.onNodeWithTag("places.open.1").performClick()
            compose.runOnIdle { assertEquals(1, selected) }
        } finally { compose.runOnUiThread { dialog.dismiss() } }
    }
}
