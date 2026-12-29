package cn.mojing.ui

import android.graphics.Bitmap
import android.graphics.BitmapFactory
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.*
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.*
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.asImageBitmap
import androidx.compose.ui.platform.LocalClipboardManager
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.AnnotatedString
import androidx.compose.ui.text.TextRange
import androidx.compose.ui.text.input.TextFieldValue
import androidx.compose.ui.unit.dp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import cn.mojing.Workspace
import cn.mojing.core.CardKind
import cn.mojing.data.*
import cn.mojing.editor.Session
import cn.mojing.editor.SheetView
import kotlinx.coroutines.*

@Composable internal fun FormulaList(vm:Workspace,s:Session,view:SheetView,close:()->Unit) {
    var query by remember { mutableStateOf("") }
    val results by remember(query) { vm.studyStore.formulas(query) }.collectAsStateWithLifecycle(emptyList())
    val scope=rememberCoroutineScope()
    var edit by remember { mutableStateOf<StudyItem?>(null) }
    edit?.let { FormulaEditor(vm,it,s,view) {edit=null};return }
    AlertDialog(onDismissRequest=close,title={Text("我的公式")},text={
        Column {
            OutlinedTextField(query,{query=it.take(240)},label={Text("搜索公式")},singleLine=true)
            if(results.isEmpty()) Text(if(query.isBlank()) "框选公式并校对保存后，可在这里找到。" else "未找到相关公式")
            LazyColumn(Modifier.heightIn(max=370.dp)) {
                items(results,key={it.id}) { item->
                    FormulaPreview(item.title,compact=true)
                    Row(Modifier.horizontalScroll(rememberScrollState())) {
                        TextButton({scope.launch { edit=vm.studyStore.studyItem(item.id) }}) {Text("校对与复制")}
                        TextButton({close();vm.showSource(item)}) {Text("定位")}
                    }
                }
            }
        }
    },confirmButton={TextButton(close) {Text("返回")}})
}

@Composable private fun FormulaPreview(expression:String,compact:Boolean=false):Bitmap? {
    // Key the state itself so a previous preview can never be inserted after a quick edit.
    val preview=key(expression) {
        produceState<Bitmap?>(null) {
            value=withContext(Dispatchers.Default) { FormulaLayout.bitmap(expression) }
        }.value
    }
    if(preview!=null) {
        Box(Modifier.fillMaxWidth().background(androidx.compose.ui.graphics.Color.White,shape)
            .horizontalScroll(rememberScrollState()),contentAlignment=Alignment.Center) {
            Image(preview.asImageBitmap(),"公式预览 $expression",Modifier
                .heightIn(max=if(compact) 78.dp else 170.dp)
                .widthIn(max=if(compact) 260.dp else 960.dp))
        }
    } else if(compact) Text(expression)
    return preview
}

@Composable private fun MatrixEditor(initial:String,close:()->Unit,apply:(String)->Unit) {
    val old=remember(initial) { if(initial.startsWith("[") && MathText.latex(initial)!=null)
        initial.trim().removeSurrounding("[","]").split(";").map { it.split(",") } else null }
    var rows by remember { mutableIntStateOf(old?.size ?: 2) }
    var cols by remember { mutableIntStateOf(old?.first()?.size ?: 2) }
    val cells=remember { List(36) { i->old?.getOrNull(i/6)?.getOrNull(i%6).orEmpty() }.toMutableStateList() }
    val value=(0 until rows).joinToString(";","[","]") { i ->
        (0 until cols).joinToString(",") { j->cells[i*6+j] }
    }
    AlertDialog(close,title={Text("编辑矩阵")},text={
        Column(Modifier.verticalScroll(rememberScrollState())) {
            Row(Modifier.horizontalScroll(rememberScrollState()),verticalAlignment=Alignment.CenterVertically) {
                Tool(Glyph.MINUS,"减少行",enabled=rows>1){rows--}
                Text("$rows 行")
                Tool(Glyph.PLUS,"增加行",enabled=rows<6){rows++}
                Tool(Glyph.MINUS,"减少列",enabled=cols>1){cols--}
                Text("$cols 列")
                Tool(Glyph.PLUS,"增加列",enabled=cols<6){cols++}
            }
            Column(Modifier.horizontalScroll(rememberScrollState())) {
                repeat(rows) { r-> Row {
                    repeat(cols) { c->
                        val i=6*r+c
                        OutlinedTextField(cells[i],{cells[i]=it.filterNot { ch->ch in ",;[]" }.take(240)},
                            Modifier.width(94.dp).padding(3.dp),singleLine=true,label={Text("${r+1}行${c+1}列")})
                    }
                }}
            }
            Text(if(value.length>240) "内容过长，请精简后重试" else "填写每个格子，应用后替换整条算式。")
        }
    },confirmButton={TextButton({apply(value)},enabled=MathText.latex(value)!=null) {Text("应用矩阵")}},
        dismissButton={TextButton(close){Text("取消")}})
}

@Composable internal fun FormulaEditor(vm:Workspace,row:StudyItem,target:Session?=null,view:SheetView?=null,close:()->Unit) {
    val ctx=LocalContext.current.applicationContext
    val clipboard=LocalClipboardManager.current
    val scope=rememberCoroutineScope()
    fun field(s:String)=TextFieldValue(s,TextRange(s.length))
    var input by rememberSaveable(row.id,stateSaver=TextFieldValue.Saver) { mutableStateOf(field(row.title)) }
    val expression=input.text
    var raw by rememberSaveable(row.id) { mutableStateOf("") }
    var score by rememberSaveable(row.id) { mutableStateOf(row.tags.substringAfterLast(' ').toIntOrNull()) }
    var busy by remember { mutableStateOf(false) }
    var failure by remember { mutableStateOf("") }
    var feedback by remember { mutableStateOf("") }
    var advanced by remember { mutableStateOf(false) }
    var matrix by remember { mutableStateOf(false) }
    val picture by produceState<Bitmap?>(null,row.id) {
        value=withContext(Dispatchers.Default) { BitmapFactory.decodeByteArray(row.payload,0,row.payload.size) }
        if(value==null) failure="原图不可用。可手动输入或返回重新框选。"
    }
    val tex=remember(expression) { MathText.latex(expression) }
    fun launch(defaultError:String,block:suspend ()->Unit) {
        if(busy) return
        busy=true
        failure=""
        feedback=""
        scope.launch {
            try { block() }
            catch(e:CancellationException) { throw e }
            catch(_:LinkageError) {failure="当前设备无法启动离线识别，请手动校对。"}
            catch(_:Exception) {failure=defaultError}
            finally {busy=false}
        }
    }
    fun recognize(asMatrix:Boolean) {
        val b=picture ?: return
        launch("无法读取选区，请框紧公式重新识别，或手动输入。") {
            val guess=withContext(Dispatchers.IO) {
                LocalOcr(ctx).use { FormulaScan(b).read(asMatrix,it::symbols) }
            }
            if(guess==null || guess.expression.isBlank()) {
                failure=if(asMatrix) "没能分清矩阵行列，请重新框选或点「矩阵」逐格填写。" else "未找到清晰符号，请重新框选或手动输入。"
            } else if(guess.expression.length>240) failure="公式过长，请分段框选。"
            else {
                raw=guess.raw.take(500)
                input=field(guess.expression)
                score=guess.score
            }
        }
    }
    LaunchedEffect(picture,row.id) {
        if(picture!=null && row.title.isBlank() && expression.isBlank()) recognize(false)
    }
    fun insert(symbol:String) {
        val a=input.selection.min
        val b=input.selection.max
        val replacement=when(symbol) {
            "分数" -> "()/()"
            "根号" -> "√()"
            "括号" -> "()"
            "平方" -> "²"
            "上标" -> "^"
            "下标" -> "_"
            else -> symbol
        }
        val next=expression.replaceRange(a,b,replacement)
        if(next.length<=240) input=TextFieldValue(next,TextRange(a+when(symbol) {
            "分数","括号" -> 1
            "根号" -> 2
            else -> replacement.length
        }))
    }
    fun copy(value:String) {
        clipboard.setText(AnnotatedString(value))
        feedback="已复制"
    }
    var exporting by rememberSaveable { mutableStateOf("") }
    val save=rememberLauncherForActivityResult(ActivityResultContracts.CreateDocument("image/png")) { uri ->
        val pending=exporting
        if(uri!=null) launch("图片未能写入，请更换保存位置。") {
            withContext(Dispatchers.IO) {
                val image=requireNotNull(FormulaLayout.bitmap(pending))
                try {
                    requireNotNull(ctx.contentResolver.openOutputStream(uri,"wt")).use {
                        check(image.compress(Bitmap.CompressFormat.PNG,100,it))
                    }
                } finally {image.recycle()}
            }
            feedback="已导出公式图片"
        }
    }
    if(matrix) MatrixEditor(expression,{matrix=false}) {input=field(it);matrix=false}
    AlertDialog(onDismissRequest={if(!busy) close()},title={Text("公式校对")},text={
        Column(Modifier.verticalScroll(rememberScrollState()),verticalArrangement=Arrangement.spacedBy(6.dp)) {
            picture?.let {Image(it.asImageBitmap(),"框选原图",Modifier.fillMaxWidth().heightIn(max=115.dp))}
            Text("排版预览",style=MaterialTheme.typography.labelLarge)
            val image=FormulaPreview(expression)
            if(busy) LinearProgressIndicator(Modifier.fillMaxWidth())
            if(failure.isNotBlank()) Text(failure,color=colors.error)
            score?.let { Text(recognitionHint(it)+"，请核对上下标和运算符。") }
            if(tex==null && expression.isNotEmpty()) Text("请补全数字、运算符或括号，再查看排版。",color=colors.error)
            if(expression.startsWith("[")) TextButton({matrix=true},enabled=!busy) {Text("逐格编辑矩阵")}
            else OutlinedTextField(input,{if(it.text.length<=240) input=it},Modifier.fillMaxWidth(),
                enabled=!busy,label={Text("校对算式")},singleLine=true)
            Row(Modifier.horizontalScroll(rememberScrollState())) {
                for(label in listOf("分数","平方","根号","矩阵","括号","上标","下标","×","÷","=","π","≤","≥")) {
                    TextButton({if(label=="矩阵") matrix=true else insert(label)},enabled=!busy) {Text(label)}
                }
            }
            Row(Modifier.horizontalScroll(rememberScrollState())) {
                TextButton({recognize(false)},enabled=picture!=null && !busy) {Text("重新识别")}
                TextButton({recognize(true)},enabled=picture!=null && !busy) {Text("识别矩阵")}
                TextButton({input=field("");raw="";score=null},enabled=!busy) {Text("清空输入")}
            }
            Row(Modifier.horizontalScroll(rememberScrollState())) {
                TextButton({copy(expression)},enabled=expression.isNotBlank() && !busy) {Text("复制普通文字")}
                TextButton({exporting=expression;save.launch("公式.png")},enabled=image!=null && !busy) {Text("导出图片")}
            }
            if(target!=null && view!=null) TextButton({
                launch("未能插入，请检查当前页面和图层。") {
                    val area=view.insertionBox()
                    val bytes=withContext(Dispatchers.Default) { FormulaLayout.png(requireNotNull(image)) }
                    vm.addCard(target,area,CardKind.IMAGE,png=bytes)
                    close()
                }
            },enabled=image!=null && !busy && target.currentLayer.editable && target.access==null) {Text("插入当前笔记")}
            if(feedback.isNotBlank()) Text(feedback,color=colors.primary)
            TextButton({advanced=!advanced}) {Text(if(advanced) "收起高级选项" else "高级选项")}
            if(advanced) {
                if(raw.isNotBlank()) {
                    Text("识别出的文字  "+raw)
                    if(raw!=expression && raw.length<=240) TextButton({input=field(raw)},enabled=!busy) {Text("使用识别出的文字")}
                }
                score?.let { Text("最低符号评分 $it，仅供校对参考。") }
                tex?.let {
                    Text("公式代码适用于支持 LaTeX 的编辑器。")
                    Text(it)
                    TextButton({copy(it)}) {Text("复制公式代码")}
                }
            }
        }
    },confirmButton={TextButton({
        launch("保存失败，请检查文档和可用空间。") {
            val saved=row.copy(title=expression,answer=requireNotNull(tex),tags=score?.let { "符号评分 $it" }.orEmpty())
            withContext(Dispatchers.IO) {
                saved.validate()
                if(vm.studyStore.studyItem(row.id)==null) vm.studyStore.insertStudy(saved)
                else check(vm.studyStore.updateStudy(saved)==1)
            }
            close()
        }
    },enabled=tex!=null && !busy) {Text("保存")}},dismissButton={TextButton(close,enabled=!busy) {Text("返回")}})
}
