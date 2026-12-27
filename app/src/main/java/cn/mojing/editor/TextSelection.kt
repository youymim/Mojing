package cn.mojing.editor

import android.graphics.*
import android.view.*
import cn.mojing.core.*
import cn.mojing.core.Camera
import cn.mojing.data.*
import kotlinx.coroutines.*
import kotlinx.coroutines.flow.MutableStateFlow
import kotlin.math.*

/** Long presses are armed only for navigation pointers. A normal pan or pinch stays in SheetView. */
class TextSelection(private val view:SheetView,private val session:Session,
                    private val invalidate:()->Unit) {
    val selected=MutableStateFlow<Passage?>(null)
    var hit:Passage?=null
        set(value) { if(field!==value) { field=value;invalidate() } }
    var source:Passage?=null
        set(value) { field=value;invalidate() }
    var drop:((Passage,Float,Float)->Boolean)?=null
    private val density=view.resources.displayMetrics.density
    private val paint=Paint(Paint.ANTI_ALIAS_FLAG)
    private var layout:TextPage?=null
    private var range=IntRange.EMPTY
    private var loading:Job?=null
    private val handler=android.os.Handler(view.context.mainLooper)
    private var pending:Runnable?=null
    private var startX=0f
    private var startY=0f
    private var drag=0
    private var fixed=0

    fun cancelPointer() {
        pending?.let(handler::removeCallbacks)
        pending=null
        if(drag==3) view.onDrag(null,null)
        drag=0
    }
    fun clear() {
        cancelPointer()
        loading?.cancel()
        selected.value=null
        layout=null
        invalidate()
    }
    private fun setRange(r:IntRange) {
        val value=layout?.passage(r) ?: return
        if(value.quads.size>MAX_CLIP_LINES || value.text.length>MAX_CLIP_TEXT) {
            view.onError("选区过长，请分段选择")
            return
        }
        range=r
        selected.value=value
        invalidate()
    }
    private fun select(page:Int,p:Dot,radius:Double) {
        clear()
        loading=CoroutineScope(Dispatchers.Main.immediate).launch {
            try {
                val result=PdfText(view.context.applicationContext,plan=session.plan).read(requireNotNull(session.pdf),page)
                result.warning?.let(view.onError)
                val text=result.layout ?: return@launch
                if(text.spans.isEmpty()) return@launch
                val at=text.nearest(p,radius)
                if(at==null) { view.onError("请长按文字位置");return@launch }
                layout=text
                setRange(text.word(at))
                view.performHapticFeedback(HapticFeedbackConstants.LONG_PRESS)
            } catch(e:CancellationException) { throw e }
            catch(e:Exception) { view.onError("选字失败。"+e.shortReason()) }
            catch(_:LinkageError) { view.onError("此 PDF 文字层暂不支持") }
        }
    }
    fun touch(e:MotionEvent,cam:Camera,frames:List<Frame>,eligible:Boolean):Boolean {
        if(e.pointerCount!=1 || e.actionMasked==MotionEvent.ACTION_CANCEL ||
            (android.os.Build.VERSION.SDK_INT>=33 && e.flags and MotionEvent.FLAG_CANCELED!=0)) {
            cancelPointer()
            return false
        }
        val value=selected.value
        val frame=frames.firstOrNull { it.page==value?.page }
        if(e.actionMasked==MotionEvent.ACTION_DOWN) {
            cancelPointer()
            loading?.cancel()
            startX=e.x
            startY=e.y
            if(value!=null && frame!=null) {
                val c=frame.camera(cam)
                fun distance(p:Dot)=frame.document(p).let { hypot(cam.sx(it.x)-e.x,cam.sy(it.y)-e.y) }
                val first=distance(value.quads.first().a)
                val last=distance(value.quads.last().c)
                val point=frame.local(cam.world(e.x,e.y))
                val inside=drop!=null && value.quads.any { it.bounds.touches(Box.between(point,point)) }
                val touchRadius=if(inside) min(10*density,hypot(c.sx(value.quads.first().a.x)-c.sx(value.quads.last().c.x),
                    c.sy(value.quads.first().a.y)-c.sy(value.quads.last().c.y))*.28f) else 17*density
                drag=when {
                    min(first,last)<touchRadius -> if(first<last) 1 else 2
                    inside -> 3
                    else -> 0
                }
                if(drag!=0) {
                    fixed=if(drag==1) range.last else range.first
                    view.onActive()
                    view.parent?.requestDisallowInterceptTouchEvent(true)
                    return true
                }
            }
            if(!eligible) return false
            val p=cam.world(e.x,e.y)
            val f=frames.firstOrNull { it.contains(p) } ?: return false
            pending=Runnable { select(f.page,f.local(p),18*density/cam.scale) }
            handler.postDelayed(requireNotNull(pending),ViewConfiguration.getLongPressTimeout().toLong())
        } else if(drag!=0) {
            val done=e.actionMasked==MotionEvent.ACTION_UP
            if(value!=null && frame!=null) {
                if(drag==3) {
                    if(done) {
                        if(drop?.invoke(value,e.rawX,e.rawY)==true) clear()
                    } else view.onDrag(e.rawX,e.rawY)
                } else {
                    val at=layout?.nearest(frame.local(cam.world(e.x,e.y)))
                    if(at!=null) setRange(min(at,fixed)..max(at,fixed))
                }
            }
            if(done) {
                cancelPointer()
                view.parent?.requestDisallowInterceptTouchEvent(false)
            }
            return true
        } else if(e.actionMasked==MotionEvent.ACTION_UP || hypot(e.x-startX,e.y-startY)>8*density) cancelPointer()
        return false
    }
    fun draw(canvas:Canvas,cam:Camera,frames:List<Frame>) {
        fun render(value:Passage,handles:Boolean) {
            val frame=frames.firstOrNull { it.page==value.page } ?: return
            canvas.save()
            with(frame.bounds) { canvas.clipRect(cam.sx(l),cam.sy(t),cam.sx(r),cam.sy(b)) }
            val c=frame.inkCamera(canvas,cam)
            paint.color=if(handles) 0x553568ad else 0x88ffba22.toInt()
            val path=Path()
            for(q in value.quads) {
                path.moveTo(c.sx(q.a.x),c.sy(q.a.y))
                path.lineTo(c.sx(q.b.x),c.sy(q.b.y))
                path.lineTo(c.sx(q.c.x),c.sy(q.c.y))
                path.lineTo(c.sx(q.d.x),c.sy(q.d.y))
                path.close()
            }
            canvas.drawPath(path,paint)
            if(handles) {
                paint.color=0xff285ca2.toInt()
                for(p in listOf(value.quads.first().a,value.quads.last().c))
                    canvas.drawCircle(c.sx(p.x),c.sy(p.y),7*density,paint)
            }
            canvas.restore()
        }
        source?.let { render(it,false) }
        hit?.let { render(it,false) }
        selected.value?.let { render(it,true) }
    }
}
