package cn.mojing.ui

import androidx.compose.foundation.*
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.*
import androidx.compose.foundation.text.selection.SelectionContainer
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalClipboardManager
import androidx.compose.ui.text.AnnotatedString
import androidx.compose.ui.unit.dp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import cn.mojing.Workspace
import cn.mojing.data.*
import cn.mojing.editor.Session

@Composable internal fun IndexDialog(vm:Workspace,s:Session?,dismiss:()->Unit) {
    val job by vm.indexing.collectAsStateWithLifecycle()
    val status by vm.indexStatus.collectAsStateWithLifecycle()
    val paused by vm.paused.collectAsStateWithLifecycle()
    val docs by vm.documents.collectAsStateWithLifecycle()
    val clipboard=LocalClipboardManager.current
    var query by remember { mutableStateOf("") }
    var selected by remember { mutableStateOf<TextBlock?>(null) }
    var removing by remember { mutableStateOf(false) }
    val id=s?.doc?.id.orEmpty()
    val matches by remember(id,query) { vm.studyStore.lookup(id,query) }.collectAsStateWithLifecycle(emptyList())
    selected?.let { row->
        var text by remember(row.id) { mutableStateOf(row.value) }
        AlertDialog(onDismissRequest={selected=null},title={Text("校对识别结果")},text={
            Column(Modifier.verticalScroll(rememberScrollState())) {
                Text("保留原件与矢量笔迹。手写校对可用于同文档内相似笔迹匹配。")
                OutlinedTextField(text,{text=it.take(16000)},minLines=3)
            }
        },confirmButton={TextButton({vm.proofread(row,text.trim());selected=null},enabled=text.isNotBlank() && job.isEmpty()) {Text("保存")}},
            dismissButton={TextButton({selected=null}) {Text("取消")}})
        return
    }
    if(removing) {
        AlertDialog(onDismissRequest={removing=false},title={Text("删除这份文档的识别记录和校对？")},
            text={Text("保留原文件、笔迹和已有备份。")},
            confirmButton={TextButton({vm.removeIndex(id);removing=false}) {Text("删除")}},
            dismissButton={TextButton({removing=false}) {Text("取消")}})
        return
    }
    AlertDialog(onDismissRequest=dismiss,title={Text(if(s==null) "离线识别与全文搜索" else "文字识别与搜索")},text={
        LazyColumn(Modifier.heightIn(max=480.dp)) {
            item {
                Text("中英文模型随包提供。保留 PDF 原生文字，在混排页遮去已有文字后识别图片。扫描件自动检测小角度倾斜。手写识别为实验功能。加密区不参与。")
                if(job.isEmpty()) {
                    Row(Modifier.horizontalScroll(rememberScrollState())) {
                        if(s!=null) TextButton({vm.recognize(s.doc,s.page,true)}) {Text("识别本页")}
                        TextButton({vm.recognize(s?.doc)}) {Text(if(s==null) "识别全部资料" else "识别整本")}
                        TextButton({vm.recognize(s?.doc,rebuild=true)}) {Text("重新识别")}
                        if(s!=null) TextButton({removing=true}) {Text("删除识别记录")}
                    }
                    if(status.isNotBlank()) Text(status)
                } else {
                    Text(job)
                    Row {
                        TextButton({vm.paused.value=!paused}) { Text(if(paused) "继续" else "本页完成后暂停") }
                        TextButton(vm::cancelIndex) { Text("取消") }
                    }
                }
                OutlinedTextField(query,{query=it.take(100)},label={Text("搜索识别出的文字")},singleLine=true)
                Text("显示前 250 条，轻点定位",style=MaterialTheme.typography.bodySmall)
            }
            items(matches,key={it.id}) { hit->
                HorizontalDivider()
                val source=docs.firstOrNull { it.id==hit.doc }?.name.orEmpty()
                val quality=if(hit.proof) "已校对" else if(hit.score>=0) recognitionHint(hit.score) else ""
                Text(source+" · "+hit.label+" "+quality,style=MaterialTheme.typography.bodySmall)
                TextButton({dismiss();vm.locateText(hit)}) { Text(hit.value.ifEmpty { "未能识别，请校对" },maxLines=4) }
                Row {
                    if(hit.type!=TextBlock.PDF) TextButton({selected=hit},enabled=job.isEmpty()) { Text("校对") }
                    TextButton({clipboard.setText(AnnotatedString(hit.value))}) { Text("复制") }
                }
            }
        }
    },confirmButton={TextButton(dismiss) {Text("关闭")}})
}
