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
            if(q.kind==FORMULA) FormulaEditor(vm,q,active,view) {study.editing=null}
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
    var custom by remember { mutableStateOf(false) }
    var regions by remember { mutableStateOf(false) }
    val scope=rememberCoroutineScope()
    val activePaper=docs.find { it.id==active.doc.id }?.paper ?: active.doc.paper
    val landscape=androidx.compose.ui.platform.LocalConfiguration.current.run { screenWidthDp>=screenHeightDp }
    val leading=(active===s)!=swap
    val pane=when {
        side==null || display!=0 -> ""
        landscape -> if(leading) "左栏 · " else "右栏 · "
        else -> if(leading) "上栏 · " else "下栏 · "
    }
    val saveLabel=when {
        hasError -> "保存出错"
        primaryState.pending+secondaryState.pending>0 -> "保存中"
        primaryState.loading || secondaryState.loading -> "加载中"
        active.access!=null -> "只读"
        else -> "已保存"
    }
    var menu by remember(active) { mutableStateOf("") }
    var colorDialog by remember { mutableStateOf(false) }
    var widthDialog by remember { mutableStateOf(false) }
    var inputPanel by remember { mutableStateOf(false) }
    var audioPanel by remember(active) { mutableStateOf(false) }
    var info by remember(active) { mutableStateOf(false) }
    var exportOptions by remember { mutableStateOf(false) }
    var editablePdf by rememberSaveable { mutableStateOf(false) }
    val savePdf=rememberLauncherForActivityResult(ActivityResultContracts.CreateDocument("application/pdf")) {
        if(it!=null) vm.annotatedPdf(it,s.doc.id,editablePdf)
    }
    if(exportOptions) AlertDialog(onDismissRequest={exportOptions=false},title={Text("导出 PDF 副本")},text={
        Column(Modifier.verticalScroll(rememberScrollState())) {
            Text("按当前页序导出可见笔迹。草稿、录音和历史请用资料库的导出工程保留。")
            Row(verticalAlignment=Alignment.CenterVertically) {
                Checkbox(editablePdf,{editablePdf=it})
                Text("可编辑批注")
            }
            Text(if(editablePdf) "笔锋或字体可能变化，含图形、切割轮廓或连线时请取消勾选。" else "保留书写效果，批注与页面合并。")
        }
    },confirmButton={ TextButton({exportOptions=false;savePdf.launch(s.doc.name.take(100).replace('/','_')+".pdf")}) { Text("选择位置") } },
        dismissButton={TextButton({exportOptions=false}){Text("取消")}})
    if(info) AlertDialog(onDismissRequest={info=false},title={Text("文档信息")},text={
        Column(Modifier.verticalScroll(rememberScrollState())) {
            Text(pane+active.doc.name)
            Text(active.doc.displayKind+if(active.pdf!=null) " · "+active.plan.order.size+" 页" else " · 无固定边界")
            Text(saveLabel+" · 本机保存")
            Text("在资料库的文件菜单管理历史版本、标签与工程备份。")
            Text("长按更多操作可打开快捷工具盘。")
        }
    },confirmButton={TextButton({info=false}) {Text("关闭")}})
    fun adjustColor() {
        if(brush.erase || brush.hand || brush.lasso) vm.switchTool()
        colorDialog=true
    }
    fun adjustWidth() {
        if(brush.erase) eraserDialog=true
        else {
            if(brush.hand || brush.lasso) vm.switchTool()
            widthDialog=true
        }
    }
    DisposableEffect(vm,firstView,otherView) {
        vm.exitSelection={
            selecting=false
            for(v in listOfNotNull(firstView,otherView)) {
                v.textSelection.clear()
                if(v.study.mode!=StudyMode.OFF && v.study.mode!=StudyMode.SKETCH) v.study.select(StudyMode.OFF)
            }
        }
        onDispose {vm.exitSelection=null}
    }
    if(custom) PaperDialog(vm,active,activePaper,pane) {custom=false}
    if(audioPanel) AudioPanel(vm,active) {audioPanel=false}
    if(colorDialog) PenColorDialog(vm,o,brush) {colorDialog=false}
    if(widthDialog) PenWidthDialog(vm,o,brush) {widthDialog=false}
    if(inputPanel) InputPanel(vm,o) {inputPanel=false}
    if(regions) RegionDialog(vm,side ?: s,if(side==null) firstView else otherView) { regions=false }
    fun show(n:Int) {
        display=n
        selecting=false
        menu=""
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
            BoxWithConstraints(Modifier.fillMaxWidth()) {
                val compact=maxWidth<740.dp || androidx.compose.ui.platform.LocalDensity.current.fontScale>1.35f
                val wide=maxWidth>=1110.dp && !compact
                val hidden=o.tools.hidden
                val moreButton:@Composable ()->Unit = {
                    Box {
                        MoreButton({menu="更多"},{quick=Offset.Unspecified})
                        DropdownMenu(menu=="更多",{menu=""}) {
                            Text(active.doc.name,Modifier.padding(horizontal=16.dp,vertical=6.dp),
                                maxLines=2,overflow=TextOverflow.Ellipsis,style=MaterialTheme.typography.titleMedium)
                            Text(active.doc.displayKind+" · "+saveLabel,Modifier.padding(horizontal=16.dp),
                                style=MaterialTheme.typography.bodySmall,color=colors.onSurfaceVariant)
                            HorizontalDivider(Modifier.padding(vertical=6.dp))
                            if(compact) {
                                Entry("分栏与摘录"){menu="分栏"}
                                Entry("专注模式"){menu="";focus=true}
                            }
                            if(compact || ToolGroup.INSERT in hidden) Entry("插入"){menu="插入"}
                            if(compact || ToolGroup.SHAPES in hidden) {
                                Entry("图形与直尺"){menu="";shapeDialog=true}
                                if(brush.shape!=null) Entry("应用描边"){menu="";view?.applyShapeStyle()}
                                if(brush.ruler || brush.shape!=null) Entry(if(brush.snap) "关闭吸附" else "开启吸附"){
                                    menu="";vm.brush.value=brush.copy(snap=!brush.snap)
                                }
                            }
                            if(study!=null && active.access==null) {
                                Entry("学习工具"){menu="";studyPanel=true;selecting=false}
                                Entry("文字识别与搜索"){menu="";indexDialog=true}
                            }
                            Entry("对象互链"){menu="";network=true}
                            if(active.pdf==null) Entry("思维导图"){menu="";mind=true}
                            HorizontalDivider()
                            if(active.pdf==null) Entry("框选导出") {
                                menu=""
                                if(!s.penDown && side?.penDown!=true) {
                                    vm.switchTool()
                                    vm.activeId.value=active.doc.id
                                    vm.selection.value=Workspace.Selection(active.doc.id)
                                }
                            } else if(active.access==null) {
                                Entry(if(active.doc.template==null) "导出批注 PDF" else "导出整本 PDF") {
                                    menu="";exportOptions=true
                                }
                            }
                            Entry("常用笔与工具栏"){menu="";toolPanel=true}
                            Entry("输入与手势"){menu="";inputPanel=true}
                            Entry("文档信息"){menu="";info=true}
                        }
                        DropdownMenu(menu=="分栏",{menu=""}) {
                            if(s.access==null && side!=null && display==0) Entry(if(selecting) "取消框选" else "框选摘录") {
                                val start=!selecting
                                vm.switchTool()
                                selecting=start
                                vm.activeId.value=s.doc.id
                                menu=""
                            }
                            Entry(if(side==null) "打开双栏联动" else "更换关联文档"){menu="";choose=true}
                            Entry("查看关联摘录"){menu="";excerpts=true}
                            if(side!=null) {
                                HorizontalDivider()
                                if(display!=0) Entry("恢复双栏"){show(0)}
                                else Entry("交换位置"){swap=!swap;menu=""}
                                if(display!=1) Entry("仅显示"+s.doc.displayKind){show(1)}
                                if(display!=2) Entry("仅显示画布"){show(2)}
                                Entry("结束分栏，保留当前文档"){show(0);vm.standalone(active.doc)}
                            }
                        }
                        DropdownMenu(menu=="插入",{menu=""}) {
                            if(canEdit && !state.busy) {
                                Entry("本地图片"){menu="";photo.launch(arrayOf("image/*"))}
                                for(k in listOf(CardKind.TEXT,CardKind.NOTE)) Entry(k.label){menu="";adding=k}
                                Entry("框选公式"){menu="";vm.switchTool();study?.select(StudyMode.MATH)}
                                Entry("录音"){menu="";audioPanel=true}
                                Entry("连接线与引用"){menu="";network=true}
                            } else Text(when {
                                state.busy -> "正在保存，请稍候"
                                !layer.editable -> "请切换到可写图层"
                                else -> "当前文档为只读"
                            },Modifier.padding(16.dp))
                        }
                    }
                }
                Row(Modifier.fillMaxWidth().heightIn(min=56.dp).padding(horizontal=4.dp),verticalAlignment=Alignment.CenterVertically) {
                    Tool(Glyph.BACK,"返回资料库"){leaveEditor()}
                    if(o.tools.left) moreButton()
                    if(!compact) {
                        Column(Modifier.widthIn(max=if(wide) 165.dp else 112.dp).padding(horizontal=6.dp)) {
                            Text(active.doc.name,maxLines=1,overflow=TextOverflow.Ellipsis,style=MaterialTheme.typography.titleSmall)
                            Text(saveLabel,maxLines=1,color=if(hasError) colors.error else colors.onSurfaceVariant,
                                style=MaterialTheme.typography.labelSmall)
                        }
                        Separator()
                    }
                    Row(Modifier.weight(1f).horizontalScroll(rememberScrollState()),
                        verticalAlignment=Alignment.CenterVertically,horizontalArrangement=Arrangement.Center) {
                        WritingBar(vm,o.tools,brush,wide,compact,canUndo,canRedo,{active.history(it)},
                            {dialog=true},{eraserDialog=true},{adjustColor()},{adjustWidth()},
                            {menu="插入"},{shapeDialog=true},{view?.applyShapeStyle()})
                    }
                    Box {
                        Tool(if(active.pdf==null) Glyph.BOARD else Glyph.NOTE,
                            if(active.pdf==null) "画布与图层" else "页面"){menu="页面"}
                        DropdownMenu(menu=="页面",{menu=""}) {
                            if(active.pdf==null || active.doc.template!=null) Entry("纸张与背景"){menu="";custom=true}
                            if(active.pdf==null) {
                                Entry("图层 · "+layer.name){menu="";managing=true}
                                Entry("对象列表"){menu="";listObjects=true}
                                Entry("位置书签"){menu="";bookmarks=true}
                                val mini by active.mini.collectAsStateWithLifecycle()
                                Entry(if(mini) "关闭地图" else "缩略地图"){menu="";active.mini.value=!mini}
                                Entry("全部内容"){menu="";scope.launch { view?.fitBoard(active.extent()) }}
                                Entry("命名区域"){menu="";regions=true}
                            } else {
                                if(s.access==null) {
                                    Entry("页面管理"){menu="";pageManager=true}
                                    Entry(if(rail) "收起缩略图" else "缩略图"){menu="";rail=!rail;selecting=false}
                                }
                                Entry("页面书签"){menu="";pageMarks=true}
                                Entry(s.plan.spread.label+" · "+mode.label+"  ›"){menu="阅读"}
                                Entry("适应宽度"){menu="";firstView?.fitWidth()}
                                if(s.access==null) {
                                    HorizontalDivider()
                                    Entry(if(hiddenPdf==s.doc.id) "显示批注" else "隐藏批注") {
                                        menu=""
                                        if(!s.penDown) vm.hiddenPdf.value=if(hiddenPdf==s.doc.id) null else s.doc.id
                                    }
                                    Entry("批注列表"){menu="";annotations=true}
                                    if(s.doc.template==null) {
                                        Entry("目录"){menu="";outline=true}
                                        Entry("查找与复制 PDF 文字"){menu="";reader=true}
                                        Entry("选字"){menu="";vm.switchTool(hand=true);vm.message.value="长按原页文字，拖动两端手柄选取"}
                                    }
                                }
                            }
                        }
                        DropdownMenu(menu=="阅读",{menu=""}) {
                            cn.mojing.core.Spread.entries.forEach { choice ->
                                Entry((if(choice==s.plan.spread) "✓ " else "")+choice.label) {
                                    menu="";vm.pages(s,s.plan.copy(spread=choice),page)
                                }
                            }
                            HorizontalDivider()
                            Reading.entries.forEach { m ->
                                Entry((if(mode==m) "✓ " else "")+m.label) {firstView?.reading(m);menu=""}
                            }
                        }
                    }
                    if(!compact) {
                        Tool(Glyph.SPLIT,"分栏与摘录",side!=null){menu="分栏"}
                        Tool(Glyph.FOCUS,"专注模式"){focus=true}
                    }
                    if(!o.tools.left) moreButton()
                }
            }
            HorizontalDivider()
            if(brush.lasso || selecting || learning || route.isNotEmpty()) {
                Row(Modifier.fillMaxWidth().horizontalScroll(rememberScrollState()).padding(horizontal=8.dp),
                    verticalAlignment=Alignment.CenterVertically) {
                    if(selecting) TextButton({selecting=false}) { Text("取消框选摘录") }
                    if(study!=null && learning) TextButton({study.select(StudyMode.OFF)}) { Text(study.mode.label+" · 退出学习") }
                    route.lastOrNull()?.let { ref-> TextButton({vm.follow(ref,back=true)}) { Text("返回引用") } }
                    if(brush.lasso) {
                        val controller=view?.lasso
                        if(!canEdit) Text(if(active.pdf!=null) "请先恢复批注" else "请切换到可写图层",color=colors.onSurfaceVariant)
                        else if(controller!=null) LassoBar(vm,controller,active.doc.id,!state.busy)
                        TextButton({vm.switchTool()}) { Text("完成") }
                    }
                }
            }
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
            Deck(vm,s,side,o,brush,paper,docs.find { it.id==s.doc.id }?.paper ?: s.doc.paper,display,swap,selecting,active.doc.id,
                rail=rail && !focus && !exporting && !selecting,closeRail={rail=false},
                onSelectDone={selecting=false;display=0},
                onView={item,v-> if(item===s) firstView=v else otherView=v },
                onZoom={item,value->if(item.pdf!=null || side==null) firstZoom=value else otherZoom=value})
            if(!focus && !exporting) {
                Surface(Modifier.align(if(o.tools.left) Alignment.BottomStart else Alignment.BottomEnd).padding(8.dp),
                    shape=shape,shadowElevation=1.dp,color=colors.surface.copy(alpha=.94f)) {
                    Row(Modifier.horizontalScroll(rememberScrollState()),verticalAlignment=Alignment.CenterVertically) {
                        if(brush.erase) {
                            Text(if(brush.rubber.markersOnly) "仅荧光笔" else brush.rubber.mode.label+"擦除",
                                Modifier.padding(horizontal=8.dp),color=colors.primary,style=MaterialTheme.typography.labelMedium)
                        }
                        if(s.pdf!=null && display!=2) {
                            Tool(Glyph.LEFT,"上一页",enabled=s.plan.next(page,-1)>=0){vm.page(s.plan.next(page,-1))}
                            TextButton({jump=true}) { Text("${s.number(page)} / ${s.plan.order.size} 页") }
                            Tool(Glyph.RIGHT,"下一页",enabled=s.plan.next(page,1)>=0){vm.page(s.plan.next(page,1))}
                            if(s.doc.template!=null && s.access==null) Tool(Glyph.PLUS,"新增页面",enabled=!primaryState.busy) {
                                val next=s.plan.insert(page,false)
                                vm.pages(s,next,next.leaves.lastIndex)
                            }
                            Separator()
                        }
                        Box {
                            TextButton({menu="缩放"},Modifier.semantics { contentDescription="视图缩放" }) {Text("${(zoom*100).roundToInt()}%")}
                            DropdownMenu(menu=="缩放",{menu=""}) {
                                Entry("放大"){view?.zoom(1.25);menu=""}
                                Entry("缩小"){view?.zoom(.8);menu=""}
                                Entry(if(active.pdf!=null) "适应页面" else "回到原点"){view?.reset();menu=""}
                            }
                        }
                    }
                }
            }
            if(!exporting && !layer.editable) {
                Surface(onClick={managing=true},modifier=Modifier.align(Alignment.TopCenter).padding(10.dp),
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
                            vm.switchTool()
                            vm.brush.value=brush.copy(hand=false,erase=false,lasso=false,shape=kind,pen=Pen.BALL)
                            shapeDialog=false
                        },{Text(kind.label)})
                    }
                }
            }
            Text("拖画图形，轻点轮廓选中。拖蓝点移动或改尺寸，拖橙点旋转。调色和笔宽后点「应用描边」。",fontSize=13.sp)
            Row(verticalAlignment=Alignment.CenterVertically) {
                Text("显示直尺",Modifier.weight(1f))
                Switch(brush.ruler,{
                    vm.switchTool()
                    vm.brush.value=brush.copy(ruler=it,hand=false,erase=false,lasso=false)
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
        vm.switchTool(erase=true)
        vm.brush.value=vm.brush.value.copy(rubber=it)
        vm.tools { kit -> kit.copy(rubber=it) }
        eraserDialog=false
    }
    if(toolPanel) ToolPanel(vm,o,brush){toolPanel=false}
    if(dialog) PenPanel(vm,o,brush){dialog=false}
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
@Composable private fun LassoBar(vm:Workspace,controller:InkLasso,doc:String,ready:Boolean) {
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
    if(state.count>0) TextButton({ controller.copy()?.let { vm.copyInk(doc,it) } },enabled=enabled) { Text("复制") }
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
        TextButton({vm.copyInk(null,null)}) { Text("清除复制内容") }
    }
}
@Composable private fun Separator() {
    VerticalDivider(Modifier.padding(horizontal=6.dp).height(22.dp))
}
@Composable private fun CardDialog(kind:CardKind,original:Stroke?,initialColor:Int,dismiss:()->Unit,
                                   apply:(String,Int,Int)->Unit) {
    var text by rememberSaveable { mutableStateOf(original?.card?.text.orEmpty()) }
    var color by rememberSaveable { mutableIntStateOf(initialColor) }
    var size by rememberSaveable { mutableIntStateOf(original?.card?.font ?: 20) }
    val limit=if(kind==CardKind.TEXT) MAX_CLIP_TEXT else 4000
    AlertDialog(onDismissRequest=dismiss,title={Text((if(original==null) "插入" else "编辑")+kind.label)},text={
        Column(Modifier.verticalScroll(rememberScrollState())) {
            OutlinedTextField(text,{text=it},Modifier.fillMaxWidth(),minLines=3,maxLines=7,
                isError=text.length>limit,supportingText={
                    if(text.length>limit) Text("最多 $limit 字，请分成多个文本框。")
                },
                placeholder={ Text("输入文字，可换行") })
            Row(Modifier.horizontalScroll(rememberScrollState())) { ColorChoices(color){color=it} }
            Text("字号  $size")
            Slider(size.toFloat(),{size=it.roundToInt()},valueRange=10f..60f)
            Text("用套索圈选或框选后，可移动、旋转、缩放或再次编辑。",fontSize=13.sp)
        }
    },confirmButton={TextButton({apply(text,size,color)},enabled=text.isNotBlank() && text.length<=limit){Text("确定")}},
        dismissButton={TextButton(dismiss){Text("取消")}})
}
