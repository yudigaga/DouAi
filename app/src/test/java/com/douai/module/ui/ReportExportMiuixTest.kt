package com.douai.module.ui

import android.widget.ScrollView
import androidx.activity.ComponentActivity
import androidx.compose.ui.test.assertIsDisplayed
import androidx.compose.ui.test.junit4.createAndroidComposeRule
import androidx.compose.ui.test.onNodeWithTag
import androidx.compose.ui.test.performClick
import com.douai.module.analytics.AnalyticsSnapshot
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config
import org.robolectric.annotation.GraphicsMode
import org.robolectric.shadows.ShadowDialog

@RunWith(RobolectricTestRunner::class)
@Config(sdk = [28, 35], qualifiers = "w360dp-h720dp-mdpi")
@GraphicsMode(GraphicsMode.Mode.NATIVE)
class ReportExportMiuixTest {
    @get:Rule val compose = createAndroidComposeRule<ComponentActivity>()
    private var dialog: ReportExportDialog? = null
    private val exported = mutableListOf<String>()

    private fun openContent() {
        compose.runOnUiThread {
            val host = object : ReportExportDialog.Host {
                override fun switchRange(days: Int) = error("Unexpected range switch to $days")
                override fun export(format: ReportImageExport.Format, document: ReportImageExport.Document) {
                    assertEquals(ReportImageExport.Format.LONG_PNG, format)
                    exported.add(document.title)
                }
            }
            dialog = ReportExportDialog(compose.activity, true, AnalyticsSnapshot.empty(), 7, null, null, 0, host)
            dialog!!.show()
        }
        compose.waitForIdle()
    }

    private fun open() {
        openContent()
        compose.onNodeWithTag("analytics.export.content.card").assertIsDisplayed().performClick()
        compose.onNodeWithTag("analytics.export.format.png").assertIsDisplayed().performClick()
        compose.waitForIdle()
    }

    @After fun close() {
        compose.runOnUiThread { dialog?.close() }
    }

    @Test fun expandingPeriodsLeavesTheCurrentSnapshotAvailable() {
        openContent()
        compose.onNodeWithTag("analytics.export.content.full").assertIsDisplayed()
        compose.onNodeWithTag("analytics.export.content.periods").assertIsDisplayed().performClick()
        compose.waitForIdle()
        compose.runOnUiThread {
            val scroll = ShadowDialog.getLatestDialog().window!!.decorView
                .findViewWithTag<ScrollView>("analytics.export.scroll")
            scroll.scrollTo(0, scroll.getChildAt(0).height)
        }
        compose.waitForIdle()
        compose.onNodeWithTag("analytics.export.content.week").assertIsDisplayed().performClick()
        compose.onNodeWithTag("analytics.export.format.pdf").assertIsDisplayed()
        assertTrue(exported.isEmpty())
    }

    @Test fun onlyExplicitConfirmationExportsTheCard() {
        open()
        compose.runOnUiThread { dialog!!.close() }
        compose.waitForIdle()
        assertTrue(exported.isEmpty())
        open()
        compose.runOnUiThread {
            val scroll = ShadowDialog.getLatestDialog().window!!.decorView
                .findViewWithTag<ScrollView>("analytics.export.scroll")
            scroll.scrollTo(0, scroll.getChildAt(0).height)
        }
        compose.waitForIdle()
        compose.onNodeWithTag("analytics.export.confirm").assertIsDisplayed().performClick()
        compose.waitForIdle()
        assertEquals(listOf("精简分享卡"), exported)
    }
}
