package cn.mojing.editor

import android.content.Context
import android.graphics.*
import android.os.Build
import android.os.SystemClock
import android.view.*
import android.widget.FrameLayout
import cn.mojing.core.*
import cn.mojing.core.Camera
import cn.mojing.data.*
import kotlin.math.*

private const val SIDE_KEYS=MotionEvent.BUTTON_STYLUS_PRIMARY or MotionEvent.BUTTON_STYLUS_SECONDARY

/** Hardware recorded content and live input have separate display lists. */
class SheetView(context:Context,private val session:Session) : FrameLayout(context) {
    internal var performance:cn.mojing.Performance?=null
    private var pendingTime=-1L
    private var pendingAction=0
    private val density=resources.displayMetrics.density
    private lateinit var cam:Camera
    private val history=InkTiles()
    private val lower=InkTiles(40)
    private val upper=InkTiles(40)
    private var pdf:PdfTiles?=null
    private var visible=emptyList<Frame>()
    private var neighbors=emptyList<Frame>()
    private var missing=emptyList<Int>()
    private var sourceFrame:Frame?=null
    val selectionPage get()=sourceFrame?.page ?: session.page
    private var swipeFrom:Pose?=null
    private var swipeX=0f
    private var swipeY=0f
    private val fragments=mutableListOf<Pair<Int,Stroke>>()
    private val grid=Paint(Paint.ANTI_ALIAS_FLAG)
    private val paint=Paint(Paint.ANTI_ALIAS_FLAG)
    private var live:Ribbon?=null
    private var eraser=false
    private var draftContact=false
    private var fingerHint=false
    private var previewed=mutableListOf<Pair<Int,Stroke>>()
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
    private val taps=FingerTaps(8f*density)
    private var rubber=Eraser()
    private val penRadius get()=rubber.radius*density
    private val preview=Path()

    private val shapes=ShapeTool(session,density)
    private val timer=android.os.Handler(android.os.Looper.getMainLooper())
    private var still:Dot?=null
    private val recognize=Runnable {
        if(active>=0 && !eraser && !shapes.active && options.recognize && fragments.isEmpty() &&
            shapes.recognize(cam,visible,points,requireNotNull(live).tip,Dot(cursorX.toDouble(),cursorY.toDouble())))
            overlay.invalidate()
    }
    fun applyShapeStyle() {
        if(!shapes.restyle(brush)) onError("请先点选一个图形")
        overlay.invalidate()
    }
    var brush=Brush()
        set(requested) {
            val value=if(requested.erase && (requested.hand || requested.lasso || requested.shape!=null || requested.ruler))
                requested.copy(hand=false,lasso=false,shape=null,ruler=false) else requested
            if(field==value) return
            if(value.erase && !field.erase) {
                fingerHint=false
                selecting=false
                textSelection.cancelPointer()
                endObjectGesture()
                if(study.mode!=StudyMode.OFF && study.mode!=StudyMode.SKETCH) study.select(StudyMode.OFF)
            }
            if(field.shape!=value.shape || field.ruler!=value.ruler || field.hand!=value.hand || field.erase!=value.erase) {
                cancelStroke()
                shapes.clear()
            }
            overlay.invalidate()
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
            if (!value) { cancelHover();cancelStroke(); lasso.clear(); shapes.clear() }
            overlay.invalidate()
            base.invalidate()
        }
    var options=Options()
        set(value) {
            if(field.tools.hoverMenu && !value.tools.hoverMenu) cancelHover()
            field=value
        }
    var diagram=Diagram()
        set(value) { if(field!==value) { field=value; base.invalidate() } }
    var style:BoardStyle?=null
        set(value) { if(field!=value) { field=value; base.invalidate() } }
    var paper=session.doc.paper
        set(value) { if (field!=value) { field=value; base.invalidate() } }
    var onZoom:(Float)->Unit={}
    var onError:(String)->Unit={}
    private var cards:CardCache?=null
    var clips:List<Excerpt> = emptyList()
        set(value) { if (value!=field) { field=value; base.invalidate() } }
    var selecting=false
        set(value) { if (field==value) return; if (!value) { gesture=0; selection=null; selectingFrom=null; overlay.invalidate() }; field=value }
    var exporting=false
        set(value) {
            if(field==value) return
            field=value
            if(value) {
                cancelStroke()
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
    var onPalette:(Float,Float)->Unit={_,_->}
    private var actionGesture=false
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
        if (region==null && brush.lasso && !session.keepingSelection) lasso.clear()
        session.keepingSelection=false
        if(region==null) { lower.dirty(null);upper.dirty(null) }
        overlay.invalidate()
        history.dirty(region)
        base.invalidate()
    }
    private var ghosted:InkGroup?=null
    val lasso:InkLasso by lazy {
        InkLasso(session,density,{lasso.paper?.camera(cam) ?: cam},{overlay.invalidate()},{ value ->
            ghosted?.let { old -> old.strokes.forEach { hidden.remove(it.id) }; history.dirty(old.bounds) }
            value?.let { g -> g.strokes.forEach { hidden.add(it.id) }; history.dirty(g.bounds) }
            lower.dirty(null);upper.dirty(null)
            ghosted=value
            base.invalidate()
        },{ onError(it) }).also {
            it.previewCard={ canvas,c,s ->
                val a=c.area()
                drawCard(canvas,requireNotNull(s.card),cards?.get(s,c.scale),a.l,a.t,c.scale,true)
            }
        }
    }
    private var pendingFocus:Box?=null
    private val clearFocusBox=Runnable { highlight=null;textSelection.source=null;overlay.invalidate() }
    fun locate(targetBox:Box,text:Passage?=null) {
        val area=if(session.pdf==null) targetBox else session.index.paper(session.page).display(targetBox)
        if (!::cam.isInitialized || width<=0 || height<=0) { pendingFocus=targetBox;return }
        val fit=min(width*.78/(area.r-area.l),height*.68/(area.b-area.t))
        cam.pose=Pose((area.l+area.r)/2,(area.t+area.b)/2,(fit/cam.base).coerceIn(.08,8.0))
        changed()
        textSelection.source=text
        highlight=area.takeIf { text==null }
        overlay.invalidate()
        removeCallbacks(clearFocusBox)
        postDelayed(clearFocusBox,2200)
    }
    fun insertionBox():Box {
        val area=cam.area()
        if(session.pdf==null) return area
        val f=visible.firstOrNull { it.page==session.page } ?: error("请先移到目标页面")
        return f.local(Box(max(area.l,f.x),max(area.t,f.y),min(area.r,f.bounds.r),min(area.b,f.bounds.b)))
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
    fun placeText(source:Document,value:Passage,x:Float,y:Float):Excerpt? {
        if(!::cam.isInitialized || !isAttachedToWindow || session.pdf!=null || session.state.value.error!=null) return null
        val pos=IntArray(2)
        getLocationOnScreen(pos)
        val u=x-pos[0]
        val v=y-pos[1]
        if(u !in 0f..width.toFloat() || v !in 0f..height.toFloat()) return null
        val center=cam.world(u,v)
        val w=(width*.72/cam.scale).coerceIn(180.0,480.0)
        return try {
            val clip=Excerpt(pdf=source.id,board=session.doc.id,title=source.name,page=value.page,
                crop=value.bounds,x=center.x-w/2,y=center.y,width=w,original=value.text,
                content=value.text,coordinates=value.coordinates(),textHeight=1.0).withText(value.text)
            clip.copy(y=center.y-clip.height/2)
        } catch(e:IllegalArgumentException) { onError("无法放入，请缩短选区");null }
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
                    val frame=visible.firstOrNull { it.contains(p) } ?: return true
                    sourceFrame=frame
                    selectingFrom=p
                    gesture=1
                }
            } else if(session.pdf==null && (!pen || brush.hand) && !brush.erase) {
                val candidate=sequenceOf(session.above,session.space,session.below)
                    .flatMap { it.query(hit).asReversed().asSequence() }
                    .firstOrNull { it.card?.source!=null && it.card?.contains(p)==true }
                val clip=candidate?.excerpt(session.doc.id) ?: if(session.space.size+session.above.size+session.below.size==0)
                    clips.lastOrNull { it.bounds.touches(hit) } else null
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
                    requireNotNull(sourceFrame).clamp(p))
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
                val f=requireNotNull(sourceFrame)
                val b=f.local(it)
                val cropped=Box(max(0.0,b.l),max(0.0,b.t),min(b.r,f.paper.raw.width.toDouble()),min(b.b,f.paper.raw.height.toDouble()))
                if(cropped.l>=cropped.r || cropped.t>=cropped.b || session.plan.byId.getValue(f.page).source<0) {
                    onError("请框选原文区域");endObjectGesture();return true
                }
                val ok=if (moved) onDrop(cropped,e.x+loc[0],e.y+loc[1]) else onDrop(cropped,null,null)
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
                pdf?.draw(canvas,cam,visible,neighbors,missing)
                drawTemplatePaper(canvas,session,cam,visible,paper,style)
                if(showInk) for(frame in visible) {
                    val ink=session.ink(frame.page) ?: continue
                    if(ink.size==0 && diagram.paths.isEmpty()) continue
                    canvas.save()
                    clipPaper(canvas,frame)
                    val local=frame.inkCamera(canvas,cam)
                    diagram.draw(canvas,frame.page,local.area(),local.scale)
                    history.draw(canvas,local,ink,hidden,frame.page)
                    canvas.restore()
                }
            } else {
                drawPaper(canvas,paper,cam.area(),BoardSize(width,height,cam.scale),style)
                diagram.draw(canvas,0,cam.area(),cam.scale)
                moving?.let {
                    val b=it.bounds
                    grid.style=Paint.Style.STROKE
                    grid.strokeWidth=2*density
                    grid.color=0xff36689c.toInt()
                    canvas.drawRect(cam.sx(b.l),cam.sy(b.t),cam.sx(b.r),cam.sy(b.b),grid)
                    grid.style=Paint.Style.FILL
                }
            }
            if (showInk && session.pdf==null) {
                if(session.below.size>0) lower.draw(canvas,cam,session.below,hidden)
                history.draw(canvas,cam,session.space,hidden)
                if(session.above.size>0) upper.draw(canvas,cam,session.above,hidden)
            }
            canvas.restore()
        }
    }
    // A large board can have thousands of paths even in a single screen. Cache the
    // background only during a burst of writing. Moving the camera always drops it.
    private val releaseSurface=Runnable {
        if(base.layerType!=LAYER_TYPE_NONE) base.setLayerType(LAYER_TYPE_NONE,null)
    }
    private fun stopSurface() {
        removeCallbacks(releaseSurface)
        releaseSurface.run()
    }
    private fun holdSurface() {
        if(session.pdf!=null || session.lens.open || !isHardwareAccelerated ||
            session.space.size<512 || width.toLong()*height !in 1L..8000000L) return
        removeCallbacks(releaseSurface)
        if(base.layerType!=LAYER_TYPE_HARDWARE) base.setLayerType(LAYER_TYPE_HARDWARE,null)
    }
    private val updateRegion:(Int,Box)->Unit={ page,b ->
        if(brush.lasso) lasso.clear()
        overlay.invalidate()
        history.dirty(b,page)
        base.invalidate()
    }
    internal val study:StudyLayer by lazy { StudyLayer(session,{ overlay.invalidate() },{ onError(it) }) }
    private fun snapshot(area:Box):Bitmap {
        val k=min(1.0,960.0/max(area.r-area.l,area.b-area.t))
        val image=Bitmap.createBitmap(ceil((area.r-area.l)*k).toInt().coerceIn(1,960),
            ceil((area.b-area.t)*k).toInt().coerceIn(1,960),Bitmap.Config.ARGB_8888)
        val target=Canvas(image)
        target.scale(k.toFloat(),k.toFloat())
        target.translate(-area.l.toFloat(),-area.t.toFloat())
        base.draw(target)
        return image
    }
    val textSelection by lazy { TextSelection(this,session) { overlay.invalidate() } }
    private val overlay:View=object:View(context) {
        override fun onDraw(canvas:Canvas) {
            if (!::cam.isInitialized) return
            if(pendingTime>=0L) {
                performance?.draw(pendingAction,SystemClock.uptimeMillis()-pendingTime)
                pendingTime=-1
            }
            if(exporting) {
                if(session.pdf==null) (exportDraft ?: exportArea)?.let { drawExportArea(canvas,it) }
                return
            }
            study.draw(canvas,cam,visible,brush)
            if(session.pdf!=null) textSelection.draw(canvas,cam,visible)
            highlight?.let { outline(canvas,it,true) }
            selection?.let { outline(canvas,it,false) }
            if (brush.lasso && showInk) {
                canvas.save()
                lasso.paper?.inkCamera(canvas,cam)
                lasso.draw(canvas)
                canvas.restore()
            }
            if(showInk && !selecting && !brush.lasso && !brush.hand && !brush.erase) shapes.draw(canvas,cam,visible,brush)
            if(hoverRing && hoverAllowed()) {
                hoverPaint.color=0xc0ffffff.toInt()
                hoverPaint.strokeWidth=3*density
                canvas.drawCircle(hoverX,hoverY,11*density,hoverPaint)
                hoverPaint.color=0xff12665c.toInt()
                hoverPaint.strokeWidth=1.5f*density
                canvas.drawCircle(hoverX,hoverY,11*density,hoverPaint)
            }
            if (active<0 || shapes.active) return
            if (eraser) {
                paint.color=0x88405c86.toInt()
                paint.style=Paint.Style.STROKE
                paint.strokeWidth=density
                if(rubber.mode==EraseMode.RECT || rubber.mode==EraseMode.FREE) {
                    canvas.drawPath(preview,paint)
                    paint.color=0x30405c86
                    paint.style=Paint.Style.FILL
                    canvas.drawPath(preview,paint)
                } else {
                    canvas.drawCircle(cursorX,cursorY,penRadius,paint)
                    paint.strokeCap=Paint.Cap.ROUND
                    paint.strokeJoin=Paint.Join.ROUND
                    paint.strokeWidth=penRadius*2
                    paint.color=0x40405c86
                    canvas.drawPath(preview,paint)
                }
                paint.style=Paint.Style.FILL
            } else {
                if(session.pdf==null) live?.drawLive(canvas,paint,points)
                else for(frame in visible) {
                    canvas.save()
                    clipPaper(canvas,frame)
                    live?.drawLive(canvas,paint,points)
                    canvas.restore()
                }
            }
        }
    }
    init {
        isClickable=true
        contentDescription="墨境书写区"
        addView(base,LayoutParams(-1,-1))
        addView(overlay,LayoutParams(-1,-1))
    }
    private val pageChanged:()->Unit={
        if(::cam.isInitialized && width>0 && height>0) {
            selection=null
            highlight=null
            endObjectGesture()
            val size=session.index.spread(session.page).size
            cam=Camera(width,height,size.fit(width,height),session.pose ?: session.reset)
            changed()
        }
    }
    override fun onAttachedToWindow() {
        super.onAttachedToWindow()
        session.onPenKey=keyHandler
        session.onChange=updateTiles
        session.onRegion=updateRegion
        cards=CardCache(context,{ s ->
            for(tiles in listOf(lower,history,upper)) tiles.dirty(s.bounds)
            base.postInvalidateOnAnimation()
        },{onError(it)},session::preview)
        for(tiles in listOf(lower,history,upper)) tiles.cards=cards
        session.onFailure={ reason -> onError(reason) }
        session.pdf?.let {
            session.onPage=pageChanged
            pdf=PdfTiles(it,{ base.postInvalidateOnAnimation() },{ reason -> onError("页面渲染失败。$reason") },{ n,size ->
                session.index[n]=size
                if(::cam.isInitialized && !session.penDown && n in missing) layoutPages()
            },session.plan,session.access)
            if(::cam.isInitialized) pageChanged()
        }
    }
    override fun onWindowVisibilityChanged(visibility:Int) {
        super.onWindowVisibilityChanged(visibility)
        if(!::cam.isInitialized) return
        if(visibility==VISIBLE) {
            base.invalidate()
            overlay.invalidate()
        } else {
            cancelHover()
            heldKey=null
            pendingTime=-1L
            stopSurface()
            removeCallbacks(resumePdf)
            resumeAt=0L
            pdf?.trim()
            cards?.trim()
            history.dirty(null);lower.dirty(null);upper.dirty(null)
        }
    }
    override fun onDetachedFromWindow() {
        stopSurface()
        cancelHover()
        heldKey=null
        if(session.onPenKey===keyHandler) session.onPenKey=null
        if(session.studyHistory===study) study.select(StudyMode.OFF)
        cancelStroke()
        endObjectGesture()
        taps.cancel()
        if(session.onRegion===updateRegion) session.onRegion=null
        if (session.onChange===updateTiles) { session.onChange=null;session.onFailure=null }
        if(session.onPage===pageChanged) { session.onPage=null; session.onFailure=null }
        removeCallbacks(clearFocusBox)
        cards?.close()
        cards=null
        for(tiles in listOf(lower,history,upper)) tiles.cards=null
        history.dirty(null)
        lower.dirty(null);upper.dirty(null)
        removeCallbacks(resumePdf)
        resumeAt=0L
        pdf?.close()
        pdf=null
        if (brush.lasso) lasso.clear()
        textSelection.clear()
        super.onDetachedFromWindow()
    }
    override fun onSizeChanged(w:Int,h:Int,ow:Int,oh:Int) {
        super.onSizeChanged(w,h,ow,oh)
        session.lens.end()
        if (w<=0 || h<=0) return
        cancelStroke()
        shapes.reset()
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
    private fun changed(drag:Boolean=false) {
        if(base.layerType!=LAYER_TYPE_NONE) stopSurface()
        if (brush.lasso) lasso.clear()
        if(session.pdf!=null) layoutPages(drag)
        else {
            session.moved(cam.pose)
            session.viewport.value=cam.area()
            session.request(cam.area())
            overlay.invalidate()
            base.invalidate()
        }
        onZoom(cam.pose.zoom.toFloat())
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
    fun reading(mode:Reading) {
        if(session.pdf==null || session.penDown || !::cam.isInitialized) return
        session.mode.value=mode
        selection=null
        changed()
        session.flush()
    }
    fun fitWidth() {
        if(session.pdf==null || session.penDown || !::cam.isInitialized) return
        val zoom=(width*.96/session.pageWidth/cam.base).coerceIn(.08,48.0)
        cam.pose=cam.pose.copy(x=session.reset.x,zoom=zoom)
        changed()
    }
    private var resumeAt=0L
    private val resumePdf=object:Runnable {
        override fun run() {
            val remaining=resumeAt-SystemClock.uptimeMillis()
            if(remaining>0) postDelayed(this,remaining) else {
                resumeAt=0L
                pdf?.setMoving(false)
            }
        }
    }
    private fun layoutPages(drag:Boolean=false) {
        val mode=session.mode.value
        val index=session.index
        val pending=mutableListOf<Int>()
        val startPage=session.page
        var area=cam.area()
        var frames=index.layout(startPage,mode,area) { pending.add(it) }
        if(mode.continuous) {
            val closest=frames.minBy { f ->
                val b=f.bounds
                if(mode.vertical) abs(cam.pose.y-cam.pose.y.coerceIn(b.t,b.b))
                else abs(cam.pose.x-cam.pose.x.coerceIn(b.l,b.r))
            }
            if(session.plan.group(closest.page)!=session.plan.group(session.page)) {
                val base=index.spread(closest.page).size.fit(width,height)
                val local=cam.pose.copy(x=cam.pose.x-closest.x,y=cam.pose.y-closest.y,zoom=(cam.scale/base).coerceIn(.08,48.0))
                session.anchor(closest.page,local)
                cam=Camera(width,height,base,local)
                selection=null
                highlight=null
            }
        }
        // Leave the last line reachable, but never lose the document off screen.
        val spread=index.spread(session.page)
        val page=spread.size
        val w=page.width.toDouble()
        val h=page.height.toDouble()
        // A single timer also covers cancellations and a finger held motionless.
        // Resume immediately when zoom or a divider makes the viewport narrower.
        val wide=deferNeighborWork(mode,cam,page)
        if(drag && isAttachedToWindow && wide) {
            if(resumeAt==0L) {
                pdf?.setMoving(true)
                postDelayed(resumePdf,150L)
            }
            resumeAt=SystemClock.uptimeMillis()+150L
        } else if(resumeAt!=0L && !wide) {
            removeCallbacks(resumePdf)
            resumeAt=0L
            pdf?.setMoving(false)
        }
        val padX=min(w*.5,width*.5/cam.scale)
        val padY=min(h*.5,height*.5/cam.scale)
        fun bound(v:Double,length:Double,pad:Double,axis:Boolean):Double {
            val inset=if(drag) pad else 0.0
            val low=if(axis && session.plan.next(session.page,-1)>=0) -8.0 else inset
            val high=if(axis && session.plan.next(session.page,1)>=0) length+8 else length-inset
            return v.coerceIn(low,high)
        }
        val p=cam.pose
        cam.pose=p.copy(x=spread.x+bound(p.x-spread.x,w,padX,mode.continuous && !mode.vertical),
            y=spread.y+bound(p.y-spread.y,h,padY,mode.continuous && mode.vertical))
        if(startPage!=session.page || p!=cam.pose) {
            pending.clear()
            area=cam.area()
            frames=index.layout(session.page,mode,area) { pending.add(it) }
        }
        val (shown,near)=frames.partition {
            (mode.continuous || session.plan.group(it.page)==session.plan.group(session.page)) && it.bounds.touches(area)
        }
        visible=shown
        if(brush.lasso && !session.penDown) lasso.paper=shown.find { it.page==session.page }
        neighbors=near
        missing=pending
        session.moved(cam.pose)
        session.requestPdf(visible.associate { frame ->
            val b=frame.bounds
            // Clip the query, not the original stroke. Moving in the gutter or outside
            // the paper must not make a previously loaded full page look incomplete.
            frame.page to frame.local(Box(max(area.l,b.l),max(area.t,b.t),min(area.r,b.r),min(area.b,b.b)))
        })
        base.invalidate()
        overlay.invalidate()
    }
    private fun clipPaper(canvas:Canvas,frame:Frame) {
        canvas.clipRect(cam.sx(frame.x),cam.sy(frame.y),cam.sx(frame.bounds.r),cam.sy(frame.bounds.b))
    }
    fun fitBoard(bounds:Box?) {
        if(!::cam.isInitialized || session.penDown) return
        if(bounds==null) { reset();return }
        val z=min(width*.86/(bounds.r-bounds.l),height*.86/(bounds.b-bounds.t))/cam.base
        // Stay within the safe editable zoom range. Extreme outliers use the overview.
        if(z<.08) session.wide.value=true else locate(bounds)
    }

    fun panBoard(x:Double,y:Double) {
        if(!::cam.isInitialized || session.penDown || session.pdf!=null) return
        cam.pose=cam.pose.copy(x=x.coerceIn(-1e10,1e10),y=y.coerceIn(-1e10,1e10))
        changed()
    }

    // Some pens send standalone KeyEvents, some only set buttonState, some send both.
    private data class Held(val code:Int,val action:PenAction)
    private var heldKey:Held?=null
    private val keyHandler:(KeyEvent?)->Boolean=::penKey
    override fun onWindowFocusChanged(hasWindowFocus:Boolean) {
        if(!hasWindowFocus) { heldKey=null;cancelHover() }
        super.onWindowFocusChanged(hasWindowFocus)
    }
    private fun invokePen(action:PenAction,x:Float,y:Float) {
        when(action) {
            PenAction.MENU -> {
                val at=IntArray(2)
                getLocationInWindow(at)
                onPalette(at[0]+x,at[1]+y)
            }
            PenAction.UNDO,PenAction.REDO -> if(showInk) session.history(action==PenAction.UNDO)
            else -> Unit
        }
    }
    internal fun penKey(e:KeyEvent?):Boolean {
        if(e==null) { heldKey=null;return false }
        if(e.action==KeyEvent.ACTION_UP) {
            if(heldKey?.code!=e.keyCode) return false
            heldKey=null
            return true
        }
        if(e.action!=KeyEvent.ACTION_DOWN) return false
        if(heldKey!=null || e.repeatCount>0) return heldKey?.code==e.keyCode
        if(!::cam.isInitialized || !showInk || exporting || selecting ||
            (study.mode!=StudyMode.OFF && study.mode!=StudyMode.SKETCH) ||
            session.access!=null || session.penDown || active>=0 || actionGesture) return false
        val keys=options.tools
        val action=when(e.keyCode) {
            KeyEvent.KEYCODE_STYLUS_BUTTON_PRIMARY -> keys.primary
            KeyEvent.KEYCODE_STYLUS_BUTTON_SECONDARY -> keys.secondary
            KeyEvent.KEYCODE_STYLUS_BUTTON_TERTIARY -> keys.tertiary
            KeyEvent.KEYCODE_STYLUS_BUTTON_TAIL -> keys.tail
            else -> return false
        }
        cancelHover()
        heldKey=Held(e.keyCode,action)
        performance?.key(e.keyCode)
        invokePen(action,width*.5f,height*.5f)
        return true
    }
    private fun rubber(e:MotionEvent,i:Int)=e.getToolType(i)==MotionEvent.TOOL_TYPE_ERASER ||
        e.buttonState and SIDE_KEYS!=0 ||
        (e.getToolType(i)==MotionEvent.TOOL_TYPE_STYLUS && heldKey?.action==PenAction.ERASE)

    private fun start(e:MotionEvent,i:Int,stylus:Boolean) {
        val temporary=stylus && rubber(e,i)
        val erase=brush.erase || temporary
        val draft=study.mode==StudyMode.SKETCH
        val p=cam.world(e.getX(i),e.getY(i))
        val handle=brush.ruler && !erase && shapes.handle(cam,e.getX(i),e.getY(i))
        val blocked=when {
            session.access!=null -> "此文档为只读，不能擦除"
            !showInk -> "批注已隐藏，请先显示批注"
            draft && !study.showDraft -> "请先显示草稿"
            !draft && !session.currentLayer.shown -> "当前图层已隐藏"
            !draft && session.currentLayer.locked -> "当前图层已锁定"
            session.state.value.error!=null -> "请先解决保存问题，再试一次"
            session.cutting && !erase -> "正在擦除，请稍后落笔"
            session.cutting && !session.coveredForCut() -> "已移动到新区域，请等待笔迹加载"
            session.state.value.loading && !session.cutting && (session.pdf==null || erase) ->
                "笔迹还在加载，请稍后再试"
            session.pdf!=null && !handle && visible.none { it.contains(p) } -> "请在页面内落笔"
            else -> null
        }
        if(blocked!=null) {
            if(erase || session.cutting) {
                EraserTrace.record { "未开始 $blocked" }
                onError(blocked)
            }
            return
        }
        if(erase) {
            if(brush.lasso) lasso.clear()
            shapes.clear()
            textSelection.cancelPointer()
            EraserTrace.record {
                val turn=visible.firstOrNull { it.contains(p) }?.paper?.turn ?: 0
                val r=brush.rubber.radius*density
                "落笔 ${brush.rubber.mode.label} 临时=$temporary 荧光=${brush.rubber.markersOnly} 草稿=$draft " +
                    "旋转=${turn*90} 比例=${cam.scale.toFloat()} 半径=${r}px→${(r/cam.scale).toFloat()}"
            }
        }
        active=e.getPointerId(i)
        session.penDown=true
        isPen=stylus
        started=e.eventTime
        eraser=erase
        draftContact=draft
        if (!eraser && !selecting && shapes.begin(cam,visible,Dot(e.getX(i).toDouble(),e.getY(i).toDouble()),brush)) {
            shapes.prior?.let {
                hidden.add(it.id)
                history.dirty(null)
                base.invalidate()
            }
            overlay.invalidate()
            return
        }
        if (!eraser) {
            holdSurface()
            val origin=cam.world(0f,0f)
            live=Ribbon(brush.tip(session.pdf!=null),origin.x,origin.y,cam.scale)
        } else {
            rubber=brush.rubber
            preview.reset()
            preview.fillType=Path.FillType.EVEN_ODD
        }
        requestUnbufferedDispatch(e)
        sample(e,i)
    }
    private fun append(x:Float,y:Float,p:Float,time:Long,final:Boolean) {
        if(active<0 || !x.isFinite() || !y.isFinite()) return
        cursorX=x; cursorY=y
        val target=cam.world(x,y)
        val prev=last ?: target
        // A pen often sends zero pressure on lift. The last sample was already calibrated.
        val pressure=if(isPen && final && p<=0f && last!=null) prev.pressure
            else brush.sense(Nib.pressure(p,isPen,final,last))
        val raw=Dot(target.x,target.y,pressure,
            (time-started).coerceIn(0L,Int.MAX_VALUE.toLong()).toInt())
        val dot=if(eraser) raw else Nib.sample(raw,last,points.getOrNull(points.lastIndex-1),brush.smoothing ?: options.smooth,final)
        if (eraser) {
            if(last!=null && !final && hypot(prev.x-dot.x,prev.y-dot.y)*cam.scale<.5) return
            if(points.isEmpty()) preview.moveTo(x,y)
            else if(rubber.mode==EraseMode.RECT) {
                val u=cam.sx(points.first().x);val v=cam.sy(points.first().y)
                preview.rewind()
                preview.addRect(min(u,x),min(v,y),max(u,x),max(v,y),Path.Direction.CW)
                if(points.size>1) points.removeAt(1)
            } else preview.lineTo(x,y)
            if(points.size>=4096) {
                cancelStroke()
                onError("擦除轨迹过长，请分次擦除")
                return
            }
            points.add(dot)
        } else {
            if (last!=null && hypot(prev.x-dot.x,prev.y-dot.y)*cam.scale<.15) return
            if(brush.pen==Pen.MARKER && brush.straight && points.size==2) {
                points.removeAt(1)
                live?.resetTo(points.first())
            }
            points.add(dot)
            live?.let { it.append(dot,it.tip.sizeAt(points,points.lastIndex,false)) }
            if (points.size==InkCodec.LIMIT) {
                val ribbon=requireNotNull(live)
                collectInk(ribbon.tip)
                points=arrayListOf(dot)
                live=Ribbon(ribbon.tip,cam.world(0f,0f).x,cam.world(0f,0f).y,cam.scale).also { it.append(dot,it.tip.sizeAt(points,0,false)) }
            }
        }
        last=dot
    }
    private fun sample(e:MotionEvent,i:Int,final:Boolean=false) {
        if(performance?.enabled==true && isPen) {
            pendingTime=e.eventTime
            pendingAction=e.actionMasked
        }
        if(shapes.active) {
            shapes.update(cam,Dot(e.getX(i).toDouble(),e.getY(i).toDouble()),brush)
            overlay.invalidate()
            return
        }
        val from=max(0,points.size-1)
        for (h in 0 until e.historySize) append(e.getHistoricalX(i,h),e.getHistoricalY(i,h),
            e.getHistoricalPressure(i,h),e.getHistoricalEventTime(h),false)
        append(e.getX(i),e.getY(i),e.getPressure(i),e.eventTime,final)
        if(!final && eraser && active>=0 && !draftContact && rubber.mode==EraseMode.WHOLE) {
            previewWhole(points.subList(from,points.size))
        }
        if(!final && !eraser && options.recognize && !(brush.pen==Pen.MARKER && brush.straight) && points.size in 2..4096) {
            val prev=still
            if(prev==null || hypot(cursorX-prev.x,cursorY-prev.y)>3*density) {
                still=Dot(cursorX.toDouble(),cursorY.toDouble())
                timer.removeCallbacks(recognize)
                timer.postDelayed(recognize,550)
            }
        }
        overlay.invalidate()
    }
    private fun erasers(trace:List<Dot>):Map<Int,VectorEraser> {
        val radius=penRadius/cam.scale
        if(session.pdf==null) return mapOf(session.page to VectorEraser(rubber,trace,radius))
        return visible.associate { f->
            f.page to VectorEraser(rubber,trace.map(f::local),radius,f.local(f.bounds))
        }
    }

    // Hide definite whole-stroke hits immediately without saving until UP. Limit
    // per-event work. Dense paths and ambiguous edges are resolved off Main.
    private fun previewWhole(trace:List<Dot>) {
        if(trace.isEmpty()) return
        var budget=4096
        for((page,tool) in erasers(trace)) {
            if(tool.empty) continue
            val part=if(session.pdf==null) session.space else session.ink(page) ?: continue
            for(s in part.query(tool.area)) {
                if(s.id in hidden) continue
                if(previewed.size>=2000 || budget<=0) return
                val cost=s.points.size*trace.size
                if(cost>budget) continue
                budget-=cost
                if(!tool.certainHit(s)) continue
                hidden.add(s.id)
                previewed.add(page to s)
                history.dirty(s.bounds,page)
                base.invalidate()
            }
        }
    }
    private fun releasePreview(strokes:List<Pair<Int,Stroke>>) {
        for((page,s) in strokes) {
            hidden.remove(s.id)
            history.dirty(s.bounds,page)
        }
        if(strokes.isNotEmpty()) base.invalidate()
    }
    private fun collectInk(tip:Tip) {
        if(session.pdf==null) session.draw(Stroke(uid(),tip,points))
        else for(f in visible) for(part in f.split(points)) fragments.add(f.page to Stroke(uid(),tip,part))
    }
    private fun finish() {
        if(active<0) return
        if(shapes.active) {
            shapes.finish(cam,brush)
            cancelStroke()
            return
        }
        if (eraser && points.isNotEmpty()) {
            val tools=erasers(points)
            if(tools.values.all { it.empty }) onError("请圈出要擦除的区域")
            else if(draftContact) study.cut(tools)
            else {
                val waiting=previewed
                previewed=mutableListOf()
                session.cut(tools,onError) { releasePreview(waiting) }
            }
        }
        else if(points.isNotEmpty()) {
            collectInk(requireNotNull(live).tip)
            if(fragments.isNotEmpty()) session.drawPdf(fragments.toList())
        }
        cancelStroke()
    }
    private fun cancelStroke() {
        if (active<0) return
        timer.removeCallbacks(recognize)
        still=null
        shapes.prior?.let {
            if(hidden.remove(it.id)) { history.dirty(it.bounds);base.invalidate() }
        }
        shapes.cancel()
        releasePreview(previewed)
        previewed.clear()
        session.penDown=false
        fragments.clear()
        active=-1
        last=null
        points=ArrayList()
        live=null
        if(base.layerType!=LAYER_TYPE_NONE) postDelayed(releaseSurface,650L)
        if(session.pdf!=null && isAttachedToWindow && !session.cutting) layoutPages()
        overlay.invalidate()
    }
    private fun navigation(e:MotionEvent,move:Boolean) {
        val multi=e.pointerCount>=2
        if(multi) swipeFrom=null
        else if(!move) {
            swipeFrom=cam.pose
            swipeX=e.x
            swipeY=e.y
        }
        val fx=if (multi) (e.x+e.getX(1))*.5f else e.x
        val fy=if (multi) (e.y+e.getY(1))*.5f else e.y
        val d=if (multi) hypot(e.x-e.getX(1),e.y-e.getY(1)) else 0f
        if (move && pan) {
            val factor=if (distance>4 && d>4) (d/distance).toDouble() else 1.0
            cam.move(lastX,lastY,fx,fy,factor)
            changed(drag=true)
        }
        lastX=fx; lastY=fy; distance=d; pan=true
    }
    private fun swipe(e:MotionEvent) {
        val start=swipeFrom ?: return
        swipeFrom=null
        val mode=session.mode.value
        if(session.pdf==null || mode.continuous) return
        val dx=swipeX-e.x
        val dy=swipeY-e.y
        val delta=if(mode.vertical) dy else dx
        val other=if(mode.vertical) dx else dy
        val used=(if(mode.vertical) cam.pose.y-start.y else cam.pose.x-start.x)*cam.scale
        if(abs(delta)>abs(other) && abs(delta-used)>min(64*density,(if(mode.vertical) height else width)*.2f))
            session.seek(session.plan.next(session.page,if(delta>0) 1 else -1))
    }
    fun toggleLens() {
        cancelStroke()
        session.lens.end()
        session.lens.open=!session.lens.open
        invalidate()
    }
    override fun onDescendantInvalidated(child:View,target:View) {
        super.onDescendantInvalidated(child,target)
        if(session.lens.open) invalidate()
    }
    private fun hasLens()=session.lens.open && ::cam.isInitialized && !exporting && !selecting &&
        width>0 && height>0 && study.mode==StudyMode.OFF
    override fun dispatchDraw(canvas:Canvas) {
        super.dispatchDraw(canvas)
        if(hasLens()) {
            session.lens.place(cam,visible,density)
            session.lens.draw(canvas,density) { base.draw(canvas);overlay.draw(canvas) }
        }
    }
    override fun onTouchEvent(e:MotionEvent):Boolean {
        if(e.actionMasked==MotionEvent.ACTION_DOWN || e.actionMasked==MotionEvent.ACTION_CANCEL) cancelHover()
        if((hasLens() || session.lens.consuming) && session.lens.route(e,cam,visible,density) { handleTouch(it) }) {
            if(e.actionMasked==MotionEvent.ACTION_DOWN) onActive()
            parent?.requestDisallowInterceptTouchEvent(e.actionMasked!=MotionEvent.ACTION_UP && e.actionMasked!=MotionEvent.ACTION_CANCEL)
            invalidate()
            return true
        }
        return handleTouch(e)
    }
    private fun handleTouch(e:MotionEvent):Boolean {
        performance?.event(e)
        if (!::cam.isInitialized) return true
        if(exporting) { taps.cancel();textSelection.cancelPointer(); exportTouch(e); return true }
        if(e.actionMasked==MotionEvent.ACTION_DOWN) {
            session.interruptSeek()
            if(active>=0) cancelStroke()
            ignoreUntilUp=false
        }
        val i=e.actionIndex
        val tool=e.getToolType(i)
        val stylus=tool==MotionEvent.TOOL_TYPE_STYLUS || tool==MotionEvent.TOOL_TYPE_ERASER
        // Latch once on contact. A button change halfway through a line must never cut it.
        if(e.actionMasked==MotionEvent.ACTION_DOWN) {
            actionGesture=false
            if(stylus && !selecting) {
                val keys=options.tools
                val action=when {
                    heldKey!=null -> if(heldKey?.action==PenAction.ERASE) PenAction.ERASE else PenAction.IGNORE
                    tool==MotionEvent.TOOL_TYPE_ERASER -> keys.tail
                    e.buttonState and MotionEvent.BUTTON_STYLUS_PRIMARY!=0 -> keys.primary
                    e.buttonState and MotionEvent.BUTTON_STYLUS_SECONDARY!=0 -> keys.secondary
                    else -> null
                }
                if(action!=null && action!=PenAction.ERASE) {
                    actionGesture=true
                    taps.cancel();pan=false;onActive()
                    invokePen(action,e.x,e.y)
                }
            }
        }
        if(actionGesture) {
            if(e.actionMasked==MotionEvent.ACTION_UP || e.actionMasked==MotionEvent.ACTION_CANCEL) actionGesture=false
            return true
        }
        val eraseInput=if(active>=0) eraser else !selecting && (brush.erase || (stylus && rubber(e,i)))
        if(eraseInput) EraserTrace.record {
            "事件=${MotionEvent.actionToString(e.actionMasked)} 工具=$tool 历史=${e.historySize} " +
                "可见=${showInk && session.currentLayer.shown} 锁定=${session.currentLayer.locked}"
        }
        if(study.mode!=StudyMode.OFF && !(study.mode==StudyMode.SKETCH && eraseInput)) {
            if(e.actionMasked==MotionEvent.ACTION_DOWN) { onActive();parent?.requestDisallowInterceptTouchEvent(true) }
            if(e.actionMasked==MotionEvent.ACTION_UP || e.actionMasked==MotionEvent.ACTION_CANCEL)
                parent?.requestDisallowInterceptTouchEvent(false)
            return study.touch(e,cam,visible,brush,::snapshot)
        }
        val cancelled=e.actionMasked==MotionEvent.ACTION_CANCEL ||
            (Build.VERSION.SDK_INT>=33 && e.flags and MotionEvent.FLAG_CANCELED!=0)
        if(options.tools.palm && !stylus && e.actionMasked==MotionEvent.ACTION_DOWN && lastPen!=0L &&
            e.eventTime-lastPen in 0L..250L) {
            taps.cancel()
            ignoreUntilUp=true
            pan=false
            return true
        }
        if(!stylus && ignoreUntilUp && active<0 && e.actionMasked!=MotionEvent.ACTION_DOWN && !cancelled) {
            if(e.actionMasked==MotionEvent.ACTION_UP) parent?.requestDisallowInterceptTouchEvent(false)
            return true
        }
        val chord=taps.feed(e,options.gestures && !selecting && !stylus && !(active>=0 && isPen))
        if(chord in 2..3) {
            cancelStroke()
            pan=false
            parent?.requestDisallowInterceptTouchEvent(false)
            session.history(chord==2)
            return true
        }
        if(cancelled && active>=0 && (e.actionMasked==MotionEvent.ACTION_CANCEL || e.getPointerId(i)==active)) {
            cancelStroke()
            ignoreUntilUp=true
            pan=false
            parent?.requestDisallowInterceptTouchEvent(false)
            return true
        }
        if(e.actionMasked==MotionEvent.ACTION_DOWN && !selecting && !brush.lasso && !brush.hand &&
            !brush.erase && !rubber(e,i) &&
            brush.ruler && showInk && session.currentLayer.editable && shapes.handle(cam,e.x,e.y)) {
            onActive()
            parent?.requestDisallowInterceptTouchEvent(true)
            pan=false
            start(e,i,stylus)
            return true
        }
        if(session.pdf!=null && !selecting && !brush.lasso && active<0 && !brush.erase &&
            !rubber(e,i)) {
            val eligible=session.access==null && (brush.hand || (!stylus && !options.finger && tool==MotionEvent.TOOL_TYPE_FINGER))
            if(textSelection.touch(e,cam,visible,eligible)) { pan=false;return true }
        }
        if (!eraseInput && brush.lasso && !selecting && showInk && session.currentLayer.editable) {
            if (e.actionMasked==MotionEvent.ACTION_DOWN) {
                onActive()
                pan=false
                ignoreUntilUp=false
                parent?.requestDisallowInterceptTouchEvent(true)
            }
            val eligible=stylus || tool==MotionEvent.TOOL_TYPE_MOUSE ||
                (tool==MotionEvent.TOOL_TYPE_FINGER && options.finger)
            if(session.pdf!=null && eligible && e.actionMasked==MotionEvent.ACTION_DOWN) {
                val frame=visible.firstOrNull { it.contains(cam.world(e.x,e.y)) } ?: return true
                if(lasso.paper?.page!=frame.page) lasso.clear()
                lasso.paper=frame
            }
            val turn=lasso.paper?.paper?.turn ?: 0
            val handled=if(turn==0) lasso.touch(e,eligible) else {
                val local=MotionEvent.obtain(e)
                try {
                    local.transform(Matrix().apply {
                        setTranslate(-width*.5f,-height*.5f)
                        postRotate(-90f*turn)
                        val c=requireNotNull(lasso.paper).camera(cam)
                        postTranslate(c.w*.5f,c.h*.5f)
                    })
                    lasso.touch(local,eligible)
                } finally { local.recycle() }
            }
            if(handled) {
                if(e.actionMasked==MotionEvent.ACTION_UP || e.actionMasked==MotionEvent.ACTION_CANCEL)
                    parent?.requestDisallowInterceptTouchEvent(false)
                return true
            }
        } else if(!eraseInput && objectTouch(e,stylus)) return true
        if(eraseInput && e.actionMasked==MotionEvent.ACTION_DOWN) {
            onActive()
            if(!fingerHint && tool==MotionEvent.TOOL_TYPE_FINGER && !options.finger) {
                fingerHint=true
                onError("手指当前用于移动。请用笔擦除，或在输入设置中开启手指书写")
            }
        }
        when(e.actionMasked) {
            MotionEvent.ACTION_DOWN,MotionEvent.ACTION_POINTER_DOWN -> {
                if (e.actionMasked==MotionEvent.ACTION_DOWN) {
                    ignoreUntilUp=false; pan=false; cancelStroke()
                    parent?.requestDisallowInterceptTouchEvent(true)
                }
                if (stylus && (eraseInput || (!brush.lasso && !brush.hand && showInk && session.currentLayer.editable))) {
                    cancelStroke(); pan=false; ignoreUntilUp=true
                    start(e,i,true)
                } else if (!ignoreUntilUp && !(active>=0 && isPen)) {
                    if (options.tools.palm && lastPen!=0L && e.eventTime-lastPen in 0L..250L && !stylus) { ignoreUntilUp=true; return true }
                    if (!stylus && tool!=MotionEvent.TOOL_TYPE_FINGER && tool!=MotionEvent.TOOL_TYPE_MOUSE) return true
                    if (e.pointerCount>1) { cancelStroke(); navigation(e,false) }
                    else if ((eraseInput || (showInk && session.currentLayer.editable && !brush.lasso && !brush.hand)) &&
                        (options.finger || tool==MotionEvent.TOOL_TYPE_MOUSE))
                        start(e,i,false)
                    else navigation(e,false)
                }
            }
            MotionEvent.ACTION_MOVE -> {
                if (active>=0) {
                    val index=e.findPointerIndex(active)
                    if (index>=0) sample(e,index) else cancelStroke()
                } else if (!ignoreUntilUp && pan && !taps.waiting) navigation(e,true)
            }
            MotionEvent.ACTION_POINTER_UP,MotionEvent.ACTION_UP -> {
                if (e.getPointerId(i)==active) {
                    if (Build.VERSION.SDK_INT>=33 && e.flags and MotionEvent.FLAG_CANCELED!=0) cancelStroke()
                    else { sample(e,i,true); finish() }
                    if (stylus) { lastPen=e.eventTime; ignoreUntilUp=true }
                }
                if(pan && e.actionMasked==MotionEvent.ACTION_UP) swipe(e)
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
    // Opt-in fallback for pens that deliver hover but no barrel keys. A stationary
    // pointer schedules two callbacks, never a frame loop or a synthetic touch.
    private val hoverPaint=Paint(Paint.ANTI_ALIAS_FLAG).apply { style=Paint.Style.STROKE }
    private var hoverX=0f
    private var hoverY=0f
    private var hoverPending=false
    private var hoverRing=false
    private var hoverOpened=false
    private fun hoverAllowed()=options.tools.hoverMenu && showInk && !selecting && !exporting &&
        heldKey==null && !session.penDown && active<0 && !actionGesture && !pan &&
        !session.cutting && session.access==null && study.mode==StudyMode.OFF &&
        isShown && hasWindowFocus() && ::cam.isInitialized
    private val warnHover=Runnable {
        if(hoverPending && hoverAllowed()) { hoverRing=true;overlay.invalidate() }
    }
    private val openHover=Runnable {
        val ready=hoverPending && hoverAllowed()
        cancelHover()
        if(ready) {
            hoverOpened=true
            onActive()
            invokePen(PenAction.MENU,hoverX,hoverY)
        }
    }
    private fun cancelHover() {
        if(hoverPending) {
            removeCallbacks(warnHover)
            removeCallbacks(openHover)
            hoverPending=false
        }
        if(hoverRing) { hoverRing=false;overlay.invalidate() }
        hoverOpened=false
    }
    override fun onHoverEvent(event:MotionEvent):Boolean {
        val tool=event.getToolType(0)
        if(tool==MotionEvent.TOOL_TYPE_STYLUS || tool==MotionEvent.TOOL_TYPE_ERASER) {
            lastPen=event.eventTime
            taps.cancel()
        }
        if(tool!=MotionEvent.TOOL_TYPE_STYLUS || event.buttonState!=0 ||
            event.actionMasked==MotionEvent.ACTION_HOVER_EXIT || !hoverAllowed()) {
            cancelHover()
            return super.onHoverEvent(event)
        }
        if(event.actionMasked==MotionEvent.ACTION_HOVER_ENTER || event.actionMasked==MotionEvent.ACTION_HOVER_MOVE) {
            val dx=event.x-hoverX
            val dy=event.y-hoverY
            val tolerance=(if(hoverOpened) 24f else 6f)*density
            if((hoverOpened || hoverPending) && dx*dx+dy*dy<=tolerance*tolerance) return true
            cancelHover()
            hoverX=event.x
            hoverY=event.y
            hoverPending=true
            postDelayed(warnHover,350L)
            postDelayed(openHover,800L)
            return true
        }
        return super.onHoverEvent(event)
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

// Only defer speculative work while the viewport spans at least two anchor-page
// lengths. At higher zoom the next edge needs to be ready before crossing it.
internal fun deferNeighborWork(mode:Reading,c:Camera,page:PageSize):Boolean {
    if(!mode.continuous) return false
    val extent=if(mode.vertical) c.h else c.w
    val length=if(mode.vertical) page.height else page.width
    return extent>=2.0*length*c.scale
}

/** Draw in the immutable source coordinate system, including negative margin coordinates. */
internal fun Frame.inkCamera(canvas:Canvas,c:Camera):Camera {
    val local=camera(c)
    if(paper.turn!=0) {
        canvas.translate(c.w*.5f,c.h*.5f)
        canvas.rotate(paper.turn*90f)
        canvas.translate(-local.w*.5f,-local.h*.5f)
    }
    return local
}
