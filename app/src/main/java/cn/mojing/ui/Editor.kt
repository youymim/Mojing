package cn.mojing.ui

import androidx.activity.compose.BackHandler
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.*
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.ui.*
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.layout.onGloballyPositioned
import androidx.compose.ui.layout.positionInWindow
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.semantics.*
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.*
import androidx.compose.ui.viewinterop.AndroidView
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import cn.mojing.Workspace
import kotlinx.coroutines.launch
import cn.mojing.core.CardKind
import cn.mojing.core.Stroke
import cn.mojing.core.ShapeKind
import cn.mojing.core.Pen
import cn.mojing.core.Reading
import cn.mojing.data.*
import cn.mojing.editor.*
import kotlin.math.roundToInt

private val pens=listOf("钢笔","圆珠笔","铅笔","荧光笔")
internal val swatches=listOf(0xff213451,0xff3568ad,0xffb44343,0xff25816a,0xffefba27,0xff805ca3).map{it.toInt()}

@Composable fun Editor(vm:Workspace,s:Session,o:Options) {
    val board by vm.secondary.collectAsStateWithLifecycle()
    val side=board
    val activeId by vm.activeId.collectAsStateWithLifecycle()
    val primaryState by s.state.collectAsStateWithLifecycle()
    val secondaryState=if(side!=null) side.state.collectAsStateWithLifecycle().value else SaveState()
    val brush by vm.brush.collectAsStateWithLifecycle()
    val docs by vm.documents.collectAsStateWithLifecycle()
    val paperDoc=side?.doc ?: s.doc
    val paper=docs.firstOrNull { it.id==paperDoc.id }?.paper ?: paperDoc.paper
    var display by rememberSaveable(s.doc.id,side?.doc?.id) { mutableIntStateOf(0) }
    var swap by rememberSaveable { mutableStateOf(false) }
    val selection by vm.selection.collectAsStateWithLifecycle()
    val exporting=selection!=null
    val png=rememberLauncherForActivityResult(ActivityResultContracts.CreateDocument("image/png")) {
        vm.exportBoard(it,BoardFormat.PNG)
    }
    val pdf=rememberLauncherForActivityResult(ActivityResultContracts.CreateDocument("application/pdf")) {
        vm.exportBoard(it,BoardFormat.PDF)
    }
    var selecting by remember(s,side) { mutableStateOf(false) }
    var choose by remember { mutableStateOf(false) }
    var excerpts by remember { mutableStateOf(false) }
    var panels by remember { mutableStateOf(false) }
    val active=if (side!=null && (display==2 || (display==0 && activeId==side.doc.id))) side else s
    val hiddenPdf by vm.hiddenPdf.collectAsStateWithLifecycle()
    val stack by active.layers.collectAsStateWithLifecycle()
    val layer=stack.single { it.active }
    var bookmarks by rememberSaveable(active.doc.id) { mutableStateOf(false) }
    var managing by remember(active) { mutableStateOf(false) }
    val canEdit=active.access==null && active.doc.id!=hiddenPdf && layer.editable
    val listening by vm.voice.state.collectAsStateWithLifecycle()
    DisposableEffect(s.doc.id) { onDispose { vm.voice.stop() } }
    val state=if(active===s) primaryState else secondaryState
    val hasError=primaryState.error!=null || secondaryState.error!=null
    var firstView by remember { mutableStateOf<SheetView?>(null) }
    var otherView by remember { mutableStateOf<SheetView?>(null) }
    val view=if (active===s) firstView else otherView
    val study=view?.study
    val learning=study!=null && study.mode!=StudyMode.OFF
    val canUndo=!state.busy && if(learning) study?.canUndo==true else canEdit && state.undo
    val canRedo=!state.busy && if(learning) study?.canRedo==true else canEdit && state.redo
    LaunchedEffect(firstView) { firstView?.study?.observe() }
    LaunchedEffect(otherView) { otherView?.study?.observe() }
    var indexDialog by remember(active) { mutableStateOf(false) }
    if(indexDialog) IndexDialog(vm,active) {indexDialog=false}
    var studyPanel by remember(active) { mutableStateOf(false) }
    var confirmLeave by remember { mutableStateOf(false) }
    fun leaveEditor() {
        if(listOfNotNull(firstView,otherView).any { it.study.drafts.isNotEmpty() || it.study.mode==StudyMode.SKETCH })
            confirmLeave=true else vm.leave()
    }
    if(confirmLeave) AlertDialog(onDismissRequest={confirmLeave=false},title={Text("离开前处理草稿")},
        text={Text("保留后可在下次打开时继续。丢弃会移除当前两栏的全部草稿，不影响正式笔迹。")},
        confirmButton={TextButton({confirmLeave=false;vm.leave()}) { Text("保留并离开") }},
        dismissButton={TextButton({
            confirmLeave=false
            for(v in listOfNotNull(firstView,otherView)) v.study.change(v.study.drafts,emptyList())
            vm.leave()
        },enabled=!primaryState.busy && !secondaryState.busy) { Text("丢弃并离开") }})
    if(study!=null) {
        study.editing?.let { q->
            if(q.kind==FORMULA) FormulaEditor(vm,q) {study.editing=null}
            else QuestionEditor(vm,q,true,{study.editing=null})
        }
        if(studyPanel) StudyDialog(vm,active,requireNotNull(view),{studyPanel=false})
    }
    var network by remember(active) { mutableStateOf(false) }
    var mind by remember(active) { mutableStateOf(false) }
    val route by vm.route.collectAsStateWithLifecycle()
    if(network || mind) {
        val viewport=remember(view) { runCatching { view?.insertionBox() }.getOrNull() }
        if(viewport!=null) {
            if(network) NetworkPanel(vm,active,viewport) { network=false }
            if(mind) MindPanel(vm,active,viewport) { mind=false }
        } else LaunchedEffect(view) {
            network=false;mind=false
            vm.message.value="请先移到可见页面"
        }
    }
    var firstZoom by remember { mutableFloatStateOf(1f) }
    var otherZoom by remember { mutableFloatStateOf(1f) }
    val zoom=if(active===s) firstZoom else otherZoom
    var toolPanel by remember { mutableStateOf(false) }
    var quick by remember(exporting,selecting) { mutableStateOf<Offset?>(null) }
    var origin by remember { mutableStateOf(Offset.Zero) }
    LaunchedEffect(vm,exporting,selecting) {
        if(!exporting && !selecting) vm.palette.collect { (x,y)->quick=Offset(x,y)-origin }
    }
    var focus by rememberSaveable { mutableStateOf(false) }
    var reader by rememberSaveable(s.doc.id) { mutableStateOf(false) }
    val page by s.currentPage.collectAsStateWithLifecycle()
    val mode by s.mode.collectAsStateWithLifecycle()
    var outline by remember(s) { mutableStateOf(false) }
    var annotations by remember(s) { mutableStateOf(false) }
    var matches by remember(s) { mutableStateOf(emptyList<TextMatch>()) }
    var match by remember(s) { mutableIntStateOf(0) }
    fun visit(index:Int) {
        match=index
        val hit=matches[index].hit
        val b=hit.quads.first().bounds
        vm.activeId.value=s.doc.id
        firstView?.textSelection?.clear()
        s.seek(hit.page,cn.mojing.core.Pose((b.l+b.r)/2,(b.t+b.b)/2,maxOf(1.6,s.pose?.zoom ?: 1.0)))
    }
    LaunchedEffect(firstView,matches,match) { firstView?.textSelection?.hit=matches.getOrNull(match)?.hit }
    var reading by remember(s) { mutableStateOf(false) }
    var rail by rememberSaveable(s.doc.id) { mutableStateOf(false) }
    var pageManager by remember(s) { mutableStateOf(false) }
    var pageMarks by remember(s) { mutableStateOf(false) }
    var jump by remember { mutableStateOf(false) }
    var insertMenu by remember { mutableStateOf(false) }
    var adding by remember(active) { mutableStateOf<CardKind?>(null) }
    var listObjects by remember(active) { mutableStateOf(false) }
    fun add(kind:CardKind,text:String="",font:Int=20,color:Int=brush.argb,uri:android.net.Uri?=null) {
        val area=runCatching { requireNotNull(view).insertionBox() }.getOrElse {
            vm.message.value="请先移到可见页面";return
        }
        selecting=false
        vm.addCard(active,area,kind,text,font,color,uri)
    }
    val photo=rememberLauncherForActivityResult(ActivityResultContracts.OpenDocument()) {
        if(it!=null) add(CardKind.IMAGE,uri=it)
    }
    var shapeDialog by remember { mutableStateOf(false) }
    var eraserDialog by remember { mutableStateOf(false) }
    var dialog by remember { mutableStateOf(false) }
    var papers by remember { mutableStateOf(false) }
    var custom by remember { mutableStateOf(false) }
    var regions by remember { mutableStateOf(false) }
    val scope=rememberCoroutineScope()
    if(custom) PaperDialog(side ?: s,paper) { custom=false }
    if(regions) RegionDialog(vm,side ?: s,if(side==null) firstView else otherView) { regions=false }
    fun show(n:Int) {
        display=n
        selecting=false
        panels=false
        vm.activeId.value=if(n==2 && side!=null) side.doc.id else s.doc.id
    }
    BackHandler { when {
        exporting -> vm.selection.value=null
        selecting -> selecting=false
        rail -> rail=false
        brush.lasso -> vm.brush.value=brush.copy(lasso=false)
        focus -> focus=false
        display!=0 -> show(0)
        study!=null && study.mode!=StudyMode.OFF -> study.select(StudyMode.OFF)
        else -> leaveEditor()
    } }
    Column(Modifier.fillMaxSize().background(colors.surface)) {
        if (exporting) {
            val area=selection?.area
            val size=area?.let { BoardSize.forArea(it) }
            val filename=paperDoc.name.take(80).replace('/', '_')+"-选区"
            Row(Modifier.fillMaxWidth().height(52.dp).padding(horizontal=8.dp),
                verticalAlignment=Alignment.CenterVertically) {
                TextButton({vm.selection.value=null}) { Text("取消") }
                Text("框选导出",Modifier.weight(1f),fontWeight=FontWeight.SemiBold,maxLines=1)
                TextButton({vm.selection.value=selection?.copy(area=null)},enabled=area!=null) { Text("重选") }
                TextButton({png.launch("$filename.png")},enabled=area!=null) { Text("存为 PNG") }
                TextButton({pdf.launch("$filename.pdf")},enabled=area!=null) { Text("存为 PDF") }
            }
            HorizontalDivider()
            Row(Modifier.fillMaxWidth().height(54.dp).padding(horizontal=16.dp).horizontalScroll(rememberScrollState()),
                verticalAlignment=Alignment.CenterVertically) {
                TextButton({regions=true},enabled=area!=null) {
                    Text(if(selection?.region==null) "命名区域" else "保存边界")
                }
                Text(if(size==null) "用笔或手指在画布上拖出矩形" else
                    "PNG  ${size.width} × ${size.height} 像素    ·    单页 PDF    ·    再次拖动可重选",
                    color=colors.primary,fontSize=14.sp)
            }
            HorizontalDivider()
        } else if (!focus) {
            Row(Modifier.fillMaxWidth().heightIn(min=52.dp).padding(horizontal=6.dp),verticalAlignment=Alignment.CenterVertically) {
                Tool(Glyph.BACK,"返回资料库"){leaveEditor()}
                if(o.tools.left) {
                    Tool(Glyph.STAR,"常用笔与工具设置"){toolPanel=true}
                    Tool(Glyph.MORE,"快捷工具盘"){quick=Offset.Unspecified}
                }
                BoxWithConstraints(Modifier.weight(1f)) {
                    val titleWidth=(maxWidth-360.dp).coerceAtLeast(72.dp)
                    val compact=maxWidth<540.dp
                    Row(Modifier.fillMaxWidth().horizontalScroll(rememberScrollState()),verticalAlignment=Alignment.CenterVertically) {
                        if(!compact) Text(active.doc.name,Modifier.width(titleWidth).padding(start=6.dp),fontSize=16.sp,
                            fontWeight=FontWeight.SemiBold,maxLines=1,overflow=TextOverflow.Ellipsis)
                        Text(when { hasError->"出错"; primaryState.pending+secondaryState.pending>0->"保存中";primaryState.loading || secondaryState.loading->"加载中";else->"已保存" },
                            Modifier.padding(horizontal=6.dp),color=if(!hasError) colors.onSurfaceVariant else colors.error,
                            fontSize=12.sp)
                        if(study!=null && active.access==null) {
                            TextButton({indexDialog=true},enabled=!state.busy) { Text("离线识别") }
                            TextButton({studyPanel=true;selecting=false}) { Text(study.mode.label) }
                            if(study.mode!=StudyMode.OFF) TextButton({study.select(StudyMode.OFF)}) { Text("退出学习") }
                        }
                        if (s.access==null && side!=null && display==0) TextButton({
                            if (brush.lasso) vm.brush.value=brush.copy(lasso=false)
                            selecting=!selecting
                            vm.activeId.value=s.doc.id
                        },contentPadding=PaddingValues(horizontal=6.dp)) { Text(if(selecting) "取消框选" else "框选摘录") }
                        Box {
                            TextButton({panels=true},contentPadding=PaddingValues(horizontal=6.dp)) {
                                Text(if(side==null) "联动" else "分栏")
                                Mark(Glyph.DOWN,size=16.dp)
                            }
                            DropdownMenu(panels,{panels=false}) {
                                Entry(if(side==null) "打开双栏联动" else "更换关联文档"){panels=false;choose=true}
                                Entry("查看关联摘录"){panels=false;excerpts=true}
                                if (side!=null) {
                                    HorizontalDivider()
                                    if(display!=0) Entry("恢复双栏"){show(0)}
                                    else Entry("交换位置"){swap=!swap;panels=false}
                                    if(display!=1) Entry("仅显示 PDF"){show(1)}
                                    if(display!=2) Entry("仅显示画布"){show(2)}
                                    Entry("结束分栏，保留当前文档"){show(0);vm.standalone(active.doc)}
                                }
                                if (side!=null || s.pdf==null) Entry("纸张背景"){panels=false;papers=true}
                            }
                        }
                        if (s.pdf==null || side!=null) Box {
                            if(side==null) Tool(Glyph.GRID,"纸张背景"){papers=true}
                            DropdownMenu(papers,{papers=false}) {
                                Entry("自定义背景") { papers=false;custom=true }
                                listOf("空白","点阵","方格","横线","护眼纸").forEachIndexed { i,title ->
                                    Entry((if(i==paper.ordinal) "✓  " else "")+title) { vm.paper(Paper.entries[i]); papers=false }
                                }
                            }
                        }
                        Tool(Glyph.SETTINGS,"笔触设置"){dialog=true}
                        Tool(Glyph.FOCUS,"专注模式"){focus=true}
                    }
                }
                if(!o.tools.left) {
                    Tool(Glyph.MORE,"快捷工具盘"){quick=Offset.Unspecified}
                    Tool(Glyph.STAR,"常用笔与工具设置"){toolPanel=true}
                }
            }
            HorizontalDivider()
            if(brush.lasso || o.tools.order.any { it !in o.tools.hidden && (it!=ToolGroup.FAVORITES || o.tools.pens.any { p->p.starred }) })
            Row(Modifier.fillMaxWidth().horizontalScroll(rememberScrollState()).heightIn(min=54.dp).padding(horizontal=6.dp),
                verticalAlignment=Alignment.CenterVertically) {
                for(group in o.tools.order) {
                    if(group in o.tools.hidden || (brush.lasso && group!=ToolGroup.MOVE && group!=ToolGroup.HISTORY)) continue
                    key(group) {
                        when(group) {
                            ToolGroup.HISTORY -> {
                                Tool(Glyph.UNDO,"撤销",enabled=canUndo){active.history(true)}
                                Tool(Glyph.REDO,"重做",enabled=canRedo){active.history(false)}
                            }
                            ToolGroup.MOVE -> {
                                Tool(Glyph.HAND,"移动",brush.hand){ vm.brush.value=brush.copy(shape=null,hand=true,erase=false,lasso=false) }
                                Tool(Glyph.LASSO,"套索",brush.lasso,enabled=canEdit || brush.lasso) {
                                    selecting=false
                                    vm.brush.value=brush.copy(shape=null,lasso=!brush.lasso,hand=false,erase=false)
                                }
                            }
                            ToolGroup.FAVORITES -> {
                                for(p in o.tools.pens.filter { it.starred }) PenChip(p) { vm.choose(p) }
                            }
                            ToolGroup.INSERT -> {
                                Box {
                                    TextButton({insertMenu=true},enabled=canEdit && !state.busy) { Text("＋ 插入") }
                                    DropdownMenu(insertMenu,{insertMenu=false}) {
                                        DropdownMenuItem({Text("本地图片")},{insertMenu=false;photo.launch(arrayOf("image/*"))})
                                        for(k in listOf(CardKind.TEXT,CardKind.NOTE)) {
                                            DropdownMenuItem({Text(k.label)},{insertMenu=false;adding=k})
                                        }
                                    }
                                }
                                if(active.pdf==null) TextButton({listObjects=true}) { Text("对象列表") }
                            }
                            ToolGroup.SHAPES -> {
                                TextButton({ shapeDialog=true }) {
                                    Text(brush.shape?.let { "✓ "+it.label } ?: if(brush.ruler) "图形 · 尺" else "图形")
                                }
                                if(brush.shape!=null) TextButton({view?.applyShapeStyle()},enabled=canEdit) { Text("应用描边") }
                                if(brush.shape!=null || brush.ruler) {
                                    TextButton({vm.brush.value=brush.copy(snap=!brush.snap)}) { Text(if(brush.snap) "✓ 吸附" else "吸附关") }
                                }
                            }
                            ToolGroup.PENS -> {
                                Pen.entries.forEach { pen ->
                                    val chosen=brush.shape==null && brush.pen==pen && !brush.erase && !brush.hand
                                    Surface(onClick={
                                        val ink=when {
                                            pen==Pen.MARKER && brush.pen!=pen->swatches[4]
                                            pen!=Pen.MARKER && brush.pen==Pen.MARKER->swatches[0]
                                            else->brush.argb
                                        }
                                        vm.brush.value=brush.copy(shape=null,pen=pen,hand=false,erase=false,argb=ink)
                                    },shape=shape,color=if(chosen) colors.primaryContainer else Color.Transparent) {
                                        Row(Modifier.padding(horizontal=10.dp,vertical=10.dp),verticalAlignment=Alignment.CenterVertically) {
                                            if (chosen) { Mark(Glyph.PEN,colors.onPrimaryContainer,17.dp); Spacer(Modifier.width(5.dp)) }
                                            Text(pens[pen.ordinal],fontSize=14.sp,color=if(chosen) colors.onPrimaryContainer else colors.onSurface)
                                        }
                                    }
                                }
                            }
                            ToolGroup.ERASER -> {
                                Tool(Glyph.ERASER,brush.rubber.mode.label+"擦除",brush.erase) {
                                    if(brush.erase) eraserDialog=true
                                    else vm.brush.value=brush.copy(shape=null,hand=false,erase=true)
                                }
                                if(brush.erase) TextButton({ eraserDialog=true }) { Text("橡皮设置") }
                            }
                            ToolGroup.COLORS -> {
                                swatches.forEachIndexed { i,argb ->
                                    Box(Modifier.size(38.dp).clip(CircleShape).semantics { contentDescription=
                                        listOf("墨黑","靛蓝","朱红","松绿","金黄","紫色")[i] }
                                        .clickable {vm.brush.value=brush.copy(argb=argb,erase=false,hand=false)},
                                        contentAlignment=Alignment.Center) {
                                        Box(Modifier.size(28.dp).border(if(argb==brush.argb) 2.dp else 0.dp,
                                            if(argb==brush.argb) colors.primary else Color.Transparent,CircleShape)
                                            .padding(5.dp).background(Color(argb),CircleShape))
                                    }
                                }
                            }
                            ToolGroup.WIDTH -> {
                                listOf(1.2f,2.4f,4.8f).forEach { w ->
                                    Box(Modifier.size(40.dp).clip(shape)
                                        .background(if(brush.width==w) colors.primaryContainer else Color.Transparent)
                                        .semantics { contentDescription="笔宽 $w" }
                                        .clickable {vm.brush.value=brush.copy(width=w,erase=false,hand=false)},
                                        contentAlignment=Alignment.Center) {
                                        Box(Modifier.size((w*2+2).dp).background(colors.onSurface,CircleShape))
                                    }
                                }
                                TextButton({dialog=true}) { Text("调笔") }
                            }
                        }
                    }
                }
                if (brush.lasso) {
                    val controller=view?.lasso
                    if(!canEdit) Text(if(active.pdf!=null) "请先恢复 PDF 批注" else "请切换到可写图层",color=colors.onSurfaceVariant)
                    else if(controller!=null) LassoBar(vm,controller,!state.busy)
                    TextButton({vm.brush.value=brush.copy(lasso=false)}) { Text("完成") }
                }
            }
            HorizontalDivider()
        }
        listening?.let { audio->
            Row(Modifier.fillMaxWidth().background(colors.errorContainer).horizontalScroll(rememberScrollState()),verticalAlignment=Alignment.CenterVertically) {
                Text((if(audio.paused) "已暂停" else if(audio.writing) "● 正在录音" else "正在播放")+" · "+audio.track.title.take(12)+" "+audio.ms/1000+" 秒",color=colors.onErrorContainer)
                TextButton({vm.voice.stop()}) { Text("停止") }
                if(audio.writing && !audio.paused) TextButton({vm.voice.stop(true)}) { Text("暂停") }
            }
        }
        if(s.pdf!=null && !focus && display!=2 && !exporting && !selecting) {
            firstView?.let { SelectionBar(s,it.textSelection,hiddenPdf!=s.doc.id && !hasError,side!=null && display==0) }
            if(matches.isNotEmpty()) Row(Modifier.fillMaxWidth().horizontalScroll(rememberScrollState()),
                verticalAlignment=Alignment.CenterVertically) {
                TextButton({visit((match+matches.size-1)%matches.size)}) { Text("上一处") }
                Text("${match+1} / ${matches.size}")
                TextButton({visit((match+1)%matches.size)}) { Text("下一处") }
                TextButton({matches=emptyList()}) { Text("结束查找") }
            }
        }
        for (editor in listOfNotNull(s,side)) editor.state.collectAsStateWithLifecycle().value.error?.let { message ->
            Row(Modifier.fillMaxWidth().background(colors.errorContainer).padding(horizontal=14.dp),
                verticalAlignment=Alignment.CenterVertically) {
                Text(editor.doc.name+" · "+message,Modifier.weight(1f),color=colors.onErrorContainer,fontSize=14.sp)
                TextButton({editor.tryAgain()}) {Text("重试")}
                RescueButton(vm)
                if (editor.state.value.pending==0) TextButton({vm.leave()}){Text("返回")}
            }
        }
        Box(Modifier.fillMaxWidth().weight(1f).onGloballyPositioned { origin=it.positionInWindow() }) {
            Deck(vm,s,side,o,brush,paper,display,swap,selecting,active.doc.id,
                rail=rail && !focus && !exporting && !selecting,closeRail={rail=false},
                onSelectDone={selecting=false;display=0},
                onView={item,v-> if(item===s) firstView=v else otherView=v },
                onZoom={item,value->if(item.pdf!=null || side==null) firstZoom=value else otherZoom=value})
            if(!exporting && !layer.editable) {
                Surface(onClick={managing=true},modifier=Modifier.align(Alignment.BottomCenter).padding(10.dp),
                    shape=shape,color=colors.primaryContainer) {
                    Text(if(!layer.shown) "当前层已隐藏 · 管理图层" else "当前层已锁定 · 管理图层",
                        Modifier.padding(horizontal=12.dp,vertical=8.dp),color=colors.onPrimaryContainer,fontSize=13.sp)
                }
            }
            if (!exporting && hiddenPdf==s.doc.id && display!=2) {
                Surface(onClick={vm.hiddenPdf.value=null},modifier=Modifier.align(Alignment.TopStart).padding(10.dp),
                    shape=shape,color=colors.primaryContainer) {
                    Text("PDF 只读 · 恢复批注",Modifier.padding(horizontal=12.dp,vertical=8.dp),
                        color=colors.onPrimaryContainer,fontSize=13.sp)
                }
            }
            if(!exporting && !selecting) QuickTools(vm,o.tools,canEdit,canUndo,
                canRedo,quick,{quick=it},{toolPanel=true}) {active.history(it)}
            if (focus && quick==null) Surface(Modifier.align(if(o.tools.left) Alignment.TopStart else Alignment.TopEnd).padding(10.dp),shape=shape,shadowElevation=2.dp) {
                Tool(Glyph.FOCUS,"退出专注",true){focus=false}
            }
        }
        if (exporting) {
            HorizontalDivider()
            Row(Modifier.fillMaxWidth().height(48.dp).padding(horizontal=16.dp).horizontalScroll(rememberScrollState()),
                verticalAlignment=Alignment.CenterVertically) {
                Text("包含纸张、可见图层和摘录图像，省略来源栏与链接",color=colors.onSurfaceVariant,fontSize=13.sp)
            }
        } else if (!focus) {
            HorizontalDivider()
            Row(Modifier.fillMaxWidth().height(48.dp).horizontalScroll(rememberScrollState()),
                verticalAlignment=Alignment.CenterVertically,horizontalArrangement=Arrangement.Center) {
                if (paperDoc.kind!=Kind.PDF && display!=1) {
                    TextButton({
                        if(!s.penDown && side?.penDown!=true) {
                            selecting=false
                            if(brush.lasso) vm.brush.value=brush.copy(lasso=false)
                            vm.activeId.value=paperDoc.id
                            vm.selection.value=Workspace.Selection(paperDoc.id)
                        }
                    }) { Text("框选导出") }
                    Separator()
                }
                if (s.pdf!=null && display!=2) {
                    if(s.access!=null) Text("加密 · 只读") else {
                        TextButton({
                            if(!s.penDown) vm.hiddenPdf.value=if (hiddenPdf==s.doc.id) null else s.doc.id
                        }) { Text(if (hiddenPdf==s.doc.id) "显示批注" else "隐藏批注") }
                        Tool(Glyph.SEARCH,"查找与复制 PDF 文字"){reader=true}
                        TextButton({outline=true}) { Text("目录") }
                        TextButton({annotations=true}) { Text("批注列表") }
                        TextButton({
                            selecting=false
                            vm.brush.value=brush.copy(shape=null,hand=true,erase=false,lasso=false)
                            vm.message.value="长按原页文字，拖动两端手柄选取"
                        }) { Text("选字") }
                    }
                    Tool(Glyph.LEFT,"上一页",enabled=s.plan.next(page,-1)>=0){vm.page(s.plan.next(page,-1))}
                    TextButton({jump=true}) { Text("${s.number(page)} / ${s.plan.order.size} 页") }
                    Tool(Glyph.RIGHT,"下一页",enabled=s.plan.next(page,1)>=0){vm.page(s.plan.next(page,1))}
                    Box {
                        TextButton({reading=true}) { Text(s.plan.spread.label+" · "+mode.label+" ▾") }
                        DropdownMenu(reading,{reading=false}) {
                            cn.mojing.core.Spread.entries.forEach { choice ->
                                Entry((if(choice==s.plan.spread) "✓ " else "")+choice.label) {
                                    reading=false
                                    vm.pages(s,s.plan.copy(spread=choice),page)
                                }
                            }
                            HorizontalDivider()
                            Reading.entries.forEach { m ->
                                Entry((if(mode==m) "✓ " else "")+m.label) {
                                    firstView?.reading(m)
                                    reading=false
                                }
                            }
                        }
                    }
                    if(s.access==null) TextButton({pageManager=true}) { Text("页面管理") }
                    TextButton({firstView?.fitWidth()}) { Text("适应宽度") }
                    if(s.access==null) TextButton({rail=!rail;selecting=false}) { Text(if(rail) "收起缩略图" else "缩略图") }
                    TextButton({pageMarks=true}) { Text("页面书签") }
                    Separator()
                }
                if(active.pdf==null) {
                    TextButton({bookmarks=true},enabled=view!=null && !active.penDown) { Text("位置书签") }
                    TextButton({managing=true}) {
                        Text("图层 · "+layer.name,Modifier.widthIn(max=150.dp),maxLines=1,overflow=TextOverflow.Ellipsis)
                        Mark(Glyph.UP,size=16.dp)
                    }
                    Separator()
                }
                Tool(Glyph.MINUS,"缩小"){view?.zoom(.8)}
                Text("${(zoom*100).roundToInt()}%",fontSize=13.sp)
                Tool(Glyph.PLUS,"放大"){view?.zoom(1.25)}
                TextButton({view?.reset()}) {Text(if(active.pdf!=null) "适应页面" else "回到原点")}
                Separator()
                if(active.pdf==null) {
                    val mini by active.mini.collectAsStateWithLifecycle()
                    TextButton({active.mini.value=!mini}) { Text(if(mini) "关闭地图" else "缩略地图") }
                    TextButton({scope.launch { view?.fitBoard(active.extent()) }}) { Text("全部内容") }
                    TextButton({regions=true}) { Text("命名区域") }
                }
                TextButton({network=true},enabled=view!=null && !state.busy) { Text("对象互链") }
                if(active.pdf==null) TextButton({mind=true},enabled=view!=null) { Text("思维导图") }
                route.lastOrNull()?.let { ref->
                    TextButton({vm.follow(ref,back=true)}) { Text("返回引用") }
                }
                TextButton({vm.finger(!o.finger)}){Text(if(o.finger) "手指书写 · 开" else "手指书写 · 关")}
            }
        }
    }
    if(pageManager) PageManager(vm,s) { pageManager=false }
    if(pageMarks && s.pdf!=null) PageMarks(s) { pageMarks=false }
    if(bookmarks && active.pdf==null && view!=null) {
        BookmarkPanel(active,view) { bookmarks=false }
    }
    if(managing && active.pdf==null) LayerPanel(active){managing=false}
    if(choose) PartnerDialog(vm,s.doc,side?.doc){choose=false;show(0)}
    if(excerpts) ExcerptsDialog(vm,s,side){excerpts=false;show(0)}
    if(listObjects) Annotations(active,true,{view?.locate(it)}) {listObjects=false}
    adding?.let { kind ->
        CardDialog(kind,null,brush.argb,{adding=null}) { text,size,color ->
            adding=null
            add(kind,text,size,color)
        }
    }
    if(shapeDialog) AlertDialog(onDismissRequest={shapeDialog=false},title={Text("图形与直尺")},text={
        Column(Modifier.verticalScroll(rememberScrollState())) {
            ShapeKind.entries.chunked(3).forEach { kinds ->
                Row(Modifier.fillMaxWidth(),horizontalArrangement=Arrangement.SpaceBetween) {
                    kinds.forEach { kind ->
                        FilterChip(brush.shape==kind,{
                            selecting=false
                            vm.brush.value=brush.copy(hand=false,erase=false,lasso=false,shape=kind,pen=Pen.BALL)
                            shapeDialog=false
                        },{Text(kind.label)})
                    }
                }
            }
            Text("拖画图形，轻点轮廓选中。拖蓝点移动或改尺寸，拖橙点旋转。调色和笔宽后点「应用描边」。",fontSize=13.sp)
            Row(verticalAlignment=Alignment.CenterVertically) {
                Text("停笔识别",Modifier.weight(1f))
                Switch(o.recognize,vm::recognize)
            }
            Text("用笔画完停留约半秒，预览后可拖动。松手确认，撤销恢复手写。",fontSize=13.sp)
            Row(verticalAlignment=Alignment.CenterVertically) {
                Text("显示直尺",Modifier.weight(1f))
                Switch(brush.ruler,{
                    selecting=false
                    vm.brush.value=brush.copy(ruler=it,hand=false,erase=false)
                })
            }
            Text("拖尺身移动，拖右侧圆点旋转，沿刻度边划线。吸附可对齐端点和每 15° 的方向。",fontSize=13.sp)
        }
    },confirmButton={TextButton({shapeDialog=false}) {Text("完成")}},
        dismissButton={TextButton({
            vm.brush.value=brush.copy(shape=null,ruler=false,hand=false,erase=false)
            shapeDialog=false
        }) {Text("返回手写")}})
    if(eraserDialog) EraserDialog(brush.rubber,{ eraserDialog=false }) {
        vm.brush.value=brush.copy(shape=null,rubber=it,erase=true,hand=false,lasso=false)
        eraserDialog=false
    }
    if(toolPanel) ToolPanel(vm,o,brush){toolPanel=false}
    if (dialog) Settings(vm,brush,o){dialog=false}
    if(outline) OutlinePanel(s) { outline=false }
    if(annotations) Annotations(s,hiddenPdf!=s.doc.id) { annotations=false }
    if(reader && s.pdf!=null) TextReader(s,{reader=false}) { rows,index->matches=rows;visit(index) }
    if (jump) {
        var text by remember { mutableStateOf("") }
        val n=text.toIntOrNull() ?: 0
        AlertDialog(onDismissRequest={jump=false},title={Text("跳转到页")},text={
            OutlinedTextField(text,{text=it.filter(Char::isDigit).take(8)},
                label={Text("1 至 ${s.plan.order.size}")},singleLine=true,keyboardOptions=KeyboardOptions(keyboardType=KeyboardType.Number))
        },confirmButton={TextButton({jump=false;vm.page(s.plan.order[n-1])},enabled=n in 1..s.plan.order.size){Text("跳转")}},
            dismissButton={TextButton({jump=false}){Text("取消")}})
    }
}
@Composable private fun LassoBar(vm:Workspace,controller:InkLasso,ready:Boolean) {
    val state by controller.state.collectAsStateWithLifecycle()
    val copied by vm.inkClipboard.collectAsStateWithLifecycle()
    val enabled=ready && !state.working
    var rectangle by remember(controller) { mutableStateOf(controller.rectangle) }
    var snap by remember(controller) { mutableStateOf(controller.snap) }
    var edit by remember(controller) { mutableStateOf<Stroke?>(null) }
    edit?.let { s ->
        CardDialog(requireNotNull(s.card).kind,s,s.tip.argb,{edit=null}) { value,size,color ->
            edit=null
            controller.editText(value,size,color)
        }
    }
    Separator()
    if(state.working) TextButton({controller.cancelWork()}) { Text("取消操作") }
    TextButton({ rectangle=!rectangle;controller.rectangle=rectangle;controller.clear() },enabled=enabled) {
        Text(if(rectangle) "框选 ▾" else "自由套索 ▾")
    }
    TextButton({snap=!snap;controller.snap=snap}) {Text(if(snap) "✓ 对齐吸附" else "吸附关")}
    Text(when {
        state.working -> "处理中…"
        state.count>0 -> "选中 ${state.count} 项"
        copied!=null -> "已复制 ${copied!!.strokes.size} 项"
        else -> "用笔圈选，拖动选区移动，拖右下角旋转缩放"
    },Modifier.padding(horizontal=6.dp),color=colors.onSurfaceVariant,fontSize=13.sp)
    if(state.count>0) TextButton({ controller.copy()?.let { vm.inkClipboard.value=it } },enabled=enabled) { Text("复制") }
    if(copied!=null) TextButton({ copied?.let(controller::paste) },enabled=enabled) { Text("粘贴") }
    if(state.count>0) {
        if(state.editableText!=null) TextButton({edit=state.editableText},enabled=enabled) { Text("编辑文字") }
        if(state.count>1) TextButton({controller.combine(true)},enabled=enabled) { Text("组合") }
        if(state.grouped) TextButton({controller.combine(false)},enabled=enabled) { Text("取消组合") }
        TextButton({controller.order(true)},enabled=enabled) { Text("置顶") }
        TextButton({controller.order(false)},enabled=enabled) { Text("置底") }
        if(state.count>1) {
            var expanded by remember { mutableStateOf(false) }
            Box {
                TextButton({expanded=true},enabled=enabled) { Text("对齐") }
                DropdownMenu(expanded,{expanded=false}) {
                    listOf("左对齐","水平居中","右对齐","顶端对齐","垂直居中","底端对齐").forEachIndexed { i,name ->
                        DropdownMenuItem({Text(name)},{expanded=false;controller.align(i)})
                    }
                }
            }
        }
        TextButton({controller.adjust(degrees=-15.0)},enabled=enabled) { Text("左转 15°") }
        TextButton({controller.adjust(degrees=15.0)},enabled=enabled) { Text("右转 15°") }
        Tool(Glyph.MINUS,"缩小选区",enabled=enabled){controller.adjust(scale=.8)}
        Tool(Glyph.PLUS,"放大选区",enabled=enabled){controller.adjust(scale=1.25)}
        TextButton({controller.delete()},enabled=enabled) { Text("删除",color=colors.error) }
    } else if(copied!=null) {
        TextButton({vm.inkClipboard.value=null}) { Text("清除复制内容") }
    }
}
@Composable private fun Separator() {
    VerticalDivider(Modifier.padding(horizontal=6.dp).height(22.dp))
}
@Composable private fun Settings(vm:Workspace,b:Brush,o:Options,dismiss:()->Unit) {
    var color by remember { mutableStateOf("%06X".format(b.argb and 0xffffff)) }
    var w by remember {mutableFloatStateOf(b.width)}
    var a by remember {mutableFloatStateOf(b.opacity)}
    var smooth by remember {mutableFloatStateOf(b.smoothing ?: o.smooth)}
    var pressure by remember {mutableFloatStateOf(b.pressure)}
    var shortcuts by remember { mutableStateOf(o.gestures) }
    var finger by remember {mutableStateOf(o.finger)}
    AlertDialog(onDismissRequest=dismiss,title={Text("笔触与输入")},text={
        Column(Modifier.verticalScroll(rememberScrollState())) {
            PenPreview(b.copy(argb=(color.toIntOrNull(16) ?: b.argb) or 0xff000000.toInt(),width=w,opacity=a,pressure=pressure),smooth)
            Spacer(Modifier.height(8.dp))
            OutlinedTextField(color,{color=it.filter { c -> c.digitToIntOrNull(16)!=null }.take(6)},
                label={Text("颜色 · RGB 十六进制")},prefix={ Text("#") },singleLine=true,shape=shape)
            Spacer(Modifier.height(12.dp))
            Text("基准笔宽  %.1f".format(w))
            Slider(w,{w=it},valueRange=.5f..12f)
            Text("不透明度  ${(a*100).roundToInt()}%")
            Slider(a,{a=it},valueRange=.12f..1f)
            Text("压感灵敏度  ${(pressure*100).roundToInt()}%")
            Slider(pressure,{pressure=it},valueRange=0f..2f)
            Text("平滑度  ${(smooth*100).roundToInt()}%")
            Slider(smooth,{smooth=it},valueRange=0f.. .82f)
            Row(verticalAlignment=Alignment.CenterVertically) {
                Text("允许单指书写",Modifier.weight(1f))
                Switch(finger,{finger=it})
            }
            Row(verticalAlignment=Alignment.CenterVertically) {
                Text("双指轻点撤销，三指轻点重做",Modifier.weight(1f))
                Switch(shortcuts,{shortcuts=it})
            }
            Text("双指移动或缩放。在「常用笔与工具设置 → 操作习惯」中调整笔键或开启悬停快捷盘。",fontSize=13.sp,color=colors.onSurfaceVariant)
        }
    },confirmButton={TextButton({
        vm.brush.value=b.copy(argb=color.toInt(16) or 0xff000000.toInt(),width=w,opacity=a,pressure=pressure,smoothing=smooth,erase=false,hand=false,lasso=false)
        vm.finger(finger);vm.smooth(smooth);vm.gestures(shortcuts);dismiss()
    },enabled=color.length==6){Text("应用")}},dismissButton={TextButton(dismiss){Text("取消")}})
}

@Composable private fun CardDialog(kind:CardKind,original:Stroke?,initialColor:Int,dismiss:()->Unit,
                                   apply:(String,Int,Int)->Unit) {
    var text by rememberSaveable { mutableStateOf(original?.card?.text.orEmpty()) }
    var color by rememberSaveable { mutableIntStateOf(initialColor) }
    var size by rememberSaveable { mutableIntStateOf(original?.card?.font ?: 20) }
    AlertDialog(onDismissRequest=dismiss,title={Text((if(original==null) "插入" else "编辑")+kind.label)},text={
        Column(Modifier.verticalScroll(rememberScrollState())) {
            OutlinedTextField(text,{text=it.take(4000)},Modifier.fillMaxWidth(),minLines=3,maxLines=7,
                placeholder={ Text("输入文字，可换行") })
            Row(Modifier.horizontalScroll(rememberScrollState())) { ColorChoices(color){color=it} }
            Text("字号  $size")
            Slider(size.toFloat(),{size=it.roundToInt()},valueRange=10f..60f)
            Text("用套索圈选或框选后，可移动、旋转、缩放或再次编辑。",fontSize=13.sp)
        }
    },confirmButton={TextButton({apply(text,size,color)},enabled=text.isNotBlank()){Text("确定")}},
        dismissButton={TextButton(dismiss){Text("取消")}})
}
