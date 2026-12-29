package cn.mojing.editor

import cn.mojing.core.*
import cn.mojing.data.*
import kotlinx.coroutines.*
import kotlinx.coroutines.channels.Channel
import kotlinx.coroutines.flow.*
import java.io.File

data class SaveState(val pending:Int=0,val error:String?=null,val loading:Boolean=false,
                     val undo:Boolean=false,val redo:Boolean=false) {
    val busy get() = loading || pending>0 || error!=null
}

// Keep a margin for the next gesture, but avoid decoding a long side's worth of
// offscreen strokes along the short axis on dense boards and in split windows.
internal fun Box.boardWindow(dense:Boolean):Box {
    val width=r-l
    val height=b-t
    val longest=maxOf(width,height)
    if(!dense) return expand(longest*.45)
    val x=maxOf(width*.35,longest*.12)
    val y=maxOf(height*.35,longest*.12)
    return Box(l-x,t-y,r+x,b+y)
}

/** Public mutations are confined to Main. An error stalls the FIFO at the failed operation. */
class Session(
    doc:Document, val pdf:File?, private val db:Catalog, private val scope:CoroutineScope,
    pageWidth:Int, pageHeight:Int, var pose:Pose?, initialMode:Reading=Reading.HORIZONTAL,
    val plan:PagePlan=PagePlan(doc.pages),partner:Pair<Int,PageSize>?=null,val access:PdfAccess?=null
) {
    internal val catalog get()=db
    internal val lens=WritingLens()
    internal suspend fun readText(ctx:android.content.Context,n:Int,term:String="",progress:(Int)->Unit={}):TextResult {
        val original=PdfText(ctx,plan=plan).read(requireNotNull(pdf),n,term,progress)
        if(term.isBlank()) {
            val blocks=db.scan(doc.id,n)
            if(blocks.isNotEmpty()) return original.copy(layout=combinedLayout(original.layout,scanLayout(n,blocks)),
                warning=listOfNotNull(original.warning?.takeIf { original.pageText.isNotBlank() },"含离线识别文字，请核对原页").joinToString("。"))
        } else if(term.isNotBlank()) {
            val extra=db.scannedHits(doc.id,term).filter { plan.position(it.page)>=0 }.flatMap { row->
                scanLayout(row.page,listOf(row)).matches(term).map { TextMatch(it.first,it.second) }.toList()
            }
            val hits=(original.matches+extra).sortedBy { plan.position(it.page) }
            return original.copy(matches=hits.take(200),truncated=original.truncated || hits.size>200)
        }
        return original
    }
    var doc=doc
        private set
    val page get()=doc.page
    val currentPage=MutableStateFlow(doc.page)
    val mode=MutableStateFlow(initialMode)
    fun number(id:Int)=plan.position(id).let { if(it<0) "已移除" else (it+1).toString() }
    val index=PageIndex(doc.id,doc.pages,plan).apply {
        partner?.let { this[it.first]=it.second }
        if(pdf!=null) this[doc.page]=PageSize(pageWidth,pageHeight)
    }
    val pageWidth get()=if(pdf==null) 0 else index.spread(page).size.width
    val pageHeight get()=if(pdf==null) 0 else index.spread(page).size.height
    private var savedPage=doc.page
    private var savedMode=initialMode
    private var seekJob:Job?=null
    var onPage:(()->Unit)?=null
    var onFailure:((String)->Unit)?=null
    private val spaces=mutableMapOf<Int,Space>()
    fun ink(page:Int)=spaces[page]
    fun anchor(slot:Int,p:Pose) {
        if(slot!=page) {
            doc=doc.copy(page=slot)
            currentPage.value=slot
            space=spaces.getOrPut(slot) { Space() }
        }
        moved(p)
    }
    suspend fun awaitSeek() { seekJob?.join() }
    fun interruptSeek() { seekJob?.cancel() }
    fun seek(slot:Int,target:Pose?=null) {
        if(pdf==null || closed || penDown || cutting || slot !in 0 until doc.pages) return
        if(plan.position(slot)<0) { onFailure?.invoke("该页已移除，请从页面管理恢复");return }
        seekJob?.cancel()
        flush()
        seekJob=scope.launch {
            try {
                val unknown=plan.members(plan.group(slot)).filter { index[it]==null }
                if(unknown.isNotEmpty()) {
                    val sizes=withContext(Dispatchers.IO) {
                        access?.measure(pdf,unknown) ?: pdf.openPdf().use { src -> unknown.associateWith { src.measure(plan.byId.getValue(it)) } }
                    }
                    for((id,size) in sizes) index[id]=size
                }
                val position=(target ?: db.camera(doc.id,slot)?.pose)?.let(index.paper(slot)::display)
                    ?: index.center(slot)
                ensureActive()
                if(closed || penDown) return@launch
                anchor(slot,position)
                onPage?.invoke()
                flush()
            } catch(e:CancellationException) { throw e }
            catch(e:Exception) { onFailure?.invoke("跳页失败。"+e.shortReason()) }
        }
    }
    val marks=db.pdfMarks(doc.id)
    fun putMark(item:PdfMark) {
        if(pdf!=null && !closed && item.doc==doc.id && item.page in 0 until doc.pages)
            enqueue { db.putMark(item) }
    }
    fun removeMark(item:PdfMark) {
        if(pdf!=null && !closed && item.doc==doc.id) enqueue { db.deleteMark(item) }
    }
    val state = MutableStateFlow(SaveState())
    val reset get()=if(pdf==null) Pose(0.0,0.0) else index.center(page)
    var space = Space()
        private set
    var below=Space()
        private set
    var above=Space()
        private set
    val layers=MutableStateFlow(listOf(Layer(doc.id)))
    val currentLayer get()=layers.value.single { it.active }
    private class Snapshot(val layers:List<Layer>,val undo:Boolean,val redo:Boolean) {
        val parts=Array(3) { Space(ranked=it==1) }
    }
    var onChange: ((Box?)->Unit)? = null
    var onRegion:((Int,Box)->Unit)?=null
    private fun dirty(n:Int,b:Box) {
        val callback=onRegion
        if(callback==null) onChange?.invoke(b) else callback(n,b)
    }
    private var window: Box? = null
    private var wanted: Box? = null
    private val retry = Channel<Unit>(Channel.CONFLATED)
    internal var voice:Voice?=null
    internal var journal:StrokeJournal?=null
    private fun queueDraw(op:Edit,paged:Boolean,encode:()->List<InkRow>) {
        val stamp=if(op.draw && op.priorIds.isEmpty()) voice?.stamp(doc.id) else null
        val store=journal
        val staged=store?.let {
            scope.async(it.writer) {
                runCatching { val rows=encode(); rows to it.stage(op,rows,stamp) }
            }
        }
        enqueue {
            val first=staged?.await()?.getOrNull()
            val rows=first?.first ?: encode()
            val file=first?.second?.takeIf { it.isFile } ?: store?.stage(op,rows,stamp)
            db.recordInk(op,rows,paged,stamp?.id.orEmpty(),stamp?.time ?: 0,stamp?.elapsed ?: 0)
            file?.delete()
        }
    }
    private val queue = ArrayDeque<suspend ()->Unit>()
    private var writer:Job?=null
    private var cameraSave:Job?=null
    private var saved = pose
    private var reading = false
    private var readError:String?=null
    var penDown=false
    private var closed=false
    internal fun enqueue(block:suspend ()->Unit) {
        queue.addLast(block)
        state.value = state.value.copy(pending=queue.size)
        if (writer?.isActive==true) return
        writer = scope.launch {
            while (queue.isNotEmpty()) {
                try {
                    val work = queue.first()
                    withContext(Dispatchers.IO) { work() }
                    queue.removeFirst()
                    state.value = state.value.copy(pending=queue.size,error=readError)
                } catch (e:CancellationException) { throw e }
                catch (e:Exception) {
                    state.value = state.value.copy(error="保存失败，请检查可用空间。"+e.shortReason())
                    if(retry.receiveCatching().isClosed) return@launch
                }
            }
        }
    }
    fun tryAgain() {
        if (queue.isNotEmpty()) retry.trySend(Unit)
        else { readError=null; state.value=state.value.copy(error=null); if(pdf!=null) requestPdf(requested,true) else wanted?.let { request(it,true) } }
    }
    private suspend fun loadRegion(part:Space,n:Int,layer:String,b:Box) {
        db.visitObjects(doc.id,n,layer,b) { part.add(it.stroke()) }
    }
    private var windows=emptyMap<Int,Box>()
    private var requested=emptyMap<Int,Box>()
    private var inkJob:Job?=null
    private var revision=0L
    private var loadingRevision=-1L
    private var loadingWindows=emptyMap<Int,Box>()
    fun requestPdf(areas:Map<Int,Box>,force:Boolean=false,historyOnly:Boolean=false) {
        requested=areas
        if(closed || cutting || penDown || state.value.error!=null) return
        // A page leaving the viewport does not invalidate its neighbours. Retain just
        // the last batch, replacing it (not accumulating pages) on the next cache miss.
        fun covered(by:Map<Int,Box>)=areas.all { (n,b)->by[n]?.contains(b)==true }
        if(force) windows=emptyMap()
        if(!force && covered(windows)) {
            if(state.value.loading) {
                inkJob?.cancel()
                state.value=state.value.copy(loading=false)
            }
            return
        }
        if(!force && loadingRevision==revision && inkJob?.isActive==true && covered(loadingWindows)) return
        val generation=revision
        inkJob?.cancel()
        val reused=mutableMapOf<Int,Space>()
        val padded=areas.mapValues { (n,b) ->
            val cached=windows[n]
            if(cached!=null && cached.contains(b)) {
                reused[n]=spaces.getValue(n)
                cached
            } else b.expand(maxOf(b.r-b.l,b.b-b.t)*.35)
        }
        loadingWindows=padded
        loadingRevision=generation
        state.value=state.value.copy(loading=true)
        inkJob=scope.launch {
            try {
                writer?.join()
                val (loaded,undo,redo)=withContext(Dispatchers.IO) {
                    val pages=padded.mapValues { (n,b) ->
                        // Pass through existing indices by reference. Only Main touches their contents.
                        reused[n]?.let { return@mapValues it }
                        val part=Space()
                        loadRegion(part,n,"base",b)
                        part
                    }
                    Triple(pages,db.pdfUndo(doc.id)!=null,db.pdfRedo(doc.id)!=null)
                }
                ensureActive()
                if(closed || penDown || generation!=revision) return@launch
                val partial=historyOnly && spaces.keys==loaded.keys && onRegion!=null
                if(partial) for((n,part) in loaded) spaces.getValue(n).changed(part) { dirty(n,it) }
                spaces.clear()
                spaces.putAll(loaded)
                space=spaces.getOrPut(page) { Space() }
                windows=padded
                state.value=state.value.copy(undo=undo,redo=redo)
                if(!partial) onChange?.invoke(null)
            } catch(e:CancellationException) { throw e }
            catch(e:Exception) {
                readError="读取批注失败。"+e.shortReason()
                state.value=state.value.copy(error=readError)
            } finally {
                if(isActive) state.value=state.value.copy(loading=false)
            }
        }
    }
    fun request(area:Box,force:Boolean=false,historyOnly:Boolean=false) {
        if(pdf!=null) { requestPdf(requested.ifEmpty { mapOf(page to area) },force);return }
        wanted=area
        if (force) window=null
        if (closed || cutting || reading || penDown || state.value.error!=null || window?.contains(area)==true) return
        reading=true
        state.value=state.value.copy(loading=true)
        scope.launch {
            try {
                val dense=space.size+below.size+above.size>=512
                // A pan followed by a zoom in the same dispatch needs just the final window.
                if(dense && !force) yield()
                writer?.join()
                if (closed) return@launch
                val padded=requireNotNull(wanted).boardWindow(dense)
                val result = withContext(Dispatchers.IO) {
                    val stack=db.layers(doc.id).ifEmpty { listOf(Layer(doc.id)) }
                    validateLayers(doc.id,stack)
                    val layer=stack.single { it.active }
                    val snapshot=Snapshot(stack,db.undoTop(doc.id,page,layer.id)!=null,db.redoTop(doc.id,page,layer.id)!=null)
                    for (entry in stack) {
                        if(!entry.shown) continue
                        val part=snapshot.parts[entry.rank.compareTo(layer.rank)+1]
                        loadRegion(part,page,entry.id,padded)
                    }
                    snapshot
                }
                val partial=historyOnly && result.layers.size==1 && layers.value==result.layers && onRegion!=null
                if(partial) space.changed(result.parts[1]) { dirty(page,it) }
                below=result.parts[0]
                space=result.parts[1]
                above=result.parts[2]
                layers.value=result.layers
                window=padded
                state.value=state.value.copy(undo=result.undo,redo=result.redo)
                if(!partial) onChange?.invoke(null)
            } catch(e:CancellationException) { throw e }
            catch(e:Exception) {
                readError="读取笔迹失败。"+e.shortReason()
                if (state.value.error==null) state.value=state.value.copy(error=readError)
            }
            finally {
                reading=false
                state.value=state.value.copy(loading=false)
            }
            wanted?.let { request(it) }
        }
    }
    /** Apply the layer catalog and an optional copy in a single ordered save. */
    fun updateLayers(items:List<Layer>,source:String?=null) {
        if(pdf!=null || penDown || state.value.busy || closed) return
        val area=wanted ?: return
        val stack=items.mapIndexed { i,l -> l.copy(rank=i) }
        validateLayers(doc.id,stack)
        if(stack==layers.value) return
        enqueue { db.changeLayers(doc.id,stack,source) }
        request(area,true)
    }
    internal var keepingSelection=false
    fun reloadObjects(keep:Boolean=false) {
        if(closed) return
        keepingSelection=keep
        if(pdf!=null) {
            revision++
            requestPdf(requested,true)
        } else wanted?.let { request(it,true) }
    }
    internal suspend fun preview(s:Stroke)=db.previewSource(s)
    internal suspend fun selectObjects(polygon:Lasso,slot:Int=page)=db.selectObjects(doc.id,slot,polygon)
    internal suspend fun saveObjects(before:InkGroup?,after:InkGroup?,slot:Int=page) {
        check(!closed)
        db.mixed(doc.id,slot,before?.strokes.orEmpty(),after?.strokes.orEmpty())
    }
    internal suspend fun edge(front:Boolean)=if(front) maxOf(0L,db.highest(doc.id))+1 else minOf(0L,db.lowest(doc.id))-1
    suspend fun annotations()=db.annotations(doc.id)
    suspend fun cardTexts():Map<String,String> = withContext(Dispatchers.IO) {
        val result=mutableMapOf<String,String>()
        var offset=0
        while(true) {
            val rows=db.cards(doc.id,offset)
            rows.forEach { r ->
                val card=requireNotNull(r.stroke().card)
                result[r.id]=card.text.ifEmpty { card.source?.title.orEmpty() }
            }
            offset+=rows.size
            if(rows.size<32) break
        }
        result
    }
    fun annotationAction(item:AnnotationRow,lock:Boolean?=null) {
        if(state.value.busy || penDown || closed || item.bundle.isNotEmpty()) return
        if(layers.value.none { it.id==item.layer && it.editable }) return
        enqueue {
            val s=db.annotation(doc.id,item.id)?.stroke() ?: return@enqueue
            if(s.item.locked && lock!=false) return@enqueue
            val next=if(lock==null) emptyList() else listOf(s.copy(id=uid(),meta=s.item.copy(locked=lock)))
            db.mixed(doc.id,item.page,listOf(s),next,unlock=lock==false)
        }
        reloadObjects()
    }
    fun editAnnotation(item:AnnotationRow,style:MarkStyle?=null,color:Int=item.color) {
        if(pdf==null || penDown || closed || state.value.busy) return
        val id=doc.id
        revision++
        enqueue {
            val row=db.annotation(id,item.id) ?: return@enqueue
            val edit=Edit(token=uid(),doc=id,page=row.page,draw=style!=null,ids=item.id)
            if(style==null) db.recordPdf(edit,emptyList())
            else {
                val old=InkCodec.decode(item.id,row.data)
                require(old.tip.mark!=null)
                val alpha=if(style==MarkStyle.HIGHLIGHT) 88 else 255
                val next=old.copy(id=uid(),tip=old.tip.copy(mark=style,argb=(color and 0xffffff) or (alpha shl 24)))
                db.recordPdf(edit.copy(ids=next.id,priorIds=item.id),
                    listOf(row.copy(id=next.id,data=InkCodec.encode(next),objectKey=row.objectKey.ifEmpty { row.id })))
            }
        }
        requestPdf(requested,true)
    }
    fun drawPdf(parts:List<Pair<Int,Stroke>>) {
        if(parts.isEmpty()) return
        revision++
        val op=Edit(token=uid(),doc=doc.id,page=parts.first().first,draw=true,
            ids=parts.joinToString(",") { it.second.id })
        for((n,stroke) in parts) spaces.getOrPut(n) { Space() }.add(stroke)
        space=spaces.getOrPut(page) { Space() }
        parts.forEach { (n,s)->dirty(n,s.bounds) }
        queueDraw(op,true) { parts.map { (n,s)->s.row(op.doc,n) } }
        state.value=state.value.copy(undo=true,redo=false)
    }
    fun draw(s:Stroke) {
        if(pdf!=null) { drawPdf(listOf(page to s));return }
        if(!currentLayer.editable) return
        val e=Edit(token=uid(),doc=doc.id,page=page,draw=true,ids=s.id,layer=currentLayer.id)
        space.add(s)
        onChange?.invoke(s.bounds)
        queueDraw(e,false) { listOf(s.row(e.doc,e.page,e.layer)) }
        state.value=state.value.copy(undo=true,redo=false)
    }
    internal fun commitFigure(n:Int,candidate:Stroke,old:Stroke?=null,raw:Stroke?=null):Boolean {
        if(closed || cutting || state.value.error!=null || !currentLayer.editable) return false
        val result=if(old==null) candidate else candidate.copy(meta=old.meta)
        if(pdf==null && n!=page) return false
        if(old==null && raw==null) {
            if(pdf!=null) drawPdf(listOf(n to result)) else draw(result)
            return true
        }
        val op=Edit(token=uid(),doc=doc.id,page=n,draw=true,layer=currentLayer.id,ids=result.id,
            priorIds=requireNotNull(old ?: raw).id,cut=true)
        val part=if(pdf==null) space else spaces.getOrPut(n) { Space() }
        if(old!=null) {
            if(part[old.id]==null) return false
            part.replace(old.id,result)
        } else part.add(result)
        if(pdf!=null) {
            revision++
            space=spaces.getOrPut(page) { Space() }
        }
        dirty(n,old?.bounds?.union(result.bounds) ?: result.bounds)
        enqueue {
            fun row(s:Stroke)=s.row(op.doc,n,op.layer)
            db.recordFigure(pdf!=null,op,row(result),raw?.let(::row))
        }
        state.value=state.value.copy(undo=true,redo=false)
        return true
    }
    fun replaceGroup(previous:InkGroup?,result:InkGroup) {
        check(!closed && !reading && state.value.error==null && currentLayer.editable)
        val prior=previous?.strokes.orEmpty()
        check(prior.isEmpty() || prior.size==result.strokes.size)
        val op=Edit(token=uid(),doc=doc.id,page=page,draw=true,layer=currentLayer.id,
            ids=result.strokes.joinToString(",") { it.id },priorIds=prior.joinToString(",") { it.id })
        prior.forEach { space.remove(it.id) }
        result.strokes.forEach { space.add(it) }
        previous?.let { onChange?.invoke(it.bounds) }
        onChange?.invoke(result.bounds)
        queueDraw(op,pdf!=null) { result.strokes.map { it.row(op.doc,op.page,op.layer) } }
        state.value=state.value.copy(undo=true,redo=false)
    }
    internal var cutting=false
        private set

    internal fun coveredForCut():Boolean {
        if(pdf!=null) return requested.all { (n,b)->windows[n]?.contains(b)==true }
        return wanted?.let { window?.contains(it) } ?: true
    }

    private class Sweep(val tools:Map<Int,VectorEraser>,val layer:String,
                        val failure:(String)->Unit,val done:()->Unit)
    private val sweeps=ArrayDeque<Sweep>()

    /** Query each contact only after publishing its predecessor. Two local cuts may
     * replace the same stroke twice. Both revisions must be undoable independently. */
    internal fun cut(tools:Map<Int,VectorEraser>,failure:(String)->Unit,done:()->Unit={}) {
        val reason=when {
            closed || state.value.error!=null -> "请先解决保存问题"
            state.value.loading && !cutting -> "笔迹还在加载，请稍后再试"
            access!=null -> "只读文档不能擦除"
            !currentLayer.editable -> "请先显示并解锁当前图层"
            sweeps.size>=32 -> "正在处理多次擦除，请稍后再试"
            else -> null
        }
        if(reason!=null) { done();failure(reason);return }
        sweeps.addLast(Sweep(tools,currentLayer.id,failure,done))
        if(cutting) return
        cutting=true
        state.value=state.value.copy(loading=true)
        scope.launch {
            try {
                while(sweeps.isNotEmpty() && !closed) {
                    val next=sweeps.removeFirst()
                    try { applyCut(next) }
                    catch(e:CancellationException) { throw e }
                    catch(e:Exception) {
                        EraserTrace.record { "擦除未提交" }
                        next.failure("未擦除。"+e.shortReason())
                    } finally { next.done() }
                }
            } finally {
                while(sweeps.isNotEmpty()) sweeps.removeFirst().done()
                cutting=false
                state.value=state.value.copy(loading=false)
                if(pdf!=null) requestPdf(requested) else wanted?.let { request(it) }
            }
        }
    }
    private suspend fun applyCut(sweep:Sweep) {
        val layer=sweep.layer
        check(currentLayer.id==layer && currentLayer.editable) { "当前图层已变化，请重试" }
        val inputs=sweep.tools.mapNotNull { (n,tool) ->
            if(tool.empty) return@mapNotNull null
            val part=if(pdf==null) space else spaces[n] ?: return@mapNotNull null
            val strokes=part.query(tool.area)
            if(strokes.isEmpty()) null else Triple(n,tool,strokes)
        }
        val changes=if(inputs.isEmpty()) emptyList() else withContext(Dispatchers.Default) {
            val all=mutableListOf<Cut>()
            var bytes=0L
            for((n,tool,strokes) in inputs) {
                val pageCuts=tool.apply(n,strokes)
                bytes+=pageCuts.sumOf { it.after?.let(InkCodec::length)?.toLong() ?: 0L }
                require(all.size+pageCuts.size<=2000 && bytes<=32L*1024*1024) {
                    "擦除范围过大，请分次操作"
                }
                all.addAll(pageCuts)
            }
            // recordGroup pairs replacement IDs with originals before full removals.
            all.sortedBy { it.after==null }
        }
        if(closed) return
        EraserTrace.record { "候选 ${inputs.sumOf { it.third.size }} 命中 ${changes.size} 保留片段 ${changes.count { it.after!=null }}" }
        if(changes.isEmpty()) {
            when {
                inputs.any { (_,_,rows)->rows.any { it.item.locked } } -> sweep.failure("对象已锁定，请先解锁")
                inputs.any { (_,tool,rows)->tool.markersOnly && rows.none { it.tip.pen==Pen.MARKER } } ->
                    sweep.failure("已开启只擦荧光笔，可在橡皮设置中关闭")
                pdf==null && inputs.isEmpty() && sweep.tools.values.any { tool->
                    !tool.empty && (below.query(tool.area).isNotEmpty() || above.query(tool.area).isNotEmpty())
                } -> sweep.failure("橡皮仅作用于当前图层，请先切换图层")
            }
            return
        }
        check(currentLayer.id==layer && currentLayer.editable) { "当前图层已变化，请重试" }
        val kept=changes.filter { it.after!=null }
        val originals=changes.joinToString(",") { it.before.id }
        val op=Edit(token=uid(),doc=doc.id,page=changes.first().page,layer=layer,
            ids=if(kept.isEmpty()) originals else kept.joinToString(",") { it.after!!.id },
            draw=kept.isNotEmpty(),cut=kept.isNotEmpty(),priorIds=if(kept.isEmpty()) "" else originals)
        if(pdf!=null) revision++
        for(c in changes) {
            val part=if(pdf==null) space else spaces.getValue(c.page)
            if(c.after==null) part.remove(c.before.id) else part.replace(c.before.id,c.after)
            dirty(c.page,c.dirty)
        }
        queueDraw(op,pdf!=null) {
            kept.map { c->requireNotNull(c.after).row(op.doc,c.page,layer) }
        }
        state.value=state.value.copy(undo=true,redo=false)
        EraserTrace.record { "已提交保存队列" }
    }
    fun erase(ids:Set<String>) {
        if (ids.isEmpty() || !currentLayer.editable) return
        val e=Edit(token=uid(),doc=doc.id,page=page,draw=false,ids=ids.joinToString(","),layer=currentLayer.id)
        if(pdf!=null) {
            revision++
            for((n,part) in spaces) ids.forEach { id->part.remove(id)?.let { dirty(n,it.bounds) } }
            queueDraw(e,true) { emptyList() }
            state.value=state.value.copy(undo=true,redo=false)
            return
        }
        for (id in ids) space.remove(id)?.let { onChange?.invoke(it.bounds) }
        queueDraw(e,false) { emptyList() }
        state.value=state.value.copy(undo=true,redo=false)
    }
    internal var onPenKey:((android.view.KeyEvent?)->Boolean)?=null
    internal var studyHistory:StudyLayer?=null
    fun history(undo:Boolean) {
        studyHistory?.let {
            if(!state.value.busy) { if(undo) it.back() else it.forward() }
            return
        }
        if (state.value.busy || penDown || !currentLayer.editable) return
        if(pdf!=null) {
            revision++
            windows=emptyMap()
            enqueue { db.stepPdf(doc.id,undo) }
            requestPdf(requested,true,historyOnly=true)
            return
        }
        val area=wanted ?: return
        val layer=currentLayer.id
        enqueue {
            val op=if (undo) db.undoTop(doc.id,page,layer) else db.redoTop(doc.id,page,layer)
            if (op!=null) try { db.step(op,undo) } catch(e:IllegalArgumentException) {
                withContext(Dispatchers.Main) { onFailure?.invoke(e.message ?: "请检查关联图层") }
            }
        }
        request(area,true,historyOnly=true)
    }
    val topics=db.topics(doc.id)
    val diagram=combine(topics,db.wires(doc.id),db.regions(doc.id),db.boardChanges(doc.id)) { nodes,wires,_,_->
        if(wires.isEmpty()) Mind(nodes).diagram() else db.diagram(doc.id)
    }.distinctUntilChanged().flowOn(Dispatchers.IO)

    val style=db.style(doc.id)
    val regions=db.regions(doc.id)
    val viewport=MutableStateFlow<Box?>(null)
    val mini=MutableStateFlow(false)
    val wide=MutableStateFlow(false)
    private val summary=db.boardChanges(doc.id).conflate().map {
        delay(150)
        db.overview(doc.id)
    }
    val overview=summary.combine(diagram) { boxes,scene->boxes+scene.boxes }
    fun save(style:BoardStyle)=enqueue { db.saveStyle(style) }
    fun save(region:NamedArea)=enqueue { db.saveRegion(region) }
    fun remove(region:NamedArea)=enqueue { db.removeRegion(region) }
    suspend fun extent()=(listOfNotNull(db.extent(doc.id))+db.diagram(doc.id).boxes).reduceOrNull(Box::union)

    val bookmarks=db.bookmarks(doc.id)
    fun saveBookmark(name:String,previous:Bookmark?=null) {
        if(closed || penDown || doc.kind==Kind.PDF || (previous!=null && previous.doc!=doc.id)) return
        val item=previous?.copy(name=name) ?: Bookmark(doc.id,name,pose ?: return)
        enqueue { db.putBookmark(item) }
    }
    fun deleteBookmark(item:Bookmark) {
        if(closed || penDown || doc.kind==Kind.PDF || item.doc!=doc.id) return
        enqueue { db.deleteBookmark(item) }
    }
    private var lastMove=0L
    fun moved(p:Pose) {
        pose=p
        lastMove=android.os.SystemClock.uptimeMillis()
        if(cameraSave?.isActive==true) return
        cameraSave=scope.launch {
            // Keep one timer while dragging; gesture end and pause still flush immediately.
            do {
                val remaining=350L-(android.os.SystemClock.uptimeMillis()-lastMove)
                if(remaining<=0) break
                delay(remaining)
            } while(isActive)
            flush()
        }
    }
    fun flush() {
        val p=pose ?: return
        val readingMode=mode.value
        if (closed || (p==saved && page==savedPage && savedMode==readingMode)) return
        if(pdf!=null && index[page]==null) {
            val leaf=plan.byId.getValue(page)
            if(leaf.turn!=0 || leaf.edges!=Insets()) return
        }
        saved=p
        savedPage=page
        savedMode=readingMode
        // A pending jump may leave an unmeasured anchor. Never persist a guessed transform.
        val original=if(pdf==null || index[page]==null) p else index.paper(page).original(p)
        val row=CameraRow(doc.id,page,original)
        enqueue { if(pdf==null) db.camera(row) else db.position(row,readingMode) }
    }
    fun close() { seekJob?.cancel(); inkJob?.cancel(); onPage=null; onFailure=null; cameraSave?.cancel(); closed=true; retry.close(); onChange=null; onRegion=null }
}

fun Throwable.shortReason():String = when(this) {
    is android.database.sqlite.SQLiteFullException -> "本机存储已满"
    is SecurityException -> "文件受保护或无访问权限"
    is java.io.FileNotFoundException -> "文件不存在或不可读取"
    else -> message?.take(100) ?: "请检查文件与存储空间"
}
