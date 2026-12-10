package com.douai.module.ui

import android.graphics.Rect
import android.view.View
import android.widget.ScrollView
import androidx.activity.ComponentActivity
import androidx.compose.ui.test.assertIsDisplayed
import androidx.compose.ui.test.onNodeWithTag
import androidx.compose.ui.test.performClick
import androidx.compose.ui.test.performScrollTo
import androidx.compose.ui.test.junit4.createAndroidComposeRule
import com.douai.module.config.HostSettingsStore
import com.douai.module.scan.HostAdaptation
import org.junit.Assert.assertEquals
import org.junit.Test
import org.junit.Rule
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config
import org.robolectric.annotation.GraphicsMode
import org.robolectric.shadows.ShadowDialog

@RunWith(RobolectricTestRunner::class)
@Config(sdk = [28], qualifiers = "w360dp-h760dp-notnight-mdpi")
@GraphicsMode(GraphicsMode.Mode.NATIVE)
class VideoCropSettingsMiuixTest {
    @get:Rule val compose = createAndroidComposeRule<ComponentActivity>()

    @Test fun selectingPortraitCropInTheHostLeavesLandscapeAdaptive() {
        lateinit var store: HostSettingsStore
        lateinit var screen: ModuleSettingsScreen
        HostAdaptation.setCurrentProfile(HostAdaptation.PROFILE_413)
        try {
            compose.runOnUiThread {
                store = HostSettingsStore(compose.activity)
                store.putBoolean("hide_video_black_edges", true)
                screen = ModuleSettingsScreen(compose.activity, store)
                compose.activity.setContentView(screen.createMiuixView())
            }
            compose.onNodeWithTag("settings.category.1").performScrollTo().performClick()
            compose.runOnIdle {
                val page = ShadowDialog.getLatestDialog().window!!.decorView
                val row = page.findViewWithTag<View>("settings.option.视频裁剪设置")
                val scroll = generateSequence(row.parent) { it.parent }.filterIsInstance<ScrollView>().first()
                val bounds = Rect(0, 0, row.width, row.height)
                scroll.offsetDescendantRectToMyCoords(row, bounds)
                scroll.scrollTo(0, bounds.top)
            }
            compose.onNodeWithTag("settings.option.视频裁剪设置").performClick()
            compose.onNodeWithTag("settings.option.横屏视频").assertIsDisplayed()
            compose.onNodeWithTag("settings.option.竖屏视频").performClick()
            compose.onNodeWithTag("miuix.dialog.choice.2").performClick()
            compose.runOnIdle {
                assertEquals("10", store.getString("video_crop_portrait_mode", ""))
                assertEquals("auto", store.getString("video_crop_landscape_mode", "auto"))
            }
        } finally {
            HostAdaptation.setCurrentProfile(null)
            compose.runOnUiThread {
                screen.close()
                compose.activity.setContentView(View(compose.activity))
            }
        }
    }
}
