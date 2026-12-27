package cn.mojing.editor

import android.graphics.Canvas
import android.graphics.Paint
import cn.mojing.core.*
import cn.mojing.data.uid
import kotlin.math.*

/** One transient ruler and one selection per pane. Figure coordinates are always page-local. */
internal class ShapeTool(private val session:Session,private val density:Float) {
    private enum class Action { NEW, MOVE, START, END, TURN, HOLD, SLIDE, ROTATE, EDGE }
    private var action:Action?=null
    val active get()=action!=null
    private var selected:Stroke?=null
    private var selectedPage=0
    private var tapped:Stroke?=null
    var prior:Stroke?=null
        private set
    private var raw:Stroke?=null
    private var draft:Figure?=null
    private var reference:Figure?=null
    private lateinit var down:Dot
    private lateinit var anchor:Dot
    private lateinit var tip:Tip
    private var frame:Frame?=null
    private var page=0
    private var moved=false
    private var guide:Dot?=null
    private var ruler:Dot?=null
    private var theta=0.0
    private var startAngle=0.0
    private val paint=Paint(Paint.ANTI_ALIAS_FLAG)
    private val border=Paint(Paint.ANTI_ALIAS_FLAG).apply {
        style=Paint.Style.STROKE
        strokeWidth=density
        color=0x80306d9c.toInt()
        pathEffect=android.graphics.DashPathEffect(floatArrayOf(4*density,4*density),0f)
    }
    private fun space(n:Int)=if(session.pdf==null) session.space else session.ink(n)
    private fun selected()=selected?.takeIf { space(selectedPage)?.get(it.id)!=null && session.currentLayer.editable }
    private fun dist(a:Dot,b:Dot)=hypot(a.x-b.x,a.y-b.y)
    private fun dp(cam:Camera)=density/cam.scale
    private fun origin(cam:Camera)=ruler ?: Dot(cam.w*.5,cam.h*.5)
    private fun length(cam:Camera)=min(180.0*density,cam.w*.42)
    private fun axis(cam:Camera)=Figure(ShapeKind.LINE,origin(cam),length(cam),0.0,theta)
    private fun rulerHit(cam:Camera,p:Dot):Action? {
        val f=axis(cam)
        val q=f.local(p)
        return when {
            dist(p,f.at(f.rx-17*density,21.0*density))<=18*density -> Action.ROTATE
            abs(q.x)>f.rx -> null
            abs(q.y)<=10*density -> Action.EDGE
            q.y in 0.0..42.0*density -> Action.SLIDE
            else -> null
        }
    }
    fun handle(cam:Camera,x:Float,y:Float)=rulerHit(cam,Dot(x.toDouble(),y.toDouble())).let {
        it==Action.ROTATE || it==Action.SLIDE
    }
    fun reset() { ruler=null;theta=0.0;clear() }
    fun clear() { selected=null;cancel() }
    fun cancel() {
        action=null; prior=null; draft=null; raw=null; reference=null; tapped=null; guide=null; moved=false
    }
    private fun turnHandle(f:Figure,cam:Camera)=f.at(0.0,-f.ry-34*dp(cam))
    private fun snapped(p:Dot,cam:Camera,brush:Brush,from:Dot?=null):Dot {
        if(!brush.snap) return p
        val r=10*dp(cam)
        val ends=space(page)?.query(Box.between(p,p).expand(r)).orEmpty().asSequence()
            .filter { it.id!=prior?.id && it.card==null && it.tip.mark==null && it.contours.isEmpty() }
            .flatMap { s ->
                val f=s.figure
                when {
                    f==null -> sequenceOf(s.points.first(),s.points.last())
                    f.kind.open -> sequenceOf(f.start,f.end)
                    f.kind==ShapeKind.RECT || f.kind==ShapeKind.TRIANGLE -> s.points.asSequence()
                    else -> emptySequence()
                }
            }
        val endpoint=ends.minByOrNull { dist(p,it) }?.takeIf { dist(p,it)<=r }
        guide=endpoint
        return endpoint ?: if(from==null) p else Guides.constrained(from,p)
    }
    fun begin(cam:Camera,frames:List<Frame>,screen:Dot,brush:Brush):Boolean {
        down=screen
        val hit=if(brush.ruler) rulerHit(cam,screen) else null
        if(hit==Action.ROTATE || hit==Action.SLIDE) {
            anchor=origin(cam)
            startAngle=theta-atan2(screen.y-anchor.y,screen.x-anchor.x)
            action=hit
            return true
        }
        if(brush.shape==null && hit==null) return false
        val world=cam.world(screen.x.toFloat(),screen.y.toFloat())
        frame=frames.firstOrNull { it.contains(world) }
        page=frame?.page ?: session.page
        val p=frame?.local(world) ?: world
        tip=brush.tip(session.pdf!=null)
        if(hit==Action.EDGE) {
            action=hit
            anchor=project(cam,screen)
            selected=null
            return true
        }
        val r=13*dp(cam)
        val existing=selected()?.takeIf { selectedPage==page }
        val f=existing?.figure
        if(f!=null) {
            action=when {
                dist(p,turnHandle(f,cam))<=r -> Action.TURN
                dist(p,f.start)<=r -> Action.START
                dist(p,f.end)<=r -> Action.END
                dist(p,f.center)<=r || existing.hit(p,p,r*.6) -> Action.MOVE
                else -> null
            }
            if(active) {
                prior=existing
                anchor=p; tip=existing.tip; reference=f; draft=f
                return true
            }
        }
        selected=null
        tapped=space(page)?.query(Box.between(p,p).expand(r))?.lastOrNull { !it.item.locked && it.figure!=null && it.hit(p,p,r*.7) }
        action=Action.NEW
        anchor=snapped(p,cam,brush)
        return true
    }
    fun recognize(cam:Camera,frames:List<Frame>,points:List<Dot>,pen:Tip,screen:Dot):Boolean {
        if(points.size !in 2..4096) return false
        frame=if(session.pdf==null) null else frames.firstOrNull { points.all(it::contains) } ?: return false
        page=frame?.page ?: session.page
        val samples=frame?.let { points.map(it::local) } ?: points.toList()
        val f=ShapeFit.detect(samples,cam.scale/density) ?: return false
        raw=Stroke(uid(),pen,samples)
        action=Action.HOLD
        tip=pen; reference=f; draft=f; down=screen
        anchor=local(cam,screen)
        return true
    }
    private fun local(cam:Camera,p:Dot):Dot {
        val world=cam.world(p.x.toFloat(),p.y.toFloat())
        return frame?.let { it.local(it.clamp(world)) } ?: world
    }
    private fun project(cam:Camera,p:Dot)=local(cam,Guides.project(origin(cam),theta,p))
    fun update(cam:Camera,screen:Dot,brush:Brush) {
        if(!moved && dist(down,screen)<3*density) return
        moved=true
        val p=local(cam,screen)
        val f=reference
        val dx=p.x-anchor.x; val dy=p.y-anchor.y
        fun angle(a:Double)=if(brush.snap) Guides.angle(a) else a
        draft=when(action) {
            Action.SLIDE -> {
                ruler=Dot((anchor.x+screen.x-down.x).coerceIn(cam.w*.1,cam.w*.9),
                    (anchor.y+screen.y-down.y).coerceIn(cam.h*.1,cam.h*.9))
                return
            }
            Action.ROTATE -> {
                theta=angle(startAngle+atan2(screen.y-anchor.y,screen.x-anchor.x))
                return
            }
            Action.EDGE -> Figure.between(ShapeKind.LINE,anchor,project(cam,screen))
            Action.NEW -> {
                val kind=requireNotNull(brush.shape)
                Figure.between(kind,anchor,snapped(p,cam,brush,if(kind.open) anchor else null))
            }
            Action.MOVE -> f!!.copy(center=Dot(f.center.x+dx,f.center.y+dy))
            Action.START,Action.END -> {
                val first=action==Action.START
                val fixed=if(first) f!!.end else f!!.start
                f.resize(snapped(p,cam,brush,if(f.kind.open) fixed else null),first)
            }
            Action.TURN -> f!!.copy(angle=angle(atan2(p.y-f.center.y,p.x-f.center.x)+PI/2))
            Action.HOLD -> if(f!!.kind.open) f.resize(snapped(Dot(f.end.x+dx,f.end.y+dy),cam,brush,f.start))
                else f.copy(center=Dot(f.center.x+dx,f.center.y+dy))
            null -> return
        }
    }
    fun finish(cam:Camera,brush:Brush) {
        if(!moved && action==Action.NEW) { selected=tapped;selectedPage=page;return }
        val f=draft ?: return
        if(!moved && prior!=null) return
        if(f.rx<2*dp(cam) || (!f.kind.open && f.ry<2*dp(cam))) {
            raw?.let { if(session.pdf==null) session.draw(it) else session.drawPdf(listOf(page to it)) }
            return
        }
        val result=f.stroke(uid(),tip)
        if(session.commitFigure(page,result,prior,raw)) {
            selected=if(brush.shape!=null) result else null
            selectedPage=page
        }
    }
    fun restyle(brush:Brush):Boolean {
        val old=selected() ?: return false
        if(active || session.penDown) return false
        val next=old.figure!!.stroke(uid(),brush.tip(session.pdf!=null))
        if(next.tip==old.tip) return true
        if(!session.commitFigure(selectedPage,next,old)) return false
        selected=next
        return true
    }
    private fun label(canvas:Canvas,angle:Double,x:Float,y:Float) {
        val degrees=(Math.toDegrees(angle).roundToInt()%360+360)%360
        paint.textSize=13*density
        paint.color=0xff103555.toInt()
        canvas.drawText("$degrees°",x,y,paint)
    }
    fun draw(canvas:Canvas,cam:Camera,frames:List<Frame>,brush:Brush) {
        if(brush.ruler) {
            val a=origin(cam)
            val half=length(cam).toFloat()
            canvas.save()
            canvas.translate(a.x.toFloat(),a.y.toFloat())
            canvas.rotate(Math.toDegrees(theta).toFloat())
            paint.color=0xcce0effb.toInt()
            canvas.drawRoundRect(-half,0f,half,42*density,6*density,6*density,paint)
            paint.color=0xff246996.toInt()
            paint.strokeWidth=density
            canvas.drawLine(-half,0f,half,0f,paint)
            val n=(half/(6*density)).toInt()
            for(i in -n..n) canvas.drawLine(i*6*density,0f,i*6*density,(if(i%5==0) 13 else 7)*density,paint)
            canvas.drawCircle(half-17*density,21*density,9*density,paint)
            label(canvas,theta,-12*density,32*density)
            canvas.restore()
        }
        val f=draft ?: selected()?.figure ?: return
        val n=if(draft!=null) page else selectedPage
        val paper=if(session.pdf==null) null else frames.firstOrNull { it.page==n } ?: return
        canvas.save()
        val c=paper?.inkCamera(canvas,cam) ?: cam
        fun x(p:Dot)=c.sx(p.x)
        fun y(p:Dot)=c.sy(p.y)
        if(draft!=null) {
            canvas.save()
            if(paper!=null) with(paper.local(paper.bounds)) { canvas.clipRect(c.sx(l),c.sy(t),c.sx(r),c.sy(b)) }
            val o=c.world(0f,0f)
            Ribbon(tip.copy(pen=Pen.BALL,dynamic=false),o.x,o.y,c.scale).load(f.stroke("",tip)).draw(canvas,paint)
            canvas.restore()
            if(brush.snap && f.kind.open) {
                paint.strokeWidth=density
                paint.color=0x80317dc2.toInt()
                val p=if(action==Action.START) f.start else f.end
                if(abs(sin(f.angle))<.0001) canvas.drawLine(0f,y(p),cam.w.toFloat(),y(p),paint)
                if(abs(cos(f.angle))<.0001) canvas.drawLine(x(p),0f,x(p),cam.h.toFloat(),paint)
                guide?.let { canvas.drawCircle(x(it),y(it),9*density,paint) }
            }
        }
        if(brush.shape!=null || action==Action.HOLD) {
            if(f.kind==ShapeKind.ELLIPSE || f.kind==ShapeKind.TRIANGLE) {
                canvas.save()
                canvas.translate(x(f.center),y(f.center))
                canvas.rotate(Math.toDegrees(f.angle).toFloat())
                val rx=(f.rx*c.scale).toFloat(); val ry=(f.ry*c.scale).toFloat()
                canvas.drawRect(-rx,-ry,rx,ry,border)
                canvas.restore()
            }
            val turn=turnHandle(f,c)
            paint.color=0x99306d9c.toInt()
            paint.strokeWidth=density
            canvas.drawLine(x(f.center),y(f.center),x(turn),y(turn),paint)
            for(p in listOf(f.center,f.start,f.end,turn)) {
                paint.color=0xffffffff.toInt()
                canvas.drawCircle(x(p),y(p),6*density,paint)
                paint.color=if(p==turn) 0xffc45621.toInt() else 0xff206cb0.toInt()
                canvas.drawCircle(x(p),y(p),4*density,paint)
            }
            label(canvas,f.angle,x(turn)+9*density,y(turn)+4*density)
        }
        canvas.restore()
    }
}
