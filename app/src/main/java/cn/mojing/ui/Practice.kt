package cn.mojing.ui

import android.graphics.Bitmap
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.*
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.*
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.asImageBitmap
import androidx.compose.ui.unit.dp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import cn.mojing.Workspace
import cn.mojing.data.*
import cn.mojing.editor.Session
import kotlinx.coroutines.*
import java.text.DateFormat
import java.util.Date

private fun duration(ms:Long)="%02d:%02d:%02d".format(ms/3600000,ms/60000%60,ms/1000%60)

@Composable internal fun TimerButton(vm:Workspace,doc:String,title:String,question:String="",leave:()->Unit) {
    var show by remember { mutableStateOf(false) }
    val planner=vm.planner
    val run by planner.active.collectAsStateWithLifecycle(null)
    TextButton({ show=true }) { Text(if(run==null) "学习计时" else "查看计时") }
    if(!show) return
    val history by planner.history.collectAsStateWithLifecycle(emptyList())
    var now by remember { mutableStateOf(planner.now()) }
    var name by remember { mutableStateOf(title.take(100)) }
    val docs by vm.documents.collectAsStateWithLifecycle()
    val scope=rememberCoroutineScope()
    val current=run
    LaunchedEffect(current) { while(true) {now=planner.now();delay(1000)} }
    AlertDialog(onDismissRequest={show=false},title={Text("学习计时")},text={
        LazyColumn(Modifier.heightIn(max=420.dp)) {
            item {
                Text("后台和锁屏继续。同次开机可续计，设备重启后上段未暂停的时间无法恢复。")
                if(current==null) {
                    OutlinedTextField(name,{name=it.take(100)},label={Text("学习任务")})
                    Button({ val m=planner.now();vm.clock(null,ClockRun(name,doc,question,m.wall).resume(m)) },
                        enabled=name.isNotBlank()) { Text("开始") }
                } else {
                    val active=current.start>=0 && current.boot==now.boot
                    Text(current.target)
                    Text(duration(current.current(now)),style=MaterialTheme.typography.headlineMedium)
                    Row {
                        Button({ vm.clock(current,if(active) current.paused(planner.now()) else current.resume(planner.now())) }) {
                            Text(if(active) "暂停" else "继续")
                        }
                        TextButton({vm.clock(current,null)}) { Text("结束并记录") }
                    }
                }
                HorizontalDivider()
                Text("最近 "+history.size+" 次合计 "+duration(history.sumOf { it.measured }))
            }
            items(history) { past->
                val source=docs.find { it.id==past.doc && !it.trash }
                TextButton({
                    scope.launch {
                        val item=vm.studyStore.studyItem(past.question)
                        if(item!=null) { leave();vm.showSource(item) }
                        else if(source!=null) { leave();vm.open(source) }
                    }
                },enabled=source!=null) {
                    Text(DateFormat.getDateInstance().format(Date(past.since))+"  "+past.target+" · "+duration(past.measured))
                }
            }
        }
    },confirmButton={TextButton({show=false}) {Text("返回")}})
}

@Composable internal fun Practice(vm:Workspace,s:Session?,back:()->Unit,leave:()->Unit) {
    val questions by remember(vm) { vm.studyStore.questions() }.collectAsStateWithLifecycle(emptyList())
    val docs by vm.documents.collectAsStateWithLifecycle()
    val bank=remember(questions,docs) {
        val available=docs.filterNot { it.trash }.map { it.id }.toSet()
        questions.filter { it.doc in available }
    }
    val attempts by remember(vm) { vm.studyStore.practiced() }.collectAsStateWithLifecycle(emptyList())
    val practiced=remember(attempts) { attempts.toSet() }
    val saved by vm.planner.plan.collectAsStateWithLifecycle(null)
    var plan by remember { mutableStateOf(Plan()) }
    val confirmed=remember { mutableStateMapOf<String,Approved>() }
    var inspect by remember { mutableStateOf<StudyItem?>(null) }
    var preview by remember { mutableStateOf<Worksheet?>(null) }
    var error by remember { mutableStateOf("") }
    var busy by remember { mutableStateOf(false) }
    val scope=rememberCoroutineScope()
    fun job(block:suspend ()->Unit) {
        if(busy) return
        busy=true;error=""
        scope.launch {
            try { block() } catch(e:CancellationException) {throw e}
            catch(e:Exception) {error=e.message ?: "操作失败，请重试"}
            finally {busy=false}
        }
    }
    val target=rememberLauncherForActivityResult(ActivityResultContracts.CreateDocument("application/pdf")) { uri->
        if(uri!=null) preview?.let { vm.writeSheet(it,uri) }
    }
    preview?.let { sheet->
        var page by remember(sheet) { mutableIntStateOf(0) }
        val picture by produceState<Bitmap?>(null,page) {
            value=null
            value=withContext(Dispatchers.Default) { sheet.render(page) }
        }
        AlertDialog(onDismissRequest={preview=null},title={Text(if(sheet.answers) "解析预览" else "练习卷预览")},
            text={Column {
                picture?.let { Image(it.asImageBitmap(),"预览",Modifier.fillMaxWidth().weight(1f,false)) }
                Row {
                    TextButton({ page-- },enabled=page>0) { Text("上一页") }
                    TextButton({ page++ },enabled=page+1<sheet.size) { Text("下一页") }
                    Text((page+1).toString()+" / "+sheet.size)
                }
            }},confirmButton={Button({target.launch(if(sheet.answers) "答案解析.pdf" else "练习卷.pdf")}) {Text("导出 PDF")}},
            dismissButton={TextButton({preview=null}) {Text("返回")}})
        return
    }
    inspect?.let { q->
        var crop by remember(q.id) { mutableStateOf(Crop()) }
        var include by remember(q.id) { mutableStateOf(q.payload.isNotEmpty()) }
        val image by produceState<Pair<Crop,Bitmap>?>(null,crop,include) {
            value=null
            if(include) value=withContext(Dispatchers.Default) { runCatching { crop to q.cut(crop) }.getOrNull() }
        }
        AlertDialog(onDismissRequest={inspect=null},title={Text("检查无答案题干")},text={
            Column(Modifier.verticalScroll(rememberScrollState())) {
                Text(q.title)
                Text("只保留下方可见内容。若有答案、批注或提示，请调整范围或取消配图。")
                if(q.payload.isNotEmpty()) TextButton({include=!include}) {Text(if(include) "去掉配图" else "保留裁剪图")}
                if(include) {
                    image?.takeIf { it.first==crop }?.let { Image(it.second.asImageBitmap(),"实际选区",Modifier.fillMaxWidth()) }
                        ?: Text("请重新选区，不能使用整张原图")
                    Text("横向 "+crop.left+"% 至 "+crop.right+"%")
                    RangeSlider(crop.left.toFloat()..crop.right.toFloat(),{crop=crop.copy(left=it.start.toInt(),right=it.endInclusive.toInt())},valueRange=0f..100f)
                    Text("纵向 "+crop.top+"% 至 "+crop.bottom+"%")
                    RangeSlider(crop.top.toFloat()..crop.bottom.toFloat(),{crop=crop.copy(top=it.start.toInt(),bottom=it.endInclusive.toInt())},valueRange=0f..100f)
                }
                Text(error,color=colors.error)
            }
        },confirmButton={TextButton({
            val area=if(include) crop else null
            job {
                val approved=withContext(Dispatchers.Default) { q.approve(area) }
                require(approved.image.size+confirmed.filterKeys { it!=q.id }.values.sumOf { it.image.size }<=24*1024*1024) {
                    "图像过多，请分卷处理"
                }
                confirmed[q.id]=approved
                inspect=null
            }
        },enabled=!busy && (!include || image?.first==crop)) {Text("确认无答案")}},
            dismissButton={TextButton({inspect=null}) {Text("取消")}})
        return
    }
    fun generate(answers:Boolean) {
        val verified=confirmed.toMap()
        val config=plan
        val rows=bank
        job { preview=withContext(Dispatchers.Default) { Worksheet.create(config,rows,verified,answers) } }
    }
    val byId=remember(bank) { bank.associateBy { it.id } }
    val first=byId[plan.ids.firstOrNull()]
    AlertDialog(onDismissRequest=back,title={Text("自定义练习卷")},text={
        Column {
            if(error.isNotEmpty()) Text(error,color=colors.error)
            LazyColumn(Modifier.heightIn(max=470.dp)) {
                item {
                    TimerButton(vm,first?.doc ?: s?.doc?.id.orEmpty(),"练习卷 · 种子 "+plan.seed,first?.id.orEmpty(),leave)
                    Row {
                        OutlinedTextField(plan.category,{plan=plan.copy(category=it.take(100))},Modifier.weight(1f),label={Text("分类")})
                        OutlinedTextField(plan.tag,{plan=plan.copy(tag=it.take(100))},Modifier.weight(1f),label={Text("标签")})
                    }
                    Row {
                        TextButton({plan=plan.copy(history=(plan.history+1)%3)}) {Text(listOf("不限历史","未练","已练")[plan.history])}
                        OutlinedTextField(plan.seed.toString(),{plan=plan.copy(seed=it.toIntOrNull() ?: 0)},label={Text("随机种子")},singleLine=true)
                    }
                    Text("抽取 "+plan.count+" 题")
                    Slider(plan.count.toFloat(),{plan=plan.copy(count=it.toInt())},valueRange=1f..50f,steps=48)
                    Text("每题留白 "+plan.blank+" 行")
                    Slider(plan.blank.toFloat(),{plan=plan.copy(blank=it.toInt())},valueRange=0f..12f,steps=11)
                    Row(Modifier.horizontalScroll(rememberScrollState())) {
                        TextButton({plan=plan.pick(bank,practiced);confirmed.clear()}) {Text("按种子组卷")}
                        TextButton({job {vm.planner.save(plan);error="配置已保存到本机"}}) {Text("保存")}
                        TextButton({plan=saved!!;confirmed.clear()},enabled=saved!=null) {Text("读取")}
                    }
                    Text("已选 "+plan.ids.size+" 题 · 导出前逐题核对")
                }
                itemsIndexed(plan.ids,key={_,id->id}) { i,id->
                    val q=byId[id]
                    Text((i+1).toString()+". "+(q?.title ?: "题目已不可用"),maxLines=2)
                    Row(Modifier.horizontalScroll(rememberScrollState())) {
                        TextButton({job { inspect=requireNotNull(vm.studyStore.studyItem(id)) }},enabled=q!=null && !busy) {
                            Text(if(id in confirmed) "已核对" else "核对选区")
                        }
                        TextButton({leave();vm.showSource(q!!)},enabled=q!=null) {Text("来源")}
                        TextButton({plan=plan.copy(ids=plan.ids.toMutableList().apply { add(i-1,removeAt(i)) })},enabled=i>0) {Text("上移")}
                        TextButton({plan=plan.copy(ids=plan.ids-id);confirmed.remove(id)}) {Text("移除")}
                    }
                }
                item {HorizontalDivider();Text("手动添加")}
                items(bank.filter { it.id !in plan.ids && plan.accepts(it,practiced) }) { q->
                    TextButton({plan=plan.copy(ids=(plan.ids+q.id).distinct())},enabled=plan.ids.size<50) {Text("＋ "+q.title,maxLines=2)}
                }
            }
        }
    },confirmButton={Row {
        TextButton({generate(false)},enabled=!busy) { Text("预览卷") }
        TextButton({generate(true)},enabled=!busy) { Text("预览解析") }
    }},dismissButton={TextButton(back) { Text("返回") }})
}
