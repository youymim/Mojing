package cn.mojing.ui

import androidx.compose.foundation.*
import androidx.compose.foundation.gestures.detectDragGestures
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.*
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.ui.*
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.layout.onGloballyPositioned
import androidx.compose.ui.layout.positionInWindow
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.platform.LocalView
import kotlin.math.roundToInt
import androidx.compose.ui.platform.LocalConfiguration
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.semantics.*
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.*
import androidx.compose.ui.viewinterop.AndroidView
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import cn.mojing.Workspace
import cn.mojing.data.*
import cn.mojing.editor.*

@Composable internal fun PartnerDialog(vm:Workspace,main:Document,paired:Document?,dismiss:()->Unit) {
    val documents by vm.documents.collectAsStateWithLifecycle()
    val pairs by vm.pairs.collectAsStateWithLifecycle()
    var create by remember { mutableStateOf(false) }
    var changePdf by remember { mutableStateOf(main.kind!=Kind.PDF) }
    val board=paired ?: main
    val related=if (changePdf) pairs.filter { it.board==board.id }.map { it.pdf }
        else pairs.filter { it.pdf==main.id }.map { it.board }
    val rows=documents.filter { !it.trash && (it.kind==Kind.PDF)==changePdf }
        .sortedBy { it.id !in related }
    if(create) {
        NameDialog("新建联动画布",main.name.take(108)+" · 笔记",dismiss) { vm.newBoard(main,it) }
        return
    }
    AlertDialog(onDismissRequest=dismiss,title={Text(if(changePdf) "选择联动 PDF" else "选择联动画布")},
        text={
            Column {
                if (paired!=null) Row {
                    TextButton({changePdf=false},enabled=changePdf) { Text("切换画布") }
                    TextButton({changePdf=true},enabled=!changePdf) { Text("切换 PDF") }
                }
                if (!changePdf) TextButton({create=true}) {
                    Mark(Glyph.PLUS,size=18.dp)
                    Text("  新建联动画布")
                }
                if (rows.isEmpty()) Text(if(changePdf) "请先在资料库导入 PDF" else "新建画布即可并排书写")
                LazyColumn(Modifier.heightIn(max=340.dp)) {
                    items(rows,key={it.id}) { item ->
                        Row(Modifier.fillMaxWidth().clickable {
                            dismiss()
                            if (changePdf) vm.link(item,board) else vm.link(main,item)
                        }.padding(vertical=13.dp),verticalAlignment=Alignment.CenterVertically) {
                            Mark(if(changePdf) Glyph.PDF else Glyph.BOARD,colors.primary)
                            Text(item.name,Modifier.weight(1f).padding(start=12.dp),maxLines=1,overflow=TextOverflow.Ellipsis)
                            if (item.id in related) Text("已关联",fontSize=12.sp,color=colors.primary)
                        }
                    }
                }
            }
        },confirmButton={TextButton(dismiss){Text("关闭")}})
}

@Composable internal fun ExcerptsDialog(vm:Workspace,s:Session,side:Session?,dismiss:()->Unit) {
    val docs by vm.documents.collectAsStateWithLifecycle()
    val excerpts by vm.excerpts.collectAsStateWithLifecycle()
    var editing by remember { mutableStateOf<Excerpt?>(null) }
    editing?.let { clip ->
        var value by remember(clip.id) { mutableStateOf(clip.content.orEmpty()) }
        AlertDialog(onDismissRequest={editing=null},title={Text("编辑文字摘录")},text={
            Column(Modifier.verticalScroll(rememberScrollState())) {
                OutlinedTextField(value,{value=it.take(MAX_CLIP_TEXT)},minLines=3,maxLines=8)
                TextButton({value=clip.original.orEmpty()}) { Text("恢复原文") }
                Text(clip.original.orEmpty(),color=colors.onSurfaceVariant)
            }
        },confirmButton={TextButton({vm.editClip(clip,value);editing=null},enabled=value.isNotBlank()){Text("保存")}},
            dismissButton={TextButton({editing=null}){Text("取消")}})
        return
    }
    var remove by remember { mutableStateOf<Excerpt?>(null) }
    val clips=excerpts.filter { it.pdf==s.doc.id || it.board==s.doc.id || it.board==side?.doc?.id }
        .sortedWith(compareByDescending<Excerpt> { it.pdf==s.doc.id && it.page==s.page }.thenByDescending { it.created })
    val selected=remove
    if(selected!=null) {
        AlertDialog(onDismissRequest={remove=null},title={Text("移除这条摘录？")},
            text={Text("原始 PDF 与手写笔迹保留。移除摘录后无法撤销。")},
            confirmButton={TextButton({vm.deleteClip(selected);remove=null}){Text("移除",color=colors.error)}},
            dismissButton={TextButton({remove=null}){Text("取消")}})
        return
    }
    AlertDialog(onDismissRequest=dismiss,title={Text("关联摘录 · ${clips.size}")},text={
        if (clips.isEmpty()) Text("打开 PDF 和画布分栏后，选择「框选摘录」，在 PDF 上框出题目，再拖到画布或轻点选区。")
        else LazyColumn(Modifier.heightIn(max=400.dp)) {
            items(clips,key={it.id}) { clip ->
                val board=docs.find { it.id==clip.board }
                val fromHere=clip.pdf==s.doc.id && clip.page==s.page
                Text(if(fromHere) "当前页  ·  ${clip.title}" else "${clip.title}  ·  第 ${if(clip.pdf==s.doc.id) s.number(clip.page) else clip.page+1} 页",
                    color=colors.primary,maxLines=2,overflow=TextOverflow.Ellipsis)
                clip.content?.let { Text(it,maxLines=3,overflow=TextOverflow.Ellipsis) }
                Text(board?.name.orEmpty(),maxLines=1,overflow=TextOverflow.Ellipsis)
                Row(Modifier.horizontalScroll(rememberScrollState())) {
                    TextButton({dismiss();vm.jumpTo(clip,true)}){ Text("定位原文") }
                    TextButton({dismiss();vm.jumpTo(clip,false)}){ Text("定位画布") }
                    if(clip.content!=null) TextButton({editing=clip}) { Text("编辑文字") }
                    TextButton({remove=clip}){ Text("移除",color=colors.error) }
                }
                HorizontalDivider(Modifier.padding(bottom=10.dp))
            }
        }
    },confirmButton={TextButton(dismiss){Text("关闭")}})
}

/** Pane bounds are measured independently of the zoom and last page on either side. */
@Composable internal fun Deck(
    vm:Workspace,s:Session,board:Session?,o:Options,brush:Brush,paper:Paper,primaryPaper:Paper,
    display:Int,swap:Boolean,selecting:Boolean,active:String,rail:Boolean,closeRail:()->Unit,
    onSelectDone:()->Unit,onView:(Session,SheetView)->Unit,onZoom:(Session,Float)->Unit
) {
    var ratio by rememberSaveable { mutableFloatStateOf(.5f) }
    val all by vm.excerpts.collectAsStateWithLifecycle()
    val selection by vm.selection.collectAsStateWithLifecycle()
    val hiddenPdf by vm.hiddenPdf.collectAsStateWithLifecycle()
    val locate by vm.locate.collectAsStateWithLifecycle()
    val config=LocalConfiguration.current
    val landscape=config.screenWidthDp>=config.screenHeightDp
    val density=LocalDensity.current
    val activeSide=board!=null && display==0
    var destination by remember(board) { mutableStateOf<SheetView?>(null) }
    var pointer by remember { mutableStateOf<Offset?>(null) }
    var origin by remember { mutableStateOf(Offset.Zero) }
    val host=LocalView.current
    BoxWithConstraints(Modifier.fillMaxSize().onGloballyPositioned {
        val loc=IntArray(2)
        host.rootView.getLocationOnScreen(loc)
        origin=it.positionInWindow()+Offset(loc[0].toFloat(),loc[1].toFloat())
    }) {
        val gap=if(activeSide) 16.dp else 0.dp
        val total=((if(landscape) maxWidth else maxHeight)-gap).coerceAtLeast(1.dp)
        val first=total*ratio
        val second=total-first
        val totalPx=with(density) { total.toPx() }
        val slots=listOfNotNull(s,board)
        slots.forEachIndexed { index,item ->
            if(activeSide || display==index+1 || board==null) key(item,index) {
                val left=(index==0)!=swap
                val offset=if (left) 0.dp else first+gap
                val extent=if(left) first else second
                val frame=when {
                    !activeSide -> Modifier.fillMaxSize()
                    landscape -> Modifier.offset(x=offset).width(extent).fillMaxHeight()
                    else -> Modifier.offset(y=offset).height(extent).fillMaxWidth()
                }
                val selected=item.doc.id==active
                val clips=remember(item,all) {
                    if(item.pdf!=null) emptyList() else all.filter { it.board==item.doc.id }
                }
                val save by item.state.collectAsStateWithLifecycle()
                val diagram by item.diagram.collectAsStateWithLifecycle(Diagram())
                val style by item.style.collectAsStateWithLifecycle(null)
                var surface by remember(item) { mutableStateOf<SheetView?>(null) }
                Box(frame) {
                    AndroidView(factory={ctx->
                        SheetView(ctx,item).also { v ->
                            surface=v
                            onView(item,v)
                            if(item===board) destination=v
                            v.onZoom={onZoom(item,it)}
                            v.performance=vm.performance
                            v.onActive={vm.activeId.value=item.doc.id}
                            v.onPalette={x,y->vm.palette.tryEmit(x to y)}
                            v.onError={vm.message.value=it}
                            v.onMove={vm.moveClip(item,it)}
                            v.onVisit={vm.jumpTo(it,true)}
                        }
                    },modifier=Modifier.fillMaxSize(),update={v->
                        v.showInk=item.access==null && item.doc.id!=hiddenPdf
                        v.brush=brush
                        v.options=o
                        v.paper=if(item===s) primaryPaper else paper
                        v.style=style
                        v.diagram=diagram
                        v.clips=clips
                        v.selecting=item.access==null && item.pdf!=null && selecting && activeSide
                        v.exporting=selection!=null
                        v.exportArea=selection?.takeIf { it.board==item.doc.id }?.area
                        v.onArea={ area ->
                            if(vm.selection.value?.board==item.doc.id) vm.selection.value=vm.selection.value?.copy(area=area)
                        }
                        v.onDrag={x,y->pointer=if (x==null || y==null) null else Offset(x,y)-origin}
                        v.textSelection.drop=if(!activeSide || item.pdf==null) null else { value,x,y ->
                            val clip=destination?.placeText(s.doc,value,x,y)
                            if(clip!=null) vm.insert(clip)
                            clip!=null
                        }
                        v.onDrop={box,x,y->
                            val clip=destination?.place(s.doc.copy(page=v.selectionPage),box,x,y)
                            if(clip!=null) {
                                vm.insert(clip)
                                onSelectDone()
                            }
                            clip!=null
                        }
                        v.onVisit={onSelectDone();vm.jumpTo(it,true)}
                        locate?.takeIf { it.id==item.doc.id }?.let { request ->
                            v.post {
                                if(v.isAttachedToWindow && vm.locate.compareAndSet(request,null)) v.locate(request.area,request.text)
                            }
                        }
                    })
                    if(item.pdf==null && selection==null) BoardMap(item,surface)
                    if(rail && item.pdf!=null) PageRail(vm.covers,item,closeRail)
                    if(activeSide && selected) Box(Modifier.fillMaxWidth().height(2.dp).background(colors.primary))
                    if(save.loading) LinearProgressIndicator(Modifier.fillMaxWidth())
                }
            }
        }
        if(activeSide) {
            val bar=if(landscape) Modifier.offset(x=first).width(gap).fillMaxHeight()
                else Modifier.offset(y=first).height(gap).fillMaxWidth()
            val handle=if(landscape) Modifier.width(4.dp).height(44.dp) else Modifier.height(4.dp).width(44.dp)
            Box(bar.background(colors.surfaceVariant).semantics { contentDescription="拖动调整分栏" }
                .pointerInput(landscape,totalPx) {
                    detectDragGestures { change,delta ->
                        change.consume()
                        ratio=(ratio+(if(landscape) delta.x else delta.y)/totalPx).coerceIn(.22f,.78f)
                    }
                },contentAlignment=Alignment.Center) {
                Box(handle.background(colors.onSurfaceVariant.copy(.65f),shape))
            }
        }
        if(activeSide) pointer?.let { at ->
            Surface(Modifier.offset { IntOffset(at.x.roundToInt()-75,at.y.roundToInt()-90) },
                color=colors.primary,shape=shape,shadowElevation=3.dp) {
                Text("放入画布",Modifier.padding(horizontal=14.dp,vertical=7.dp),fontSize=13.sp)
            }
        }
    }
}
