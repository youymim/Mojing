package cn.mojing.ui

import androidx.compose.foundation.*
import androidx.compose.foundation.gestures.*
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.*
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.*
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.draw.clipToBounds
import androidx.compose.ui.graphics.*
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.unit.dp
import androidx.compose.ui.window.*
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import cn.mojing.Workspace
import cn.mojing.core.Box as Bounds
import cn.mojing.core.Camera
import cn.mojing.core.Pose
import cn.mojing.data.*
import cn.mojing.editor.Session
import kotlinx.coroutines.*
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.flow.collectLatest
import kotlin.math.*

@Composable private fun GraphFrame(vm:Workspace,title:String,close:()->Unit,body:@Composable ColumnScope.()->Unit) {
    val changes=vm.graphHistory
    val available by changes.available.collectAsStateWithLifecycle()
    val error by changes.error.collectAsStateWithLifecycle()
    val busy by changes.busy.collectAsStateWithLifecycle()
    Dialog(close,properties=DialogProperties(usePlatformDefaultWidth=false)) {
        Surface(Modifier.fillMaxWidth(.96f).widthIn(max=860.dp).fillMaxHeight(.94f),shape=MaterialTheme.shapes.large) {
            Column(Modifier.padding(horizontal=16.dp,vertical=8.dp)) {
                Row(verticalAlignment=Alignment.CenterVertically) {
                    Text(title,Modifier.weight(1f),style=MaterialTheme.typography.titleMedium)
                    TextButton({changes.step(true)},enabled=available.first && !busy) { Text("撤销") }
                    TextButton({changes.step(false)},enabled=available.second && !busy) { Text("重做") }
                    TextButton(close) { Text("关闭") }
                }
                error?.let { Text(it,color=MaterialTheme.colorScheme.error) }
                HorizontalDivider()
                body()
            }
        }
    }
}

@Composable internal fun NetworkPanel(vm:Workspace,s:Session,viewport:Bounds,close:()->Unit) {
    val db=vm.graph
    val docs by vm.documents.collectAsStateWithLifecycle()
    var source by remember { mutableStateOf<LinkTarget?>(null) }
    var target by remember { mutableStateOf<LinkTarget?>(null) }
    var doc by remember { mutableStateOf(s.doc) }
    var offset by remember { mutableIntStateOf(0) }
    var list by remember { mutableStateOf(true) }
    var filterMode by remember { mutableStateOf(false) }
    var editing by remember { mutableStateOf<Reference?>(null) }
    var repair by remember { mutableStateOf<Reference?>(null) }
    var startSide by remember { mutableStateOf(false) }
    var chart by remember { mutableStateOf(false) }
    var page by remember { mutableIntStateOf(0) }
    var menu by remember { mutableStateOf(false) }
    var query by remember { mutableStateOf("") }
    val names=remember(docs) { docs.filterNot { it.trash }.associate { it.id to it.name } }
    var window by remember { mutableStateOf(GraphWindow(emptyList(),emptyMap(),0)) }
    var searching by remember { mutableStateOf(true) }
    LaunchedEffect(source,list,page,query,names) {
        if(!list) return@LaunchedEffect
        val ref=source?.ref
        db.referenceCount(ref?.doc.orEmpty(),ref?.key.orEmpty(),ref?.type ?: ObjectType.INK)
            .collectLatest { count->
                searching=true
                if(query.isNotEmpty()) delay(180)
                val found=db.graphWindow(ref,page,query,names,count)
                if(found.rows.isEmpty() && page>0) page=((found.count-1)/48).coerceAtLeast(0)
                else { window=found;searching=false }
            }
    }
    val resolved=window.targets
    fun describe(ref:Ref)=resolved.describe(ref,names)
    fun choose(item:LinkTarget) {
        if(source==null) source=item else if(source?.ref!=item.ref) target=item
    }
    fun reset() { repair=null;page=0;source=null;target=null;editing=null;list=true;query="" }
    GraphFrame(vm,"对象互链",close) {
        val a=source
        val b=target
        val old=editing
        when {
            old!=null || (a!=null && b!=null)->{
                val first=old?.start ?: requireNotNull(a).ref
                val last=old?.end ?: requireNotNull(b).ref
                val same=first.doc==last.doc && (a?.page ?: resolved[first]?.page)==(b?.page ?: resolved[last]?.page)
                var label by remember { mutableStateOf(old?.label.orEmpty()) }
                val free=first.type==ObjectType.POINT || last.type==ObjectType.POINT
                var wire by remember { mutableStateOf(old?.wire ?: if(free && same) Wire.LINE else Wire.NONE) }
                var lineColor by remember { mutableIntStateOf(old?.lineColor ?: 0) }
                var dx by remember { mutableStateOf((old?.dx ?: 0.0).toString()) }
                var dy by remember { mutableStateOf((old?.dy ?: 0.0).toString()) }
                val bend=wire==Wire.CURVE || wire==Wire.ARROW
                val x=if(bend) dx.toDoubleOrNull() else 0.0
                val y=if(bend) dy.toDoubleOrNull() else 0.0
                val duplicate by remember(first,last,old) {
                    db.duplicateReference(first.doc,first.key,first.type,last.doc,last.key,last.type,old?.id.orEmpty())
                }.collectAsStateWithLifecycle(false)
                Column(Modifier.verticalScroll(rememberScrollState())) {
                    Text((a?.label ?: describe(first))+" → "+(b?.label ?: describe(last)))
                    OutlinedTextField(label,{label=it.take(120)},label={Text("关系说明")},singleLine=true)
                    if(same) Row(Modifier.horizontalScroll(rememberScrollState())) {
                        Wire.entries.filterNot { free && it==Wire.NONE }.forEach { w->FilterChip(wire==w,{
                            wire=w
                            if(w==Wire.CURVE && x==0.0 && y==0.0) dy="-80"
                        },{Text(w.label)}) }
                    } else Text("跨文档或跨页只保存引用")
                    if(wire!=Wire.NONE) ColorPicker("连接线颜色",lineColor.takeUnless { it==0 } ?: 0xff335c90.toInt()) {lineColor=it}
                    if(bend) Column {
                        Text("向左或向右弯曲")
                        Slider((x ?: 0.0).toFloat().coerceIn(-300f,300f),{dx=it.toInt().toString()},valueRange=-300f..300f)
                        Text("向上或向下弯曲")
                        Slider((y ?: 0.0).toFloat().coerceIn(-300f,300f),{dy=it.toInt().toString()},valueRange=-300f..300f)
                        var precise by remember { mutableStateOf(false) }
                        TextButton({precise=!precise}) { Text("精确调整") }
                        if(precise) Row {
                        OutlinedTextField(dx,{dx=it},Modifier.weight(1f),label={Text("水平偏移")},singleLine=true)
                        OutlinedTextField(dy,{dy=it},Modifier.weight(1f),label={Text("垂直偏移")},singleLine=true)
                        }
                    }
                    if(duplicate) Text("已存在同向引用",color=MaterialTheme.colorScheme.error)
                    Row {
                        TextButton(::reset) { Text("取消") }
                        Button({
                            vm.graphHistory.edge(old,Reference(first,last,label,wire,x!!,y!!,old?.id ?: uid(),lineColor))
                            reset()
                        },enabled=!duplicate && x!=null && y!=null && x in -1e10..1e10 && y in -1e10..1e10) { Text("保存引用") }
                    }
                }
            }
            list->{
                Row(Modifier.horizontalScroll(rememberScrollState())) {
                    Button({list=false;filterMode=false;source=null;doc=s.doc;offset=0;query=""}) { Text("新建引用") }
                    TextButton({chart=!chart}) {Text(if(chart) "引用列表" else "全库图谱")}
                    if(a!=null) TextButton(::reset) { Text("查看全部") }
                    TextButton({list=false;source=null;doc=s.doc;offset=0;query="";menu=false;filterMode=true}) { Text("按对象查找") }
                }
                if(a!=null) Text("引用与反向引用 · "+a.label)
                OutlinedTextField(query,{query=it;page=0},label={Text("搜索说明、文档或对象")},singleLine=true)
                Row(Modifier.horizontalScroll(rememberScrollState())) {
                    TextButton({page--},enabled=!searching && page>0) {Text("上批")}
                    Text(if(searching) "正在查找…" else "第 "+(page+1)+" 批 · 共 "+window.count+" 条")
                    TextButton({page++},enabled=!searching && (page+1)*48<window.count) {Text("下批")}
                }
                val matches=if(searching) emptyList() else window.rows
                if(chart) KnowledgeMap(matches,resolved) {source=it;page=0;query=""}
                LazyColumn {
                    if(!searching && matches.isEmpty()) item { Text("暂无引用。可连接笔迹、摘录、区域和知识点。",Modifier.padding(12.dp)) }
                    items(matches,key={it.id}) { edge->
                        Text((if(a?.ref==edge.end) "反向引用 · " else "")+edge.label.ifBlank { edge.wire.label },
                            color=MaterialTheme.colorScheme.primary)
                        for(ref in listOf(edge.start,edge.end)) {
                            Text((if(ref==edge.start) "从  " else "到  ")+describe(ref),Modifier.fillMaxWidth().clickable(
                                enabled=resolved[ref]?.shown==true) {
                                vm.follow(ref,if(ref==edge.start) edge.end else edge.start);close()
                            }.padding(vertical=9.dp))
                        }
                        Row {
                            if(resolved[edge.start]==null || resolved[edge.end]==null)
                                TextButton({
                                    repair=edge;startSide=resolved[edge.start]==null
                                    list=false;offset=0;filterMode=false;doc=s.doc;source=null
                                }) {Text("修复断链")}
                            TextButton({editing=edge}) { Text("编辑") }
                            TextButton({vm.graphHistory.edge(edge,null)}) { Text("解除") }
                        }
                        HorizontalDivider()
                    }
                }
            }
            else->{
                val candidates by produceState(emptyList<LinkTarget>(),doc,offset) {
                    value=emptyList()
                    value=withContext(Dispatchers.IO) {
                        val plan=if(doc.kind==Kind.PDF) db.plan(doc) else null
                        val rows=db.candidates(doc.id,offset).map { it.target(doc.id,plan) }+
                            db.studyTargets(doc.id,offset).map { it.target(plan) }
                        if(offset!=0) rows else db.regions(doc.id).first().map { it.target() }+
                            Mind(db.topics(doc.id).first()).visible.map { it.target() }+rows
                    }
                }
                Text(if(repair!=null) "选择新的引用端点" else if(filterMode) "查找对象" else if(a==null) "选择起点" else "从 ${a.label} 连接到…")
                Row(Modifier.horizontalScroll(rememberScrollState())) {
                    TextButton({menu=true}) { Text("切换文档 · "+doc.name) }
                    DropdownMenu(menu,{menu=false}) {
                        docs.filterNot { it.trash }.forEach { d->
                            DropdownMenuItem({Text(d.name+" · "+d.displayKind)},onClick={doc=d;offset=0;menu=false})
                        }
                    }
                    TextButton({offset-=50},enabled=offset>0) { Text("上一批") }
                    TextButton({offset+=50},enabled=candidates.groupingBy { it.ref.type }.eachCount().any { it.value==50 }) { Text("下一批") }
                    TextButton(::reset) { Text("取消") }
                }
                LazyColumn {
                    if(!filterMode && repair==null && s.pdf==null && doc.id==s.doc.id) item {
                        Text("在下方视口中轻点，放置自由端点")
                        Canvas(Modifier.fillMaxWidth().height(106.dp).background(Color(0xffe9eef6)).pointerInput(a) {
                            detectTapGestures { p->
                                val x=(viewport.l+p.x/size.width*(viewport.r-viewport.l)).coerceIn(-1e10,1e10)
                                val y=(viewport.t+p.y/size.height*(viewport.b-viewport.t)).coerceIn(-1e10,1e10)
                                choose(LinkTarget(Ref(doc.id,uid(),ObjectType.POINT,x,y),"自由端点",0,Bounds(x,y,x,y)))
                            }
                        }) {
                            drawLine(Color.Gray,Offset(0f,center.y),Offset(size.width,center.y))
                            drawLine(Color.Gray,Offset(center.x,0f),Offset(center.x,size.height))
                        }
                    }
                    items(candidates) { item->
                        Row(verticalAlignment=Alignment.CenterVertically) {
                            TextButton({
                                val broken=repair
                                if(broken!=null) {
                                    if(item.ref!=broken.start && item.ref!=broken.end) {
                                        vm.graphHistory.edge(broken,if(startSide) broken.copy(start=item.ref,wire=Wire.NONE)
                                            else broken.copy(end=item.ref,wire=Wire.NONE))
                                        reset()
                                    }
                                } else if(filterMode) { source=item;list=true;page=0 } else choose(item)
                            },Modifier.weight(1f),enabled=item.shown && item.ref!=a?.ref) {
                                Text(item.label+if(item.shown) "" else "（隐藏）")
                            }
                            TextButton({vm.follow(item.ref);close()},enabled=item.shown) { Text("定位") }
                        }
                    }
                }
            }
        }
    }
}

@Composable internal fun MindPanel(vm:Workspace,s:Session,viewport:Bounds,close:()->Unit) {
    val loaded by s.topics.collectAsStateWithLifecycle(null)
    val nodes=loaded ?: return
    val tree=remember(nodes) { Mind(nodes) }
    var key by remember { mutableStateOf<String?>(null) }
    val selected=tree.visible.find { it.id==key } ?: tree.visible.firstOrNull()
    var name by remember(selected?.id,selected?.title) { mutableStateOf(selected?.title.orEmpty()) }
    val area=remember(tree) { tree.visible.map { it.box }.reduceOrNull(Bounds::union)?.expand(32.0) ?: viewport }
    val doc=s.doc.id
    fun save(items:List<Topic>)=vm.graphHistory.tree(doc,nodes,items)
    fun change(t:Topic)=save(nodes.map { if(it.id==t.id) t else it })
    fun add(parent:String?) {
        val label=name.trim().takeUnless { it.isEmpty() || it==selected?.title } ?: if(parent==null) "中心主题" else "新分支"
        val row=nodes.filter { it.parent==parent }.maxOfOrNull { it.y }?.plus(84)
        val anchor=nodes.find { it.id==parent }
        val x=anchor?.x?.plus(230) ?: (viewport.l+viewport.r)/2
        val y=row ?: anchor?.y ?: (viewport.t+viewport.b)/2
        val t=Topic(doc,label,x.coerceIn(-1e10,1e10),y.coerceIn(-1e10,1e10),parent)
        save(nodes.map { if(it.id==parent) it.copy(folded=false) else it }+t)
        key=t.id
    }
    GraphFrame(vm,"思维导图",close) {
        Row(Modifier.horizontalScroll(rememberScrollState()),verticalAlignment=Alignment.CenterVertically) {
            OutlinedTextField(name,{name=it.take(120)},Modifier.width(190.dp),singleLine=true,label={Text("知识点名称")})
            if(selected==null) Button({add(null)}) { Text("添加中心") }
            else {
                TextButton({change(selected.copy(title=name.trim()))},enabled=name.isNotBlank()) { Text("改名") }
                Button({add(selected.id)}) { Text("子节点") }
                TextButton({add(selected.parent)}) { Text("同级节点") }
                TextButton({change(selected.copy(folded=!selected.folded))}) { Text(if(selected.folded) "展开" else "折叠") }
                TextButton({change(selected.copy(parent=null))},enabled=selected.parent!=null) { Text("移为中心") }
                TextButton({save(tree.remove(selected))}) { Text("删除节点") }
            }
        }
        Row(Modifier.horizontalScroll(rememberScrollState()),verticalAlignment=Alignment.CenterVertically) {
            TextButton({save(tree.layout())},enabled=selected!=null) { Text("自动布局") }
            TextButton({vm.selection.value=Workspace.Selection(doc,area);close()},enabled=selected!=null) { Text("导出所在区域") }
            Text("拖动自由布局，拖到另一节点上重挂")
        }
        if(selected==null) Text("先添加一个中心，再展开你的想法。",Modifier.padding(12.dp))
        else {
            var drag by remember(nodes) { mutableStateOf<Topic?>(null) }
            fun camera(w:Int,h:Int)=Camera(w,h,1.0,Pose((area.l+area.r)/2,(area.t+area.b)/2,
                min(2.5,min(w/(area.r-area.l),h/(area.b-area.t)))))
            fun hit(x:Double,y:Double,except:String?=null)=tree.visible.lastOrNull {
                it.id!=except && x in it.box.l..it.box.r && y in it.box.t..it.box.b
            }
            Canvas(Modifier.fillMaxWidth().weight(1f).background(Color(0xfff3f6fa)).pointerInput(tree) {
                awaitEachGesture {
                    val down=awaitFirstDown()
                    val c=camera(size.width,size.height)
                    val p=c.world(down.position.x,down.position.y)
                    val t=hit(p.x,p.y) ?: return@awaitEachGesture
                    key=t.id
                    down.consume()
                    val end=drag(down.id) { event->
                        event.consume()
                        val q=c.world(event.position.x,event.position.y)
                        drag=t.copy(x=(t.x+q.x-p.x).coerceIn(-1e10,1e10),y=(t.y+q.y-p.y).coerceIn(-1e10,1e10))
                    }
                    val moved=drag
                    drag=null
                    if(end && moved!=null) {
                        val parent=hit(moved.x,moved.y,t.id)
                        if(parent==null) change(moved)
                        else {
                            val y=nodes.filter { it.parent==parent.id }.maxOfOrNull { it.y }?.plus(84) ?: parent.y
                            save(nodes.map { when(it.id) {
                                parent.id->parent.copy(folded=false)
                                t.id->t.copy(x=(parent.x+230).coerceAtMost(1e10),y=y.coerceAtMost(1e10),parent=parent.id)
                                else->it
                            } })
                        }
                    }
                }
            }) {
                val c=camera(size.width.toInt(),size.height.toInt())
                val moving=drag
                val scene=if(moving==null) tree else Mind(nodes.map { if(it.id==moving.id) moving else it })
                scene.diagram().draw(drawContext.canvas.nativeCanvas,0,c.area(),c.scale)
                val b=(moving ?: selected).box.expand(3.0)
                drawRect(Color(0xffd49029),Offset(c.sx(b.l),c.sy(b.t)),
                    androidx.compose.ui.geometry.Size(c.sx(b.r)-c.sx(b.l),c.sy(b.b)-c.sy(b.t)),
                    style=androidx.compose.ui.graphics.drawscope.Stroke(2.dp.toPx()))
            }
        }
    }
}

@Composable private fun KnowledgeMap(edges:List<Reference>,resolved:Map<Ref,LinkTarget>,expand:(LinkTarget)->Unit) {
    val nodes=edges.flatMap { listOf(it.start,it.end) }.distinct().mapNotNull { resolved[it] }.filter { it.shown }
    val coords=remember(nodes) {
        nodes.mapIndexed { i,t->
            val theta=2.4*i
            val r=41f*sqrt(i.toFloat())
            t.ref to Offset(r*cos(theta).toFloat(),r*sin(theta).toFloat())
        }.toMap()
    }
    var zoom by remember { mutableFloatStateOf(1f) }
    var pan by remember { mutableStateOf(Offset.Zero) }
    val label=remember { android.graphics.Paint(android.graphics.Paint.ANTI_ALIAS_FLAG).apply {
        color=0xff18394a.toInt();textSize=12f
    } }
    Text("双指缩放或平移，点节点展开相邻引用。下方点对象跳转。")
    Canvas(Modifier.fillMaxWidth().height(200.dp).background(Color(0xffeaf5f5))
        .pointerInput(nodes) {detectTransformGestures { _,p,z,_->pan+=p;zoom=(zoom*z).coerceIn(.3f,6f) }}
        .pointerInput(nodes) { detectTapGestures { p->
            val center=Offset(size.width*.5f,size.height*.5f)
            nodes.minByOrNull { (coords.getValue(it.ref)*zoom+center+pan-p).getDistance() }
                ?.takeIf { (coords.getValue(it.ref)*zoom+center+pan-p).getDistance()<48f }
                ?.let { pan=Offset.Zero;expand(it) }
        } }.clipToBounds()) {
        fun locate(r:Ref)=coords[r]?.let { it*zoom+center+pan }
        for(edge in edges) {
            val a=locate(edge.start) ?: continue
            val b=locate(edge.end) ?: continue
            drawLine(Color(0xff7c96a2),a,b,2f)
        }
        for(t in nodes) {
            val p=locate(t.ref) ?: continue
            drawCircle(Color(0xff087e77),9f,p)
            drawContext.canvas.nativeCanvas.drawText(t.label.take(6),p.x+10,p.y,label)
        }
    }
}
