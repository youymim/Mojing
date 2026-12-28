package cn.mojing.ui

import androidx.compose.foundation.*
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.*
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.semantics.*
import androidx.compose.ui.unit.*
import cn.mojing.Workspace
import cn.mojing.data.*
import cn.mojing.editor.Brush

private fun <T> List<T>.moved(from:Int,to:Int)=toMutableList().apply { add(to,removeAt(from)) }

@Composable private fun Arrows(label:String,index:Int,count:Int,move:(Int)->Unit) {
    Tool(Glyph.UP,"上移"+label,enabled=index>0) { move(index-1) }
    Tool(Glyph.DOWN,"下移"+label,enabled=index<count-1) { move(index+1) }
}

@Composable internal fun PenChip(p:FavoritePen,choose:()->Unit) {
    TextButton(choose) {
        Box(Modifier.size(14.dp).background(Color(p.color),CircleShape).border(1.dp,colors.outline,CircleShape))
        Spacer(Modifier.width(6.dp))
        Text(p.name,maxLines=1)
    }
}

@Composable private fun Mapping(label:String,action:PenAction,change:(PenAction)->Unit) {
    var open by remember { mutableStateOf(false) }
    Row(verticalAlignment=Alignment.CenterVertically) {
        Text(label,Modifier.weight(1f))
        Box {
            TextButton({open=true}) { Text(action.label);Mark(Glyph.DOWN) }
            DropdownMenu(open,{open=false}) {
                PenAction.entries.forEach { a->Entry(a.label) { change(a);open=false } }
            }
        }
    }
}

@Composable internal fun ToolPanel(vm:Workspace,o:Options,brush:Brush,close:()->Unit) {
    var draft by remember { mutableStateOf(o.tools) }
    var name by remember { mutableStateOf("") }
    var tab by remember { mutableIntStateOf(0) }
    var preview by remember { mutableStateOf<FavoritePen?>(null) }
    fun save() {
        val result=draft
        vm.tools { result.copy(positions=it.handed(result.left).positions) }
        close()
    }
    AlertDialog(onDismissRequest=close,title={
        Row(Modifier.horizontalScroll(rememberScrollState()),horizontalArrangement=Arrangement.spacedBy(6.dp)) {
            listOf("常用笔","工具栏","操作习惯").forEachIndexed { i,label->
                FilterChip(tab==i,{tab=i},{Text(label)})
            }
        }
    },text={
        val pens=draft.pens
        key(tab) {
            Column(Modifier.fillMaxWidth().verticalScroll(rememberScrollState())) {
                when(tab) {
                    0 -> {
                        Text(preview?.let { "预览 · "+it.name } ?: "当前笔触",style=MaterialTheme.typography.titleSmall)
                        PenPreview(preview?.applyTo(brush) ?: brush,preview?.smooth ?: brush.smoothing ?: o.smooth)
                        OutlinedTextField(name,{name=it.take(24)},singleLine=true,
                            label={Text("预设名称")},modifier=Modifier.fillMaxWidth())
                        val duplicate=pens.any { it.name==name.trim() }
                        if(duplicate) Text("已有同名预设，可用当前笔更新",color=colors.primary)
                        TextButton({
                            draft=draft.copy(pens=pens+FavoritePen.capture(name,brush,o.smooth))
                            name="";preview=null
                        },enabled=name.isNotBlank() && !duplicate) { Text("＋ 保存当前笔并收藏") }
                        Text("点名字预览，星标笔会出现在工具栏。使用时同时保存本次修改。",style=MaterialTheme.typography.bodySmall)
                        pens.forEachIndexed { i,p->
                            HorizontalDivider()
                            Row(Modifier.horizontalScroll(rememberScrollState()),verticalAlignment=Alignment.CenterVertically) {
                                Tool(Glyph.STAR,if(p.starred) "取消收藏"+p.name else "收藏"+p.name,p.starred) {
                                    draft=draft.copy(pens=pens.toMutableList().apply { set(i,p.copy(starred=!p.starred)) })
                                }
                                PenChip(p) { preview=if(preview==p) null else p }
                                TextButton({ vm.choose(p);save() }) { Text("使用") }
                                Arrows(p.name,i,pens.size) { draft=draft.copy(pens=pens.moved(i,it)) }
                            }
                            Row(Modifier.horizontalScroll(rememberScrollState())) {
                                TextButton({
                                    val item=FavoritePen.capture(p.name,brush,o.smooth,p.starred)
                                    draft=draft.copy(pens=pens.toMutableList().apply { set(i,item) })
                                    preview=item
                                }) { Text("用当前笔更新") }
                                TextButton({
                                    draft=draft.copy(pens=pens.toMutableList().apply { set(i,p.copy(name=name.trim())) })
                                    name="";preview=null
                                },enabled=name.isNotBlank() && !duplicate) { Text("改为输入名称") }
                                TextButton({draft=draft.copy(pens=pens-p);preview=null}) { Text("删除") }
                            }
                        }
                        TextButton({vm.choose(FavoritePen.capture("默认",Brush(),.32f));save()}) { Text("使用默认钢笔并保留收藏") }
                    }
                    1 -> {
                        Row(verticalAlignment=Alignment.CenterVertically) {
                            Text("悬浮工具栏",Modifier.weight(1f))
                            Switch(draft.floating,{draft=draft.copy(floating=it)})
                        }
                        Text("拖动悬浮栏的把手，靠近窗口边缘自动停靠。即使隐藏全部分组，顶部的工具设置仍然可用。",style=MaterialTheme.typography.bodySmall)
                        draft.order.forEachIndexed { i,g->
                            Row(verticalAlignment=Alignment.CenterVertically) {
                                Checkbox(g !in draft.hidden,{visible->
                                    draft=draft.copy(hidden=if(visible) draft.hidden-g else draft.hidden+g)
                                },Modifier.semantics { contentDescription="显示"+g.label })
                                Text(g.label,Modifier.weight(1f))
                                Arrows(g.label,i,draft.order.size) { draft=draft.copy(order=draft.order.moved(i,it)) }
                            }
                        }
                        TextButton({draft=draft.copy(order=ToolGroup.entries,hidden=emptySet())}) { Text("恢复默认工具栏") }
                    }
                    else -> {
                        Row(verticalAlignment=Alignment.CenterVertically) {
                            Text("左手布局",Modifier.weight(1f))
                            Switch(draft.left,{draft=draft.handed(it)})
                        }
                        Row(verticalAlignment=Alignment.CenterVertically) {
                            Text("悬停唤出快捷盘",Modifier.weight(1f))
                            Switch(draft.hoverMenu,{draft=draft.copy(hoverMenu=it)})
                        }
                        Text("将笔尖悬在画布上方，停稳约 0.8 秒。出现圆环后继续停留即可打开，落笔或移开取消。")
                        Mapping("第一侧键",draft.primary) { draft=draft.copy(primary=it) }
                        Mapping("第二侧键",draft.secondary) { draft=draft.copy(secondary=it) }
                        Mapping("第三侧键",draft.tertiary) { draft=draft.copy(tertiary=it) }
                        Mapping("笔尾",draft.tail) { draft=draft.copy(tail=it) }
                        Text("临时橡皮需按住再落笔。支持独立按键的设备可直接唤起快捷盘或撤销，部分设备需要按住再点画布。系统保留的手势可能无法传给墨境。")
                        HorizontalDivider(Modifier.padding(vertical=12.dp))
                        Text("键盘快捷键",style=MaterialTheme.typography.titleMedium)
                        Text("Ctrl + 1 / 2 / 3 / 4　钢笔、圆珠笔、铅笔、荧光笔\nCtrl + E / H / L　橡皮、移动、套索\nCtrl + Z　撤销\nCtrl + Shift + Z 或 Ctrl + Y　重做\nCtrl + S　保存\nPage Up / Down　PDF 上一组、下一组")
                        TextButton({draft=draft.handed(false).copy(primary=PenAction.ERASE,secondary=PenAction.ERASE,tertiary=PenAction.MENU,tail=PenAction.ERASE,hoverMenu=false)}) { Text("恢复默认操作") }
                    }
                }
            }
        }
    },confirmButton={TextButton({save()}) { Text("保存设置") }},
        dismissButton={TextButton(close) { Text("取消") }})
}
