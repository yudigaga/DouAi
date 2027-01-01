package com.douai.module.ui

import android.app.AlertDialog
import android.app.Dialog
import androidx.activity.ComponentActivity
import androidx.compose.ui.test.assertIsDisplayed
import androidx.compose.ui.test.assertIsNotEnabled
import androidx.compose.ui.test.junit4.createAndroidComposeRule
import androidx.compose.ui.test.onNodeWithTag
import androidx.compose.ui.test.performClick
import com.douai.module.config.HostSettingsStore
import com.douai.module.config.HotUpdatePolicy
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config
import org.robolectric.annotation.GraphicsMode

@RunWith(RobolectricTestRunner::class)
@Config(sdk = [35], qualifiers = "w360dp-h760dp-notnight-mdpi")
@GraphicsMode(GraphicsMode.Mode.NATIVE)
class HotUpdateSettingsMiuixTest {
    @get:Rule val compose = createAndroidComposeRule<ComponentActivity>()

    @Test fun categoryToggleRemembersIndividualChoicesUntilExplicitSave() {
        val dialogs = mutableListOf<Dialog>()
        val updates = mutableListOf<String>()
        val patch = "patch:410701:0123456789abcdef0123456789abcdef:aaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaa"
        val store = HostSettingsStore(compose.activity)
        val original = store.getString(HotUpdatePolicy.KEY, HotUpdatePolicy.FOLLOW)
        try {
            compose.runOnUiThread {
                store.putString(HotUpdatePolicy.KEY, HotUpdatePolicy.FOLLOW)
                HotUpdateSettingsDialog(compose.activity, store, true, { d ->
                    dialogs.add(d)
                    d.show()
                }, { updates.add(it) }, mapOf(patch to "补丁 #2 · v3")).open()
            }
            compose.onNodeWithTag("settings.option.接收方式").performClick()
            compose.onNodeWithTag("miuix.dialog.choice.1").performClick()
            compose.onNodeWithTag("settings.option.选择代码补丁").assertIsDisplayed().performClick()
            compose.onNodeWithTag("miuix.dialog.choice.0").performClick()
            compose.runOnIdle {
                (dialogs.last() as AlertDialog).getButton(AlertDialog.BUTTON_POSITIVE).performClick()
            }
            compose.onNodeWithTag("settings.toggle.接收全部代码补丁").performClick()
            compose.onNodeWithTag("settings.option.选择代码补丁").assertIsNotEnabled()
            compose.onNodeWithTag("settings.toggle.接收全部代码补丁").performClick()
            compose.runOnIdle {
                assertEquals(HotUpdatePolicy.FOLLOW, store.getString(HotUpdatePolicy.KEY, ""))
                assertTrue(updates.isEmpty())
            }
            compose.onNodeWithTag("miuix.dialog.button.-1").performClick()
            compose.runOnIdle {
                val saved = HotUpdatePolicy.parse(store.getString(HotUpdatePolicy.KEY, ""))
                assertEquals(HotUpdatePolicy.SELECTED, saved.mode)
                assertEquals(setOf(patch), saved.allowed)
                assertEquals(listOf(HotUpdateSettingsDialog.summary(store)), updates)
                assertFalse(dialogs.any { it.isShowing })
            }
        } finally {
            compose.runOnUiThread {
                dialogs.asReversed().forEach { it.dismiss() }
                store.putString(HotUpdatePolicy.KEY, original)
            }
        }
    }

    @Test fun detailBrowserCanBlockAChannelOnANarrowScreen() {
        val dialogs = mutableListOf<AlertDialog>()
        val store = HostSettingsStore(compose.activity)
        val original = store.getString(HotUpdatePolicy.KEY, "")
        val series = "resource_series:410701:" + "c".repeat(32)
        val entry = com.douai.module.feature.HotUpdateItem(
            "resource:410701:" + "a".repeat(32), series, "danmu_manager · v9 · aaaaaa", 55000, true, "", 8
        )
        try {
            compose.runOnUiThread {
                store.putString(HotUpdatePolicy.KEY, HotUpdatePolicy.FOLLOW)
                HotUpdateSettingsDialog(compose.activity, store, true, { d ->
                    dialogs.add(d as AlertDialog)
                    d.show()
                }, {}, listOf(entry)).open()
            }
            compose.onNodeWithTag("settings.option.推送明细").assertIsDisplayed().performClick()
            compose.runOnIdle {
                val list = dialogs.last().window!!.decorView.findViewWithTag<android.widget.ListView>("hot_update.results")
                assertTrue(list.height > 0)
                assertEquals(1, list.count)
                list.performItemClick(list.adapter.getView(0, null, list), 0, 0)
            }
            compose.runOnIdle {
                val group = dialogs.last().window!!.decorView.findViewWithTag<android.widget.RadioGroup>("hot_update.rule")
                assertEquals(5, group.childCount)
                group.getChildAt(4).performClick()
                dialogs.last().getButton(AlertDialog.BUTTON_POSITIVE).performClick()
            }
            compose.runOnIdle { dialogs[1].getButton(AlertDialog.BUTTON_POSITIVE).performClick() }
            compose.runOnIdle {
                assertEquals(HotUpdatePolicy.FOLLOW, store.getString(HotUpdatePolicy.KEY, ""))
                dialogs.first().getButton(AlertDialog.BUTTON_POSITIVE).performClick()
                val saved = HotUpdatePolicy.parse(store.getString(HotUpdatePolicy.KEY, ""))
                assertEquals(HotUpdatePolicy.EXCEPT, saved.mode)
                assertEquals(setOf(series), saved.denied)
                assertFalse(entry.accepted(saved))
            }
        } finally {
            compose.runOnUiThread {
                dialogs.asReversed().forEach { it.dismiss() }
                store.putString(HotUpdatePolicy.KEY, original)
            }
        }
    }
}
