package com.douai.module.ui.miuix

import android.content.Context
import android.view.View
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.lazy.itemsIndexed
import androidx.compose.foundation.lazy.rememberLazyListState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.KeyboardActions
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.ComposeView
import androidx.compose.ui.platform.LocalSoftwareKeyboardController
import androidx.compose.ui.platform.ViewCompositionStrategy
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.text.input.ImeAction
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.douai.module.feature.PlaybackSubtitleAiSource
import com.douai.module.feature.PlaybackSubtitleDocument
import top.yukonga.miuix.kmp.basic.BasicComponent
import top.yukonga.miuix.kmp.basic.Text
import top.yukonga.miuix.kmp.basic.TextButton
import top.yukonga.miuix.kmp.basic.TextField
import top.yukonga.miuix.kmp.theme.MiuixTheme

/** Reading controls stay in the host Compose environment, including empty and failure states. */
class MiuixPlaybackReading(context: Context, private val actions: Actions): AutoCloseable {
    interface Actions {
        fun chapters()
        fun track()
        fun export()
        fun model()
        fun ask(question: String, from: String, to: String)
        fun timeline(from: String, to: String)
        fun cancel()
        fun row(index: Int)
        fun citation(index: Int)
    }
    interface ClipActions {
        fun loopClip(clip: PlaybackSubtitleDocument.Clip)
        fun saveClip(clip: PlaybackSubtitleDocument.Clip)
        fun cancelLoop()
    }
    class Row @JvmOverloads constructor(
        val title: String, val text: String, val promotion: String? = null, val nextChapter: Runnable? = null,
    )
    private var rows by mutableStateOf<List<Row>>(emptyList())
    private var citations by mutableStateOf<List<Row>>(emptyList())
    private var status by mutableStateOf("")
    private var model by mutableStateOf("选择模型")
    private var answer by mutableStateOf("")
    private var coverage by mutableStateOf("")
    private var subtitle by mutableStateOf(false)
    private var document by mutableStateOf<PlaybackSubtitleDocument?>(null)
    private var selection by mutableStateOf<PlaybackSubtitleAiSource?>(null)
    private var selectionRevision by mutableIntStateOf(0)
    private var busy by mutableStateOf(false)
    private var revision by mutableStateOf(0)
    private var query by mutableStateOf("")
    private var clipActions by mutableStateOf<ClipActions?>(null)
    private var canCancelLoop by mutableStateOf(false)
    private var editingClip by mutableStateOf(false)
    private var clipFrom by mutableStateOf("")
    private var clipTo by mutableStateOf("")
    private var clipFocus by mutableIntStateOf(0)
    private var selectionEpoch by mutableIntStateOf(0)
    private var closed=false
    val view: View = ComposeView(context.formComposeContext()).apply {
        tag="playback.reading.root"; id=View.generateViewId()
        setViewCompositionStrategy(ViewCompositionStrategy.DisposeOnDetachedFromWindow)
        (this.context as? HostComposeContext)?.bindConfiguration(this)
        setContent { HostSettingsTheme {
            var question by remember { mutableStateOf("") }
            var from by remember(revision,subtitle) { mutableStateOf("1") }
            var to by remember(revision,subtitle) { mutableStateOf(rows.size.toString()) }
            val list = rememberLazyListState()
            val keyboard = LocalSoftwareKeyboardController.current
            LaunchedEffect(clipFocus) {
                if (editingClip) {
                    keyboard?.hide()
                    list.scrollToItem(0)
                }
            }
            LaunchedEffect(selectionRevision, revision) {
                selection?.takeIf { it.document === document }?.let {
                    from = (it.from + 1).toString()
                    to = it.to.toString()
                    list.scrollToItem(0)
                }
            }
            val range = remember(document, from, to) {
                document?.let { track ->
                    runCatching {
                        val first = from.toIntOrNull()
                        val last = to.toIntOrNull()
                        require(first != null && last != null && first > 0) { "请输入有效的起止句序号" }
                        PlaybackSubtitleAiSource.select(track, first - 1, last).preview()
                    }
                }
            }
            val preview = range?.getOrNull() ?: range?.exceptionOrNull()?.message
            val canSend = range?.isSuccess == true && !busy
            val filtered=rows.withIndex().filter { query.trim().isEmpty() || it.value.text.contains(query.trim(),true) }
            val renderedDocument = document
            val renderedQuery = query
            LazyColumn(Modifier.fillMaxWidth().heightIn(max=560.dp).padding(horizontal=12.dp),state=list,verticalArrangement=Arrangement.spacedBy(8.dp)) {
                item {
                    Row(Modifier.fillMaxWidth()) {
                        TextButton("章节",onClick={actions.chapters()},modifier=Modifier.weight(1f).heightIn(min=48.dp))
                        TextButton("选择字幕",onClick={actions.track()},modifier=Modifier.weight(1f).heightIn(min=48.dp))
                    }
                    Text(status,fontSize=13.sp,color=MiuixTheme.colorScheme.onSurfaceVariantSummary,modifier=Modifier.testTag("reading.status"))
                    TextField(query,{
                        val next = it.take(128)
                        if (query != next) {
                            query=next
                            editingClip=false
                            selectionEpoch++
                        }
                    },label=if(subtitle) "搜索原话（仅筛选显示）" else if (clipActions != null) "搜索章节标题、详情和要点" else "搜索章节",
                        singleLine=true,modifier=Modifier.fillMaxWidth().testTag("reading.search"))
                    val count = "命中 ${filtered.size} 条" + if (filtered.size > 200) "，仅显示前 200 条" else ""
                    Text(if (subtitle) "$count · 导出包含整条已读取字幕轨" else count, fontSize=12.sp)
                    clipActions?.let { clip ->
                        if (renderedDocument != null || canCancelLoop) {
                            Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                                if (renderedDocument != null) TextButton(
                                    if (editingClip) "收起复听" else "按句复听",
                                    enabled = !busy && (editingClip || filtered.isNotEmpty()),
                                    onClick = {
                                        if (editingClip) { editingClip = false; selectionEpoch++ }
                                        else if (renderedQuery == query) filtered.firstOrNull()?.let { focusClip(renderedDocument, it.index) }
                                    },
                                    modifier = Modifier.weight(1f).heightIn(min = 48.dp).testTag("reading.clip.choose"),
                                )
                                if (canCancelLoop) TextButton("取消复听", onClick = clip::cancelLoop,
                                    modifier = Modifier.weight(1f).heightIn(min = 48.dp).testTag("reading.clip.cancel"))
                            }
                        }
                        if (editingClip && renderedDocument != null) {
                            ClipRange(renderedDocument, clip)
                            return@item
                        }
                    }
                    if (!subtitle) {
                        if (busy) TextButton("取消读取", onClick = actions::cancel, modifier = Modifier.fillMaxWidth())
                        return@item
                    }
                    TextButton("导出字幕全文 TXT / Markdown",enabled=!busy,onClick={actions.export()},modifier=Modifier.fillMaxWidth().heightIn(min=48.dp))
                    TextButton(model,onClick={actions.model()},modifier=Modifier.fillMaxWidth().heightIn(min=48.dp))
                    Text("发送时，所选字幕会交给当前模型。最多 16,000 字符。",fontSize=13.sp)
                    Row(Modifier.fillMaxWidth(),horizontalArrangement=Arrangement.spacedBy(8.dp)) {
                        TextField(from,{from=it.take(5)},label="起始句序号",singleLine=true,modifier=Modifier.weight(1f))
                        TextField(to,{to=it.take(5)},label="结束句序号",singleLine=true,modifier=Modifier.weight(1f))
                    }
                    if (preview != null) Text(preview, fontSize=13.sp,modifier=Modifier.testTag("reading.range_preview"))
                    TextField(question,{question=it.take(2000)},label="用字幕提问",modifier=Modifier.fillMaxWidth())
                    TextButton("发送字幕提问",enabled=canSend&&question.isNotBlank(),onClick={actions.ask(question,from,to)},modifier=Modifier.fillMaxWidth().heightIn(min=48.dp))
                    if (subtitle) TextButton("发送字幕并生成时间轴",enabled=canSend,onClick={actions.timeline(from,to)},
                        modifier=Modifier.fillMaxWidth().heightIn(min=48.dp).testTag("reading.timeline"))
                    if(busy)TextButton("取消当前读取 / 请求 / 导出",onClick={actions.cancel()},modifier=Modifier.fillMaxWidth().heightIn(min=48.dp))
                    if(coverage.isNotBlank())Text(coverage,fontSize=13.sp,modifier=Modifier.testTag("reading.coverage"))
                    if(answer.isNotBlank())BasicComponent(title="AI回答",summary=answer,modifier=Modifier.testTag("reading.answer"))
                }
                if (!editingClip) items(citations.withIndex().toList(),key={"ref${it.index}"}) { ref ->
                    BasicComponent(title=ref.value.title,summary=ref.value.text,onClick={actions.citation(ref.index)},modifier=Modifier.testTag("reading.citation.${ref.index}"))
                }
                itemsIndexed(filtered.take(200),key={_, entry -> "row${entry.index}"}) { visibleIndex, entry ->
                    val range = entry.value.promotion
                    if (!subtitle && range != null && filtered.getOrNull(visibleIndex - 1)?.value?.promotion != range) {
                        Row(Modifier.fillMaxWidth()
                            .background(MiuixTheme.colorScheme.secondaryContainer, RoundedCornerShape(16.dp))
                            .padding(horizontal = 14.dp, vertical = 8.dp)
                            .testTag("reading.promotion.${entry.index}"),
                            verticalAlignment = Alignment.CenterVertically,
                            horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                            Column(Modifier.weight(1f)) {
                                Text("平台标注推广", fontSize = 15.sp)
                                Text(range, fontSize = 13.sp, color = MiuixTheme.colorScheme.onSurfaceVariantSummary)
                            }
                            entry.value.nextChapter?.let { next ->
                                TextButton("看下一章", enabled = !busy, onClick = {
                                    if (!closed && !subtitle && !busy && renderedQuery == query
                                        && rows.getOrNull(entry.index) === entry.value) next.run()
                                }, modifier = Modifier.heightIn(min = 48.dp).testTag("reading.nextChapter.${entry.index}"))
                            }
                        }
                    }
                    if (range == null || entry.value.text.isNotEmpty()) BasicComponent(title=entry.value.title,summary=entry.value.text,onClick={
                        if (!closed && renderedQuery == query && renderedDocument === document) actions.row(entry.index)
                    },modifier=Modifier.testTag("reading.row.${entry.index}"))
                }
                if(rows.isEmpty())item{BasicComponent(title="没有可读内容",summary="请选择当前作品提供的字幕轨；画面文字不在读取范围内")}
            }
        } }
    }
    @JvmOverloads
    fun render(status:String, rows:List<Row>, subtitle:Boolean, busy:Boolean, model:String, coverage:String, answer:String, citations:List<Row>, generation:Int, document:PlaybackSubtitleDocument?=null) {
        if(closed)return
        if (this.document !== document || revision != generation) {
            selection = null
            query = ""
            editingClip = false
            selectionEpoch++
        }
        this.document=document
        this.status=status;this.rows=rows.toList();this.subtitle=subtitle;this.busy=busy;this.model=model
        this.coverage=coverage;this.answer=answer;this.citations=citations.toList();this.revision=generation
    }
    fun focusQuestion(source: PlaybackSubtitleAiSource) {
        if (closed || document !== source.document) return
        editingClip = false
        selectionEpoch++
        selection=source
        selectionRevision++
    }
    fun setClipControls(actions: ClipActions, active: Boolean) {
        clipActions = actions
        canCancelLoop = active
    }
    fun clipEpoch(): Int = selectionEpoch
    fun canExtendClip(index: Int): Boolean = editingClip && clipFrom.toIntOrNull()?.let { it in 1..index } == true
    fun focusClip(track: PlaybackSubtitleDocument, index: Int, extend: Boolean = false) {
        if (closed || busy || document !== track || index !in track.cues.indices) return
        if (!extend) clipFrom = (index + 1).toString()
        else if (!canExtendClip(index)) return
        clipTo = (index + 1).toString()
        editingClip = true
        selectionEpoch++
        clipFocus++
    }

    @Composable
    private fun ClipRange(track: PlaybackSubtitleDocument, actions: ClipActions) {
        val epoch = selectionEpoch
        val keyboard = LocalSoftwareKeyboardController.current
        val selection = remember(track, clipFrom, clipTo) {
            try {
                val start = clipFrom.toIntOrNull() ?: 0
                val end = clipTo.toIntOrNull() ?: 0
                Result.success(track.clip(start - 1, end))
            } catch (invalid: IllegalArgumentException) {
                Result.failure(invalid)
            }
        }
        val clip = selection.getOrNull()
        Text("按原字幕序号连续选择，包含中间未命中的句子。", fontSize = 13.sp)
        Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(8.dp)) {
            TextField(clipFrom, { if (clipFrom != it.take(5)) { clipFrom = it.take(5); selectionEpoch++ } },
                keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Number, imeAction = ImeAction.Next),
                label = "起始句序号", singleLine = true, modifier = Modifier.weight(1f).testTag("reading.clip.from"))
            TextField(clipTo, { if (clipTo != it.take(5)) { clipTo = it.take(5); selectionEpoch++ } },
                keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Number, imeAction = ImeAction.Done),
                keyboardActions = KeyboardActions(onDone = { keyboard?.hide() }),
                label = "结束句序号", singleLine = true, modifier = Modifier.weight(1f).testTag("reading.clip.to"))
        }
        val preview = if (clip == null) selection.exceptionOrNull()?.message.orEmpty()
            else "第 ${clip.from + 1}–${clip.to} 句 · ${PlaybackSubtitleDocument.clock(clip.startMs)} – ${PlaybackSubtitleDocument.clock(clip.endMs)}"
        Text(preview, fontSize = 13.sp, modifier = Modifier.testTag("reading.clip.preview"))
        Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(8.dp)) {
            TextButton("循环这几句", enabled = clip != null && !busy, onClick = {
                if (!closed && !busy && clip != null && epoch == selectionEpoch) actions.loopClip(clip)
            }, modifier = Modifier.weight(1f).heightIn(min = 48.dp).testTag("reading.clip.loop"))
            TextButton("保存片段", enabled = clip != null && !busy, onClick = {
                if (!closed && !busy && clip != null && epoch == selectionEpoch) actions.saveClip(clip)
            }, modifier = Modifier.weight(1f).heightIn(min = 48.dp).testTag("reading.clip.save"))
        }
    }
    override fun close(){closed=true;(view as ComposeView).disposeComposition()}
}
