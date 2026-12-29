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
import androidx.compose.ui.platform.LocalClipboardManager
import androidx.compose.ui.platform.LocalConfiguration
import androidx.compose.ui.text.AnnotatedString
import cn.mojing.core.Pen
import cn.mojing.editor.EraserTrace
import kotlin.math.roundToInt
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
        vm.tools { it.copy(pens=result.pens,order=result.order,hidden=result.hidden,floating=result.floating) }
        close()
    }
    AlertDialog(onDismissRequest=close,title={
        Row(Modifier.horizontalScroll(rememberScrollState()),horizontalArrangement=Arrangement.spacedBy(6.dp)) {
            listOf("常用笔","工具栏").forEachIndexed { i,label->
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
                }
            }
        }
    },confirmButton={TextButton({save()}) { Text("保存设置") }},
        dismissButton={TextButton(close) { Text("取消") }})
}

@Composable private fun TogglePreference(title:String,enabled:Boolean,change:(Boolean)->Unit) {
    Row(Modifier.fillMaxWidth(),verticalAlignment=Alignment.CenterVertically) {
        Text(title,Modifier.weight(1f))
        Switch(enabled,change,Modifier.semantics { contentDescription=title })
    }
}

@Composable internal fun InputPanel(vm:Workspace,o:Options,close:()->Unit) {
    var draft by remember { mutableStateOf(o.tools) }
    var gestures by remember { mutableStateOf(o.gestures) }
    var finger by remember { mutableStateOf(o.finger) }
    var recognize by remember { mutableStateOf(o.recognize) }
    var trace by remember { mutableStateOf(EraserTrace.enabled) }
    var feedback by remember { mutableStateOf("") }
    val clipboard=LocalClipboardManager.current
    fun save() {
        vm.tools { current ->
            current.handed(draft.left).copy(primary=draft.primary,secondary=draft.secondary,
                tertiary=draft.tertiary,tail=draft.tail,palm=draft.palm,hoverMenu=draft.hoverMenu)
        }
        vm.finger(finger);vm.gestures(gestures);vm.recognize(recognize)
        EraserTrace.enabled=trace
        close()
    }
    AlertDialog(onDismissRequest=close,title={Text("输入与手势")},text={
        Column(Modifier.fillMaxWidth().verticalScroll(rememberScrollState())) {
            TogglePreference("允许单指书写",finger) { finger=it }
            TogglePreference("手掌防误触",draft.palm) { draft=draft.copy(palm=it) }
            Text("用笔后短暂忽略手指触碰。双指可移动或缩放页面。",style=MaterialTheme.typography.bodySmall)
            TogglePreference("双指轻点撤销，三指轻点重做",gestures) { gestures=it }
            TogglePreference("画完停笔识别图形",recognize) { recognize=it }
            TogglePreference("左手布局",draft.left) { draft=draft.handed(it) }
            HorizontalDivider(Modifier.padding(vertical=8.dp))
            TogglePreference("悬停唤出快捷盘",draft.hoverMenu) { draft=draft.copy(hoverMenu=it) }
            if(draft.hoverMenu) Text("将笔尖悬在画布上方，停稳约 0.8 秒。出现圆环后继续停留即可打开，落笔或移开取消。")
            Mapping("第一侧键",draft.primary) { draft=draft.copy(primary=it) }
            Mapping("第二侧键",draft.secondary) { draft=draft.copy(secondary=it) }
            Mapping("第三侧键",draft.tertiary) { draft=draft.copy(tertiary=it) }
            Mapping("笔尾",draft.tail) { draft=draft.copy(tail=it) }
            Text("临时橡皮需按住再落笔。部分设备需按住再点画布，系统保留的手势可能无法传给墨境。",style=MaterialTheme.typography.bodySmall)
            HorizontalDivider(Modifier.padding(vertical=12.dp))
            Text("键盘快捷键",style=MaterialTheme.typography.titleMedium)
            Text("Ctrl + 1 / 2 / 3 / 4　钢笔、圆珠笔、铅笔、荧光笔\nCtrl + E / H / L　橡皮、移动、套索\nCtrl + Z　撤销\nCtrl + Shift + Z 或 Ctrl + Y　重做\nCtrl + S　保存\nPage Up / Down　PDF 上一组、下一组")
            TextButton({
                draft=draft.handed(false).copy(primary=PenAction.ERASE,secondary=PenAction.ERASE,
                    tertiary=PenAction.MENU,tail=PenAction.ERASE,hoverMenu=false,palm=true)
                finger=false;gestures=true;recognize=false;trace=false
            }) { Text("恢复默认操作") }
            HorizontalDivider()
            TogglePreference("本地橡皮诊断",trace) { trace=it }
            Text("保存后仅在本次运行中记录工具、输入和命中情况。关闭后清空，记录不含笔记内容。",style=MaterialTheme.typography.bodySmall)
            if(trace && EraserTrace.enabled) {
                Row(Modifier.horizontalScroll(rememberScrollState())) {
                    TextButton({
                        val text=EraserTrace.report()
                        feedback=if(text.isBlank()) "尚无记录，请先试用橡皮。" else {
                            clipboard.setText(AnnotatedString(text))
                            "已复制诊断记录"
                        }
                    }) { Text("复制诊断记录") }
                    TextButton({ EraserTrace.clear();feedback="已清空记录" }) { Text("立即清空记录") }
                }
                if(feedback.isNotEmpty()) Text(feedback)
            }
        }
    },confirmButton={TextButton(::save) { Text("保存设置") }},
        dismissButton={TextButton(close) { Text("取消") }})
}

private val Brush.colorWithOpacity get()=(argb and 0xffffff) or ((opacity*255).roundToInt() shl 24)
private fun Brush.withColor(color:Int)=copy(argb=color or 0xff000000.toInt(),
    opacity=((color ushr 24)/255f).coerceIn(.12f,1f))

@Composable private fun PickInk(brush:Brush,smooth:Float,close:()->Unit,accept:(Brush)->Unit) {
    ColorDialog("选择颜色",brush.colorWithOpacity,close,alpha=true,
        preview={ PenPreview(brush.withColor(it),smooth) },minAlpha=.12f,marker=brush.pen==Pen.MARKER) {
        accept(brush.withColor(it))
    }
}

private fun Workspace.updatePen(brush:Brush,smooth:Float) {
    if(brush.shape!=null || brush.ruler) {
        this.brush.value=brush
    } else choose(FavoritePen.capture(brush.pen.title,brush,smooth))
}

@Composable internal fun PenColorDialog(vm:Workspace,o:Options,brush:Brush,close:()->Unit) {
    PickInk(brush,brush.smoothing ?: o.smooth,close) { vm.updatePen(it,o.smooth) }
}

@Composable private fun WidthSlider(brush:Brush,change:(Brush)->Unit) {
    Text("粗细  %.1f".format(brush.tip().width))
    Slider(brush.width,{ change(brush.copy(width=it)) },valueRange=.5f..12f,
        modifier=Modifier.semantics { contentDescription="粗细" })
}

@Composable internal fun PenWidthDialog(vm:Workspace,o:Options,brush:Brush,close:()->Unit) {
    var draft by remember { mutableStateOf(brush) }
    AlertDialog(onDismissRequest=close,title={Text("调整粗细")},text={
        Column(Modifier.verticalScroll(rememberScrollState())) {
            PenPreview(draft,draft.smoothing ?: o.smooth)
            WidthSlider(draft) { draft=it }
        }
    },confirmButton={TextButton({ vm.updatePen(draft,o.smooth);close() }) { Text("应用") }},
        dismissButton={TextButton(close) { Text("取消") }})
}

@Composable internal fun PenPanel(vm:Workspace,o:Options,brush:Brush,close:()->Unit) {
    var draft by remember { mutableStateOf(brush) }
    var picker by remember { mutableStateOf(false) }
    var star by remember { mutableStateOf(false) }
    val pen=draft.pen
    var name by remember { mutableStateOf(pen.title) }
    val duplicate=o.tools.pens.any { it.name==name.trim() }
    val smooth=draft.smoothing ?: o.smooth
    fun save() {
        val profile=FavoritePen.capture(if(star) name else pen.title,draft,smooth,star)
        if(star) vm.tools { kit -> kit.copy(pens=kit.pens+profile) }
        vm.choose(profile)
        close()
    }
    val pin=LocalConfiguration.current.screenHeightDp>=560
    AlertDialog(onDismissRequest=close,title={Text("调笔 · "+pen.title)},text={
        Column(Modifier.fillMaxWidth()) {
            if(pin) PenPreview(draft,smooth,compare=true)
            Column(Modifier.fillMaxWidth().verticalScroll(rememberScrollState())) {
                if(!pin) PenPreview(draft,smooth,compare=true)
                Spacer(Modifier.height(8.dp))
                Text(pen.usage,style=MaterialTheme.typography.bodyMedium)
                TextButton({picker=true}) {
                    Box(Modifier.size(24.dp).background(Color(draft.argb),CircleShape).border(1.dp,colors.outline,CircleShape))
                    Spacer(Modifier.width(8.dp));Text("选择颜色")
                }
                WidthSlider(draft) { draft=it }
                val strength=when(pen) {
                    Pen.MARKER -> "荧光笔浓度"
                    Pen.PENCIL -> "铅笔浓度"
                    else -> "不透明度"
                }
                Text("$strength  ${(100*draft.opacity).roundToInt()}%")
                Slider(draft.opacity,{ draft=draft.copy(opacity=it) },valueRange=.12f..1f,
                    modifier=Modifier.semantics { contentDescription=strength })
                if(pen==Pen.FOUNTAIN || pen==Pen.PENCIL) {
                    Text("压感强度  ${(draft.pressure*100).roundToInt()}%")
                    Slider(draft.pressure,{ draft=draft.copy(pressure=it) },valueRange=0f..2f,
                        modifier=Modifier.semantics { contentDescription="压感强度" })
                }
                if(pen==Pen.FOUNTAIN) {
                    Text("起收笔锋  ${draft.taper}%")
                    Slider(draft.taper.toFloat(),{ draft=draft.copy(taper=it.roundToInt()) },valueRange=0f..100f,
                        modifier=Modifier.semantics { contentDescription="起收笔锋" })
                }
                if(pen==Pen.MARKER) {
                    TogglePreference("直线高亮",draft.straight) { draft=draft.copy(straight=it) }
                    Text("荧光笔会自动透出下方文字。可在橡皮设置中只擦荧光笔。",style=MaterialTheme.typography.bodySmall)
                }
                if(pen!=Pen.MARKER || !draft.straight) {
                    Text("平滑度  ${(smooth*100).roundToInt()}%")
                    Slider(smooth,{ draft=draft.copy(smoothing=it) },valueRange=0f.. .82f,
                        modifier=Modifier.semantics { contentDescription="平滑度" })
                }
                TogglePreference("收藏这支笔",star) { star=it }
                if(star) OutlinedTextField(name,{name=it.take(24)},singleLine=true,
                    label={Text("收藏名称")},isError=duplicate,modifier=Modifier.fillMaxWidth(),
                    supportingText={if(duplicate) Text("已有同名画笔，请换一个名称。")})
                TextButton({ draft=Brush.default(pen).copy(smoothing=.32f) }) { Text("恢复"+pen.title+"默认设置") }
            }
        }
    },confirmButton={TextButton(::save,enabled=!star || (name.isNotBlank() && !duplicate)) { Text("应用") }},
        dismissButton={TextButton(close) { Text("取消") }})
    if(picker) PickInk(draft,smooth,{ picker=false }) { draft=it }
}
