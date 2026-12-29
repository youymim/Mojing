package cn.mojing.ui

import androidx.compose.foundation.*
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.*
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.semantics.*
import androidx.compose.ui.unit.dp
import cn.mojing.Workspace
import cn.mojing.core.Pen
import cn.mojing.data.*
import cn.mojing.editor.Brush

@OptIn(ExperimentalFoundationApi::class)
@Composable internal fun WritingBar(vm:Workspace,kit:ToolKit,b:Brush,wide:Boolean,compact:Boolean,
    undo:Boolean,redo:Boolean,history:(Boolean)->Unit,editPen:()->Unit,eraser:()->Unit,
    color:()->Unit,width:()->Unit,insert:()->Unit,shapes:()->Unit,outline:()->Unit) {
    var pens by remember { mutableStateOf(false) }
    fun activate(p:Pen,long:Boolean=false) {
        val same=b.pen==p && !b.erase && !b.hand && !b.lasso && b.shape==null
        vm.switchTool(p)
        if(same || long) editPen()
        pens=false
    }
    val plain=!b.hand && !b.erase && !b.lasso && b.shape==null
    for(group in kit.order) if(group !in kit.hidden) key(group) {
        when(group) {
            ToolGroup.HISTORY -> {
                Tool(Glyph.UNDO,"撤销",enabled=undo){history(true)}
                Tool(Glyph.REDO,"重做",enabled=redo){history(false)}
            }
            ToolGroup.MOVE -> {
                Tool(Glyph.HAND,"移动",b.hand){vm.switchTool(hand=true)}
                Tool(Glyph.LASSO,"套索",b.lasso){vm.switchTool(lasso=!b.lasso)}
            }
            ToolGroup.PENS -> {
                val current=b.pen
                for(p in if(wide) Pen.entries else listOf(current)) {
                    val active=plain && p==current
                    val label=p.title
                    Row(Modifier.heightIn(min=48.dp).widthIn(min=48.dp).clip(shape)
                        .background(if(active) colors.primaryContainer else Color.Transparent)
                        .semantics { selected=active }
                        .combinedClickable(role=Role.Button,onLongClickLabel="调整$label",
                            onLongClick={activate(p,true)},onClick={activate(p)})
                        .padding(horizontal=10.dp),verticalAlignment=Alignment.CenterVertically,
                        horizontalArrangement=Arrangement.Center) {
                        if(!wide) Mark(Glyph.PEN,if(active) colors.onPrimaryContainer else colors.onSurface,18.dp)
                        Text(label,Modifier.padding(start=if(wide) 0.dp else 5.dp),
                            style=MaterialTheme.typography.labelLarge,color=if(active) colors.onPrimaryContainer else colors.onSurface)
                    }
                }
                if(!wide) Box {
                    Tool(Glyph.DOWN,"选择画笔"){pens=true}
                    DropdownMenu(pens,{pens=false}) {
                        Pen.entries.forEach { p ->
                            DropdownMenuItem(text={ Column {
                                Text((if(plain && current==p) "✓ " else "")+p.title)
                                Text(p.usage,style=MaterialTheme.typography.bodySmall,color=colors.onSurfaceVariant)
                            } },onClick={activate(p)})
                        }
                    }
                }
            }
            ToolGroup.ERASER -> {
                val label=if(b.rubber.markersOnly) "只擦荧光笔" else b.rubber.mode.label+"擦除"
                Tool(Glyph.ERASER,label,b.erase) {
                    vm.switchTool(erase=true)
                    if(b.erase) eraser()
                }
            }
            ToolGroup.COLORS -> Box(Modifier.size(48.dp).clip(shape).clickable(onClick=color)
                .semantics { contentDescription="画笔颜色" },contentAlignment=Alignment.Center) {
                Box(Modifier.size(25.dp).border(1.dp,colors.outline,CircleShape)
                    .padding(3.dp).background(Color(b.argb),CircleShape))
            }
            ToolGroup.WIDTH -> Box(Modifier.size(48.dp).clip(shape).clickable(onClick=width)
                .semantics { contentDescription="笔画粗细" }, contentAlignment=Alignment.Center) {
                Box(Modifier.width(25.dp).height(b.width.coerceIn(1f,14f).dp).background(colors.onSurface,CircleShape))
            }
            ToolGroup.FAVORITES -> kit.pens.filter { it.starred }.forEach { p -> PenChip(p) {vm.choose(p)} }
            ToolGroup.INSERT -> if(!compact) Tool(Glyph.PLUS,"插入",click=insert)
            ToolGroup.SHAPES -> if(!compact) {
                TextButton(shapes) { Text(b.shape?.let { "✓ "+it.label } ?: if(b.ruler) "图形 · 尺" else "图形") }
                if(b.shape!=null) TextButton(outline) { Text("应用描边") }
                if(b.shape!=null || b.ruler)
                    TextButton({vm.brush.value=b.copy(snap=!b.snap)}) { Text(if(b.snap) "✓ 吸附" else "吸附关") }
            }
        }
    }
}

@OptIn(ExperimentalFoundationApi::class)
@Composable internal fun MoreButton(menu:()->Unit,quick:()->Unit) {
    Box(Modifier.size(48.dp).clip(shape).semantics { contentDescription="更多操作" }
        .combinedClickable(role=Role.Button,onLongClickLabel="快捷工具盘",onLongClick=quick,onClick=menu),
        contentAlignment=Alignment.Center) { Mark(Glyph.MORE) }
}
