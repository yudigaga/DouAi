package com.douai.module.ui.miuix

import android.content.Context
import android.view.View
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.itemsIndexed
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.ComposeView
import androidx.compose.ui.platform.ViewCompositionStrategy
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import java.util.function.BiConsumer
import top.yukonga.miuix.kmp.basic.Text
import top.yukonga.miuix.kmp.theme.MiuixTheme

class MiuixMixList(context: Context, rows: List<Item>, select: BiConsumer<Int, Boolean>) {
    class Item(val id: String, val title: String, lastSeen: String, updatedTo: Long) {
        val progress = "上次看到$lastSeen" + if (updatedTo > 0) "\n当时更新至第 $updatedTo 集" else ""
    }

    val view: View = ComposeView(context.formComposeContext()).apply {
        tag = "mix.list.root"
        id = View.generateViewId()
        setViewCompositionStrategy(ViewCompositionStrategy.DisposeOnDetachedFromWindow)
        (this.context as? HostComposeContext)?.bindConfiguration(this)
        setContent {
            HostSettingsTheme {
                LazyColumn(Modifier.fillMaxWidth().heightIn(max = 440.dp).padding(horizontal = 16.dp)) {
                    itemsIndexed(rows, key = { _, item -> item.id }) { index, item ->
                        Row(Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically) {
                            Column(Modifier.weight(1f).clickable { select.accept(index, false) }
                                .padding(vertical = 12.dp).testTag("mix.open." + item.id)) {
                                Text(item.title, fontWeight = FontWeight.Medium, maxLines = 2,
                                    overflow = TextOverflow.Ellipsis)
                                Spacer(Modifier.height(4.dp))
                                Text(item.progress, fontSize = 13.sp,
                                    color = MiuixTheme.colorScheme.onSurfaceVariantSummary)
                            }
                            Text("选集", color = MiuixTheme.colorScheme.primary,
                                modifier = Modifier.clickable { select.accept(index, true) }
                                    .padding(horizontal = 12.dp, vertical = 16.dp).testTag("mix.pick." + item.id))
                        }
                    }
                }
            }
        }
    }
}
