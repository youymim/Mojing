package cn.mojing.ui

import android.graphics.BitmapFactory
import androidx.compose.foundation.*
import androidx.compose.foundation.gestures.detectDragGestures
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.*
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Modifier
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.asImageBitmap
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.unit.dp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import cn.mojing.Workspace
import cn.mojing.core.*
import cn.mojing.data.*
import cn.mojing.editor.*
import kotlinx.coroutines.*
import java.text.DateFormat
import java.util.Date

@Composable internal fun StudyDialog(vm:Workspace,s:Session,view:SheetView,dismiss:()->Unit) {
    val layer=view.study
    var audio by remember { mutableStateOf(false) }
    var formulas by remember { mutableStateOf(false) }
    if(audio) { AudioPanel(vm,s,dismiss);return }
    if(formulas) { FormulaList(vm,s,view,dismiss);return }
    var book by remember { mutableStateOf(false) }
    val state by s.state.collectAsStateWithLifecycle()
    if(book) { QuestionBook(vm,s,dismiss);return }
    fun mode(value:StudyMode,old:StudyItem?=null) {
        if(value!=StudyMode.OFF && value!=StudyMode.SKETCH) vm.switchTool()
        layer.select(value,old);dismiss()
    }
    val drafts=layer.drafts
    val masks=layer.masks
    AlertDialog(onDismissRequest=dismiss,title={Text("学习工具")},text={
        LazyColumn(Modifier.heightIn(max=460.dp)) {
            item {
                Row(Modifier.horizontalScroll(rememberScrollState())) {
                    TextButton({audio=true}) {Text("录音回放")}
                    TimerButton(vm,s.doc.id,s.doc.name,leave=dismiss)
                    TextButton({layer.select(StudyMode.OFF,null);view.toggleLens();dismiss()}) {
                        Text(if(s.lens.open) "关闭放大窗" else "放大书写")
                    }
                }
                Row {
                    TextButton({mode(StudyMode.MATH)}) {Text("框选公式")}
                    TextButton({formulas=true}) {Text("我的公式")}
                }
                Text("草稿 · "+drafts.size+" 笔",style=MaterialTheme.typography.titleMedium)
                Text("退出学习后恢复正常书写与缩放。草稿保存在工程中，默认不进入图片和 PDF 导出。")
                Row {
                    TextButton({mode(StudyMode.SKETCH)}) { Text("写草稿") }
                    TextButton({layer.showDraft=!layer.showDraft;mode(StudyMode.OFF)}) {
                        Text(if(layer.showDraft) "隐藏" else "显示")
                    }
                    TextButton({layer.change(drafts,emptyList())},enabled=drafts.isNotEmpty() && !state.busy) {Text("清空")}
                }
                TextButton({layer.promote();dismiss()},enabled=s.currentLayer.editable && drafts.isNotEmpty() && !state.busy) {
                    Text("可用页草稿整批转正 · 可撤销")
                }
                HorizontalDivider()
                Row {
                    TextButton({mode(StudyMode.COLLECT)}) {Text("框选错题")}
                    TextButton({book=true}) {Text("错题本与补录")}
                }
                Text("遮挡 · "+masks.size+" 处",style=MaterialTheme.typography.titleMedium)
                Text("背诵时轻点遮挡可反复揭示。遮挡仅供学习，导出会显示底下的原文。")
                Row {
                    TextButton({mode(StudyMode.RECT)}) {Text("矩形")}
                    TextButton({mode(StudyMode.FREE)}) {Text("自由绘制")}
                    TextButton({mode(StudyMode.RECALL)}) {Text("背诵")}
                }
                Row {
                    TextButton({layer.reveal(true);dismiss()}) { Text("全揭示") }
                    TextButton({layer.reveal(false);dismiss()}) { Text("全遮挡") }
                    TextButton({layer.showMasks=!layer.showMasks;mode(StudyMode.OFF)}) { Text(if(layer.showMasks) "隐藏" else "显示") }
                }
            }
            itemsIndexed(masks) { i,item->
                Row {
                    TextButton({mode(StudyMode.OFF);vm.showSource(item)}) { Text("定位 "+(i+1)) }
                    TextButton({mode(StudyMode.FREE,item)},enabled=!state.busy) {Text("重绘")}
                    TextButton({layer.change(listOf(item),emptyList())},enabled=!state.busy) {Text("移除")}
                }
            }
        }
    },confirmButton={TextButton({mode(StudyMode.OFF)}) {Text("正式书写")}},
        dismissButton={TextButton({layer.back()},enabled=layer.canUndo && !state.busy) {Text("撤销学习操作")}})
}

@Composable internal fun QuestionBook(vm:Workspace,s:Session?,dismiss:()->Unit) {
    var practice by remember { mutableStateOf(false) }
    if(practice) { Practice(vm,s,{practice=false},dismiss);return }
    val list by remember(vm) { vm.studyStore.questions() }.collectAsStateWithLifecycle(emptyList())
    var chosen by remember { mutableStateOf<StudyItem?>(null) }
    var query by remember { mutableStateOf("") }
    val scope=rememberCoroutineScope()
    chosen?.let { q->
        QuestionEditor(vm,q,list.any { it.id==q.id },{chosen=null},dismiss,false)
        return
    }
    AlertDialog(onDismissRequest=dismiss,title={Text("错题本")},text={
        Column {
            TextButton({practice=true}) {Text("组卷、解析与计时")}
            OutlinedTextField(query,{query=it},label={Text("题目、分类或标签")},singleLine=true)
            if(list.isEmpty()) Text("在文档内打开「学习」，框选题目或手工补录。")
            LazyColumn(Modifier.heightIn(max=360.dp)) {
                items(list.filter { (it.title+" "+it.category+" "+it.tags).contains(query,true) },key={it.id}) { q->
                    TextButton({ scope.launch { chosen=vm.studyStore.studyItem(q.id) } }) {
                        Column(Modifier.fillMaxWidth()) {
                            Text(q.title,maxLines=2)
                            Text(q.category+"  "+q.tags,style=MaterialTheme.typography.bodySmall)
                        }
                    }
                }
            }
        }
    },confirmButton={TextButton(dismiss) {Text("关闭")}},
        dismissButton={if(s!=null) TextButton({
            chosen=StudyItem(doc=s.doc.id,page=s.page,kind=QUESTION,area=Box(-1.0,-1.0,1.0,1.0))
        }) {Text("手工补录")}})
}

@Composable internal fun QuestionEditor(vm:Workspace,q:StudyItem,exists:Boolean,dismiss:()->Unit,leave:()->Unit=dismiss,initialEdit:Boolean=true) {
    val scope=rememberCoroutineScope()
    var math by remember { mutableStateOf(false) }
    if(math) { FormulaEditor(vm,remember(q.id){q.copy(id=uid(),kind=FORMULA,title="",answer="",tags="")}) {math=false};return }
    var editing by remember(q.id) { mutableStateOf(!exists || initialEdit) }
    var title by remember(q.id) { mutableStateOf(q.title) }
    var category by remember(q.id) { mutableStateOf(q.category) }
    var tags by remember(q.id) { mutableStateOf(q.tags) }
    var answer by remember(q.id) { mutableStateOf(q.answer) }
    var reveal by remember { mutableStateOf(false) }
    var solution by remember { mutableStateOf("") }
    var history by remember { mutableStateOf(false) }
    val attempts by remember(q.id) { vm.studyStore.attemptIds(q.id) }.collectAsStateWithLifecycle(emptyList())
    val lines=remember { mutableStateListOf<Stroke>() }
    var busy by remember { mutableStateOf(false) }
    var error by remember { mutableStateOf("") }
    val docs by vm.documents.collectAsStateWithLifecycle()
    val source=docs.firstOrNull { it.id==q.doc && !it.trash }
    val picture by produceState<androidx.compose.ui.graphics.ImageBitmap?>(null,q.id) {
        if(q.payload.isNotEmpty()) value=withContext(Dispatchers.IO) {
            BitmapFactory.decodeByteArray(q.payload,0,q.payload.size)?.asImageBitmap()
        }
    }
    fun save(block:suspend ()->Unit) {
        if(busy) return
        busy=true
        scope.launch {
            try { error="";block() }
            catch(e:CancellationException) { throw e }
            catch(_:Exception) { error="保存失败，请检查可用空间或分次保存手写内容。" }
            finally { busy=false }
        }
    }
    AlertDialog(onDismissRequest={if(!busy) dismiss()},title={Text(if(editing) "编辑错题" else "独立重练")},text={
        LazyColumn(Modifier.heightIn(max=480.dp)) {
            item {
                if(error.isNotEmpty()) Text(error,color=colors.error)
                if(q.payload.isNotEmpty()) TextButton({math=true}) {Text("从题图提取公式")}
                if(exists) TimerButton(vm,q.doc,q.title,q.id,leave)
                if(source==null) Text("来源不可用，保留题目和快照。",color=colors.error)
                else TextButton({leave();vm.showSource(q)},enabled=!busy) {Text("返回来源 · "+source!!.name)}
                picture?.let { Image(it,"题目快照",Modifier.fillMaxWidth().heightIn(max=240.dp)) }
                if(editing) {
                    OutlinedTextField(title,{title=it.take(500)},label={Text("题目")})
                    OutlinedTextField(category,{category=it.take(100)},label={Text("分类")})
                    OutlinedTextField(tags,{tags=it.take(250)},label={Text("标签")})
                    OutlinedTextField(answer,{answer=it.take(5000)},label={Text("参考答案与解析")})
                } else {
                    Text(title,style=MaterialTheme.typography.titleMedium)
                    Text(category+"  "+tags)
                    OutlinedTextField(solution,{solution=it.take(5000)},label={Text("本次解题过程")})
                    ScratchPad(lines) { lines.add(it) }
                    Row {
                        TextButton({lines.removeLastOrNull()},enabled=lines.isNotEmpty()) { Text("撤一笔") }
                        TextButton({reveal=!reveal}) {Text(if(reveal) "收起答案" else "看答案")}
                    }
                    if(reveal) Text(answer.ifBlank { "尚未填写答案" })
                    TextButton({history=!history}) {Text("历史对照 · "+attempts.size+" 次")}
                }
            }
            if(history && !editing) items(attempts,key={it}) { id->
                HorizontalDivider()
                val entry by produceState<Pair<StudyItem,List<Stroke>>?>(null,id) {
                    val row=vm.studyStore.studyItem(id) ?: return@produceState
                    if(row.parent==q.id && row.kind==ATTEMPT) value=withContext(Dispatchers.Default) {
                        row.copy(payload=byteArrayOf()) to answerLines(row.payload)
                    }
                }
                // Reserve height during loading so the lazy list does not fetch every item at once.
                Column(Modifier.heightIn(min=72.dp)) {
                    entry?.let { (item,previous)->
                        Text(DateFormat.getDateTimeInstance().format(Date(item.at)))
                        Text(item.answer)
                        if(previous.isNotEmpty()) ScratchPad(previous)
                    }
                }
            }
        }
    },confirmButton={TextButton({save {
        if(editing) {
            val next=q.copy(title=title.trim(),answer=answer,category=category,tags=tags)
            if(exists) check(vm.studyStore.updateStudy(next)==1) else vm.studyStore.insertStudy(next)
            dismiss()
        } else {
            val copy=lines.toList()
            val text=solution
            withContext(Dispatchers.IO) {
                vm.studyStore.insertStudy(StudyItem(doc=q.doc,page=q.page,kind=ATTEMPT,parent=q.id,
                    area=q.area,answer=text,payload=answerBytes(copy)))
            }
            lines.clear();solution="";history=true;reveal=false
        }
    }},enabled=!busy && if(editing) title.isNotBlank() else solution.isNotBlank() || lines.isNotEmpty()) {
        Text(if(editing) "保存题目" else "保存本次")
    }},dismissButton={Row {
        if(!editing) TextButton({editing=true},enabled=!busy) {Text("编辑")}
        TextButton(dismiss,enabled=!busy) {Text("关闭")}
    }})
}

@Composable private fun ScratchPad(lines:List<Stroke>,append:((Stroke)->Unit)?=null) {
    val pending=remember { mutableStateListOf<Dot>() }
    val input=if(append!=null) Modifier.pointerInput(lines) {
        fun add(p:Offset) {
            if(pending.size<4096) pending.add(Dot((p.x/size.width).coerceIn(0f,1f)*1000.0,
                (p.y/size.height).coerceIn(0f,1f)*500.0))
        }
        detectDragGestures(onDragStart={pending.clear();add(it)},onDragCancel={pending.clear()},
            onDragEnd={
                if(pending.isNotEmpty() && lines.size<4096) {
                    append(Stroke(uid(),Tip(Pen.BALL,-1,2f),pending.toList()))
                }
                pending.clear()
            }) { change,_-> change.consume();add(change.position) }
    } else Modifier
    Canvas(Modifier.fillMaxWidth().aspectRatio(2f).background(Color(0xffedf3f9)).then(input)) {
        fun draw(points:List<Dot>) {
            fun pos(p:Dot)=Offset((p.x*size.width/1000).toFloat(),(p.y*size.height/500).toFloat())
            if(points.size==1) drawCircle(Color.Black,2f,pos(points[0]))
            for(i in 1 until points.size) drawLine(Color(0xff13354a),pos(points[i-1]),pos(points[i]),3f)
        }
        for(line in lines) draw(line.points)
        draw(pending)
    }
}
