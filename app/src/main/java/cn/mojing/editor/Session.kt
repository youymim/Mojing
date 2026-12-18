package cn.mojing.editor

import cn.mojing.core.*
import cn.mojing.data.*
import kotlinx.coroutines.*
import kotlinx.coroutines.channels.Channel
import kotlinx.coroutines.flow.MutableStateFlow
import java.io.File

data class SaveState(val pending:Int=0,val error:String?=null,val loading:Boolean=false,
                     val undo:Boolean=false,val redo:Boolean=false) {
    val busy get() = loading || pending>0 || error!=null
}

/** Public mutations are confined to Main. An error stalls the FIFO at the failed operation. */
class Session(
    val doc:Document, val pdf:File?, private val db:Catalog, private val scope:CoroutineScope,
    val pageWidth:Int, val pageHeight:Int, var pose:Pose?
) {
    val page = doc.page
    val state = MutableStateFlow(SaveState())
    val reset = if (pdf==null) Pose(0.0,0.0) else Pose(pageWidth*.5,pageHeight*.5)
    var space = Space()
        private set
    var below=Space()
        private set
    var above=Space()
        private set
    val layers=MutableStateFlow(listOf(Layer(doc.id)))
    val currentLayer get()=layers.value.single { it.active }
    private class Snapshot(val layers:List<Layer>,val undo:Boolean,val redo:Boolean) {
        val parts=Array(3) { Space() }
    }
    var onChange: ((Box?)->Unit)? = null
    private var window: Box? = null
    private var wanted: Box? = null
    private val retry = Channel<Unit>(Channel.CONFLATED)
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
        else { readError=null; state.value=state.value.copy(error=null); wanted?.let { request(it,true) } }
    }
    fun request(area:Box,force:Boolean=false) {
        wanted=area
        if (force) window=null
        if (closed || reading || penDown || state.value.error!=null || window?.contains(area)==true) return
        reading=true
        state.value=state.value.copy(loading=true)
        scope.launch {
            try {
                writer?.join()
                if (closed) return@launch
                val box = requireNotNull(wanted)
                val padded = box.expand(maxOf(box.r-box.l,box.b-box.t)*.45)
                val result = withContext(Dispatchers.IO) {
                    val stack=if(pdf!=null) listOf(Layer(doc.id))
                        else db.layers(doc.id).ifEmpty { listOf(Layer(doc.id)) }
                    validateLayers(doc.id,stack)
                    val layer=stack.single { it.active }
                    val snapshot=Snapshot(stack,db.undoTop(doc.id,page,layer.id)!=null,db.redoTop(doc.id,page,layer.id)!=null)
                    for (entry in stack) {
                        if(!entry.shown) continue
                        val part=snapshot.parts[entry.rank.compareTo(layer.rank)+1]
                        val rows=db.layerRegion(doc.id,page,entry.id,padded.l,padded.t,padded.r,padded.b)
                        for (row in rows) {
                            ensureActive()
                            part.add(InkCodec.decode(row.id,row.data))
                        }
                    }
                    snapshot
                }
                below=result.parts[0]
                space=result.parts[1]
                above=result.parts[2]
                layers.value=result.layers
                window=padded
                state.value=state.value.copy(undo=result.undo,redo=result.redo)
                onChange?.invoke(null)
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
    fun draw(s:Stroke) {
        if(!currentLayer.editable) return
        val e=Edit(token=uid(),doc=doc.id,page=page,draw=true,ids=s.id,layer=currentLayer.id)
        space.add(s)
        onChange?.invoke(s.bounds)
        enqueue { db.record(e,InkRow(s.id,doc.id,page,s.bounds,InkCodec.encode(s),layer=e.layer)) }
        state.value=state.value.copy(undo=true,redo=false)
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
        enqueue {
            val rows=result.strokes.map { InkRow(it.id,doc.id,page,it.bounds,InkCodec.encode(it),layer=op.layer) }
            db.recordGroup(op,rows)
        }
        state.value=state.value.copy(undo=true,redo=false)
    }
    fun erase(ids:Set<String>) {
        if (ids.isEmpty() || !currentLayer.editable) return
        val e=Edit(token=uid(),doc=doc.id,page=page,draw=false,ids=ids.joinToString(","),layer=currentLayer.id)
        for (id in ids) space.remove(id)?.let { onChange?.invoke(it.bounds) }
        enqueue { db.record(e,null) }
        state.value=state.value.copy(undo=true,redo=false)
    }
    fun history(undo:Boolean) {
        if (state.value.busy || penDown || !currentLayer.editable) return
        val area=wanted ?: return
        val layer=currentLayer.id
        enqueue {
            val op=if (undo) db.undoTop(doc.id,page,layer) else db.redoTop(doc.id,page,layer)
            if (op!=null) db.step(op,undo)
        }
        request(area,true)
    }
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
    fun moved(p:Pose) {
        pose=p
        cameraSave?.cancel()
        cameraSave=scope.launch { delay(350); flush() }
    }
    fun flush() {
        val p=pose ?: return
        if (p==saved || closed) return
        saved=p
        enqueue { db.camera(CameraRow(doc.id,page,p)) }
    }
    fun close() { cameraSave?.cancel(); closed=true; retry.close(); onChange=null }
}

fun Throwable.shortReason():String = when(this) {
    is android.database.sqlite.SQLiteFullException -> "本机存储已满"
    is SecurityException -> "文件受保护或无访问权限"
    is java.io.FileNotFoundException -> "文件不存在或不可读取"
    else -> message?.take(100) ?: "请检查文件与存储空间"
}
