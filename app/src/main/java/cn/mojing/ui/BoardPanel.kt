package cn.mojing.ui

import androidx.compose.foundation.*
import androidx.compose.foundation.gestures.*
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.*
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.*
import androidx.compose.ui.geometry.*
import androidx.compose.ui.graphics.*
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.unit.dp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import cn.mojing.Workspace
import cn.mojing.core.Box as Bounds
import cn.mojing.core.Camera
import cn.mojing.core.Pose
import cn.mojing.data.*
import cn.mojing.editor.*
import kotlin.math.*

@Composable internal fun PaperSample(paper:Paper,style:BoardStyle,modifier:Modifier) {
    Canvas(modifier) {
        val c=drawContext.canvas.nativeCanvas
        c.save()
        c.clipRect(0f,0f,size.width,size.height)
        drawPaper(c,paper,Bounds(0.0,0.0,0.0,0.0),
            BoardSize(size.width.toInt(),size.height.toInt(),density.toDouble()),style)
        c.restore()
    }
}

@Composable internal fun PaperDialog(vm:Workspace,s:Session,paper:Paper,side:String,close:()->Unit) {
    val saved by s.style.collectAsStateWithLifecycle(null)
    val initial=saved ?: BoardStyle(s.doc.id)
    var draft by remember(initial) { mutableStateOf(initial) }
    var kind by remember(s,paper) { mutableStateOf(paper) }
    val presets=listOf("纯白" to 0xffffff,"暖白" to 0xfffbf2,"米黄" to 0xf9f2dc,
        "浅灰" to 0xf2f3f5,"护眼绿" to 0xe0f0e3,"深色" to 0x202833)
    val tint=draft.tint.takeUnless { it==0 } ?: if(kind==Paper.CREAM) 0xfff9f2dc.toInt() else 0xfffdfdfc.toInt()
    AlertDialog(close,title={Text("纸张与背景")},text={
        Column(Modifier.verticalScroll(rememberScrollState())) {
            Text(side+s.doc.name,style=MaterialTheme.typography.titleSmall)
            Text(if(s.doc.template!=null) "应用到本笔记的模板页，保留原首页快照。" else "只更改当前画布的背景。")
            PaperSample(kind,draft,Modifier.fillMaxWidth().height(112.dp).border(1.dp,colors.outlineVariant))
            Row(Modifier.horizontalScroll(rememberScrollState()),horizontalArrangement=Arrangement.spacedBy(5.dp)) {
                listOf("空白","点阵","方格","横线","护眼").forEachIndexed { i,name ->
                    FilterChip(kind.ordinal==i,{
                        kind=Paper.entries[i]
                        if(kind==Paper.CREAM) draft=draft.copy(tint=0)
                    },{Text(name)})
                }
            }
            Row(Modifier.horizontalScroll(rememberScrollState())) {
                for((name,rgb) in presets) {
                    val color=rgb or -0x1000000
                    ColorSwatch(name,color,tint==color) {draft=draft.copy(tint=color)}
                }
            }
            ColorPicker("自定义纸色",tint) { draft=draft.copy(tint=it) }
            if(kind!=Paper.CREAM && kind!=Paper.PLAIN) {
                val step=draft.spacing.takeUnless { it==0 } ?: if(kind==Paper.LINES) 32 else 24
                Text("间距  $step")
                Slider(step.toFloat(),{draft=draft.copy(spacing=it.roundToInt())},valueRange=8f..128f)
                ColorPicker("线条与点阵颜色",draft.gridColor.takeUnless { it==0 }
                    ?: if(kind==Paper.DOTS) 0xffcad3df.toInt() else 0xffdce4ed.toInt()) {draft=draft.copy(gridColor=it)}
                Text("线条不透明度  ${draft.opacity}%")
                Slider(draft.opacity.toFloat(),{draft=draft.copy(opacity=it.roundToInt())},valueRange=0f..100f)
            }
            TextButton({draft=BoardStyle(s.doc.id);kind=if(s.doc.kind==Kind.BOARD) Paper.DOTS else Paper.LINES}) {Text("恢复默认")}
        }
    },confirmButton={TextButton({vm.paper(s,kind,draft);close()}) {Text("应用")}},
        dismissButton={TextButton(close){Text("取消")}})
}

@Composable internal fun RegionDialog(vm:Workspace,s:Session,view:SheetView?,close:()->Unit) {
    val list by s.regions.collectAsStateWithLifecycle(emptyList())
    var editing by remember { mutableStateOf<NamedArea?>(null) }
    val selected=vm.selection.collectAsStateWithLifecycle().value
    val target=editing ?: selected?.region
    val box=selected?.area ?: target?.area
    var name by remember(target) { mutableStateOf(target?.name ?: "") }
    fun select(a:NamedArea?,export:Boolean=false) {
        vm.selection.value=Workspace.Selection(s.doc.id,if(export) a?.area else null,if(export) null else a)
        close()
    }
    AlertDialog(close,title={Text(if(box==null) "命名区域" else "保存区域")},text={
        if(box!=null) OutlinedTextField(name,{name=it.take(120)},label={Text("区域名称")},singleLine=true)
        else LazyColumn {
            if(list.isEmpty()) item { Text("框选画布上的矩形，保存后可定位或导出。") }
            items(list,key={it.id}) { a->
                Text(a.name,style=MaterialTheme.typography.titleMedium)
                Row(Modifier.horizontalScroll(rememberScrollState())) {
                    TextButton({view?.locate(a.area);close()}) { Text("定位") }
                    TextButton({select(a,true)}) { Text("导出") }
                    TextButton({editing=a}) { Text("改名") }
                    TextButton({select(a)}) { Text("重画边界") }
                    TextButton({s.remove(a)}) { Text("删除区域") }
                }
            }
        }
    },confirmButton={
        if(box==null) TextButton({select(null)}) { Text("框选新区域") }
        else TextButton({
            s.save(NamedArea(s.doc.id,name.trim(),box,target?.id ?: uid()))
            vm.selection.value=null
            close()
        },enabled=name.isNotBlank() && box.l<box.r && box.t<box.b &&
            listOf(box.l,box.t,box.r,box.b).all { it in -1e10..1e10 }) { Text("保存") }
    },dismissButton={TextButton(close){ Text("关闭") }})
}

@Composable internal fun BoxScope.BoardMap(s:Session,view:SheetView?) {
    val mini by s.mini.collectAsStateWithLifecycle()
    val wide by s.wide.collectAsStateWithLifecycle()
    if(!mini && !wide) return
    val bins by s.overview.collectAsStateWithLifecycle(emptyList())
    val areas by s.regions.collectAsStateWithLifecycle(emptyList())
    val marks by s.bookmarks.collectAsStateWithLifecycle(emptyList())
    val viewport by s.viewport.collectAsStateWithLifecycle()
    val frame=viewport ?: return
    val content=remember(bins,areas,marks,wide) {
        val boxes=if(wide) bins else bins+areas.map { it.area }+marks.map { with(it.pose) { Bounds(x,y,x,y) } }
        boxes.reduceOrNull(Bounds::union)
    }
    val world=if(wide && content!=null) content else content?.union(frame) ?: frame
    fun camera(w:Int,h:Int)=Camera(w,h,1.0,Pose((world.l+world.r)/2,(world.t+world.b)/2,
        .88*min(w/max(1.0,world.r-world.l),h/max(1.0,world.b-world.t))))
    val projection by rememberUpdatedState(::camera)
    val current by rememberUpdatedState(frame)
    val layout=if(wide) Modifier.fillMaxSize() else Modifier.align(Alignment.TopEnd).padding(8.dp).size(164.dp,116.dp)
    Canvas(layout.background(Color(0xfff7fafc)).border(1.dp,Color(0xff859bad)).pointerInput(view,wide) {
        awaitEachGesture {
            val down=awaitFirstDown()
            down.consume()
            val c=projection(size.width,size.height)
            val start=c.world(down.position.x,down.position.y)
            val before=current
            val inside=start.x in before.l..before.r && start.y in before.t..before.b
            var moved=false
            val end=drag(down.id) {
                it.consume()
                moved=true
                val p=c.world(it.position.x,it.position.y)
                if(inside) view?.panBoard((before.l+before.r)/2+p.x-start.x,(before.t+before.b)/2+p.y-start.y)
                else view?.panBoard(p.x,p.y)
            }
            if(end && !moved) view?.panBoard(start.x,start.y)
            if(wide && end) s.wide.value=false
        }
    }) {
        val c=camera(size.width.toInt(),size.height.toInt())
        fun rect(a:Bounds,color:Color,min:Float,line:Boolean) {
            val w=max(min,c.sx(a.r)-c.sx(a.l))
            val h=max(min,c.sy(a.b)-c.sy(a.t))
            val p=Offset(c.sx((a.l+a.r)/2)-w/2,c.sy((a.t+a.b)/2)-h/2)
            drawRect(color,p,Size(w,h),style=if(line) Stroke(1.5.dp.toPx()) else androidx.compose.ui.graphics.drawscope.Fill)
        }
        bins.forEach { rect(it,Color(0xaa344963),2.dp.toPx(),false) }
        areas.forEach { rect(it.area,Color(0xff218573),4.dp.toPx(),true) }
        marks.forEach { drawCircle(Color(0xffd4831e),3.dp.toPx(),Offset(c.sx(it.pose.x),c.sy(it.pose.y))) }
        rect(frame,Color(0xff386dee),7.dp.toPx(),true)
    }
    if(wide) TextButton({s.wide.value=false},Modifier.align(Alignment.TopStart)) { Text("退出全览") }
}
