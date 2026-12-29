package com.douai.module.ui.miuix

import android.content.Context
import android.view.View
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.lazy.itemsIndexed
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.KeyboardActions
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.platform.ComposeView
import androidx.compose.ui.platform.LocalSoftwareKeyboardController
import androidx.compose.ui.platform.ViewCompositionStrategy
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.input.ImeAction
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import java.util.function.Consumer
import java.util.function.IntConsumer
import top.yukonga.miuix.kmp.basic.Text
import top.yukonga.miuix.kmp.basic.TextField
import top.yukonga.miuix.kmp.theme.MiuixTheme

class MiuixSavedPlaces(context: Context, initial: List<Item>) {
    class Item(val id: String, val name: String, val city: String, val district: String, val address: String,
               val note: String, val count: Int) {
        val display = location(city, district, address)
        val search = listOf(name, city, district, address, note).joinToString("\n")
    }

    private var rows by mutableStateOf(initial)
    private var city by mutableStateOf<String?>(null)
    lateinit var select: Consumer<Item>

    fun update(items: List<Item>) {
        rows = items
        if (items.none { it.city == city }) city = null
    }

    val view: View = surface(context, "places.root") {
        var query by remember { mutableStateOf("") }
        val keyboard = LocalSoftwareKeyboardController.current
        val cities = remember(rows) { rows.map { it.city }.distinct().sortedBy { it.isBlank() } }
        val visible = remember(rows, city, query) {
            val text = query.trim()
            rows.filter { (city == null || it.city == city) && it.search.contains(text, ignoreCase = true) }
        }
        val secondary = MiuixTheme.colorScheme.onSurfaceVariantSummary
        Column(Modifier.fillMaxWidth().heightIn(max = 500.dp).padding(horizontal = 16.dp),
            verticalArrangement = Arrangement.spacedBy(8.dp)) {
            if (rows.isNotEmpty()) {
                TextField(value = query, onValueChange = { query = it.take(128) },
                    label = "搜索地点、地址或笔记", useLabelAsPlaceholder = true, singleLine = true,
                    keyboardOptions = KeyboardOptions(imeAction = ImeAction.Search),
                    keyboardActions = KeyboardActions(onSearch = { keyboard?.hide() }),
                    modifier = Modifier.fillMaxWidth().testTag("places.search"))
                Row(Modifier.fillMaxWidth().horizontalScroll(rememberScrollState()),
                    horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                    (listOf<String?>(null) + cities).forEach { value ->
                        val active = value == city
                        Text(value?.ifEmpty { "城市未提供" } ?: "全部", fontSize = 14.sp,
                            color = if (active) MiuixTheme.colorScheme.primary else secondary,
                            modifier = Modifier.clip(RoundedCornerShape(18.dp))
                                .background(if (active) MiuixTheme.colorScheme.primary.copy(alpha = .12f)
                                    else MiuixTheme.colorScheme.secondaryContainer)
                                .clickable { city = value; keyboard?.hide() }
                                .padding(horizontal = 15.dp, vertical = 8.dp))
                    }
                }
            }
            LazyColumn(Modifier.fillMaxWidth().weight(1f, fill = false)) {
                if (visible.isEmpty()) item {
                    Text(if (rows.isEmpty()) "在带有地点的作品中打开快捷菜单，保存想去的地点。" else "没有匹配的地点",
                        color = secondary, modifier = Modifier.padding(vertical = 16.dp))
                }
                items(visible, key = { it.id }) { place ->
                    Column(Modifier.fillMaxWidth().clickable { keyboard?.hide(); select.accept(place) }
                        .padding(vertical = 12.dp).testTag("places.item." + place.id),
                        verticalArrangement = Arrangement.spacedBy(4.dp)) {
                        Row(Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically) {
                            Text(place.name, fontWeight = FontWeight.SemiBold, maxLines = 2,
                                overflow = TextOverflow.Ellipsis, modifier = Modifier.weight(1f))
                            Text("${place.count} 个作品", fontSize = 13.sp, color = secondary,
                                modifier = Modifier.padding(start = 10.dp))
                        }
                        Text(place.display, color = secondary, fontSize = 14.sp, maxLines = 2,
                            overflow = TextOverflow.Ellipsis)
                        if (place.note.isNotBlank()) Text(place.note, fontSize = 14.sp, maxLines = 1,
                            overflow = TextOverflow.Ellipsis)
                    }
                }
            }
        }
    }

    companion object {
        @JvmStatic fun location(city: String, district: String, address: String): String {
            val area = listOf(city, district).filter { it.isNotBlank() }.distinct().joinToString(" · ")
            val street = address.ifBlank { "未提供详细地址" }
            return if (area.isEmpty()) street else "$area\n$street"
        }

        @JvmStatic fun detail(context: Context, place: Item, works: List<String>, open: IntConsumer): View =
            surface(context, "places.detail") {
                LazyColumn(Modifier.fillMaxWidth().heightIn(max = 420.dp).padding(horizontal = 20.dp)) {
                    item {
                        Text(place.display, modifier = Modifier.padding(vertical = 8.dp))
                        if (place.note.isNotEmpty()) Text(place.note, fontSize = 15.sp,
                            color = MiuixTheme.colorScheme.onSurfaceVariantSummary, modifier = Modifier.padding(bottom = 12.dp))
                        Text("关联作品", fontWeight = FontWeight.SemiBold, modifier = Modifier.padding(top = 8.dp))
                    }
                    itemsIndexed(works) { index, title ->
                        Text(title, maxLines = 2, overflow = TextOverflow.Ellipsis,
                            color = MiuixTheme.colorScheme.primary,
                            modifier = Modifier.fillMaxWidth().clickable { open.accept(index) }
                                .padding(vertical = 12.dp).testTag("places.open.$index"))
                    }
                }
            }

        private fun surface(context: Context, label: String, content: @Composable () -> Unit): View =
            ComposeView(context.formComposeContext()).apply {
                tag = label
                id = View.generateViewId()
                setViewCompositionStrategy(ViewCompositionStrategy.DisposeOnDetachedFromWindow)
                (this.context as? HostComposeContext)?.bindConfiguration(this)
                setContent { HostSettingsTheme { content() } }
            }
    }
}
