package cn.mojing.ui

import androidx.compose.foundation.*
import androidx.compose.foundation.gestures.detectDragGesturesAfterLongPress
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.*
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.*
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.unit.*
import cn.mojing.Workspace
import cn.mojing.core.*
import cn.mojing.data.trim
import cn.mojing.editor.Session
import cn.mojing.editor.shortReason
import kotlinx.coroutines.*

@Composable internal fun PageManager(vm:Workspace,s:Session,close:()->Unit) {
    var plan by remember { mutableStateOf(s.plan) }
    var id by remember { mutableIntStateOf(s.page) }
    val leaf=plan.byId.getValue(id)
    val pos=plan.position(id)
    val list=rememberLazyListState(pos)
    var inputs by remember(id,leaf.edges) {
        with(leaf.edges) { mutableStateOf(listOf(left,top,right,bottom).map { it.toString() }) }
    }
    val values=inputs.mapNotNull { it.toIntOrNull()?.takeIf { n -> n in -10000..1000000 } }
    var all by remember { mutableStateOf(false) }
    var busy by remember { mutableStateOf(false) }
    var error by remember { mutableStateOf<String?>(null) }
    val scope=rememberCoroutineScope()
    fun apply(edges:Insets?) {
        busy=true
        error=null
        scope.launch {
            try { plan=plan.trim(requireNotNull(s.pdf),if(all) null else id,edges) }
            catch(e:CancellationException) { throw e }
            catch(e:Exception) { error=e.shortReason() }
            finally { busy=false }
        }
    }
    fun add(copy:Boolean) {
        plan=plan.insert(id,copy)
        id=plan.leaves.lastIndex
        scope.launch { list.scrollToItem(plan.position(id)) }
    }
    fun move(n:Int,to:Int) {
        if(to in plan.order.indices) {
            plan=plan.move(n,to)
            id=n
        }
    }
    AlertDialog(onDismissRequest=close,title={Text("页面管理 · 第 ${pos+1} 页")},text={
        Column(Modifier.verticalScroll(rememberScrollState())) {
            if(busy) {
                LinearProgressIndicator(Modifier.fillMaxWidth())
                Text("正在逐页检查…")
            } else {
                Text("长按拖动排序，或选中后上下移动。原件保持不变。",fontSize=12.sp)
                LazyColumn(state=list,modifier=Modifier.fillMaxWidth().height(156.dp)) {
                    items(plan.order,key={ it }) { n ->
                        val p=plan.byId.getValue(n)
                        val source=if(p.source==s.doc.template) "纸本" else if(p.source<0) "空白" else "原第 ${p.source+1} 页"
                        val copy=if(p.copiedFrom==null) "" else " · 副本"
                        Row(Modifier.fillMaxWidth().height(50.dp)
                            .background(if(n==id) colors.primaryContainer else colors.surface)
                            .pointerInput(n) {
                                var dy=0f
                                val step=50.dp.toPx()
                                detectDragGesturesAfterLongPress(onDragStart={id=n;dy=0f}) { change,delta ->
                                    change.consume()
                                    dy+=delta.y
                                    if(kotlin.math.abs(dy)>=step) {
                                        val dir=if(dy>0) 1 else -1
                                        move(n,plan.position(n)+dir)
                                        dy-=dir*step
                                    }
                                }
                            }.clickable { id=n }.padding(horizontal=8.dp),
                            verticalAlignment=Alignment.CenterVertically) {
                            Text("≡   ${plan.position(n)+1}　$source$copy",Modifier.weight(1f))
                            Text("${p.turn*90}°")
                        }
                    }
                }
                Row(Modifier.horizontalScroll(rememberScrollState())) {
                    Tool(Glyph.UP,"上移",enabled=pos>0) { move(id,pos-1) }
                    Tool(Glyph.DOWN,"下移",enabled=pos<plan.order.lastIndex) { move(id,pos+1) }
                    TextButton({add(false)}) { Text("插空白页") }
                    TextButton({add(true)}) { Text("复制") }
                    TextButton({plan=plan.change(id) { it.copy(turn=(it.turn+1)%4) }}) { Text("旋转") }
                    TextButton({
                        plan=plan.change(id) { it.copy(removed=true) }
                        id=plan.order[minOf(pos,plan.order.lastIndex)]
                    },enabled=plan.order.size>1) { Text("删除") }
                }
                HorizontalDivider()
                Text("原页边距（点）　正数裁切，负数扩边",fontSize=12.sp)
                Row {
                    listOf("左","上","右","下").forEachIndexed { i,title ->
                        OutlinedTextField(inputs[i],{ text ->
                            if(text.matches(Regex("-?[0-9]{0,7}"))) inputs=inputs.toMutableList().apply { set(i,text) }
                        },Modifier.weight(1f),label={Text(title)},singleLine=true)
                    }
                }
                Row(verticalAlignment=Alignment.CenterVertically) {
                    Checkbox(all,{all=it})
                    Text("对全部可见页应用边距",fontSize=13.sp)
                }
                Row(Modifier.horizontalScroll(rememberScrollState())) {
                    TextButton({apply(null)}) { Text("自动去白边") }
                    TextButton({apply(Insets(values[0],values[1],values[2],values[3]))},enabled=values.size==4) { Text("应用数值") }
                    TextButton({apply(Insets())}) { Text("还原") }
                }
                error?.let { Text(it,color=colors.error) }
                val hidden=plan.leaves.filter { it.removed }
                if(hidden.isNotEmpty()) LazyColumn(Modifier.heightIn(max=120.dp)) {
                    items(hidden,key={ it.id }) { p ->
                        TextButton({
                            plan=plan.change(p.id) { it.copy(removed=false) }
                            id=p.id
                        }) { Text("恢复页面 #${p.id+1} · 保留笔迹与引用") }
                    }
                }
            }
        }
    },confirmButton={TextButton({
        if(plan==s.plan) s.seek(id) else vm.pages(s,plan,id)
        close()
    },enabled=!busy) { Text("保存并查看") }},dismissButton={TextButton(close) { Text("取消") }})
}
