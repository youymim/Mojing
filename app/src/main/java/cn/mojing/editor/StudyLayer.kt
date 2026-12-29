package cn.mojing.editor

import android.graphics.Bitmap
import android.graphics.Canvas
import android.graphics.Paint
import android.graphics.Path
import android.os.Build
import android.view.MotionEvent
import androidx.compose.runtime.*
import cn.mojing.core.*
import cn.mojing.data.*
import kotlinx.coroutines.*
import kotlinx.coroutines.flow.*
import java.io.ByteArrayOutputStream
import kotlin.math.*

internal enum class StudyMode(val label:String) {
    OFF("学习"), SKETCH("写草稿"), RECT("矩形遮挡"), FREE("自由遮挡"), COLLECT("框选错题"), MATH("框选公式"), RECALL("背诵")
}

internal fun insideMask(path:List<Dot>,point:Dot):Boolean {
    var inside=false
    var a=path.last()
    for(b in path) {
        if((a.y>point.y)!=(b.y>point.y) && point.x<(b.x-a.x)*(point.y-a.y)/(b.y-a.y)+a.x) inside=!inside
        a=b
    }
    return inside
}

internal class StudyLayer(private val s:Session,private val refresh:()->Unit,private val error:(String)->Unit) {
    var mode by mutableStateOf(StudyMode.OFF)
        private set
    var showDraft by mutableStateOf(true)
    var showMasks by mutableStateOf(true)
    var editing by mutableStateOf<StudyItem?>(null)
    var replacing:StudyItem?=null
    var rows by mutableStateOf<List<Pair<StudyItem,Stroke>>>(emptyList())
        private set
    val drafts get()=rows.map { it.first }.filter { it.kind==DRAFT }
    val masks get()=rows.map { it.first }.filter { it.kind==MASK }
    private val revealed=mutableSetOf<String>()
    private val undo=ArrayDeque<Pair<List<StudyItem>,List<StudyItem>>>()
    private val redo=ArrayDeque<Pair<List<StudyItem>,List<StudyItem>>>()
    val canUndo get()=undo.isNotEmpty()
    val canRedo get()=redo.isNotEmpty()
    private val paint=Paint(Paint.ANTI_ALIAS_FLAG)
    private var frame:Frame?=null
    private val points=mutableListOf<Dot>()
    private var pointer=-1
    private var started=0L
    @OptIn(ExperimentalCoroutinesApi::class)
    suspend fun observe() {
        s.catalog.overlays(s.doc.id).mapLatest { list->
            withContext(Dispatchers.Default) { list.map { ensureActive();it to InkCodec.decode(it.id,it.payload) } }
        }.collect { rows=it;refresh() }
    }
    fun select(value:StudyMode,replace:StudyItem?=null) {
        cancel()
        mode=value
        s.studyHistory=if(value==StudyMode.OFF) null else this
        replacing=replace
        if(value==StudyMode.SKETCH) showDraft=true
        if(value==StudyMode.RECALL) { showMasks=true;revealed.clear() }
        refresh()
    }
    fun reveal(all:Boolean) {
        revealed.clear()
        if(all) revealed.addAll(masks.map { it.id })
        showMasks=true
        refresh()
    }
    fun change(remove:List<StudyItem>,add:List<StudyItem>) {
        if(remove.isEmpty() && add.isEmpty()) return
        s.enqueue {
            s.catalog.replaceStudy(remove,add)
            withContext(Dispatchers.Main) { rememberChange(remove,add) }
        }
    }
    private fun rememberChange(remove:List<StudyItem>,add:List<StudyItem>) {
        redo.clear()
        undo.addLast(remove to add)
        if(undo.size>32) undo.removeFirst()
    }

    /** Resolve the latest draft IDs in the same FIFO as draft writes. The observed
     * UI rows may still be one or more frames behind after a rapid pen lift. */
    fun cut(tools:Map<Int,VectorEraser>) {
        val doc=s.doc.id
        s.enqueue {
            val rows=mutableMapOf<String,StudyItem>()
            val changes=try {
                val result=mutableListOf<Cut>()
                var bytes=0L
                for((page,tool) in tools) {
                    if(tool.empty) continue
                    val strokes=with(tool.area) { s.catalog.draftRegion(doc,page,l,t,r,b) }.map {
                        rows[it.id]=it
                        InkCodec.decode(it.id,it.payload)
                    }
                    val parts=tool.apply(page,strokes)
                    bytes+=parts.sumOf { it.after?.let(InkCodec::length)?.toLong() ?: 0L }
                    require(parts.none { it.after?.let(InkCodec::length)?.let { size->size>768000 }==true }) {
                        "草稿笔迹太长，请分次擦除或改用整笔擦除"
                    }
                    require(bytes<=32L*1024*1024 && result.size+parts.size<=2000) { "请分次擦除草稿" }
                    result.addAll(parts)
                }
                result
            } catch(e:CancellationException) { throw e }
            catch(e:Exception) {
                withContext(Dispatchers.Main) { error("未擦除草稿。"+e.shortReason()) }
                return@enqueue
            }
            val old=changes.map { rows.getValue(it.before.id) }
            val next=changes.mapNotNull { cut->cut.after?.let { ink->
                rows.getValue(cut.before.id).copy(id=ink.id,area=ink.bounds,payload=InkCodec.encode(ink))
            } }
            if(old.isNotEmpty()) s.catalog.replaceStudy(old,next)
            withContext(Dispatchers.Main) {
                EraserTrace.record { "草稿命中 ${old.size} 保留片段 ${next.size}" }
                if(old.isNotEmpty()) rememberChange(old,next)
                else error("当前只擦草稿。退出草稿后可擦正式笔迹")
            }
        }
    }
    fun back() {
        val (before,after)=undo.removeLastOrNull() ?: return
        redo.addLast(before to after)
        s.enqueue { s.catalog.replaceStudy(after,before) }
    }
    fun forward() {
        val (before,after)=redo.removeLastOrNull() ?: return
        undo.addLast(before to after)
        s.enqueue { s.catalog.replaceStudy(before,after) }
    }
    fun promote() {
        val layer=s.currentLayer.id
        val ids=drafts.filter { s.pdf==null || s.plan.position(it.page)>=0 }.map { it.id }
        if(ids.isEmpty() || ids.size>12000) { error("请检查草稿所在页，单次最多转正 12000 笔");return }
        select(StudyMode.OFF)
        undo.clear();redo.clear()
        s.enqueue {
            s.catalog.promote(s.doc.id,layer,ids)
            withContext(Dispatchers.Main) { s.reloadObjects() }
        }
    }
    fun cancel() { pointer=-1;points.clear();frame=null;refresh() }

    fun touch(e:MotionEvent,c:Camera,frames:List<Frame>,brush:Brush,snap:(Box)->Bitmap):Boolean {
        if(mode==StudyMode.OFF || s.access!=null) return false
        if(s.state.value.error!=null) { cancel();return true }
        val a=e.actionMasked
        if(a==MotionEvent.ACTION_DOWN) {
            cancel()
            val p=c.world(e.x,e.y)
            frame=frames.firstOrNull { it.contains(p) }
            if(s.pdf!=null && frame==null) return true
            pointer=e.getPointerId(0)
            started=e.eventTime
        }
        if(pointer<0) return true
        val i=e.findPointerIndex(pointer)
        if(a==MotionEvent.ACTION_CANCEL || (Build.VERSION.SDK_INT>=33 && e.flags and MotionEvent.FLAG_CANCELED!=0)) {
            cancel();return true
        }
        if(i<0 || (a==MotionEvent.ACTION_POINTER_UP && i==e.actionIndex)) { cancel();return true }
        if(a==MotionEvent.ACTION_POINTER_DOWN || a==MotionEvent.ACTION_POINTER_UP) return true
        fun append(x:Float,y:Float,p:Float,time:Long) {
            val raw=c.world(x,y)
            val local=frame?.let { it.local(it.clamp(raw)) } ?: raw
            if(points.size<min(InkCodec.LIMIT,12000)) points.add(local.copy(
                pressure=brush.sense(p.coerceIn(0f,1f)),ms=(time-started).coerceIn(0L,Int.MAX_VALUE.toLong()).toInt()))
        }
        for(h in 0 until e.historySize) append(e.getHistoricalX(i,h),e.getHistoricalY(i,h),e.getHistoricalPressure(i,h),e.getHistoricalEventTime(h))
        append(e.getX(i),e.getY(i),e.getPressure(i),e.eventTime)
        refresh()
        if(a!=MotionEvent.ACTION_UP) return true
        val f=frame
        val page=f?.page ?: 0
        val area=Box.between(points.first(),points.last())
        val chosen=mode
        val old=replacing
        val path=when(chosen) {
            StudyMode.RECT->rectangle(area)
            else->points.toList()
        }
        cancel()
        if(chosen==StudyMode.RECALL) {
            val hit=rows.lastOrNull { (r,ink)->r.kind==MASK && r.page==page && insideMask(ink.points,path.last()) }
            hit?.first?.let { if(!revealed.add(it.id)) revealed.remove(it.id) }
            refresh()
            return true
        }
        if(chosen==StudyMode.COLLECT || chosen==StudyMode.MATH) {
            val screen=screenBox(area,c,f)
            if(screen.r-screen.l<12 || screen.b-screen.t<12) { error("请框选更大的题目区域");return true }
            val bitmap=snap(screen)
            val lines=if(chosen==StudyMode.MATH) {
                val space=if(s.pdf==null) s.space else s.ink(page)
                space?.query(area)?.filter { it.card==null && it.tip.mark==null && it.figure==null }
                    ?.take(41).orEmpty()
            } else emptyList()
            val question=StudyItem(doc=s.doc.id,page=page,kind=if(chosen==StudyMode.MATH) FORMULA else QUESTION,area=area,title=if(chosen==StudyMode.MATH) "" else "错题 · "+s.doc.name.take(120))
            select(StudyMode.OFF)
            s.enqueue {
                val out=ByteArrayOutputStream()
                check(bitmap.compress(Bitmap.CompressFormat.JPEG,85,out))
                val example=if(lines.size in 1..40) {
                    val box=lines.map { it.bounds }.reduce(Box::union)
                    nearestLabel(penTrace(lines,box),s.catalog.samples(s.doc.id))
                        ?.takeIf { MathText.latex(it)!=null }
                } else null
                val item=question.copy(payload=out.toByteArray(),title=example ?: question.title,
                    tags=if(example!=null) "本机笔迹匹配，请复核" else "")
                if(item.kind!=FORMULA) {
                    item.validate()
                    s.catalog.insertStudy(item)
                }
                withContext(Dispatchers.Main) { editing=item }
            }
            return true
        }
        val draft=chosen==StudyMode.SKETCH
        if(!draft && (path.size<3 || (chosen==StudyMode.RECT && min(area.r-area.l,area.b-area.t)*c.scale<5))) {
            error("请重新绘制遮挡区域");return true
        }
        val ink=Stroke(uid(),if(draft) brush.tip(s.pdf!=null) else Tip(Pen.BALL,-1,1f),path)
        val row=StudyItem(id=ink.id,doc=s.doc.id,page=page,kind=if(draft) DRAFT else MASK,
            area=ink.bounds,payload=InkCodec.encode(ink))
        change(listOfNotNull(old),listOf(row))
        if(!draft) { showMasks=true;select(StudyMode.RECALL) }
        return true
    }

    private fun rectangle(b:Box)=listOf(Dot(b.l,b.t),Dot(b.r,b.t),Dot(b.r,b.b),Dot(b.l,b.b))
    private fun screenBox(b:Box,c:Camera,f:Frame?):Box {
        fun screen(p:Dot):Dot {
            val at=f?.document(p) ?: p
            return Dot(c.sx(at.x).toDouble(),c.sy(at.y).toDouble())
        }
        return Box.between(screen(Dot(b.l,b.t)),screen(Dot(b.r,b.b)))
    }
    fun draw(canvas:Canvas,c:Camera,frames:List<Frame>,brush:Brush) {
        if(s.access!=null) return
        fun render(dots:List<Dot>,f:Frame?,tip:Tip?,open:Boolean=false,outline:Boolean=false) {
            val mapped=if(f==null) dots else dots.map { f.document(it) }
            if(tip!=null) {
                val area=c.area()
                Ribbon(tip,area.l,area.t,c.scale).load(Stroke("preview",tip,mapped)).draw(canvas,paint)
                return
            }
            val shape=Path()
            mapped.forEachIndexed { i,p->
                if(i==0) shape.moveTo(c.sx(p.x),c.sy(p.y)) else shape.lineTo(c.sx(p.x),c.sy(p.y))
            }
            shape.close()
            paint.color=if(open || outline) 0xff458dcd.toInt() else 0xff284966.toInt()
            paint.style=if(open || outline) Paint.Style.STROKE else Paint.Style.FILL
            paint.strokeWidth=3f
            canvas.drawPath(shape,paint)
            paint.style=Paint.Style.FILL
        }
        for(kind in listOf(DRAFT,MASK)) for((row,ink) in rows) {
            if(kind!=row.kind || (kind==DRAFT && !showDraft) || (kind==MASK && !showMasks)) continue
            val f=if(s.pdf==null) null else frames.firstOrNull { it.page==row.page } ?: continue
            if(!row.area.touches(f?.local(c.area()) ?: c.area())) continue
            canvas.save()
            if(f!=null) canvas.clipRect(c.sx(f.bounds.l),c.sy(f.bounds.t),c.sx(f.bounds.r),c.sy(f.bounds.b))
            if(kind==DRAFT) {
                val local=f?.inkCamera(canvas,c) ?: c
                val area=local.area()
                Ribbon(ink.tip,area.l,area.t,local.scale).load(ink).draw(canvas,paint)
            } else render(ink.points,f,null,row.id in revealed)
            canvas.restore()
        }
        if(points.isEmpty() || mode==StudyMode.RECALL) return
        val rect=mode==StudyMode.RECT || mode==StudyMode.COLLECT || mode==StudyMode.MATH
        render(if(rect) rectangle(Box.between(points.first(),points.last())) else points,frame,
            if(mode==StudyMode.SKETCH) brush.tip(s.pdf!=null) else null,outline=true)
    }
}
