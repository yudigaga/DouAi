package com.douai.module.ui.miuix

import android.content.Context
import android.view.View
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.lazy.rememberLazyListState
import androidx.compose.runtime.*
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.ComposeView
import androidx.compose.ui.platform.ViewCompositionStrategy
import androidx.compose.ui.platform.testTag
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
    class Row(val title: String, val text: String)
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
    private var closed=false
    val view: View = ComposeView(context.formComposeContext()).apply {
        tag="playback.reading.root"; id=View.generateViewId()
        setViewCompositionStrategy(ViewCompositionStrategy.DisposeOnDetachedFromWindow)
        (this.context as? HostComposeContext)?.bindConfiguration(this)
        setContent { HostSettingsTheme {
            var query by remember { mutableStateOf("") }
            var question by remember { mutableStateOf("") }
            var from by remember(revision,subtitle) { mutableStateOf("1") }
            var to by remember(revision,subtitle) { mutableStateOf(rows.size.toString()) }
            val list = rememberLazyListState()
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
            LazyColumn(Modifier.fillMaxWidth().heightIn(max=560.dp).padding(horizontal=12.dp),state=list,verticalArrangement=Arrangement.spacedBy(8.dp)) {
                item {
                    Row(Modifier.fillMaxWidth()) {
                        TextButton("章节",onClick={actions.chapters()},modifier=Modifier.weight(1f).heightIn(min=48.dp))
                        TextButton("选择字幕",onClick={actions.track()},modifier=Modifier.weight(1f).heightIn(min=48.dp))
                    }
                    Text(status,fontSize=13.sp,color=MiuixTheme.colorScheme.onSurfaceVariantSummary,modifier=Modifier.testTag("reading.status"))
                    TextField(query,{query=it.take(128)},label="搜索原话（仅筛选显示）",singleLine=true,modifier=Modifier.fillMaxWidth())
                    Text("命中 ${filtered.size}，显示前200条；导出始终包含整条已读取字幕轨",fontSize=12.sp)
                    TextButton("导出字幕全文 TXT / Markdown",enabled=subtitle&&!busy,onClick={actions.export()},modifier=Modifier.fillMaxWidth().heightIn(min=48.dp))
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
                items(citations.withIndex().toList(),key={"ref${it.index}"}) { ref ->
                    BasicComponent(title=ref.value.title,summary=ref.value.text,onClick={actions.citation(ref.index)},modifier=Modifier.testTag("reading.citation.${ref.index}"))
                }
                items(filtered.take(200),key={"row${it.index}"}) { entry ->
                    BasicComponent(title=entry.value.title,summary=entry.value.text,onClick={actions.row(entry.index)},modifier=Modifier.testTag("reading.row.${entry.index}"))
                }
                if(rows.isEmpty())item{BasicComponent(title="没有可读内容",summary="请选择当前作品提供的字幕轨；画面文字不在读取范围内")}
            }
        } }
    }
    @JvmOverloads
    fun render(status:String, rows:List<Row>, subtitle:Boolean, busy:Boolean, model:String, coverage:String, answer:String, citations:List<Row>, generation:Int, document:PlaybackSubtitleDocument?=null) {
        if(closed)return
        if (this.document !== document) selection = null
        this.document=document
        this.status=status;this.rows=rows.toList();this.subtitle=subtitle;this.busy=busy;this.model=model
        this.coverage=coverage;this.answer=answer;this.citations=citations.toList();this.revision=generation
    }
    fun focusQuestion(source: PlaybackSubtitleAiSource) {
        if (closed || document !== source.document) return
        selection=source
        selectionRevision++
    }
    override fun close(){closed=true;(view as ComposeView).disposeComposition()}
}
