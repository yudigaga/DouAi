package com.douai.module.ui.miuix

import android.app.AlertDialog
import android.graphics.Bitmap
import android.graphics.Canvas
import androidx.activity.ComponentActivity
import androidx.compose.ui.test.*
import androidx.compose.ui.test.junit4.createAndroidComposeRule
import org.junit.Assert.*
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config
import org.robolectric.annotation.GraphicsMode
import java.io.File

@RunWith(RobolectricTestRunner::class)
@Config(sdk = [28,35], qualifiers = "w360dp-h720dp-mdpi")
@GraphicsMode(GraphicsMode.Mode.NATIVE)
class MiuixFilteredWorksTest {
    @get:Rule val compose = createAndroidComposeRule<ComponentActivity>()

    @Test fun actionsReferToTheOriginalWorkAfterRemovingAnEarlierEntry() {
        lateinit var dialog: AlertDialog
        val calls = mutableListOf<String>()
        compose.runOnUiThread {
            val body = MiuixFilteredWorks(compose.activity, listOf(
                MiuixFilteredWorks.Row("200","林野","海边日落的曝光参数","低于最低点赞数"),
                MiuixFilteredWorks.Row("210","小北","三分钟学会调整色温","长视频"),
                MiuixFilteredWorks.Row("230","一路慢走","雨后巷子里的咖啡馆","屏蔽关键词"),
            ), { calls.add("open " + it) }, { calls.add("remove " + it) })
            dialog = MiuixDialogBuilder(compose.activity,true).setTitle("最近被筛掉")
                .setView(body.view).setNegativeButton("关闭", null).setNeutralButton("清空", null).show()
        }
        try {
            compose.onNodeWithText("低于最低点赞数").assertIsDisplayed()
            compose.onNodeWithText("@小北").assertIsDisplayed()
            if (android.os.Build.VERSION.SDK_INT == 28) System.getenv("DOUAI_CHAT_SCREENSHOTS")?.let { path ->
                compose.runOnIdle {
                    val root = dialog.window!!.decorView
                    val bitmap = Bitmap.createBitmap(root.width,root.height, Bitmap.Config.ARGB_8888)
                    root.draw(Canvas(bitmap))
                    File(path, "filter-recovery.png").apply { parentFile?.mkdirs() }.outputStream().use {
                        assertTrue(bitmap.compress(Bitmap.CompressFormat.PNG,100,it))
                    }
                    bitmap.recycle()
                }
            }
            compose.onNodeWithTag("filtered.remove.200").performClick()
            compose.onNodeWithTag("filtered.open.210").performClick()
            compose.onNodeWithTag("filtered.remove.210").performClick()
            compose.onNodeWithTag("filtered.remove.230").performClick()
            compose.onNodeWithText("暂无被筛掉的普通视频").assertIsDisplayed()
            compose.runOnIdle {
                assertEquals(listOf("remove 200","open 210","remove 210","remove 230"),calls)
            }
        } finally { compose.runOnUiThread { dialog.dismiss() } }
    }
}
