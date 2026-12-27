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

@Composable internal fun PaperDialog(s:Session,paper:Paper,close:()->Unit) {
    val saved by s.style.collectAsStateWithLifecycle(null)
    val initial=saved ?: BoardStyle(s.doc.id)
    var hex by remember(initial) { mutableStateOf(if(initial.tint==0) "" else "%06X".format(initial.tint and 0xffffff)) }
    var step by remember(initial) { mutableIntStateOf(initial.spacing) }
    var alpha by remember(initial) { mutableIntStateOf(initial.opacity) }
    val valid=hex.isEmpty() || hex.matches(Regex("[0-9A-Fa-f]{6}"))
    val draft=BoardStyle(s.doc.id,if(valid && hex.isNotEmpty()) hex.toInt(16) or -0x1000000 else 0,step,alpha)
    AlertDialog(close,title={Text("自定义背景")},text={
        Column(Modifier.verticalScroll(rememberScrollState())) {
            Canvas(Modifier.fillMaxWidth().height(112.dp)) {
                drawPaper(drawContext.canvas.nativeCanvas,paper,Bounds(0.0,0.0,0.0,0.0),
                    BoardSize(size.width.toInt(),size.height.toInt(),density.toDouble()),draft)
            }
            OutlinedTextField(hex,{hex=it.removePrefix("#").take(6)},singleLine=true,isError=!valid,
                label={Text("色值 RRGGBB · 留空随纸张")})
            Text("网格间距  "+(if(step==0) "默认" else step.toString()))
            Slider((if(step!=0) step else if(paper==Paper.LINES) 32 else 24).toFloat(),{step=it.roundToInt()},valueRange=8f..128f)
            Text("网格不透明度  $alpha%")
            Slider(alpha.toFloat(),{alpha=it.roundToInt()},valueRange=0f..100f)
            TextButton({hex="";step=0;alpha=100}) { Text("恢复默认") }
        }
    },confirmButton={TextButton({s.save(draft);close()},enabled=valid){Text("应用")}},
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
