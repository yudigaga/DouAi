package com.douai.module.ui.miuix

import android.content.Context
import android.graphics.Bitmap
import android.os.SystemClock
import android.view.View
import androidx.compose.foundation.Image
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.runtime.remember
import androidx.compose.runtime.toMutableStateList
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.asImageBitmap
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

class MiuixRecentFeed(context: Context, rows: List<Row>, select: Consumer<String>, remove: Consumer<String>) {
    class Row(val aid: String, val author: String, val description: String, val seenAt: Long, val cover: Bitmap?)

    val view: View = ComposeView(context.formComposeContext()).apply {
        tag = "recent.feed.root"
        id = View.generateViewId()
        setViewCompositionStrategy(ViewCompositionStrategy.DisposeOnDetachedFromWindow)
        (this.context as? HostComposeContext)?.bindConfiguration(this)
        setContent {
            HostSettingsTheme {
                val visible = remember { rows.toMutableStateList() }
                val secondary = MiuixTheme.colorScheme.onSurfaceVariantSummary
                Column(Modifier.fillMaxWidth().heightIn(max = 460.dp).padding(horizontal = 16.dp)) {
                    Text("仅限本次使用 · 最近 20 条推荐视频", fontSize = 13.sp, color = secondary)
                    LazyColumn(Modifier.fillMaxWidth().weight(1f, fill = false)) {
                        if (visible.isEmpty()) item {
                            Text("还没有记录，去首页推荐看看吧", modifier = Modifier.padding(vertical = 24.dp))
                        }
                        items(visible, key = { it.aid }) { item ->
                            androidx.compose.foundation.layout.Row(
                                Modifier.fillMaxWidth().padding(vertical = 6.dp),
                                verticalAlignment = Alignment.CenterVertically
                            ) {
                                androidx.compose.foundation.layout.Row(
                                    Modifier.weight(1f).clickable { select.accept(item.aid) }
                                        .padding(vertical = 6.dp).testTag("recent.feed.open." + item.aid),
                                    verticalAlignment = Alignment.CenterVertically
                                ) {
                                    Box(Modifier.size(42.dp).clip(RoundedCornerShape(12.dp))
                                        .background(MiuixTheme.colorScheme.secondaryContainer),
                                        contentAlignment = Alignment.Center) {
                                        if (item.cover != null) {
                                            Image(item.cover.asImageBitmap(), null, Modifier.fillMaxSize())
                                        } else {
                                            val initial = if (item.author.isBlank()) "影"
                                                else item.author.substring(0, Character.charCount(item.author.codePointAt(0)))
                                            Text(initial, fontSize = 16.sp)
                                        }
                                    }
                                    Spacer(Modifier.width(12.dp))
                                    Column(Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(3.dp)) {
                                        Text(item.description.ifBlank { "作品 " + item.aid }, maxLines = 2,
                                            overflow = TextOverflow.Ellipsis, fontWeight = FontWeight.Medium)
                                        val minutes = (SystemClock.elapsedRealtime() - item.seenAt) / 60_000
                                        val time = when {
                                            minutes < 1 -> "刚刚"
                                            minutes < 60 -> "${minutes} 分钟前"
                                            minutes < 1440 -> "${minutes / 60} 小时前"
                                            else -> "${minutes / 1440} 天前"
                                        }
                                        Text(time + if (item.author.isBlank()) "" else " · @" + item.author,
                                            color = secondary, fontSize = 13.sp, maxLines = 1,
                                            overflow = TextOverflow.Ellipsis)
                                    }
                                }
                                Text("移除", color = secondary, fontSize = 13.sp,
                                    modifier = Modifier.clickable {
                                        remove.accept(item.aid)
                                        visible.remove(item)
                                    }.padding(horizontal = 10.dp, vertical = 14.dp).testTag("recent.feed.remove." + item.aid))
                            }
                        }
                    }
                }
            }
        }
    }

    fun close() { (view as ComposeView).disposeComposition() }
}
