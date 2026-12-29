package com.douai.module.ui.miuix

import android.content.Context
import android.view.View
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.text.selection.SelectionContainer
import androidx.compose.foundation.verticalScroll
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.ComposeView
import androidx.compose.ui.platform.ViewCompositionStrategy
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import top.yukonga.miuix.kmp.basic.Text
import top.yukonga.miuix.kmp.basic.TextField
import top.yukonga.miuix.kmp.theme.MiuixTheme

class MiuixReadingNote(
    context: Context, title: String, position: String, excerpt: String,
    initial: String, editing: Boolean, maxNote: Int,
) {
    private var memo by mutableStateOf(initial)
    fun note(): String = memo.trim()

    val view: View = ComposeView(context.formComposeContext()).apply {
        id = View.generateViewId()
        setViewCompositionStrategy(ViewCompositionStrategy.DisposeOnDetachedFromWindow)
        (this.context as? HostComposeContext)?.bindConfiguration(this)
        setContent {
            HostSettingsTheme {
                val secondary = MiuixTheme.colorScheme.onSurfaceVariantSummary
                Column(
                    Modifier.fillMaxWidth().heightIn(max = 460.dp).verticalScroll(rememberScrollState())
                        .padding(horizontal = 18.dp).testTag("reading.note.body"),
                    verticalArrangement = Arrangement.spacedBy(8.dp),
                ) {
                    if (editing) {
                        TextField(
                            value = memo, onValueChange = { if (it.length <= maxNote) memo = it },
                            label = "我的备注（可留空）", useLabelAsPlaceholder = true,
                            modifier = Modifier.fillMaxWidth().heightIn(max = 132.dp).testTag("reading.note.edit"),
                        )
                        Text("${memo.length} / $maxNote", fontSize = 12.sp, color = secondary)
                    } else if (memo.isNotBlank()) {
                        Text("我的备注", fontSize = 13.sp, color = secondary)
                        SelectionContainer { Text(memo, fontSize = 16.sp) }
                    }
                    Text(title, fontWeight = FontWeight.SemiBold, fontSize = 16.sp)
                    Text(position, color = secondary, fontSize = 13.sp)
                    SelectionContainer { Text(excerpt, fontSize = 15.sp, modifier = Modifier.testTag("reading.note.excerpt")) }
                }
            }
        }
    }
}
