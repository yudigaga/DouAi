package com.douai.module.ui.miuix

import android.content.Context
import android.view.View
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.runtime.remember
import androidx.compose.runtime.toMutableStateList
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.ComposeView
import androidx.compose.ui.platform.ViewCompositionStrategy
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import java.util.function.Consumer
import top.yukonga.miuix.kmp.basic.Text
import top.yukonga.miuix.kmp.theme.MiuixTheme

class MiuixFilteredWorks(context: Context, rows: List<Row>, open: Consumer<String>, remove: Consumer<String>) {
    class Row(val aid: String, val author: String, val description: String, val reason: String)

    val view: View = ComposeView(context.formComposeContext()).apply {
        id = View.generateViewId()
        setViewCompositionStrategy(ViewCompositionStrategy.DisposeOnDetachedFromWindow)
        (this.context as? HostComposeContext)?.bindConfiguration(this)
        setContent {
            HostSettingsTheme {
                val visible = remember { rows.toMutableStateList() }
                val secondary = MiuixTheme.colorScheme.onSurfaceVariantSummary
                Column(Modifier.fillMaxWidth().heightIn(max = 460.dp).padding(horizontal = 16.dp)) {
                    Text("主推荐 · 仅本次保留 20 条，点作品查看原作", fontSize = 13.sp, color = secondary)
                    LazyColumn(Modifier.fillMaxWidth().weight(1f, fill = false).testTag("filtered.list")) {
                        if (visible.isEmpty()) item {
                            Text("暂无被筛掉的普通视频", modifier = Modifier.padding(vertical = 24.dp))
                        }
                        items(visible, key = { it.aid }) { entry ->
                            androidx.compose.foundation.layout.Row(Modifier.fillMaxWidth(),
                                verticalAlignment = Alignment.CenterVertically) {
                                Column(Modifier.weight(1f).clickable { open.accept(entry.aid) }
                                    .padding(vertical = 12.dp).testTag("filtered.open." + entry.aid),
                                    verticalArrangement = Arrangement.spacedBy(3.dp)) {
                                    Text(entry.reason, color = MiuixTheme.colorScheme.primary, fontSize = 13.sp)
                                    Text(entry.description.ifBlank { "作品 " + entry.aid }, maxLines = 2,
                                        fontWeight = FontWeight.Medium, overflow = TextOverflow.Ellipsis)
                                    if (entry.author.isNotBlank()) Text("@" + entry.author, color = secondary,
                                        fontSize = 13.sp, maxLines = 1, overflow = TextOverflow.Ellipsis)
                                }
                                Text("移除", color = secondary, fontSize = 14.sp,
                                    modifier = Modifier.clickable {
                                        remove.accept(entry.aid)
                                        visible.remove(entry)
                                    }.padding(horizontal = 10.dp, vertical = 14.dp).testTag("filtered.remove." + entry.aid))
                            }
                        }
                    }
                }
            }
        }
    }
}
