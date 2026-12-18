package cn.mojing.editor

import android.content.Context
import android.graphics.*
import android.os.Build
import android.view.*
import android.widget.FrameLayout
import cn.mojing.core.*
import cn.mojing.core.Camera
import cn.mojing.data.*
import kotlin.math.*

data class Brush(val pen:Pen=Pen.FOUNTAIN,val erase:Boolean=false,val argb:Int=0xff213451.toInt(),
                 val width:Float=2.4f,val opacity:Float=1f,val hand:Boolean=false,val lasso:Boolean=false)

/** Hardware recorded content and live input have separate display lists. */
class SheetView(context:Context,private val session:Session) : FrameLayout(context) {
    private val density=resources.displayMetrics.density
    private lateinit var cam:Camera
    private val history=InkTiles()
    private val lower=InkTiles(40)
    private val upper=InkTiles(40)
    private var pdf:PdfTiles?=null
    private val grid=Paint(Paint.ANTI_ALIAS_FLAG)
    private val paint=Paint(Paint.ANTI_ALIAS_FLAG)
    private var live:Ribbon?=null
    private var eraser=false
    private var active=-1
    private var isPen=false
    private var started=0L
    private var points=ArrayList<Dot>()
    private val hidden=mutableSetOf<String>()
    private var last:Dot?=null
    private var cursorX=0f
    private var cursorY=0f
    private var pan=false
    private var lastX=0f
    private var lastY=0f
    private var distance=0f
    private var ignoreUntilUp=false
    private var lastPen=0L
    private val penRadius get()=14f*density
    var brush=Brush()
        set(value) {
            if(field.lasso!=value.lasso) {
                if(field.lasso) lasso.clear() else cancelStroke()
                endObjectGesture()
            }
            field=value
        }
    var showInk=true
        set(value) {
            if (field==value) return
            field=value
            if (!value) { cancelStroke(); lasso.clear() }
            base.invalidate()
        }
    var options=Options()
    var paper=session.doc.paper
        set(value) { if (field!=value) { field=value; base.invalidate() } }
    var onZoom:(Float)->Unit={}
    var onError:(String)->Unit={}
    private var excerpts:ExcerptLayer?=null
    var clips:List<Excerpt> = emptyList()
        set(value) { if (value!=field) { field=value; base.invalidate() } }
    var selecting=false
        set(value) { if (field==value) return; if (!value) { gesture=0; selection=null; selectingFrom=null; overlay.invalidate() }; field=value }
    var exporting=false
        set(value) {
            if(field==value) return
            field=value
            if(value) {
                pan=false
                endObjectGesture()
                if(brush.lasso) lasso.clear()
            }
            exportStart=null
            exportDraft=null
            overlay.invalidate()
        }
    var exportArea:Box?=null
        set(value) { if(field!=value) { field=value; overlay.invalidate() } }
    var onArea:(Box)->Unit={}
    private var exportStart:Dot?=null
    private var exportDraft:Box?=null

    private fun exportTouch(e:MotionEvent) {
        // Consume both panes in export mode. Only the board can start a rectangle.
        if(session.pdf!=null) return
        val cancelled=e.actionMasked==MotionEvent.ACTION_CANCEL || e.pointerCount!=1 ||
            (Build.VERSION.SDK_INT>=33 && e.flags and MotionEvent.FLAG_CANCELED!=0)
        if(!cancelled) {
            val point=cam.world(e.x.coerceIn(0f,width.toFloat()),e.y.coerceIn(0f,height.toFloat()))
            when(e.actionMasked) {
                MotionEvent.ACTION_DOWN -> {
                    parent?.requestDisallowInterceptTouchEvent(true)
                    exportStart=point
                    exportDraft=null
                }
                MotionEvent.ACTION_MOVE,MotionEvent.ACTION_UP -> exportStart?.let { start ->
                    val b=Box.between(start,point)
                    exportDraft=b.takeIf { min(it.r-it.l,it.b-it.t)*cam.scale>=6*density }
                    if(e.actionMasked==MotionEvent.ACTION_UP) exportDraft?.let { exportArea=it; onArea(it) }
                }
            }
        }
        if(cancelled || e.actionMasked==MotionEvent.ACTION_UP) {
            exportStart=null
            exportDraft=null
            parent?.requestDisallowInterceptTouchEvent(false)
        }
        overlay.invalidate()
    }
    private fun drawExportArea(canvas:Canvas,b:Box) {
        val rect=RectF(cam.sx(b.l),cam.sy(b.t),cam.sx(b.r),cam.sy(b.b))
        canvas.save()
        canvas.clipOutRect(rect)
        canvas.drawColor(0x55213451)
        canvas.restore()
        paint.style=Paint.Style.STROKE
        paint.color=0xff3567a5.toInt()
        paint.strokeWidth=2*density
        canvas.drawRect(rect,paint)
        paint.style=Paint.Style.FILL
    }
    var onActive:()->Unit={}
    var onDrop:(Box,Float?,Float?)->Boolean={_,_,_->false}
    var onVisit:(Excerpt)->Unit={}
    var onDrag:(Float?,Float?)->Unit={_,_->}
    var onMove:(Excerpt)->Unit={}
    private var selection:Box?=null
    private var selectingFrom:Dot?=null
    private var gesture=0
    private var sx0=0f
    private var sy0=0f
    private var dragging:Excerpt?=null
    private var moving:Excerpt?=null
    private var highlight:Box?=null
    private val updateTiles:(Box?)->Unit={ region -> refresh(region) }
    private fun refresh(region:Box?) {
        if (region==null && brush.lasso) lasso.clear()
        if(region==null) { lower.dirty(null);upper.dirty(null) }
        history.dirty(region)
        base.invalidate()
    }
    private var ghosted:InkGroup?=null
    val lasso:InkLasso by lazy {
        InkLasso(session,density,{cam},{overlay.invalidate()},{ value ->
            ghosted?.let { old -> old.strokes.forEach { hidden.remove(it.id) }; history.dirty(old.bounds) }
            value?.let { g -> g.strokes.forEach { hidden.add(it.id) }; history.dirty(g.bounds) }
            ghosted=value
            base.invalidate()
        },{ onError(it) })
    }
    private var pendingFocus:Box?=null
    private val clearFocusBox=Runnable { highlight=null;overlay.invalidate() }
    fun locate(area:Box) {
        if (!::cam.isInitialized || width<=0 || height<=0) { pendingFocus=area;return }
        val fit=min(width*.78/(area.r-area.l),height*.68/(area.b-area.t))
        cam.pose=Pose((area.l+area.r)/2,(area.t+area.b)/2,(fit/cam.base).coerceIn(.08,8.0))
        changed()
        highlight=area
        overlay.invalidate()
        removeCallbacks(clearFocusBox)
        postDelayed(clearFocusBox,2200)
    }
    fun place(source:Document,box:Box,x:Float?,y:Float?):Excerpt? {
        if (!::cam.isInitialized || session.pdf!=null || session.state.value.error!=null) return null
        val position=IntArray(2)
        getLocationOnScreen(position)
        val u=if (x==null) width*.5f else x-position[0]
        val v=if (y==null) height*.5f else y-position[1]
        if (u !in 0f..width.toFloat() || v !in 0f..height.toFloat()) return null
        val drop=cam.world(u,v)
        val aspect=(box.b-box.t)/(box.r-box.l)
        val w=minOf(width*.65,height*.56/aspect,420.0*density)/cam.scale
        val h=w*aspect
        if(w !in 1.0..100000.0 || h !in .01..100000.0) return null
        return Excerpt(pdf=source.id,board=session.doc.id,title=source.name,page=source.page,
            crop=box,x=drop.x-w/2,y=drop.y-h/2,width=w)
    }
    private fun outline(canvas:Canvas,box:Box,flash:Boolean) {
        val r=RectF(cam.sx(box.l),cam.sy(box.t),cam.sx(box.r),cam.sy(box.b))
        paint.style=Paint.Style.FILL
        paint.color=if(flash) 0x55ffbc21 else 0x33406eb0
        canvas.drawRect(r,paint)
        paint.style=Paint.Style.STROKE
        paint.strokeWidth=2*density
        paint.color=if(flash) 0xffbe7e13.toInt() else 0xff3567a5.toInt()
        canvas.drawRect(r,paint)
        paint.style=Paint.Style.FILL
        if(!flash && selectingFrom==null) {
            val msg="拖到画布，或轻点放入"
            paint.textSize=13*density
            val w=paint.measureText(msg)+20*density
            val left=r.left.coerceIn(0f,max(0f,width-w))
            val top=if (r.top>34*density) r.top-32*density else min(height-30*density,r.bottom+3*density)
            canvas.drawRoundRect(left,top,left+w,top+28*density,5*density,5*density,paint)
            paint.color=Color.WHITE
            canvas.drawText(msg,left+10*density,top+19*density,paint)
        }
    }
    private fun endObjectGesture() {
        if(gesture==2) onDrag(null,null)
        gesture=0
        selectingFrom=null
        moving=null
        dragging=null
        base.invalidate()
        overlay.invalidate()
    }
    private fun objectTouch(e:MotionEvent,pen:Boolean):Boolean {
        if(e.actionMasked==MotionEvent.ACTION_DOWN) {
            onActive()
            sx0=e.x;sy0=e.y
            val p=cam.world(e.x,e.y)
            val hit=Box.between(p,p)
            if (session.pdf!=null && selecting) {
                if (selection?.touches(hit)==true) gesture=2
                else {
                    selection=null
                    selectingFrom=Dot(p.x.coerceIn(0.0,session.pageWidth.toDouble()),
                        p.y.coerceIn(0.0,session.pageHeight.toDouble()))
                    gesture=1
                }
            } else if(session.pdf==null && (!pen || brush.hand) && !brush.erase) {
                val clip=clips.lastOrNull { it.bounds.touches(hit) }
                if (clip!=null && (brush.hand || !options.finger || p.y>clip.y+clip.height)) {
                    gesture=3
                    dragging=clip
                }
            }
            if(gesture!=0) {
                parent?.requestDisallowInterceptTouchEvent(true)
                return true
            }
            return false
        }
        if (gesture==0) return false
        if (e.actionMasked==MotionEvent.ACTION_POINTER_DOWN) {
            if(gesture==1) selection=null
            endObjectGesture()
            return false
        }
        if (e.actionMasked==MotionEvent.ACTION_CANCEL ||
            (Build.VERSION.SDK_INT>=33 && e.flags and MotionEvent.FLAG_CANCELED!=0)) {
            if(gesture==1) selection=null
            endObjectGesture()
            return true
        }
        val dx=e.x-sx0
        val dy=e.y-sy0
        val moved=hypot(dx,dy)>5*density
        val done=e.actionMasked==MotionEvent.ACTION_UP
        when(gesture) {
            1 -> {
                val p=cam.world(e.x,e.y)
                val b=Box.between(requireNotNull(selectingFrom),
                    Dot(p.x.coerceIn(0.0,session.pageWidth.toDouble()),p.y.coerceIn(0.0,session.pageHeight.toDouble())))
                selection=if((b.r-b.l)*cam.scale>=6*density && (b.b-b.t)*cam.scale>=6*density) b else null
                overlay.invalidate()
            }
            2 -> if(!done && moved) {
                val loc=IntArray(2)
                getLocationOnScreen(loc)
                onDrag(e.x+loc[0],e.y+loc[1])
            } else if(done) selection?.let {
                val loc=IntArray(2)
                getLocationOnScreen(loc)
                val ok=if (moved) onDrop(it,e.x+loc[0],e.y+loc[1]) else onDrop(it,null,null)
                if(ok) selection=null
            }
            3 -> dragging?.let { original ->
                moving=original.copy(x=original.x+dx/cam.scale,y=original.y+dy/cam.scale)
                base.invalidate()
                if(done) {
                    if (!moved) onVisit(original) else onMove(requireNotNull(moving))
                }
            }
        }
        if(done) {
            parent?.requestDisallowInterceptTouchEvent(false)
            endObjectGesture()
        }
        return true
    }
    private val base=object:View(context) {
        override fun onDraw(canvas:Canvas) {
            if (!::cam.isInitialized) return
            canvas.drawColor(if (options.theme==Theme.NIGHT) 0xff1b2028.toInt() else 0xffe5eaf0.toInt())
            canvas.save()
            if (session.pdf!=null) {
                clipPaper(canvas)
                canvas.drawColor(Color.WHITE)
                pdf?.draw(canvas,cam)
            } else {
                drawPaper(canvas)
                excerpts?.draw(canvas,cam,clips,moving)
            }
            if (showInk) {
                if(session.below.size>0) lower.draw(canvas,cam,session.below,emptySet())
                history.draw(canvas,cam,session.space,hidden)
                if(session.above.size>0) upper.draw(canvas,cam,session.above,emptySet())
            }
            canvas.restore()
        }
    }
    private val overlay=object:View(context) {
        override fun onDraw(canvas:Canvas) {
            if (!::cam.isInitialized) return
            if(exporting) {
                if(session.pdf==null) (exportDraft ?: exportArea)?.let { drawExportArea(canvas,it) }
                return
            }
            highlight?.let { outline(canvas,it,true) }
            selection?.let { outline(canvas,it,false) }
            if (brush.lasso && showInk) lasso.draw(canvas)
            if (active<0) return
            if (eraser) {
                paint.color=0x88405c86.toInt()
                paint.style=Paint.Style.STROKE
                paint.strokeWidth=density
                canvas.drawCircle(cursorX,cursorY,penRadius,paint)
                paint.style=Paint.Style.FILL
            } else {
                canvas.save()
                clipPaper(canvas)
                live?.draw(canvas,paint)
                canvas.restore()
            }
        }
    }
    init {
        isClickable=true
        contentDescription="墨境书写区"
        addView(base,LayoutParams(-1,-1))
        addView(overlay,LayoutParams(-1,-1))
    }
    override fun onAttachedToWindow() {
        super.onAttachedToWindow()
        session.onChange=updateTiles
        if(session.pdf==null) excerpts=ExcerptLayer(java.io.File(context.filesDir,"originals")) { base.postInvalidateOnAnimation() }
        session.pdf?.let {
            pdf=PdfTiles(it,session.page,session.pageWidth,session.pageHeight,
                { base.postInvalidateOnAnimation() },{ reason -> onError("页面渲染失败。$reason") })
        }
    }
    override fun onDetachedFromWindow() {
        cancelStroke()
        endObjectGesture()
        if (session.onChange===updateTiles) session.onChange=null
        removeCallbacks(clearFocusBox)
        excerpts?.close()
        excerpts=null
        history.dirty(null)
        lower.dirty(null);upper.dirty(null)
        pdf?.close()
        pdf=null
        if (brush.lasso) lasso.clear()
        super.onDetachedFromWindow()
    }
    override fun onSizeChanged(w:Int,h:Int,ow:Int,oh:Int) {
        super.onSizeChanged(w,h,ow,oh)
        if (w<=0 || h<=0) return
        cancelStroke()
        exportStart=null
        exportDraft=null
        val fit=if (session.pdf!=null)
            min(w.toDouble()/session.pageWidth,h.toDouble()/session.pageHeight)*.96
        else density.toDouble()
        cam=Camera(w,h,fit,session.pose ?: session.reset)
        val target=pendingFocus
        pendingFocus=null
        if(target!=null) locate(target) else changed()
    }
    private fun changed() {
        if (brush.lasso) lasso.clear()
        session.moved(cam.pose)
        session.request(cam.area())
        onZoom(cam.pose.zoom.toFloat())
        base.invalidate()
    }
    fun visitBookmark(item:Bookmark):Boolean {
        if (session.doc.kind==Kind.PDF || item.doc!=session.doc.id ||
            !::cam.isInitialized || active>=0 || session.penDown) return false
        highlight=null
        overlay.invalidate()
        cam.pose=item.pose
        changed()
        session.flush()
        return true
    }
    fun reset() {
        if (!::cam.isInitialized || active>=0 || session.penDown) return
        cam.pose=session.reset
        changed()
    }
    fun zoom(factor:Double) {
        if (!::cam.isInitialized || active>=0 || session.penDown) return
        cam.move(width/2f,height/2f,width/2f,height/2f,factor)
        changed()
    }
    private fun clipPaper(canvas:Canvas) {
        if (session.pdf!=null) canvas.clipRect(cam.sx(0.0),cam.sy(0.0),
            cam.sx(session.pageWidth.toDouble()),cam.sy(session.pageHeight.toDouble()))
    }
    private fun drawPaper(canvas:Canvas) {
        canvas.drawColor(if (paper==Paper.CREAM) 0xfff9f2dc.toInt() else 0xfffdfdfc.toInt())
        if (paper==Paper.CREAM || paper==Paper.PLAIN) return
        grid.color=if (paper==Paper.DOTS) 0xffcad3df.toInt() else 0xffdce4ed.toInt()
        grid.strokeWidth=max(1f,density*.45f)
        var step=(if (paper==Paper.LINES) 32.0 else 24.0)*cam.scale
        while (step<12*density) step*=2
        while (step>100*density) step/=2
        val x0=((width*.5-cam.pose.x*cam.scale)%step+step)%step
        val y0=((height*.5-cam.pose.y*cam.scale)%step+step)%step
        var y=y0
        while (y<height) {
            if (paper==Paper.DOTS) {
                var x=x0
                while (x<width) {
                    canvas.drawCircle(x.toFloat(),y.toFloat(),density*.95f,grid)
                    x+=step
                }
            } else canvas.drawLine(0f,y.toFloat(),width.toFloat(),y.toFloat(),grid)
            y+=step
        }
        if (paper==Paper.GRID) {
            var x=x0
            while (x<width) { canvas.drawLine(x.toFloat(),0f,x.toFloat(),height.toFloat(),grid); x+=step }
        }
    }
    private fun start(e:MotionEvent,i:Int,stylus:Boolean) {
        if (session.state.value.loading || session.state.value.error!=null) return
        val p=cam.world(e.getX(i),e.getY(i))
        if (session.pdf!=null && (p.x !in 0.0..session.pageWidth.toDouble() ||
                    p.y !in 0.0..session.pageHeight.toDouble())) return
        active=e.getPointerId(i)
        session.penDown=true
        isPen=stylus
        started=e.eventTime
        eraser=brush.erase || e.getToolType(i)==MotionEvent.TOOL_TYPE_ERASER ||
            e.buttonState and MotionEvent.BUTTON_STYLUS_PRIMARY != 0
        if (!eraser) {
            val opacity=brush.opacity*(when(brush.pen) {
                Pen.MARKER -> .33f
                Pen.PENCIL -> .68f
                else -> 1f
            })
            val tip=Tip(brush.pen,(brush.argb and 0xffffff) or ((255*opacity).roundToInt() shl 24),
                (brush.width * (if (session.pdf!=null) .65f else 1f) *
                    (if (brush.pen==Pen.MARKER) 5f else 1f)).coerceAtLeast(.01f))
            val origin=cam.world(0f,0f)
            live=Ribbon(tip,origin.x,origin.y,cam.scale)
        }
        requestUnbufferedDispatch(e)
        sample(e,i)
    }
    private fun append(x:Float,y:Float,p:Float,time:Long,final:Boolean) {
        cursorX=x; cursorY=y
        val target=cam.world(x,y)
        val prev=last ?: target
        val smooth=if (final || eraser) 0f else options.smooth
        val dot=Dot(target.x+(prev.x-target.x)*smooth,target.y+(prev.y-target.y)*smooth,
            if (isPen && p.isFinite()) p.coerceIn(.02f,1f) else .6f,
            (time-started).coerceIn(0L,Int.MAX_VALUE.toLong()).toInt())
        if (eraser) {
            val radius=penRadius/cam.scale
            session.space.query(Box.between(prev,dot).expand(radius)).forEach {
                if (it.id !in hidden && it.hit(prev,dot,radius)) {
                    hidden.add(it.id)
                    history.dirty(it.bounds)
                    base.invalidate()
                }
            }
        } else {
            if (last!=null && hypot(prev.x-dot.x,prev.y-dot.y)*cam.scale<.15) return
            points.add(dot)
            live?.append(dot)
            if (points.size==InkCodec.LIMIT) {
                val ribbon=requireNotNull(live)
                session.draw(Stroke(uid(),ribbon.tip,points))
                points=arrayListOf(dot)
                live=Ribbon(ribbon.tip,cam.world(0f,0f).x,cam.world(0f,0f).y,cam.scale).also { it.append(dot) }
            }
        }
        last=dot
    }
    private fun sample(e:MotionEvent,i:Int,final:Boolean=false) {
        for (h in 0 until e.historySize) append(e.getHistoricalX(i,h),e.getHistoricalY(i,h),
            e.getHistoricalPressure(i,h),e.getHistoricalEventTime(h),false)
        append(e.getX(i),e.getY(i),e.getPressure(i),e.eventTime,final)
        overlay.invalidate()
    }
    private fun finish() {
        if (eraser) session.erase(hidden)
        else if (points.isNotEmpty()) session.draw(Stroke(uid(),requireNotNull(live).tip,points))
        hidden.clear()
        cancelStroke()
    }
    private fun cancelStroke() {
        if (active<0) return
        if (hidden.isNotEmpty()) {
            hidden.clear()
            history.dirty(null)
            base.invalidate()
        }
        session.penDown=false
        active=-1
        last=null
        points=ArrayList()
        live=null
        overlay.invalidate()
    }
    private fun navigation(e:MotionEvent,move:Boolean) {
        val multi=e.pointerCount>=2
        val fx=if (multi) (e.x+e.getX(1))*.5f else e.x
        val fy=if (multi) (e.y+e.getY(1))*.5f else e.y
        val d=if (multi) hypot(e.x-e.getX(1),e.y-e.getY(1)) else 0f
        if (move && pan) {
            val factor=if (distance>4 && d>4) (d/distance).toDouble() else 1.0
            cam.move(lastX,lastY,fx,fy,factor)
            changed()
        }
        lastX=fx; lastY=fy; distance=d; pan=true
    }
    override fun onTouchEvent(e:MotionEvent):Boolean {
        if (!::cam.isInitialized) return true
        if(exporting) { exportTouch(e); return true }
        val i=e.actionIndex
        val tool=e.getToolType(i)
        val stylus=tool==MotionEvent.TOOL_TYPE_STYLUS || tool==MotionEvent.TOOL_TYPE_ERASER
        if (brush.lasso && !selecting && showInk && session.currentLayer.editable) {
            if (e.actionMasked==MotionEvent.ACTION_DOWN) {
                onActive()
                pan=false
                ignoreUntilUp=false
                parent?.requestDisallowInterceptTouchEvent(true)
            }
            val eligible=stylus || tool==MotionEvent.TOOL_TYPE_MOUSE ||
                (tool==MotionEvent.TOOL_TYPE_FINGER && options.finger)
            if(lasso.touch(e,eligible)) {
                if(e.actionMasked==MotionEvent.ACTION_UP || e.actionMasked==MotionEvent.ACTION_CANCEL)
                    parent?.requestDisallowInterceptTouchEvent(false)
                return true
            }
        } else if (objectTouch(e,stylus)) return true
        when(e.actionMasked) {
            MotionEvent.ACTION_DOWN,MotionEvent.ACTION_POINTER_DOWN -> {
                if (e.actionMasked==MotionEvent.ACTION_DOWN) {
                    ignoreUntilUp=false; pan=false; cancelStroke()
                    parent?.requestDisallowInterceptTouchEvent(true)
                }
                if (stylus && !brush.lasso && !brush.hand && showInk && session.currentLayer.editable) {
                    cancelStroke(); pan=false; ignoreUntilUp=true
                    start(e,i,true)
                } else if (!ignoreUntilUp && !(active>=0 && isPen)) {
                    if (lastPen!=0L && e.eventTime-lastPen in 0L..250L && !stylus) { ignoreUntilUp=true; return true }
                    if (!stylus && tool!=MotionEvent.TOOL_TYPE_FINGER && tool!=MotionEvent.TOOL_TYPE_MOUSE) return true
                    if (e.pointerCount>1) { cancelStroke(); navigation(e,false) }
                    else if (showInk && session.currentLayer.editable && !brush.lasso && !brush.hand && (options.finger || tool==MotionEvent.TOOL_TYPE_MOUSE))
                        start(e,i,false)
                    else navigation(e,false)
                }
            }
            MotionEvent.ACTION_MOVE -> {
                if (active>=0) {
                    val index=e.findPointerIndex(active)
                    if (index>=0) sample(e,index) else cancelStroke()
                } else if (!ignoreUntilUp && pan) navigation(e,true)
            }
            MotionEvent.ACTION_POINTER_UP,MotionEvent.ACTION_UP -> {
                if (e.getPointerId(i)==active) {
                    if (Build.VERSION.SDK_INT>=33 && e.flags and MotionEvent.FLAG_CANCELED!=0) cancelStroke()
                    else { sample(e,i,true); finish() }
                    if (stylus) { lastPen=e.eventTime; ignoreUntilUp=true }
                }
                pan=false
                if (e.actionMasked==MotionEvent.ACTION_UP) {
                    parent?.requestDisallowInterceptTouchEvent(false)
                    session.flush()
                }
            }
            MotionEvent.ACTION_CANCEL -> { cancelStroke(); pan=false; ignoreUntilUp=true }
        }
        return true
    }
    override fun onGenericMotionEvent(event:MotionEvent):Boolean {
        if(exporting) return true
        if (event.actionMasked==MotionEvent.ACTION_SCROLL && ::cam.isInitialized && active<0) {
            val value=event.getAxisValue(MotionEvent.AXIS_VSCROLL)
            cam.move(event.x,event.y,event.x,event.y,1.12.pow(value.toDouble()))
            changed()
            return true
        }
        return super.onGenericMotionEvent(event)
    }
}
