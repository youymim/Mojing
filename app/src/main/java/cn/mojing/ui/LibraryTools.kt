package cn.mojing.ui

import android.graphics.Bitmap
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.*
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.*
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.ui.*
import androidx.compose.ui.graphics.asImageBitmap
import androidx.compose.ui.unit.*
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import cn.mojing.Workspace
import cn.mojing.data.*
import kotlinx.coroutines.CancellationException

@Composable internal fun LibraryImage(vm:Workspace,d:Document,modifier:Modifier,page:Int?=d.cover,
                                      fallback:@Composable ()->Unit) {
    val generation by vm.covers.generation.collectAsStateWithLifecycle()
    key(d.id,d.access,d.paper,page,generation) {
        val image by produceState<Bitmap?>(null) {
            value=try { vm.covers.load(d,page,generation) }
            catch(e:CancellationException) { throw e }
            catch(_:Exception) { null }
            catch(_:LinkageError) { null }
        }
        Box(modifier.background(colors.surfaceVariant,shape),contentAlignment=Alignment.Center) {
            image?.let { Image(it.asImageBitmap(),"内容预览",Modifier.fillMaxSize()) } ?: fallback()
        }
    }
}

@Composable internal fun CoverPicker(vm:Workspace,d:Document,close:()->Unit) {
    var pages by remember(d) { mutableStateOf<List<Int>?>(null) }
    var error by remember { mutableStateOf(false) }
    LaunchedEffect(d) {
        try { pages=vm.order(d) }
        catch(e:CancellationException) { throw e }
        catch(_:Exception) { error=true }
    }
    var number by rememberSaveable(d.id) { mutableStateOf("") }
    val page=number.toIntOrNull()?.let { pages?.getOrNull(it-1) }
    AlertDialog(onDismissRequest=close,title={ Text("设置封面页") },text={
        Column(Modifier.verticalScroll(rememberScrollState())) {
            Text(if(error) "页面清单无法读取" else "按当前页序输入页码，共 "+(pages?.size ?: "…")+" 页。删除封面页后临时显示首页。")
            OutlinedTextField(number,{number=it.filter(Char::isDigit).take(7)},label={Text("页码")},singleLine=true)
            if(page!=null) LibraryImage(vm,d,Modifier.fillMaxWidth().height(140.dp),page) { Text("无预览") }
            TextButton({vm.cover(d,null);close()}) { Text("自动使用首页") }
        }
    },confirmButton={TextButton({vm.cover(d,page);close()},enabled=page!=null) { Text("设为封面") }},
        dismissButton={TextButton(close) { Text("取消") }})
}

@Composable internal fun NewNotebook(vm:Workspace,folder:String?,source:Document?,close:()->Unit) {
    var name by rememberSaveable { mutableStateOf(source?.let { it.name.take(145)+" · 多页笔记" }.orEmpty()) }
    var count by rememberSaveable { mutableStateOf("3") }
    var paper by rememberSaveable { mutableStateOf(Paper.LINES) }
    var size by rememberSaveable { mutableStateOf(SheetSize.A4) }
    var landscape by rememberSaveable { mutableStateOf(false) }
    val n=count.toIntOrNull()
    AlertDialog(onDismissRequest=close,title={Text(if(source==null) "新建笔记" else "另存为多页笔记")},text={
        Column(Modifier.verticalScroll(rememberScrollState())) {
            if(source!=null) {
                LibraryImage(vm,source,Modifier.fillMaxWidth().height(124.dp)) { Text("暂无封面预览") }
                Text("可见内容将作为固定首页。原文件、录音、图层和链接仍在原处，副本不含编辑历史。")
            } else Text("固定纸张，连续翻阅。打开后可随时增减页面。",style=MaterialTheme.typography.bodyMedium)
            OutlinedTextField(name,{name=it.take(160)},label={Text("笔记名称")},singleLine=true)
            Row(verticalAlignment=Alignment.CenterVertically) {
                Tool(Glyph.MINUS,"减少页数",enabled=n!=null && n>1){ count=(requireNotNull(n)-1).toString() }
                OutlinedTextField(count,{count=it.filter(Char::isDigit).take(3)},Modifier.weight(1f),
                    label={Text("初始页数")},singleLine=true,isError=n==null || n !in 1..200,
                    keyboardOptions=androidx.compose.foundation.text.KeyboardOptions(keyboardType=androidx.compose.ui.text.input.KeyboardType.Number))
                Tool(Glyph.PLUS,"增加页数",enabled=n!=null && n<200){ count=(requireNotNull(n)+1).toString() }
            }
            if(n==null || n !in 1..200) Text("请选择 1 至 200 页",color=colors.error)
            Row(Modifier.horizontalScroll(rememberScrollState()),horizontalArrangement=Arrangement.spacedBy(5.dp)) {
                SheetSize.entries.forEach { s->FilterChip(s==size,{size=s},{Text(s.label)}) }
            }
            Row(horizontalArrangement=Arrangement.spacedBy(8.dp)) {
                FilterChip(!landscape,{landscape=false},{Text("竖向")})
                FilterChip(landscape,{landscape=true},{Text("横向")})
            }
            Row(Modifier.horizontalScroll(rememberScrollState()),horizontalArrangement=Arrangement.spacedBy(5.dp)) {
                listOf("空白","点阵","方格","横线","护眼纸").forEachIndexed { i,label->
                    FilterChip(paper.ordinal==i,{paper=Paper.entries[i]},{Text(label)})
                }
            }
            Box(Modifier.fillMaxWidth(),contentAlignment=Alignment.Center) {
                val ratio=if(landscape) size.h.toFloat()/size.w else size.w.toFloat()/size.h
                PaperSample(paper,BoardStyle("preview"),Modifier.height(112.dp).aspectRatio(ratio).border(1.dp,colors.outlineVariant))
            }
        }
    },confirmButton={TextButton({
        vm.notebook(name,if(source!=null) source.folder else folder,size,landscape,paper,requireNotNull(n),source)
        close()
    },enabled=name.isNotBlank() && n!=null && n in 1..200) { Text(if(source==null) "创建笔记" else "另存副本") }},
        dismissButton={TextButton(close) { Text("取消") }})
}

@Composable internal fun LibrarySelection(vm:Workspace,selected:List<Document>,folders:List<Folder>,
    tags:List<Tag>,all:()->Unit,close:()->Unit) {
    val state by vm.batch.collectAsStateWithLifecycle()
    var picking by rememberSaveable { mutableStateOf<BatchAction?>(null) }
    var exporting by rememberSaveable { mutableStateOf(arrayListOf<String>()) }
    val docs by vm.documents.collectAsStateWithLifecycle()
    val output=rememberLauncherForActivityResult(ActivityResultContracts.CreateDocument("application/octet-stream")) { uri->
        if(uri!=null) {
            val ids=exporting.toSet()
            vm.runBatch(docs.filter { it.id in ids },BatchAction.EXPORT,uri=uri)
            close()
        }
    }
    fun run(items:List<Document>,action:BatchAction,target:String?=null) {
        picking=null
        if(action==BatchAction.EXPORT) {
            exporting=ArrayList(items.map { it.id })
            output.launch("墨境选集-"+System.currentTimeMillis()+".mojing")
        } else {
            vm.runBatch(items,action,target)
            close()
        }
    }
    if(selected.isNotEmpty()) {
        Row(Modifier.horizontalScroll(rememberScrollState()),verticalAlignment=Alignment.CenterVertically) {
            Text("已选 "+selected.size)
            TextButton(all) { Text("全选") }
            TextButton(close) { Text("取消选择") }
            if(selected.first().trash) TextButton({run(selected,BatchAction.RESTORE)}) { Text("批量恢复") }
            else {
                TextButton({picking=BatchAction.MOVE}) { Text("移动") }
                TextButton({picking=BatchAction.TAG}) { Text("加标签") }
                TextButton({picking=BatchAction.EXPORT}) { Text("批量导出") }
                TextButton({picking=BatchAction.TRASH}) { Text("移入回收站") }
            }
        }
        picking?.let { action->
            AlertDialog(onDismissRequest={picking=null},title={Text(action.label+" · "+selected.size+" 份")},text={
                when(action) {
                    BatchAction.MOVE -> LazyColumn(Modifier.heightIn(max=300.dp)) {
                        item { TextButton({run(selected,action)}) { Text("根目录") } }
                        val lookup=folders.associateBy { it.id }
                        items(folders,key={it.id}) { f->
                            val seen=hashSetOf<String>()
                            val path=generateSequence(f) { lookup[it.parent] }.takeWhile { seen.add(it.id) }.toList()
                            TextButton({run(selected,action,f.id)}) { Text(path.asReversed().joinToString(" / ") { it.name }) }
                        }
                    }
                    BatchAction.TAG -> LazyColumn(Modifier.heightIn(max=300.dp)) {
                        if(tags.isEmpty()) item { Text("请先在资料库导航中新建标签") }
                        items(tags) { tag->TextButton({run(selected,action,tag.id)}) { Text(tag.name) } }
                    }
                    BatchAction.EXPORT -> Text("生成一份可恢复的墨境工程，包含关联文档、原件与编辑历史。分享前请检查关联内容。")
                    else -> Text("移入回收站后可以恢复。")
                }
            },confirmButton={
                if(action==BatchAction.TRASH || action==BatchAction.EXPORT)
                    TextButton({run(selected,action)}) { Text("确定") }
            },dismissButton={TextButton({picking=null}) { Text("取消") }})
        }
    }
    state?.let { status->
        fun dismiss() { if(status.running) vm.cancelBatch() else vm.batch.value=null }
        AlertDialog(onDismissRequest={if(!status.running) dismiss()},title={Text(status.action.label+
            if(status.running) "中" else if(status.cancelled) "已取消" else if(status.retry.isEmpty()) "完成" else "未全部完成")},text={
            Column {
                if(status.running) LinearProgressIndicator(Modifier.fillMaxWidth())
                Text("成功 "+(status.done-status.failures.size)+" / "+status.documents.size+"　失败 "+status.failures.size)
                if(status.detail.isNotBlank()) Text(status.detail)
                if(!status.running && status.action==BatchAction.EXPORT && status.retry.isNotEmpty())
                    Text("请勿使用未完成的输出文件，重试时请选择新位置。")
                if(status.failures.isNotEmpty()) LazyColumn(Modifier.heightIn(max=240.dp)) {
                    items(status.documents.filter { it.id in status.failures }) {
                        Text(it.name+" · "+status.failures[it.id],color=colors.error)
                    }
                }
            }
        },confirmButton={TextButton({dismiss()}) { Text(if(status.running) "取消处理" else "完成") }},
            dismissButton={
                if(!status.running && status.retry.isNotEmpty()) TextButton({
                    run(status.retry,status.action,status.target)
                }) { Text("重试未完成项") }
            })
    }
}
