package cn.mojing.ui

import androidx.activity.compose.BackHandler
import androidx.compose.foundation.*
import androidx.compose.foundation.gestures.detectDragGestures
import androidx.compose.foundation.layout.*
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.*
import androidx.compose.ui.geometry.*
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.layout.*
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.semantics.*
import androidx.compose.ui.unit.*
import cn.mojing.Workspace
import cn.mojing.data.*
import kotlin.math.roundToInt

@Composable internal fun QuickTools(vm:Workspace,kit:ToolKit,enabled:Boolean,undo:Boolean,redo:Boolean,
    anchor:Offset?,open:(Offset?)->Unit,settings:()->Unit,history:(Boolean)->Unit) {
    if(!kit.floating && anchor==null) return
    BoxWithConstraints(Modifier.fillMaxSize()) {
        val kind=WindowKind.of(maxWidth.value,maxHeight.value)
        val expanded=maxWidth>=196.dp
        val width=constraints.maxWidth
        val height=constraints.maxHeight
        val edge=with(LocalDensity.current) { 24.dp.toPx() }
        val saved=kit.dock(kind)
        var position by remember(kind,saved) { mutableStateOf(saved) }
        var size by remember { mutableStateOf(IntSize.Zero) }
        val dx=(width-size.width).coerceAtLeast(0).toFloat()
        val dy=(height-size.height).coerceAtLeast(0).toFloat()
        val start=Offset(dx*position.x,dy*position.y)
        if(anchor==null) {
            Surface(Modifier.offset { IntOffset(start.x.roundToInt(),start.y.roundToInt()) }
                .onSizeChanged { size=it },shape=shape,shadowElevation=4.dp) {
                Row(verticalAlignment=Alignment.CenterVertically) {
                    Box(Modifier.size(42.dp).semantics { contentDescription="拖动悬浮栏" }
                        .pointerInput(kind,dx,dy,saved) {
                            detectDragGestures(onDragEnd={
                                val result=position.snap(dx,dy,edge)
                                position=result
                                vm.tools { it.copy(positions=it.positions+(kind to result)) }
                            },onDragCancel={position=saved}) { change,delta->
                                change.consume()
                                position=Dock(position.x+delta.x/dx.coerceAtLeast(1f),
                                    position.y+delta.y/dy.coerceAtLeast(1f)).bounded()
                            }
                        },contentAlignment=Alignment.Center) { Mark(Glyph.MENU,colors.onSurfaceVariant) }
                    Tool(Glyph.MORE,"展开悬浮快捷盘") { open(start+Offset(size.width/2f,size.height/2f)) }
                    if(expanded) {
                        Tool(Glyph.UNDO,"悬浮撤销",enabled=undo) { history(true) }
                        Tool(Glyph.ERASER,"切换橡皮和笔",enabled=enabled) { vm.switchTool(erase=!vm.brush.value.erase) }
                    }
                }
            }
        } else {
            BackHandler { open(null) }
            Box(Modifier.fillMaxSize().clickable { open(null) }.semantics { contentDescription="关闭快捷盘" })
            var panel by remember { mutableStateOf(IntSize.Zero) }
            val center=if(anchor.isSpecified) anchor else Offset(if(kit.left) 0f else width.toFloat(),0f)
            Surface(Modifier.offset {
                IntOffset((center.x-panel.width/2).roundToInt().coerceIn(0,(width-panel.width).coerceAtLeast(0)),
                    (center.y-panel.height/2).roundToInt().coerceIn(0,(height-panel.height).coerceAtLeast(0)))
            }.onSizeChanged { panel=it },shape=shape,shadowElevation=6.dp) {
                Column(Modifier.widthIn(max=224.dp).verticalScroll(rememberScrollState()).padding(6.dp)) {
                    Row(Modifier.horizontalScroll(rememberScrollState())) {
                        Tool(Glyph.UNDO,"快捷撤销",enabled=undo) { history(true);open(null) }
                        Tool(Glyph.REDO,"快捷重做",enabled=redo) { history(false);open(null) }
                        Tool(Glyph.SETTINGS,"设置常用笔") { open(null);settings() }
                        Tool(Glyph.CLOSE,"收起快捷盘") { open(null) }
                    }
                    Row(Modifier.horizontalScroll(rememberScrollState())) {
                        Tool(Glyph.PEN,"切换到笔",enabled=enabled) { vm.switchTool();open(null) }
                        Tool(Glyph.ERASER,"切换到橡皮",enabled=enabled) { vm.switchTool(erase=true);open(null) }
                        Tool(Glyph.HAND,"切换到移动") { vm.switchTool(hand=true);open(null) }
                        Tool(Glyph.LASSO,"切换到套索",enabled=enabled) { vm.switchTool(lasso=true);open(null) }
                    }
                    if(enabled) for(p in kit.pens.filter { it.starred }) PenChip(p) { vm.choose(p);open(null) }
                }
            }
        }
    }
}
