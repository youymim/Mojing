package cn.mojing.editor

import android.graphics.*
import android.view.MotionEvent
import cn.mojing.core.*
import cn.mojing.core.Camera

/** One per session. A PDF anchor remains in the original, unrotated page. */
internal class WritingLens {
    var open=false
    private var x=.5f
    private var y=.77f
    private var zoom=3f
    private var anchor:Dot?=null
    private var page:Int?=null
    val window=RectF()
    val source=RectF()
    private val bar=RectF()
    private val ink=Paint(Paint.ANTI_ALIAS_FLAG)
    private var drag=0
    private var dx=0f
    private var dy=0f
    private val inverse=Matrix()

    fun place(c:Camera,frames:List<Frame>,d:Float) {
        val w=minOf(c.w*.84f,470*d)
        val h=minOf(c.h*.36f,194*d)
        val header=minOf(c.h*.16f,38*d)
        val l=(c.w*x-w/2).coerceIn(0f,c.w-w)
        val t=(c.h*y-h/2).coerceIn(header,c.h-h)
        window.set(l,t,l+w,t+h)
        bar.set(l,t-header,l+w,t)
        val p=anchor?.let { point->
            if(page==null) point else frames.find { it.page==page }?.document(point)
        }
        val sx=p?.let { c.sx(it.x) } ?: c.w*.5f
        val sy=p?.let { c.sy(it.y) } ?: c.h*.29f
        center(c,frames,sx,sy)
    }
    private fun center(c:Camera,frames:List<Frame>,u:Float,v:Float) {
        val a=window.width()/zoom/2
        val b=window.height()/zoom/2
        val px=u.coerceIn(a,c.w-a)
        val py=v.coerceIn(b,c.h-b)
        source.set(px-a,py-b,px+a,py+b)
        val world=c.world(px,py)
        val frame=frames.find { it.contains(world) }
        anchor=frame?.local(world) ?: world
        page=frame?.page
    }
    fun draw(canvas:Canvas,d:Float,content:()->Unit) {
        ink.style=Paint.Style.STROKE
        ink.strokeWidth=2*d
        ink.color=0xff17817c.toInt()
        canvas.drawRect(source,ink)
        canvas.save()
        canvas.clipRect(window)
        canvas.drawColor(Color.WHITE)
        canvas.translate(window.centerX(),window.centerY())
        canvas.scale(zoom,zoom)
        canvas.translate(-source.centerX(),-source.centerY())
        content()
        canvas.restore()
        canvas.drawRect(window,ink)
        ink.style=Paint.Style.FILL
        canvas.drawRect(bar,ink)
        ink.color=Color.WHITE
        ink.textSize=minOf(15*d,bar.width()/14,bar.height()*.58f)
        ink.textAlign=Paint.Align.CENTER
        val labels=listOf("移动 "+zoom.toInt()+"×","−","＋","×")
        listOf(.2f,.5f,.7f,.9f).forEachIndexed { i,f->
            canvas.drawText(labels[i],bar.left+f*bar.width(),bar.centerY()-(ink.ascent()+ink.descent())/2,ink)
        }
    }
    val consuming get()=drag!=0
    fun end() { drag=0 }
    fun route(e:MotionEvent,c:Camera,frames:List<Frame>,d:Float,send:(MotionEvent)->Unit):Boolean {
        if(e.actionMasked==MotionEvent.ACTION_DOWN) {
            place(c,frames,d)
            drag=when {
                bar.contains(e.x,e.y)->{
                    val f=(e.x-bar.left)/bar.width()
                    when {
                        f<.4f->{ dx=e.x-window.centerX();dy=e.y-window.centerY();1 }
                        f<.6f->{ zoom=maxOf(2f,zoom-1);4 }
                        f<.8f->{ zoom=minOf(8f,zoom+1);4 }
                        else->{ open=false;4 }
                    }
                }
                window.contains(e.x,e.y)->{
                    inverse.setScale(1/zoom,1/zoom)
                    inverse.postTranslate(source.centerX()-window.centerX()/zoom,source.centerY()-window.centerY()/zoom)
                    3
                }
                source.contains(e.x,e.y)->{ dx=e.x-source.centerX();dy=e.y-source.centerY();2 }
                else->0
            }
        }
        if(drag==0) return false
        val done=e.actionMasked==MotionEvent.ACTION_UP || e.actionMasked==MotionEvent.ACTION_CANCEL
        when(drag) {
            1->{x=(e.x-dx)/c.w;y=(e.y-dy)/c.h}
            2->center(c,frames,e.x-dx,e.y-dy)
            3->{
                val copy=MotionEvent.obtain(e)
                try {
                    if(e.pointerCount>1 || !window.contains(e.x,e.y)) {
                        copy.action=MotionEvent.ACTION_CANCEL
                        drag=4
                    }
                    copy.transform(inverse)
                    send(copy)
                } finally { copy.recycle() }
            }
        }
        if(done) end()
        return true
    }
}
