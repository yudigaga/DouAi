package com.douai.module.ui.miuix

import android.app.AlertDialog
import android.content.Context
import android.view.View
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.itemsIndexed
import androidx.compose.foundation.selection.toggleable
import androidx.compose.foundation.text.KeyboardActions
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.ComposeView
import androidx.compose.ui.platform.LocalSoftwareKeyboardController
import androidx.compose.ui.platform.ViewCompositionStrategy
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.state.ToggleableState
import androidx.compose.ui.text.input.ImeAction
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import java.util.function.BiConsumer
import java.util.function.IntFunction
import top.yukonga.miuix.kmp.basic.Checkbox
import top.yukonga.miuix.kmp.basic.Text
import top.yukonga.miuix.kmp.basic.TextField
import top.yukonga.miuix.kmp.theme.MiuixTheme

class MiuixCommentQuestion(
    context: Context,
    model: String,
    scope: String,
    rows: List<String>,
    limit: String,
    initial: Preview,
    clipped: Set<Int> = emptySet(),
    toggle: IntFunction<Preview>,
) {
    class Preview(val coverage: String, val aliases: Map<Int, String>)
    companion object {
        @JvmStatic
        fun showAnswer(context: Context, title: String, body: String, references: List<String>,
                       locate: BiConsumer<AlertDialog, Int>): AlertDialog {
            lateinit var answer: AlertDialog
            val content = ComposeView(context.formComposeContext()).apply {
                id = View.generateViewId()
                setViewCompositionStrategy(ViewCompositionStrategy.DisposeOnDetachedFromWindow)
                (this.context as? HostComposeContext)?.bindConfiguration(this)
                setContent {
                    HostSettingsTheme {
                        LazyColumn(
                            modifier = Modifier.fillMaxWidth().heightIn(max = 460.dp)
                                .padding(horizontal = 18.dp).testTag("comment.question.answer"),
                        ) {
                            item { Text(body, fontSize = 15.sp) }
                            if (references.isNotEmpty()) item {
                                Text("点引用查看原评论", fontSize = 13.sp,
                                    color = MiuixTheme.colorScheme.onSurfaceVariantSummary,
                                    modifier = Modifier.padding(top = 16.dp))
                            }
                            itemsIndexed(references) { index, reference ->
                                Text(reference, fontSize = 14.sp, modifier = Modifier.fillMaxWidth()
                                    .clickable { locate.accept(answer, index) }.padding(vertical = 12.dp)
                                    .testTag("comment.question.reference.$index"))
                            }
                        }
                    }
                }
            }
            answer = MiuixDialogBuilder(context, true).setTitle(title).setView(content)
                .setNegativeButton("关闭", null).create()
            answer.show()
            return answer
        }
    }

    private var preview by mutableStateOf(initial)
    private var question by mutableStateOf("")
    fun question(): String = question.trim()

    val view: View = ComposeView(context.formComposeContext()).apply {
        id = View.generateViewId()
        setViewCompositionStrategy(ViewCompositionStrategy.DisposeOnDetachedFromWindow)
        (this.context as? HostComposeContext)?.bindConfiguration(this)
        setContent {
            HostSettingsTheme {
                val keyboard = LocalSoftwareKeyboardController.current
                val muted = MiuixTheme.colorScheme.onSurfaceVariantSummary
                Column(Modifier.fillMaxWidth().heightIn(max = 460.dp).padding(horizontal = 16.dp)) {
                    LazyColumn(
                        modifier = Modifier.weight(1f, fill = false).fillMaxWidth().testTag("comment.question.rows"),
                        verticalArrangement = Arrangement.spacedBy(8.dp),
                    ) {
                        item {
                            TextField(
                                value = question,
                                onValueChange = { if (it.length <= 4000) question = it },
                                label = "想从这些评论中了解什么？",
                                useLabelAsPlaceholder = true,
                                keyboardOptions = KeyboardOptions(imeAction = ImeAction.Done),
                                keyboardActions = KeyboardActions(onDone = { keyboard?.hide() }),
                                modifier = Modifier.fillMaxWidth().heightIn(max = 128.dp).testTag("comment.question.input"),
                            )
                        }
                        item {
                            Text(scope, fontSize = 14.sp)
                            Text(
                                "发送问题与带临时编号的勾选正文。单次最多 50 条、12,000 字符。$limit",
                                fontSize = 13.sp, color = muted,
                            )
                        }
                        itemsIndexed(rows) { index, text ->
                            val alias = preview.aliases[index]
                            Row(
                                Modifier.fillMaxWidth().toggleable(value = alias != null, role = Role.Checkbox) {
                                    preview = toggle.apply(index)
                                }.padding(vertical = 6.dp).testTag("comment.question.row.$index"),
                                verticalAlignment = Alignment.CenterVertically,
                            ) {
                                Column(Modifier.weight(1f)) {
                                    val label = alias ?: "未选"
                                    Text(if (index in clipped) "$label · 仅取前 ${text.length} 个字符" else label,
                                        fontSize = 12.sp, color = muted)
                                    Text(text, fontSize = 15.sp)
                                }
                                Checkbox(
                                    state = if (alias != null) ToggleableState.On else ToggleableState.Off,
                                    onClick = null, modifier = Modifier.padding(start = 12.dp),
                                )
                            }
                        }
                    }
                    Text("发送给 $model", fontSize = 14.sp, modifier = Modifier.padding(top = 8.dp))
                    Text(preview.coverage, fontSize = 13.sp, color = muted,
                        modifier = Modifier.fillMaxWidth().testTag("comment.question.coverage"))
                }
            }
        }
    }
}
