package com.douai.module.ui.miuix

import android.content.Context
import android.view.View
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.lazy.LazyListState
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.ExperimentalLayoutApi
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.Alignment
import androidx.compose.ui.platform.ComposeView
import androidx.compose.ui.platform.ViewCompositionStrategy
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.input.ImeAction
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.foundation.text.KeyboardActions
import androidx.compose.ui.platform.LocalSoftwareKeyboardController
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import java.util.function.Consumer
import java.util.function.LongConsumer
import top.yukonga.miuix.kmp.basic.BasicComponent
import top.yukonga.miuix.kmp.basic.Text
import top.yukonga.miuix.kmp.basic.TextButton
import top.yukonga.miuix.kmp.basic.TextField
import top.yukonga.miuix.kmp.theme.MiuixTheme

/** One persistent editor and list: new pages update rows without recreating input or the dialog. */
@OptIn(ExperimentalLayoutApi::class)
class MiuixCommentSearch(
    context: Context,
    private val changed: Consumer<String>,
    private val selected: Consumer<String>,
    private val loadMore: Runnable,
) : AutoCloseable {
    class Entry @JvmOverloads constructor(
        val id: String, val title: String, val body: String,
        val translated: Boolean = false, val alternative: String = "", val canThread: Boolean = false,
    )
    class ThreadRow(val entry: Entry, val depth: Int, val byAuthor: Boolean)
    class Segment(val millis: Long, val time: String, val comments: List<Entry>)
    class Position(
        val query: String, val media: Int, val author: Boolean, val digged: Boolean, val order: Int,
        val focus: Long, val groupTime: Long?, val groupOffset: Int, val rowId: String?, val rowOffset: Int,
    )
    private var draft by mutableStateOf("")
    private var status by mutableStateOf("")
    private var entries by mutableStateOf<List<Entry>>(emptyList())
    private var canLoad by mutableStateOf(false)
    private var loading by mutableStateOf(false)
    private var summarize by mutableStateOf<Runnable?>(null)
    private var question by mutableStateOf<Runnable?>(null)
    private var segments by mutableStateOf<List<Segment>>(emptyList())
    private var segmentCount by mutableStateOf(0)
    private var seek by mutableStateOf<LongConsumer?>(null)
    private var playableDuration by mutableStateOf(0L)
    private var focus by mutableStateOf(ALL_COMMENTS)
    private var restoring: Position? = null
    private var groupsState by mutableStateOf(LazyListState())
    private var rowsState by mutableStateOf(LazyListState())
    private companion object {
        const val ALL_COMMENTS = -1L
        const val ALL_SEGMENTS = -2L
    }
    private var caption by mutableStateOf("加载更多评论")
    private var transcripts by mutableStateOf(false)
    private var translations by mutableStateOf(false)
    private var openThread: Consumer<String>? = null
    private var threadAnchor by mutableStateOf<String?>(null)
    private var threadRows by mutableStateOf<List<ThreadRow>>(emptyList())
    private var threadScroll = LazyListState()
    private var closed = false
    private var filters by mutableStateOf(false)
    private var media by mutableStateOf(0)
    private var onlyAuthor by mutableStateOf(false)
    private var onlyDigged by mutableStateOf(false)
    private var order by mutableStateOf(0)
    val view: View = ComposeView(context.formComposeContext()).apply {
        tag = "comment.search.root"
        id = View.generateViewId()
        setViewCompositionStrategy(ViewCompositionStrategy.DisposeOnDetachedFromWindow)
        (this.context as? HostComposeContext)?.bindConfiguration(this)
        setContent {
            HostSettingsTheme {
                val keyboard = LocalSoftwareKeyboardController.current
                if (threadAnchor != null) {
                    ThreadPanel()
                    return@HostSettingsTheme
                }
                Column(
                    Modifier.fillMaxWidth().heightIn(max = 460.dp).padding(horizontal = 16.dp)
                        .testTag("comment.search.root"),
                    verticalArrangement = Arrangement.spacedBy(8.dp),
                ) {
                    TextField(
                        value = draft,
                        onValueChange = { value ->
                            if (!closed) {
                                val next = value.take(128)
                                if (draft != next) { draft = next; changed.accept(next) }
                            }
                        },
                        label = when {
                            translations && transcripts -> "搜索评论、译文或转写"
                            translations -> "搜索评论或已显示译文"
                            transcripts -> "搜索评论或已有转写"
                            else -> "搜索评论"
                        },
                        useLabelAsPlaceholder = true,
                        singleLine = true,
                        keyboardOptions = KeyboardOptions(imeAction = ImeAction.Search),
                        keyboardActions = KeyboardActions(onSearch = { keyboard?.hide() }),
                        modifier = Modifier.fillMaxWidth().testTag("comment.search.query"),
                    )
                    val group = segments.firstOrNull { it.millis == focus }
                    val showGroups = focus == ALL_SEGMENTS
                    val visibleRows = group?.comments ?: entries
                    val onlyTranslations = if (showGroups) segments.all { segment -> segment.comments.all { it.translated } }
                        else visibleRows.isNotEmpty() && visibleRows.all { it.translated }
                    val coverage = when {
                        group != null -> "${group.time} · ${group.comments.size} 条评论"
                        showGroups -> "命中 ${entries.size} 条，${segmentCount} 条带时间标记，共 ${segments.size} 个时间点"
                        else -> status
                    }
                    Text(if (onlyTranslations) "$coverage。仅命中译文，无法用原文提问。" else coverage,
                        fontSize = 13.sp, color = MiuixTheme.colorScheme.onSurfaceVariantSummary,
                        modifier = Modifier.fillMaxWidth().testTag("comment.search.status"))
                    FlowRow(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(6.dp),
                        verticalArrangement = Arrangement.spacedBy(4.dp)) {
                        if (segments.isNotEmpty()) {
                            TextButton(text = when {
                                showGroups -> "评论"
                                group != null -> "返回"
                                else -> "片段"
                            }, onClick = {
                                keyboard?.hide()
                                filters = false
                                focus = if (showGroups) ALL_COMMENTS else ALL_SEGMENTS
                            }, modifier = Modifier.testTag("comment.search.segments"))
                        }
                        TextButton(text=if(filters) "收起" else if(segments.isEmpty()) "筛选与排序" else "筛选",onClick={filters=!filters},
                            modifier=Modifier.testTag("comment.search.filters"))
                        question?.let { action ->
                            val canAsk = !onlyTranslations && visibleRows.isNotEmpty()
                            TextButton(text = "问这些评论", enabled = !loading && !closed && canAsk,
                                onClick = { keyboard?.hide(); action.run() }, modifier = Modifier.testTag("comment.search.ask"))
                        }
                    }
                    if(filters) {
                        FlowRow(Modifier.weight(1f,fill=false).fillMaxWidth().heightIn(max=160.dp).verticalScroll(rememberScrollState())) {
                            listOf(1 to "图片",2 to "语音",4 to "视频").forEach { (bit,label)->
                                TextButton(text=label+if(media and bit!=0)" ✓" else "",onClick={media=media xor bit;changed.accept(draft)})
                            }
                            TextButton(text="作者发布"+if(onlyAuthor)" ✓" else "",onClick={onlyAuthor=!onlyAuthor;changed.accept(draft)})
                            TextButton(text="作者赞过"+if(onlyDigged)" ✓" else "",onClick={onlyDigged=!onlyDigged;changed.accept(draft)})
                            listOf("原顺序","点赞最多","最新","最早").forEachIndexed { index,label->
                                TextButton(text=label+if(order==index)" ✓" else "",onClick={order=index;changed.accept(draft)})
                            }
                        }
                        Text("媒体多选任一命中；其他条件同时满足。未知点赞/时间排末尾。",fontSize=12.sp)
                    }
                    if (focus != ALL_COMMENTS && playableDuration <= 0) {
                        Text("暂时无法定位，可查看原评论",fontSize=12.sp)
                    }
                    LazyColumn(
                        modifier = Modifier.weight(1f, fill = false).fillMaxWidth().heightIn(max = 300.dp)
                            .testTag("comment.search.results"),
                        state = if (showGroups) groupsState else rowsState,
                    ) {
                        if (showGroups) items(segments, key = { it.millis }) { segment ->
                            Row(Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically) {
                                TextButton(text = segment.time, enabled = !closed && segment.millis < playableDuration,
                                    onClick = { if (!closed) seek?.accept(segment.millis) },
                                    modifier = Modifier.testTag("comment.search.seek.${segment.millis}"))
                                val first = segment.comments.first()
                                BasicComponent(
                                    title = if (segment.comments.size == 1) "查看原评论" else "查看 ${segment.comments.size} 条评论",
                                    summary = if (first.translated) "译文 · " + first.body else first.body,
                                    onClick = {
                                        if (!closed) {
                                            if (segment.comments.size == 1) selected.accept(first.id)
                                            else {
                                                rowsState = LazyListState()
                                                focus = segment.millis
                                            }
                                        }
                                    },
                                    modifier = Modifier.weight(1f).testTag("comment.search.group.${segment.millis}"),
                                )
                            }
                        } else if (visibleRows.isEmpty()) item {
                            BasicComponent(
                                title = if (draft.isBlank()) "暂无可查找的评论" else "未找到匹配评论",
                                summary = "可继续加载评论后查找",
                                modifier = Modifier.testTag("comment.search.empty"),
                            )
                        } else items(visibleRows, key = { it.id }) { row ->
                            CommentRow(row)
                        }
                    }
                    Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                        TextButton(
                            text = caption,
                            enabled = canLoad && !loading && !closed,
                            onClick = { if (!closed && canLoad && !loading) loadMore.run() },
                            modifier = Modifier.weight(1f).heightIn(min = 48.dp).testTag("comment.search.more"),
                        )
                        summarize?.let { action ->
                            TextButton(text = "总结已加载评论", enabled = !loading && !closed,
                                onClick = { keyboard?.hide(); action.run() },
                                modifier = Modifier.weight(1.12f).heightIn(min = 48.dp).testTag("comment.search.summarize"))
                        }
                    }
                }
            }
        }
    }

    @Composable
    private fun CommentRow(row: Entry, depth: Int = 0, byAuthor: Boolean = false, inThread: Boolean = false) {
        if (!inThread && !row.canThread && !row.translated && row.alternative.isEmpty()) {
            BasicComponent(
                title = row.title,
                summary = row.body,
                onClick = { if (!closed) selected.accept(row.id) },
                modifier = Modifier.testTag("comment.search.row.${row.id}"),
            )
            return
        }
        val keyboard = LocalSoftwareKeyboardController.current
        val active = row.id == threadAnchor
        val accent = MiuixTheme.colorScheme.primary
        val muted = MiuixTheme.colorScheme.onSurfaceVariantSummary
        val tag = if (inThread) "comment.thread" else "comment.search"
        var swapped by remember(row.id, row.body, row.translated, row.alternative) { mutableStateOf(false) }
        val showingTranslation = row.translated != swapped
        val translatedHit = row.translated && draft.isNotBlank()
        Column(
            Modifier.fillMaxWidth().padding(start = (depth.coerceIn(0, 3) * 12).dp, top = 4.dp, bottom = 4.dp)
                .background(if (active) accent.copy(alpha = .08f) else MiuixTheme.colorScheme.background, RoundedCornerShape(12.dp))
                .padding(horizontal = 10.dp),
        ) {
            Column(Modifier.fillMaxWidth().clickable { if (!closed) selected.accept(row.id) }
                .padding(vertical = 8.dp).testTag("$tag.row.${row.id}")) {
                val label = buildList {
                    if (byAuthor) add("作品作者")
                    add(row.title)
                    if (showingTranslation) add(if (translatedHit) "译文命中" else "译文")
                    else if (row.translated) add("原文")
                }.joinToString(" · ")
                Text(label, fontSize = 13.sp, color = if (byAuthor || active) accent else muted,
                    fontWeight = if (byAuthor) FontWeight.SemiBold else FontWeight.Normal)
                Text(if (swapped) row.alternative else row.body, fontSize = 15.sp,
                    modifier = Modifier.padding(top = 4.dp))
            }
            if (row.alternative.isNotBlank() || row.canThread && !inThread) {
                Row(horizontalArrangement = Arrangement.spacedBy(16.dp)) {
                    if (row.alternative.isNotBlank()) Text(
                        if (showingTranslation) "看原文" else "看译文", color = accent, fontSize = 14.sp,
                        modifier = Modifier.clickable { swapped = !swapped }.padding(vertical = 8.dp)
                            .testTag("$tag.toggle.${row.id}"),
                    )
                    if (row.canThread && !inThread) Text("只看这串", color = accent, fontSize = 14.sp,
                        modifier = Modifier.clickable {
                            keyboard?.hide()
                            if (!closed) openThread?.accept(row.id)
                        }.padding(vertical = 8.dp).testTag("comment.search.thread.${row.id}"))
                }
            }
        }
    }

    @Composable
    private fun ThreadPanel() {
        Column(Modifier.fillMaxWidth().heightIn(max = 460.dp).padding(horizontal = 16.dp)
            .testTag("comment.thread.panel"), verticalArrangement = Arrangement.spacedBy(6.dp)) {
            Row(Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically) {
                Text("本串已加载 ${threadRows.size} 条", fontSize = 14.sp, modifier = Modifier.weight(1f))
                TextButton("返回结果", onClick = { setThread(null, emptyList()) },
                    modifier = Modifier.testTag("comment.thread.back"))
            }
            LazyColumn(Modifier.fillMaxWidth().weight(1f, fill = false).testTag("comment.thread.list"),
                state = threadScroll) {
                items(threadRows, key = { it.entry.id }) { item ->
                    CommentRow(item.entry, item.depth, item.byAuthor, true)
                }
            }
        }
    }

    fun setThreadAction(action: Consumer<String>) { openThread = action }
    fun threadId(): String? = threadAnchor
    fun setThread(id: String?, rows: List<ThreadRow>) {
        if (closed) return
        val index = rows.indexOfFirst { it.entry.id == id }
        if (index < 0) {
            threadAnchor = null
            threadRows = emptyList()
            return
        }
        if (threadAnchor != id) threadScroll = LazyListState((index - 1).coerceAtLeast(0))
        threadRows = rows.toList()
        threadAnchor = id
    }
    fun setTranslationSearch(value: Boolean) { translations = value }
    fun query(): String = draft
    fun mediaMask(): Int = media
    fun authorOnly(): Boolean = onlyAuthor
    fun diggedOnly(): Boolean = onlyDigged
    fun sortOrder(): Int = order
    fun setTranscriptSearch(value: Boolean) { transcripts = value }
    fun setSummaryAction(action: Runnable) { summarize = action }
    fun setQuestionAction(action: Runnable) { question = action }
    fun activeSegmentMillis(): Long = focus
    fun setSeekAction(action: LongConsumer) { seek = action }
    fun setSeekDuration(duration: Long) { playableDuration = duration }
    fun setSegments(rows: List<Segment>, count: Int) {
        segments = rows
        segmentCount = count
        if (rows.isEmpty()) focus = ALL_COMMENTS
        else if (focus > 0 && rows.none { it.millis == focus }) focus = ALL_SEGMENTS
        restoring?.let { resume ->
            // A page can insert earlier timestamps while the native comments are visible.
            val groupIndex = rows.indexOfFirst { it.millis == resume.groupTime }
            val group = rows.firstOrNull { it.millis == focus }
            val rowIndex = group?.comments?.indexOfFirst { it.id == resume.rowId } ?: -1
            groupsState = if (groupIndex < 0) LazyListState() else LazyListState(groupIndex, resume.groupOffset)
            rowsState = if (rowIndex < 0) LazyListState() else LazyListState(rowIndex, resume.rowOffset)
            restoring = null
        }
    }
    @JvmOverloads
    fun position(target: Long = focus): Position? {
        if (focus == ALL_COMMENTS) return null
        val first = segments.getOrNull(groupsState.firstVisibleItemIndex)?.millis
        val anchor = if (target > 0) target else first
        val row = segments.firstOrNull { it.millis == focus }?.comments?.getOrNull(rowsState.firstVisibleItemIndex)
        return Position(draft, media, onlyAuthor, onlyDigged, order, focus,
            anchor, if (anchor == first) groupsState.firstVisibleItemScrollOffset else 0,
            row?.id, rowsState.firstVisibleItemScrollOffset)
    }
    fun restore(position: Position) {
        draft = position.query
        media = position.media
        onlyAuthor = position.author
        onlyDigged = position.digged
        order = position.order
        focus = position.focus
        restoring = position
        if (segments.isNotEmpty()) setSegments(segments, segmentCount)
    }
    fun render(status: String, rows: List<Entry>, canLoadMore: Boolean, loading: Boolean, loadCaption: String) {
        if (closed) return
        this.status = status
        entries = rows.toList()
        canLoad = canLoadMore
        this.loading = loading
        caption = loadCaption
    }
    override fun close() {
        closed = true
        (view as ComposeView).disposeComposition()
    }
}
