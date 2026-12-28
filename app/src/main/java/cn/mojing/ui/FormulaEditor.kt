package cn.mojing.ui

import android.graphics.BitmapFactory
import androidx.compose.foundation.*
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.*
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.asImageBitmap
import androidx.compose.ui.platform.LocalClipboardManager
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.AnnotatedString
import androidx.compose.ui.unit.dp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import cn.mojing.Workspace
import cn.mojing.data.*
import kotlinx.coroutines.*

@Composable internal fun FormulaList(vm:Workspace,close:()->Unit) {
    var query by remember { mutableStateOf("") }
    val items by remember(query) { vm.studyStore.formulas(query) }.collectAsStateWithLifecycle(emptyList())
    val listScope=rememberCoroutineScope()
    var edit by remember { mutableStateOf<StudyItem?>(null) }
    edit?.let { FormulaEditor(vm,it) {edit=null};return }
    AlertDialog(onDismissRequest=close,title={Text("本地公式")},text={
        Column {
            OutlinedTextField(query,{query=it},label={Text("表达式或 LaTeX")})
            LazyColumn(Modifier.heightIn(max=370.dp)) {
                items(items,key={it.id}) { item->
                    Text(item.title)
                    Text(item.answer)
                    Row {
                        TextButton({listScope.launch { edit=vm.studyStore.studyItem(item.id) }}) {Text("校对与复制")}
                        TextButton({close();vm.showSource(item)}) {Text("定位")}
                    }
                }
            }
        }
    },confirmButton={TextButton(close) {Text("返回")}})
}
@Composable internal fun FormulaEditor(vm:Workspace,row:StudyItem,close:()->Unit) {
    val ctx=LocalContext.current.applicationContext
    val clipboard=LocalClipboardManager.current
    val scope=rememberCoroutineScope()
    var expression by remember(row.id) { mutableStateOf(row.title) }
    var raw by remember(row.id) { mutableStateOf("") }
    var score by remember(row.id) { mutableStateOf(row.tags) }
    var busy by remember { mutableStateOf(false) }
    var failure by remember { mutableStateOf("") }
    val picture by produceState<android.graphics.Bitmap?>(null,row.id) {
        value=withContext(Dispatchers.Default) { BitmapFactory.decodeByteArray(row.payload,0,row.payload.size) }
    }
    val tex=remember(expression) { MathText.latex(expression) }
    fun recognize(matrix:Boolean) {
        val b=picture ?: return
        busy=true
        scope.launch {
            try {
                val guess=withContext(Dispatchers.IO) {
                    LocalOcr(ctx).use { FormulaScan(b).read(matrix,it::symbols) }
                }
                if(guess!=null && guess.expression.length<=240 && guess.raw.length<=240) {
                    raw=guess.raw
                    expression=guess.expression
                    score="OCR 最低置信度 "+guess.score
                    failure=""
                } else failure="没有可靠文字，请手动输入"
            } catch(e:CancellationException) {throw e}
            catch(_:LinkageError) {failure="组件不可用，请手动输入"}
            catch(_:Exception) {failure="请手动输入或重新选区"}
            finally {busy=false}
        }
    }
    AlertDialog(onDismissRequest=close,title={Text("公式校对")},text={
        Column(Modifier.verticalScroll(rememberScrollState())) {
            picture?.let { Image(it.asImageBitmap(),"原始选区",Modifier.fillMaxWidth().heightIn(max=180.dp)) }
            Row {
                TextButton({recognize(false)},enabled=picture!=null && !busy) {Text(if(busy) "识别中…" else "算式与分式")}
                TextButton({recognize(true)},enabled=picture!=null && !busy) {Text("矩阵")}
            }
            Text("请框紧分式或等间距矩阵。矩阵可手填 [1,2;3,4]。")
            if(raw.isNotEmpty()) {
                Text("原始识别  "+raw)
                if(raw!=expression) TextButton({expression=raw}) {Text("改用原始文字")}
            }
            Text(score+" · 请对照原图确认大小写、乘号、分数及上下标")
            OutlinedTextField(expression,{expression=it.take(240)},label={Text("表达式，如 x^2+1/2=sqrt(9)")},enabled=!busy)
            Text(tex ?: "无法解析，支持括号、四则运算、上下标、根式和等式。")
            if(tex!=null) TextButton({clipboard.setText(AnnotatedString(tex))}) {Text("复制 LaTeX")}
            Text(failure,color=colors.error)
        }
    },confirmButton={TextButton({
        scope.launch {
            try {
                val saved=row.copy(title=expression,answer=requireNotNull(tex),tags=score)
                saved.validate()
                if(vm.studyStore.studyItem(row.id)==null) vm.studyStore.insertStudy(saved)
                else check(vm.studyStore.updateStudy(saved)==1)
                close()
            } catch(_:Exception) {failure="保存失败，请检查可用空间"}
        }
    },enabled=tex!=null && !busy) {Text("保存")}},dismissButton={TextButton(close) {Text("返回")}})
}
