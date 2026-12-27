package cn.mojing.editor

import android.graphics.Canvas
import android.graphics.DashPathEffect
import android.graphics.Paint
import android.graphics.Path
import android.graphics.RectF
import android.os.Build
import android.view.MotionEvent
import cn.mojing.core.*
import cn.mojing.data.*
import kotlinx.coroutines.*
import kotlinx.coroutines.flow.MutableStateFlow
import kotlin.math.*

data class PickState(val count:Int=0,val working:Boolean=false,val editableText:Stroke?=null,val grouped:Boolean=false)

/** One controller per pane. Stroke data is immutable and never put on the system clipboard. */
class InkLasso(
    private val session:Session,private val density:Float,private val camera:()->Camera,
    private val repaint:()->Unit,private val ghost:(InkGroup?)->Unit,private val error:(String)->Unit
) {
    var paper:Frame?=null
    private val slot get()=paper?.page ?: session.page
    private fun pageBox():Box {
        val frame=paper ?: Frame(session.index.id(slot),requireNotNull(session.index[slot]),paper=session.index.paper(slot))
        return frame.local(frame.bounds)
    }
    private enum class Mode { IDLE, TRACE, MOVE, TURN }
    private var mode=Mode.IDLE
    private val line=Paint(Paint.ANTI_ALIAS_FLAG).apply { color=0xff36689c.toInt();strokeWidth=1.6f*density }
    private val dashed=DashPathEffect(floatArrayOf(5*density,4*density),0f)
    private val ink=Paint(Paint.ANTI_ALIAS_FLAG)
    private var outline=Path()
    private val contour=ArrayList<Dot>()
    var rectangle=false
    var snap=true
    var previewCard:((Canvas,Camera,Stroke)->Unit)?=null
    private var targetsX=emptyList<Float>()
    private var targetsY=emptyList<Float>()
    private var guideX:Float?=null
    private var guideY:Float?=null
    private var picked:InkGroup?=null
    private var ribbons=emptyList<Ribbon>()
    private var startX=0f; private var startY=0f
    private var dx=0f; private var dy=0f
    private var ratio=1f; private var angle=0f
    private var pointer=-1
    private var job:Job?=null
    val state=MutableStateFlow(PickState())
    val tracking get()=mode!=Mode.IDLE
    private val idle get()=session.currentLayer.editable && !tracking && job?.isActive!=true && !session.penDown && !session.state.value.busy
    private fun group(value:InkGroup?,preview:List<Ribbon> = emptyList()) {
        picked=value
        ribbons=preview
        val one=value?.strokes?.singleOrNull()
        state.value=PickState(value?.strokes?.size ?: 0,editableText=one?.takeIf {
            it.card?.kind==CardKind.TEXT || it.card?.kind==CardKind.NOTE
        },grouped=value?.strokes?.any { it.item.bundle.isNotEmpty() }==true)
        repaint()
    }
    private fun finishGesture() {
        if(!tracking) return
        if(mode==Mode.TURN || mode==Mode.MOVE) ghost(null)
        mode=Mode.IDLE
        pointer=-1
        guideX=null;guideY=null
        dx=0f; dy=0f; angle=0f; ratio=1f
        contour.clear()
        outline.rewind()
        session.penDown=false
        repaint()
    }
    fun clear() {
        finishGesture()
        job?.cancel()
        group(null)
    }
    fun cancelWork() { job?.cancel() }
    fun cancelGesture()=finishGesture()
    fun copy():InkGroup?=if(idle) picked else null
    fun delete() {
        val target=copy() ?: return
        compute(true,target) { null }
    }
    private fun rect(c:Camera,g:InkGroup):RectF {
        val b=g.bounds
        val gap=7*density
        return RectF(c.sx(b.l)-gap,c.sy(b.t)-gap,c.sx(b.r)+gap,c.sy(b.b)+gap)
    }

    /** Capture the camera and visible candidates on Main. Geometry and paths are prepared on a worker. */
    private fun compute(commit:Boolean,prior:InkGroup?,build:suspend ()->InkGroup?) {
        val c=camera()
        val origin=c.world(0f,0f)
        val scale=c.scale
        session.penDown=true
        state.value=state.value.copy(working=true)
        val task=CoroutineScope(Dispatchers.Main.immediate).launch(start=CoroutineStart.LAZY) {
            try {
                val (result,paths)=withContext(Dispatchers.Default) {
                    val value=build()
                    if (commit && value!=null && session.pdf!=null) {
                        val page=pageBox()
                        require(page.contains(value.bounds)) { "请将整组选区放在 PDF 页面内" }
                    }
                    val preview=value?.strokes?.takeIf { it.size<=2000 && it.sumOf { s->s.points.size }<=200000 }
                        ?.filter { it.card==null }?.map { s ->
                        ensureActive()
                        Ribbon(s.tip,origin.x,origin.y,scale).load(s)
                    }.orEmpty()
                    if(commit) session.saveObjects(prior,value,slot)
                    value to preview
                }
                ensureActive()
                group(result,paths)
            } catch(e:CancellationException) { throw e }
            catch(e:Exception) { error(e.shortReason()) }
            finally {
                if(job===coroutineContext.job) {
                    job=null
                    session.penDown=false
                    if(commit) session.reloadObjects(true)
                    state.value=state.value.copy(working=false)
                }
            }
        }
        job=task
        task.start()
    }
    private fun transform(g:InkGroup,x:Double,y:Double,k:Double,degrees:Double,paste:Boolean) {
        compute(true,if(paste) null else g) {
            val job=currentCoroutineContext()
            val moved=g.transform(x,y,k,degrees) { job.ensureActive();uid() }
            val groups=mutableMapOf<String,String>()
            if(!paste) moved else InkGroup(moved.strokes.map { s ->
                val f=s.figure?.copy(id=java.util.UUID.randomUUID())
                val name=s.item.bundle
                val bundle=if(name.isEmpty()) "" else groups.getOrPut(name,::uid)
                s.copy(figure=f,meta=Item(f?.id?.toString() ?: uid(),session.currentLayer.id,bundle))
            })
        }
    }
    fun editText(text:String,size:Int,color:Int) {
        val group=copy() ?: return
        val s=state.value.editableText ?: return
        val c=requireNotNull(s.card)
        compute(true,group) {
            val card=textCard(c.kind,text,size,c.center,c.width,c.angle)
            InkGroup(listOf(card.stroke(uid(),color,s.item)))
        }
    }
    fun combine(join:Boolean) {
        val g=copy() ?: return
        val key=if(join) uid() else ""
        compute(true,g) { InkGroup(g.strokes.map { it.copy(id=uid(),meta=it.item.copy(bundle=key)) }) }
    }
    fun order(front:Boolean) {
        val g=copy() ?: return
        compute(true,g) {
            val rank=session.edge(front)
            InkGroup(g.strokes.map { it.copy(id=uid(),meta=it.item.copy(rank=rank)) })
        }
    }
    fun align(mode:Int) {
        val g=copy() ?: return
        compute(true,g) {
            val context=currentCoroutineContext()
            InkGroup(g.strokes.map { s ->
                context.ensureActive()
                val b=s.bounds
                val dx=when(mode) { 0->g.bounds.l-b.l;1->g.cx-(b.l+b.r)/2;2->g.bounds.r-b.r;else->0.0 }
                val dy=when(mode) { 3->g.bounds.t-b.t;4->g.cy-(b.t+b.b)/2;5->g.bounds.b-b.b;else->0.0 }
                InkGroup(listOf(s)).transform(dx,dy,1.0,0.0,::uid).strokes.single()
            })
        }
    }
    fun adjust(scale:Double=1.0,degrees:Double=0.0) {
        val target=copy() ?: return
        transform(target,0.0,0.0,scale,degrees,false)
    }
    fun paste(source:InkGroup) {
        if(!idle) return
        val cam=camera()
        var area=cam.area()
        if(session.pdf!=null) {
            val box=pageBox()
            area=Box(max(area.l,box.l),max(area.t,box.t),min(area.r,box.r),min(area.b,box.b))
            if(area.r<=area.l || area.b<=area.t) { error("请先将 PDF 页面移回可见区域");return }
        }
        val b=source.bounds
        val scale=minOf(1.0,.8*(area.r-area.l)/(b.r-b.l),.8*(area.b-area.t)/(b.b-b.t))
        val offset=min(16*density/cam.scale,.05*min(area.r-area.l,area.b-area.t))
        transform(source,(area.r+area.l)*.5+offset-source.cx,(area.b+area.t)*.5+offset-source.cy,scale,0.0,true)
    }
    private fun trace(x:Float,y:Float) {
        val c=camera()
        val p=c.world(x,y)
        if(rectangle && contour.isNotEmpty()) {
            val a=contour.first()
            contour.clear()
            contour.addAll(listOf(a,Dot(p.x,a.y),p,Dot(a.x,p.y)))
            outline.rewind()
            outline.addRect(min(startX,x),min(startY,y),max(startX,x),max(startY,y),Path.Direction.CW)
            return
        }
        if(contour.size>=2048) return
        if(contour.isEmpty()) outline.moveTo(x,y)
        else {
            val prev=contour.last()
            if(hypot(p.x-prev.x,p.y-prev.y)*c.scale<2*density) return
            outline.lineTo(x,y)
        }
        contour.add(p)
    }
    private fun begin(e:MotionEvent) {
        pointer=e.getPointerId(0)
        startX=e.x; startY=e.y
        val box=picked?.let { rect(camera(),it) }
        mode=when {
            box!=null && hypot(e.x-box.right,e.y-box.bottom)<min(18*density,.33f*min(box.width(),box.height())) -> Mode.TURN
            box?.contains(e.x,e.y)==true -> Mode.MOVE
            else -> Mode.TRACE
        }
        if(mode==Mode.TRACE) {
            group(null)
            trace(e.x,e.y)
        } else {
            val c=camera()
            val selected=picked!!.strokes.mapTo(hashSetOf()) { it.id }
            val others=listOf(session.below,session.ink(slot) ?: session.space,session.above).flatMap { it.query(c.area()) }
                .asSequence().filterNot { it.id in selected }.take(200).map { it.bounds }.toList()
            targetsX=listOf(c.w/2f)+others.flatMap { listOf(c.sx(it.l),c.sx(it.r),c.sx((it.l+it.r)/2)) }
            targetsY=listOf(c.h/2f)+others.flatMap { listOf(c.sy(it.t),c.sy(it.b),c.sy((it.t+it.b)/2)) }
            ghost(picked)
        }
        session.penDown=true
    }
    private fun change(x:Float,y:Float) {
        when(mode) {
            Mode.TRACE -> trace(x,y)
            Mode.MOVE -> {
                dx=x-startX;dy=y-startY
                val g=picked ?: return
                if(snap && hypot(dx,dy)>4*density) {
                    val c=camera()
                    fun match(a:List<Float>,b:List<Float>):Pair<Float?,Float> {
                        var limit=5*density
                        var guide:Float?=null;var delta=0f
                        for(p in a) for(q in b) if(abs(q-p)<limit) {
                            limit=abs(q-p);delta=q-p;guide=q
                        }
                        return guide to delta
                    }
                    val horizontal=match(listOf(c.sx(g.cx)+dx,c.sx(g.bounds.l)+dx,c.sx(g.bounds.r)+dx),targetsX)
                    val vertical=match(listOf(c.sy(g.cy)+dy,c.sy(g.bounds.t)+dy,c.sy(g.bounds.b)+dy),targetsY)
                    guideX=horizontal.first;guideY=vertical.first
                    dx+=horizontal.second;dy+=vertical.second
                }
            }
            Mode.TURN -> {
                val g=picked ?: return
                val c=camera()
                val cx=c.sx(g.cx); val cy=c.sy(g.cy)
                val a=startX-cx;val b=startY-cy
                val u=x-cx;val v=y-cy
                ratio=(hypot(u,v)/max(hypot(a,b),1f)).coerceIn(.1f,10f)
                angle=Math.toDegrees((atan2(v,u)-atan2(b,a)).toDouble()).toFloat()
            }
            Mode.IDLE -> Unit
        }
    }
    private fun complete() {
        if(mode==Mode.TRACE) {
            val polygon=if(contour.size>=3) Lasso(contour.toList()) else null
            finishGesture()
            if(polygon!=null) compute(false,null) { session.selectObjects(polygon,slot) }
        } else {
            val target=picked
            val k=camera().scale
            val x=dx/k;val y=dy/k;val zoom=ratio.toDouble();val turn=angle.toDouble()
            val moved=hypot(dx,dy)>2*density || abs(zoom-1)>.01 || abs(turn)>.5
            finishGesture()
            if(target!=null && moved) transform(target,x,y,zoom,turn,false)
        }
    }
    /** Return false for two-finger navigation and for normal finger panning. */
    fun touch(e:MotionEvent,eligible:Boolean):Boolean {
        if(job?.isActive==true) return true
        if(e.actionMasked==MotionEvent.ACTION_DOWN) {
            finishGesture()
            if(!eligible) return false
            if(idle) begin(e)
            return true
        }
        if(!tracking) return false
        if(e.actionMasked==MotionEvent.ACTION_POINTER_DOWN) {
            finishGesture()
            return false
        }
        val i=e.findPointerIndex(pointer)
        if(i<0 || e.actionMasked==MotionEvent.ACTION_CANCEL ||
            (Build.VERSION.SDK_INT>=33 && e.flags and MotionEvent.FLAG_CANCELED!=0)) {
            finishGesture()
            return true
        }
        for(h in 0 until e.historySize) change(e.getHistoricalX(i,h),e.getHistoricalY(i,h))
        change(e.getX(i),e.getY(i))
        if(e.actionMasked==MotionEvent.ACTION_UP) complete()
        repaint()
        return true
    }
    fun draw(canvas:Canvas) {
        val c=camera()
        line.style=Paint.Style.STROKE
        line.pathEffect=dashed
        if(mode==Mode.TRACE) {
            canvas.drawPath(outline,line)
            if(contour.size>1) {
                val p=contour.last()
                canvas.drawLine(c.sx(p.x),c.sy(p.y),startX,startY,line)
            }
        }
        val g=picked ?: return
        guideX?.let { canvas.drawLine(it,0f,it,c.h.toFloat(),line) }
        guideY?.let { canvas.drawLine(0f,it,c.w.toFloat(),it,line) }
        val box=rect(c,g)
        canvas.save()
        canvas.translate(dx,dy)
        canvas.rotate(angle,c.sx(g.cx),c.sy(g.cy))
        canvas.scale(ratio,ratio,c.sx(g.cx),c.sy(g.cy))
        if(mode==Mode.MOVE || mode==Mode.TURN) {
            ribbons.forEach { it.draw(canvas,ink) }
            g.strokes.asSequence().filter { it.card!=null }.take(40).forEach { previewCard?.invoke(canvas,c,it) }
        }
        line.strokeWidth=1.6f*density/ratio
        canvas.drawRect(box,line)
        line.pathEffect=null
        line.style=Paint.Style.FILL
        canvas.drawCircle(box.right,box.bottom,6*density/ratio,line)
        line.strokeWidth=1.6f*density
        canvas.restore()
    }
}
