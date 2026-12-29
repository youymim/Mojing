package cn.mojing.ui

import androidx.compose.foundation.*
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.*
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.*
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.*
import androidx.compose.ui.semantics.*
import androidx.compose.ui.text.AnnotatedString
import androidx.compose.ui.unit.*
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import cn.mojing.core.MarkStyle
import cn.mojing.core.Pose
import cn.mojing.data.*
import cn.mojing.editor.*
import kotlinx.coroutines.*

@Composable internal fun OutlinePanel(s:Session,dismiss:()->Unit) {
    var data by remember { mutableStateOf<Outline?>(null) }
    var failed by remember { mutableStateOf(false) }
    var folded by remember { mutableStateOf(emptySet<Int>()) }
    val context=LocalContext.current.applicationContext
    LaunchedEffect(s) {
        try { data=readOutline(context,requireNotNull(s.pdf)) }
        catch(e:CancellationException) { throw e }
        catch(_:Exception) { failed=true }
        catch(_:LinkageError) { failed=true }
    }
    val rows=data?.rows.orEmpty()
    val visible=remember(rows,folded) {
        val hidden=mutableSetOf<Int>()
        rows.indices.filter { i ->
            if(rows[i].parent in hidden || rows[i].parent in folded) hidden.add(i)
            i !in hidden
        }
    }
    AlertDialog(onDismissRequest=dismiss,title={Text("文档目录")},text={
        Column {
            when {
                failed -> Text("目录损坏或无法解析，请使用缩略图跳页")
                data==null -> LinearProgressIndicator()
                data?.damaged==true -> Text("部分目录无效、过深或目标无法解析",color=colors.error)
                rows.isEmpty() -> Text("这份 PDF 没有内置目录")
            }
            LazyColumn(Modifier.heightIn(max=430.dp)) {
                items(visible,key={it}) { i ->
                    val row=rows[i]
                    val dest=row.target?.takeIf { s.plan.position(it.page)>=0 }
                    Row(Modifier.padding(start=(row.depth.coerceAtMost(6)*12).dp),verticalAlignment=Alignment.CenterVertically) {
                        if(rows.getOrNull(i+1)?.parent==i) TextButton({
                            folded=if(i in folded) folded-i else folded+i
                        }) { Text(if(i in folded) "展开" else "收起") }
                        Text(row.title,Modifier.weight(1f).clickable(enabled=dest!=null) {
                            dest?.let { t ->
                                val pose=t.point?.let { Pose(it.x,it.y,t.zoom ?: maxOf(s.pose?.zoom ?: 1.0,1.5)) }
                                s.seek(t.page,pose)
                                dismiss()
                            }
                        }.padding(vertical=14.dp))
                        Text(dest?.let { "${s.number(it.page)}" } ?: "—",color=colors.primary)
                    }
                }
            }
        }
    },confirmButton={TextButton(dismiss){Text("关闭")}})
}

@Composable internal fun ColorChoices(current:Int,choose:(Int)->Unit) {
    ColorPicker("选择颜色",current,onColor=choose)
}

@Composable internal fun SelectionBar(s:Session,controller:TextSelection,editable:Boolean,paired:Boolean) {
    val passage by controller.selected.collectAsStateWithLifecycle()
    val value=passage ?: return
    val clipboard=LocalClipboardManager.current
    var color by remember { mutableIntStateOf(swatches[4]) }
    Row(Modifier.fillMaxWidth().horizontalScroll(rememberScrollState()),verticalAlignment=Alignment.CenterVertically) {
        TextButton({controller.clear()}) { Text("取消选字") }
        TextButton({clipboard.setText(AnnotatedString(value.text))}) { Text("复制") }
        MarkStyle.entries.forEach { style ->
            TextButton({
                s.drawPdf(listOf(value.page to value.stroke(uid(),style,color)))
                controller.clear()
            },enabled=editable && !s.penDown) { Text(style.label) }
        }
        ColorChoices(color) { color=it }
        if(paired) Text("拖动选中文字到画布",color=colors.primary)
    }
}

@Composable private fun <T:Any> Filter(title:String,options:List<T>,selected:T?,
    label:@Composable (T)->Unit={ Text(it.toString()) },choose:(T?)->Unit) {
    var open by remember { mutableStateOf(false) }
    Box {
        TextButton({open=true}) {
            if(selected==null) Text(title) else label(selected)
            Mark(Glyph.DOWN)
        }
        DropdownMenu(open,{open=false},Modifier.heightIn(max=260.dp)) {
            Entry(title){choose(null);open=false}
            options.forEach { value->
                DropdownMenuItem(text={label(value)},onClick={choose(value);open=false})
            }
        }
    }
}

@Composable private fun AnnotationColor(color:Int) {
    Row(verticalAlignment=Alignment.CenterVertically) {
        Box(Modifier.size(20.dp).background(Color(color),CircleShape).border(1.dp,colors.outline,CircleShape))
        Spacer(Modifier.width(6.dp))
        Text(colorName(color))
    }
}

@Composable internal fun Annotations(s:Session,shown:Boolean,locate:((cn.mojing.core.Box)->Unit)?=null,dismiss:()->Unit) {
    var texts by remember { mutableStateOf(emptyMap<String,String>()) }
    var query by remember { mutableStateOf("") }
    var rows by remember { mutableStateOf<List<AnnotationRow>?>(null) }
    var failed by remember { mutableStateOf(false) }
    var page by remember { mutableStateOf<String?>(null) }
    var kind by remember { mutableStateOf<String?>(null) }
    var rgb by remember { mutableStateOf<Int?>(null) }
    var editing by remember { mutableStateOf<AnnotationRow?>(null) }
    val state by s.state.collectAsStateWithLifecycle()
    LaunchedEffect(s,state.busy) {
        if(!state.busy) try { rows=s.annotations();texts=s.cardTexts() }
        catch(e:CancellationException) { throw e }
        catch(_:Exception) { failed=true }
    }
    val all=remember(rows,s) { rows.orEmpty().filter { s.plan.position(it.page)>=0 }.sortedBy { s.plan.position(it.page) } }
    val list=remember(all,page,kind,rgb,query,texts) { all.filter {
        (query.isBlank() || texts[it.id].orEmpty().contains(query,true)) &&
        (page==null || page=="第 ${s.number(it.page)} 页") && (kind==null || kind==it.label) && (rgb==null || rgb==it.color)
    } }
    editing?.let { item ->
        var style by remember { mutableStateOf(item.style) }
        var color by remember { mutableIntStateOf(item.color) }
        AlertDialog(onDismissRequest={editing=null},title={Text("编辑文字批注")},text={
            Column {
                Row(Modifier.horizontalScroll(rememberScrollState())) {
                    MarkStyle.entries.forEach { m ->
                        TextButton({style=m}) { Text((if(m==style) "✓ " else "")+m.label) }
                    }
                }
                Row(Modifier.horizontalScroll(rememberScrollState())) { ColorChoices(color) { color=it } }
            }
        },confirmButton={TextButton({s.editAnnotation(item,style,color);dismiss()},enabled=!state.busy){Text("保存")}},
            dismissButton={TextButton({editing=null}){Text("取消")}})
        return
    }
    AlertDialog(onDismissRequest=dismiss,title={Text("批注 · ${list.size}")},text={
        Column {
            OutlinedTextField(query,{query=it},singleLine=true,label={Text("搜索文本、便签或摘录")})
            Row(Modifier.horizontalScroll(rememberScrollState())) {
                Filter("全部页",remember(all){all.map { "第 ${s.number(it.page)} 页" }.distinct()},page){page=it}
                Filter("全部类型",remember(all){all.map { it.label }.distinct()},kind){kind=it}
                Filter("全部颜色",remember(all){all.map { it.color }.distinct()},rgb,{AnnotationColor(it)}){rgb=it}
            }
            when {
                failed || state.error!=null -> Text("批注读取失败，请稍后重试")
                rows==null -> LinearProgressIndicator()
                list.isEmpty() -> Text("没有符合条件的批注")
                !shown -> Text("批注已隐藏，恢复显示后可编辑")
            }
            LazyColumn(Modifier.heightIn(max=380.dp)) {
                items(list,key={it.id}) { item ->
                    Row(Modifier.horizontalScroll(rememberScrollState()),verticalAlignment=Alignment.CenterVertically) {
                        Box(Modifier.size(14.dp).background(Color(item.color),CircleShape))
                        TextButton({
                            val b=item.area
                            if(locate!=null) locate(b) else s.seek(item.page,Pose((b.l+b.r)/2,(b.t+b.b)/2,maxOf(s.pose?.zoom ?: 1.0,2.0)))
                            dismiss()
                        }) { Text("第 ${s.number(item.page)} 页 · ${item.label} "+texts[item.id].orEmpty().take(16)) }
                        if(item.style!=null) TextButton({editing=item},enabled=shown && !state.busy) { Text("编辑") }
                        val writable=shown && !state.busy && item.bundle.isEmpty() &&
                            s.layers.value.any { it.id==item.layer && it.editable }
                        if(item.style==null) TextButton({s.annotationAction(item,!item.frozen);dismiss()},enabled=writable) {
                            Text(if(item.frozen) "解锁" else if(item.bundle.isNotEmpty()) "组合中" else "锁定")
                        }
                        TextButton({
                            if(item.style!=null) s.editAnnotation(item) else s.annotationAction(item)
                            dismiss()
                        },enabled=writable && !item.frozen) { Text("删除",color=colors.error) }
                    }
                }
            }
        }
    },confirmButton={TextButton(dismiss){Text("关闭")}})
}
