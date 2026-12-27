package cn.mojing.ui

import android.graphics.BitmapFactory
import android.net.Uri
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts.*
import androidx.compose.foundation.*
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.*
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.*
import androidx.compose.ui.graphics.asImageBitmap
import androidx.compose.ui.text.input.PasswordVisualTransformation
import androidx.compose.ui.unit.dp
import androidx.compose.ui.window.*
import cn.mojing.Workspace
import cn.mojing.data.*
import kotlinx.coroutines.*
import java.text.SimpleDateFormat
import java.util.*

@Composable internal fun RescueButton(vm:Workspace) {
    var prompt by remember { mutableStateOf(false) }
    val picker=rememberLauncherForActivityResult(CreateDocument("application/zip")) { uri->
        if(uri!=null) vm.rescueTo(uri)
    }
    TextButton({prompt=true}) { Text("紧急另存") }
    if(prompt) AlertDialog(onDismissRequest={prompt=false},title={Text("导出原始救援文件")},text={
        Text("包含普通库数据库、日志、待保存笔迹和原件。未加密，仅用于离线抢救。写入中的状态可能不完整，不可当作普通备份直接导入。")
    },confirmButton={TextButton({prompt=false;picker.launch("墨境救援-"+System.currentTimeMillis()+".zip")}) { Text("选择安全位置") }},
        dismissButton={TextButton({prompt=false}) { Text("取消") }})
}
@Composable internal fun Rescue(vm:Workspace) {
    Column(Modifier.padding(24.dp)) {
        Text("资料库无法安全打开",style=MaterialTheme.typography.titleLarge)
        Text("已停止编辑。请保留当前安装和所有文件，先另存救援包。可在其他设备上恢复最近的有效备份。")
        RescueButton(vm)
    }
}

@Composable internal fun RestorePoints(vm:Workspace,close:()->Unit) {
    var points by remember { mutableStateOf<List<String>?>(null) }
    var failed by remember { mutableStateOf(false) }
    LaunchedEffect(Unit) {
        try { points=vm.recoveryPoints() }
        catch(e:CancellationException) { throw e }
        catch(_:Exception) { failed=true }
    }
    AlertDialog(onDismissRequest=close,title={Text("恢复为副本")},text={
        LazyColumn(Modifier.heightIn(max=360.dp)) {
            item { Text(when {
                failed -> "请重新授权目录"
                points==null -> "正在读取目录…"
                points!!.isEmpty() -> "无可用恢复点。旧文件可从导入工程入口恢复。"
                else -> "选择后会校验并恢复为副本，原文档保留。"
            }) }
            items(points.orEmpty()) { name->
                val time=name.split("-")[2].toLong()
                TextButton({close();vm.restorePoint(name)}) {
                    Text(SimpleDateFormat("yyyy-MM-dd HH:mm:ss",Locale.CHINA).format(Date(time))+
                        if(name.endsWith(".mjd")) " · 增量" else " · 全量")
                }
            }
        }
    },confirmButton={TextButton(close) { Text("返回") }})
}

@Composable internal fun HistoryDialog(vm:Workspace,d:Document,close:()->Unit) {
    var snapshots by remember { mutableStateOf<List<Snapshot>?>(null) }
    var label by remember { mutableStateOf("") }
    var selected by remember { mutableStateOf<Snapshot?>(null) }
    var rollback by remember { mutableStateOf(false) }
    LaunchedEffect(d.id) { snapshots=vm.versions.list(d.id) }
    val version=selected
    if(version!=null) {
        val image by produceState<android.graphics.Bitmap?>(null,version.id) {
            value=withContext(Dispatchers.IO) { BitmapFactory.decodeFile(version.preview.path) }
        }
        AlertDialog(onDismissRequest={selected=null},title={Text(version.label)},text={
            Column(Modifier.verticalScroll(rememberScrollState())) {
                image?.let { Image(it.asImageBitmap(),"历史版本预览",Modifier.fillMaxWidth().height(136.dp)) }
                    ?: Text("此版本无封面预览")
                Text(if(rollback) "将先保存保护快照，再把当前文档放入回收站。同名历史副本回到原目录。其他关联资料恢复为新副本，原关联资料保持不变。"
                    else "恢复包含原件、书签、图层、笔迹历史和关联资料的独立副本。")
                if(!d.trash) Row(verticalAlignment=Alignment.CenterVertically) {
                    Checkbox(rollback,{rollback=it});Text("回滚当前文档")
                }
            }
        },confirmButton={TextButton({close();vm.restoreVersion(d,version.id,rollback)}) {
            Text(if(rollback) "保护并回滚" else "恢复为副本")
        }},dismissButton={TextButton({selected=null;rollback=false}) { Text("返回") }})
        return
    }
    AlertDialog(onDismissRequest=close,title={Text("历史版本")},text={
        LazyColumn(Modifier.heightIn(max=400.dp)) {
            if(!d.trash) item {
                OutlinedTextField(label,{label=it.take(100)},label={Text("快照名称")},singleLine=true)
                Text("快照独立占用本机空间，包含关联文档和原件。",style=MaterialTheme.typography.bodySmall)
            }
            if(snapshots?.isEmpty()==true) item { Text("还没有快照") }
            items(snapshots.orEmpty(),key={it.id}) { s->
                Column(Modifier.fillMaxWidth().clickable { selected=s }.padding(vertical=10.dp)) {
                    Text(s.label,color=colors.primary)
                    Text(SimpleDateFormat("yyyy-MM-dd HH:mm:ss",Locale.CHINA).format(Date(s.at))+
                        " · "+(s.size/1024+1)+" KiB",style=MaterialTheme.typography.bodySmall)
                }
            }
        }
    },confirmButton={if(!d.trash) TextButton({close();vm.snapshot(d,label)},enabled=label.isNotBlank()) { Text("保存快照") }},
        dismissButton={TextButton(close) { Text("关闭") }})
}

@Composable internal fun SecretInput(label:String,value:String,set:(String)->Unit) {
    OutlinedTextField(value,{set(it.take(256))},singleLine=true,label={Text(label)},
        visualTransformation=PasswordVisualTransformation(),
        keyboardOptions=androidx.compose.foundation.text.KeyboardOptions(
            keyboardType=androidx.compose.ui.text.input.KeyboardType.Password))
}

internal val secureDialog=DialogProperties(securePolicy=SecureFlagPolicy.SecureOn)
@Composable internal fun PortableDialog(vm:Workspace,restore:Boolean,close:()->Unit) {
    var chosen by remember { mutableStateOf<Uri?>(null) }
    var value by remember { mutableStateOf("") }
    var again by remember { mutableStateOf("") }
    val out=rememberLauncherForActivityResult(CreateDocument("application/octet-stream")) { chosen=it }
    val input=rememberLauncherForActivityResult(OpenDocument()) { chosen=it }
    AlertDialog(onDismissRequest=close,properties=secureDialog,title={Text(if(restore) "恢复口令备份" else "口令加密备份")},text={
        Column(Modifier.verticalScroll(rememberScrollState())) {
            Text(if(restore) "输入备份口令，将解密并恢复为普通库副本，原文档保留。" else
                "导出普通库全量副本。口令独立于本机密钥，至少 10 个字符。丢失口令无法恢复，请另行保管。")
            TextButton({ if(restore) input.launch(arrayOf("*/*")) else out.launch("墨境-"+System.currentTimeMillis()+".mje") }) {
                Text(if(chosen==null) "选择文件" else "已选择，点此更换")
            }
            if(chosen!=null) {
                SecretInput("备份口令",value){value=it}
                if(!restore) SecretInput("再次输入",again){again=it}
            }
        }
    },confirmButton={TextButton({vm.portable(requireNotNull(chosen),value.toCharArray(),restore);value="";again="";close()},
        enabled=chosen!=null && value.length>=10 && (restore || again==value)) { Text(if(restore) "解密恢复" else "加密保存") }},
        dismissButton={TextButton(close) { Text("取消") }})
}
