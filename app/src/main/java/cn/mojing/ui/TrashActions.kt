package cn.mojing.ui

import android.text.format.Formatter
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.focus.FocusRequester
import androidx.compose.ui.focus.focusRequester
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.unit.dp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import cn.mojing.Workspace
import cn.mojing.data.*
import kotlinx.coroutines.CancellationException

@Composable internal fun DangerDialog(title:String,action:String,enabled:Boolean=true,
    properties:androidx.compose.ui.window.DialogProperties=androidx.compose.ui.window.DialogProperties(),
    close:()->Unit,confirm:()->Unit,body:@Composable ColumnScope.()->Unit) {
    val cancel=remember { FocusRequester() }
    AlertDialog(onDismissRequest=close,properties=properties,title={ Text(title,maxLines=2,overflow=androidx.compose.ui.text.style.TextOverflow.Ellipsis) },text={
        Column(Modifier.verticalScroll(rememberScrollState()),verticalArrangement=Arrangement.spacedBy(10.dp),content=body)
    },dismissButton={
        TextButton(close,Modifier.focusRequester(cancel)) { Text("取消") }
        LaunchedEffect(cancel) { cancel.requestFocus() }
    },confirmButton={
        Button(confirm,enabled=enabled,colors=ButtonDefaults.buttonColors(
            containerColor=colors.error,contentColor=colors.onError)) { Text(action) }
    })
}

@Composable internal fun TrashFolderButton(vm:Workspace,folder:Folder,leave:()->Unit) {
    var ask by remember(folder) { mutableStateOf(false) }
    Tool(Glyph.TRASH,"将文件夹移入回收站") { ask=true }
    if(ask) AlertDialog(onDismissRequest={ask=false},title={Text("将《"+folder.name+"》移入回收站？")},
        text={Text("包括其中的所有文件与子文件夹，可以从回收站恢复。")},
        dismissButton={TextButton({ask=false}) { Text("取消") }},
        confirmButton={TextButton({ask=false;vm.recycleFolder(folder);leave()}) { Text("移入回收站") }})
}

@Composable internal fun PurgeEntry(vm:Workspace,d:Document,close:()->Unit) {
    DropdownMenuItem(text={Text("彻底删除",color=colors.error)},onClick={
        close()
        vm.trashBin.request.value=TrashRequest(selected=setOf(d.id))
    })
}

@Composable internal fun TrashActions(vm:Workspace,visible:Boolean,selected:List<Document>,
    folders:List<Folder>,documents:List<Document>,clearSelection:()->Unit) {
    val bin=vm.trashBin
    val pending by bin.pending.collectAsStateWithLifecycle(initialValue=false)
    val request by bin.request.collectAsStateWithLifecycle()
    var pickFolder by remember { mutableStateOf(false) }
    var restore by remember { mutableStateOf<Folder?>(null) }
    var backups by remember { mutableStateOf(false) }
    if(visible) {
        val recycled=remember(folders) {
            val keys=folders.filter { it.trash }.mapTo(hashSetOf()) { it.id }
            folders.filter { it.trash && it.parent !in keys }
        }
        Row(Modifier.horizontalScroll(rememberScrollState()),verticalAlignment=Alignment.CenterVertically) {
            if(pending) TextButton({vm.purge(null)}) { Text("重试未完成的清理",color=colors.error) }
            if(selected.isNotEmpty()) {
                TextButton({bin.request.value=TrashRequest(selected.mapTo(hashSetOf()) { it.id })}) {
                    Text("彻底删除所选 "+selected.size+" 份",color=colors.error)
                }
            } else {
                if(recycled.isNotEmpty()) TextButton({pickFolder=true}) { Text("已回收的文件夹 · "+recycled.size) }
                if(recycled.isNotEmpty() || documents.any { it.trash })
                    TextButton({bin.request.value=TrashRequest(all=true)}) { Text("清空回收站",color=colors.error) }
                TextButton({backups=true}) { Text("历史备份清理") }
            }
        }
        if(pickFolder) AlertDialog(onDismissRequest={pickFolder=false},title={Text("已回收的文件夹")},text={
            LazyColumn(Modifier.heightIn(max=360.dp)) {
                items(recycled,key={it.id}) { f->
                    Text(f.name,style=MaterialTheme.typography.titleMedium)
                    Row(Modifier.horizontalScroll(rememberScrollState())) {
                        TextButton({pickFolder=false;restore=f}) { Text("恢复文件夹") }
                        TextButton({pickFolder=false;bin.request.value=TrashRequest(folder=f.id)}) {
                            Text("彻底删除",color=colors.error)
                        }
                    }
                }
            }
        },confirmButton={TextButton({pickFolder=false}) { Text("返回") }})
        restore?.let { f->
            AlertDialog(onDismissRequest={restore=null},title={Text("恢复《"+f.name+"》？")},
                text={Text("所有子文件夹和其中的文件都会恢复，包括先前单独移入回收站的文件。")},
                dismissButton={TextButton({restore=null}) { Text("取消") }},
                confirmButton={TextButton({restore=null;vm.recycleFolder(f)}) { Text("全部恢复") }})
        }
        if(backups) BackupCleanup(vm) { backups=false }
    }
    request?.let { target->
        var plan by remember(target) { mutableStateOf<TrashPlan?>(null) }
        var error by remember(target) { mutableStateOf(false) }
        LaunchedEffect(target) {
            try { plan=bin.preview(target) }
            catch(e:CancellationException) { throw e }
            catch(_:Exception) { error=true }
        }
        val checked=plan
        DangerDialog(checked?.title ?: "彻底删除",if(target.all) "确认清空" else "彻底删除",
            enabled=checked!=null,close={bin.request.value=null},confirm={
                if(checked!=null) {
                    bin.request.value=null
                    clearSelection()
                    vm.purge(checked)
                }
            }) {
            when {
                error -> Text("无法确认删除范围，未删除任何内容。请检查文件是否已恢复，或重启后再试。",color=colors.error)
                checked==null -> { LinearProgressIndicator();Text("正在检查文件和共享资源…") }
                else -> {
                    if(target.all) Text("包括搜索结果之外的所有已回收文件和文件夹。",color=colors.error)
                    Text("共 "+checked.documents.size+" 份文件、"+checked.folders.size+" 个文件夹，预计可释放约 "+
                        Formatter.formatShortFileSize(LocalContext.current,checked.bytes)+"。数据库空间可能由应用继续复用。")
                    Text("笔迹、录音和专属历史版本等将一并删除，无法从回收站恢复。",color=colors.error)
                    if(checked.clips.isNotEmpty()) Text("其他笔记的 "+checked.clips.size+
                        " 条摘录（含历史记录）会转成独立文字或图片，无法再跳转来源。")
                    Text("相关链接会断开。共享图片、外部原件、加密文件夹和历史备份会保留。备份可能仍含已删除内容。")
                }
            }
        }
    }
}

private fun pointLabel(name:String):String {
    val time=name.split('-').getOrNull(2)?.toLongOrNull() ?: return name
    val stamp=java.text.SimpleDateFormat("yyyy 年 M 月 d 日 HH:mm:ss",java.util.Locale.CHINA)
    return stamp.format(java.util.Date(time))+if(name.endsWith(".mjd")) " · 增量备份" else " · 完整备份"
}

@Composable private fun BackupCleanup(vm:Workspace,close:()->Unit) {
    val options by vm.options.collectAsStateWithLifecycle()
    val backup=options.backup
    var names by remember(backup) { mutableStateOf<List<String>?>(null) }
    var error by remember(backup) { mutableStateOf(false) }
    var target by remember(backup) { mutableStateOf<String?>(null) }
    LaunchedEffect(backup) {
        try {
            names=if(backup.tree.isBlank() || backup.owner.isBlank()) emptyList() else
                vm.recoveryPoints().filter { it.startsWith("墨境轮换-"+backup.owner+"-") }
        } catch(e:CancellationException) { throw e }
        catch(_:Exception) { error=true }
    }
    val chosen=target
    if(chosen!=null) {
        DangerDialog("单独删除这份备份？","删除备份",close={target=null},confirm={
            close()
            vm.clearBackupPoint(chosen,backup)
        }) {
            Text(pointLabel(chosen))
            Text("该恢复点包含其他笔记，删除后无法再从此备份恢复。当前资料库不变。若有增量备份依赖它，将停止删除。",color=colors.error)
        }
        return
    }
    AlertDialog(onDismissRequest=close,title={Text("历史备份清理")},text={
        LazyColumn(Modifier.heightIn(max=380.dp)) {
            item {
                Text("这里仅列出当前设备在所选目录创建的自动备份。请先验证新备份。手动导出的工程、加密副本和其他设备上的文件需另行管理。")
                when {
                    error -> Text("无法读取，请在本地自动备份设置中重新选择目录。",color=colors.error)
                    names==null -> LinearProgressIndicator()
                    names.isNullOrEmpty() -> Text("当前没有可清理的自动备份。")
                }
            }
            items(names.orEmpty()) { name->
                HorizontalDivider()
                Text(pointLabel(name))
                TextButton({target=name}) { Text("删除此备份…",color=colors.error) }
            }
        }
    },confirmButton={TextButton(close) { Text("返回") }})
}
