package cn.mojing.ui

import android.net.Uri
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.*
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.*
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Modifier
import androidx.compose.ui.unit.dp
import androidx.lifecycle.*
import androidx.lifecycle.compose.LocalLifecycleOwner
import cn.mojing.Workspace
import cn.mojing.data.*
import kotlinx.coroutines.*
import java.io.*
import javax.crypto.SecretKey

@Composable internal fun PrivatePanel(vm:Workspace,docs:List<Document>,folders:List<Folder>,close:()->Unit) {
    val store=vm.privateFolder
    var initialized by remember { mutableStateOf<Boolean?>(null) }
    var secret by remember { mutableStateOf<SecretKey?>(null) }
    var password by remember { mutableStateOf("") }
    var again by remember { mutableStateOf("") }
    var error by remember { mutableStateOf(false) }
    var job by remember { mutableStateOf<Job?>(null) }
    var dest by remember { mutableStateOf<Uri?>(null) }
    val scope=rememberCoroutineScope()
    val picker=rememberLauncherForActivityResult(ActivityResultContracts.CreateDocument("application/octet-stream")) { dest=it }
    val owner=LocalLifecycleOwner.current
    fun lock() {
        job?.cancel()
        secret=null;password="";again=""
    }
    DisposableEffect(owner) {
        val observer=LifecycleEventObserver { _,e->if(e==Lifecycle.Event.ON_STOP) lock() }
        owner.lifecycle.addObserver(observer)
        onDispose { owner.lifecycle.removeObserver(observer);job?.cancel() }
    }
    LaunchedEffect(secret) {
        initialized=withContext(Dispatchers.IO) { store.exists() }
        if(secret!=null) { delay(60000);lock() }
    }
    val key=secret
    if(key==null) {
        AlertDialog(onDismissRequest=close,properties=secureDialog,
            title={Text(if(initialized==false) "创建加密文件夹" else "解锁加密文件夹")},text={
                Column(Modifier.verticalScroll(rememberScrollState())) {
                    Text("依赖本机密钥和文件夹口令。离开应用或解锁满 60 秒会重新锁定。换机、清除应用数据或密钥失效前，请另存独立口令备份。")
                    TextButton({picker.launch("墨境私密副本-"+System.currentTimeMillis()+".mje")}) {
                        Text(if(dest==null) "如需跨设备备份，请先选输出位置" else "已选输出位置")
                    }
                    SecretInput("文件夹口令 · 至少 10 个字符",password){password=it}
                    if(initialized==false) SecretInput("再次输入",again){again=it}
                    if(error) Text("无法解锁，请检查口令或本机密钥。不会自动重置。",color=colors.error)
                    if(job!=null) LinearProgressIndicator()
                }
            },confirmButton={TextButton({
                val chars=password.toCharArray()
                password="";again=""
                job=scope.launch {
                    try { secret=store.unlock(chars,initialized==false);error=false }
                    catch(e:CancellationException) { throw e }
                    catch(_:Exception) { error=true }
                    finally { chars.fill('\u0000');job=null }
                }
            },enabled=initialized!=null && job==null && password.length>=10 && (initialized==true || again==password)) {
                Text(if(initialized==false) "创建" else "解锁")
            }},dismissButton={TextButton(close) { Text("关闭") }})
        return
    }
    var items by remember(key) { mutableStateOf<List<PrivateEntry>>(emptyList()) }
    var mode by remember(key) { mutableIntStateOf(0) }
    var title by remember(key) { mutableStateOf("") }
    var body by remember(key) { mutableStateOf("") }
    var entry by remember(key) { mutableStateOf<PrivateEntry?>(null) }
    var status by remember(key) { mutableStateOf("") }
    fun task(block:suspend ()->String) {
        if(job!=null) return
        job=scope.launch {
            try {
                status=block()
                items=store.list(key)
                mode=0;entry=null;body="";title=""
            } catch(e:CancellationException) { throw e }
            catch(_:Exception) { status="未能完成，原文件保留。请检查存储权限、空间与文件完整性。" }
            finally { job=null }
        }
    }
    LaunchedEffect(key) { task { "" } }
    var removal by remember(key) { mutableStateOf<PrivateEntry?>(null) }
    val chosen=entry
    AlertDialog(onDismissRequest={lock();close()},properties=secureDialog,title={Text("加密文件夹")},text={
        LazyColumn(Modifier.heightIn(max=400.dp)) {
            item {
                Text("仅此处的内容加密。存入普通资料的副本不会清理普通库原件。",style=MaterialTheme.typography.bodySmall)
                if(job!=null) LinearProgressIndicator()
                if(status.isNotBlank()) Text(status,color=colors.primary)
            }
            if(chosen!=null) item {
                Text(chosen.label,style=MaterialTheme.typography.titleMedium)
                if(chosen.note) Text(body)
                if(dest!=null) {
                    SecretInput("独立备份口令",password) {password=it}
                    SecretInput("再次输入",again) {again=it}
                    TextButton({
                        val uri=requireNotNull(dest)
                        val chars=password.toCharArray()
                        password="";again="";dest=null
                        task {
                            vm.exportPrivate(key,chosen,uri,chars)
                            "已写入口令备份。请另行保管口令。"
                        }
                    },enabled=password.length>=10 && password==again) { Text("加密导出此项") }
                } else Text("跨设备导出时请先锁定并选择输出位置。")
                if(!chosen.note) {
                    if(mode==3) Text("将生成未加密副本，可被搜索、预览和普通备份收录。",color=colors.error)
                    TextButton({
                        if(mode!=3) mode=3 else task {
                            store.open(key,chosen) { vm.archive.restore(it) }
                            "已恢复为普通库副本。"
                        }
                    }) { Text(if(mode==3) "确认解密到普通库" else "恢复为普通库副本") }
                }
                TextButton({task {
                    store.recycle(key,chosen)
                    "已移入加密回收站。"
                }}) { Text("移入加密回收站") }
                TextButton({ entry=null;mode=0;body="";password="";again="" }) { Text("返回") }
            } else if(mode==1) item {
                OutlinedTextField(title,{title=it.take(100)},label={Text("名称")})
                OutlinedTextField(body,{body=it.take(2000)},label={Text("私密文字")},minLines=3)
                TextButton({task {
                    store.add(key,title,true) { DataOutputStream(it).writeUTF(body) }
                    "已加密保存。"
                }},enabled=title.isNotBlank() && body.isNotBlank()) { Text("加密保存") }
                TextButton({mode=0;title="";body=""}) { Text("取消") }
            } else if(mode==2) {
                item { Text("选择普通文档或文件夹，连同关联文档保存一份加密工程。") }
                items(folders) { f->
                    TextButton({task {
                        val group=hashSetOf(f.id)
                        while(group.addAll(folders.filter { it.parent in group }.map { it.id })) currentCoroutineContext().ensureActive()
                        val ids=docs.filter { !it.trash && it.folder in group }.mapTo(hashSetOf()) { it.id }
                        require(ids.isNotEmpty())
                        store.add(key,f.name.take(180),false) { vm.archive.saveSelected(it,ids) }
                        "加密工程已保存，普通库原件保留。"
                    }}) { Text("文件夹 · "+f.name) }
                }
                items(docs.filterNot { it.trash }) { d->
                    TextButton({task {
                        store.add(key,d.name.take(180),false) { vm.archive.save(it,d.id) }
                        "已保存独立加密副本，普通库原件保留。"
                    }}) { Text(d.name) }
                }
            } else {
                item {
                    TextButton({mode=1}) { Text("新建私密文字") }
                    TextButton({mode=2}) { Text("从普通库存入副本") }
                }
                items(items.filterNot { it.recycled }) { item->
                    TextButton({
                        entry=item
                        if(item.note) scope.launch {
                            body=try { store.open(key,item) { DataInputStream(it).readUTF() } }
                            catch(e:CancellationException) { throw e }
                            catch(_:Exception) { "无法读取" }
                        }
                    }) { Text(item.label) }
                }
                if(items.any { it.recycled }) item {
                    HorizontalDivider()
                    Text("加密回收站",style=MaterialTheme.typography.titleMedium)
                }
                items(items.filter { it.recycled }) { recycled->
                    Text(recycled.label)
                    Row(Modifier.horizontalScroll(rememberScrollState())) {
                        TextButton({ task { store.recycle(key,recycled); "已恢复加密副本。" } }) { Text("恢复") }
                        TextButton({removal=recycled},enabled=job==null) { Text("彻底删除",color=colors.error) }
                    }
                }
            }
        }
    },confirmButton={TextButton({lock()}) { Text("立即锁定") }},
        dismissButton={TextButton({lock();close()}) { Text("关闭") }})
    removal?.let { target->
        DangerDialog("彻底删除《"+target.label+"》？","彻底删除",properties=secureDialog,close={removal=null},
            confirm={
                removal=null
                task { store.recycle(key,target,purge=true); "已彻底删除加密副本。" }
            }) {
            val bytes=android.text.format.Formatter.formatShortFileSize(androidx.compose.ui.platform.LocalContext.current,target.size)
            Text("将删除 1 份加密副本（约 "+bytes+"），无法恢复。普通库、其他加密副本和备份不受影响。")
        }
    }
}
