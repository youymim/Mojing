package cn.mojing.editor

import android.graphics.*
import android.util.LruCache
import cn.mojing.core.*
import cn.mojing.core.Camera
import kotlin.math.*

/** Each mark is one filled outline. Overlapping samples do not darken a highlighter. */
class Ribbon(val tip:Tip,private val ox:Double,private val oy:Double,private val k:Double) {
    val path=Path()
    private var x=0f
    private var y=0f
    private var r=0f
    private val grain=if(tip.textured) Path() else null
    private var grainIndex=0
    private var previous:Dot?=null
    private var previousRadius=0.0
    private fun graphite(point:Dot,radius:Double) {
        val overlay=grain ?: return
        pencilGrains(grainIndex++,previous,point,previousRadius,radius) { gx,gy,gr->
            val cx=((gx-ox)*k).toFloat()
            val cy=((gy-oy)*k).toFloat()
            val a=(gr*k).toFloat()
            overlay.moveTo(cx-a,cy)
            overlay.lineTo(cx,cy-a)
            overlay.lineTo(cx+a,cy)
            overlay.lineTo(cx,cy+a)
            overlay.close()
        }
        previous=point
        previousRadius=radius
    }
    /** A merged PDF must not contain clipped-away grain geometry. */
    internal fun cutGrain()=Path().also {
        check(it.op(requireNotNull(grain),path,Path.Op.INTERSECT)) { "铅笔纹理裁剪失败" }
    }
    internal fun resetTo(start:Dot) {
        // A straight highlighter only retains its anchor and the current endpoint.
        path.rewind()
        r=0f
        append(start,tip.width)
    }
    fun load(stroke:Stroke):Ribbon {
        if(stroke.contours.isEmpty()) {
            stroke.points.forEachIndexed { i,p -> append(p,tip.sizeAt(stroke.points,i)) }
        } else {
            if(grain!=null) stroke.points.forEachIndexed { i,p-> graphite(p,tip.sizeAt(stroke.points,i)*.5) }
            path.fillType=Path.FillType.EVEN_ODD
            for(ring in stroke.contours) {
                ring.forEachIndexed { i,p ->
                    val u=((p.x-ox)*k).toFloat()
                    val v=((p.y-oy)*k).toFloat()
                    if(i==0) path.moveTo(u,v) else path.lineTo(u,v)
                }
                path.close()
            }
        }
        return this
    }
    fun append(p:Dot,diameter:Float) {
        val u=((p.x-ox)*k).toFloat()
        val v=((p.y-oy)*k).toFloat()
        val s=(diameter*k*.5).toFloat()
        if(grain!=null) graphite(p,diameter*.5)
        val dx=u-x; val dy=v-y
        val d=hypot(dx,dy)
        if (r>0 && d>.0001f) {
            val nx=dy/d; val ny=-dx/d
            path.moveTo(x+nx*r,y+ny*r)
            path.lineTo(u+nx*s,v+ny*s)
            path.lineTo(u-nx*s,v-ny*s)
            path.lineTo(x-nx*r,y-ny*r)
            path.close()
        }
        path.addCircle(u,v,s,Path.Direction.CW)
        x=u; y=v; r=s
    }
    // Only the transient opaque overlay may use line primitives. This avoids creating
    // a different large GPU coverage mask on every motion sample. The final ink,
    // exports, highlighters and cut contours always keep the filled outline.
    internal fun drawLive(canvas:Canvas,paint:Paint,points:List<Dot>) {
        if(!canvas.isHardwareAccelerated || !drawPreview(canvas,paint,points)) draw(canvas,paint)
    }
    internal fun drawPreview(canvas:Canvas,paint:Paint,points:List<Dot>):Boolean {
        if(tip.argb ushr 24!=255 || tip.pen==Pen.MARKER || points.size !in 2..96 ||
            tip.mark!=null || k*tip.width>20 || k*tip.width<2) return false
        val cap=paint.strokeCap
        val previousWidth=paint.strokeWidth
        val style=paint.style
        paint.color=tip.argb
        paint.strokeCap=Paint.Cap.ROUND
        paint.style=Paint.Style.STROKE
        try {
            var from=points[0]
            var w=tip.sizeAt(points,0,false)*k
            for(i in 1 until points.size) {
                val to=points[i]
                val next=tip.sizeAt(points,i,false)*k
                // Bound radius error to 1/16 pixel as pressure changes.
                val count=ceil(abs(next-w)*4).toInt().coerceAtLeast(1)
                val x0=(from.x-ox)*k
                val y0=(from.y-oy)*k
                val dx=(to.x-from.x)*k/count
                val dy=(to.y-from.y)*k/count
                for(n in 0 until count) {
                    paint.strokeWidth=(w+(next-w)*(n+.5)/count).toFloat()
                    canvas.drawLine((x0+dx*n).toFloat(),(y0+dy*n).toFloat(),
                        (x0+dx*(n+1)).toFloat(),(y0+dy*(n+1)).toFloat(),paint)
                }
                w=next
                from=to
            }
        } finally {
            paint.strokeCap=cap
            paint.strokeWidth=previousWidth
            paint.style=style
        }
        return true
    }
    fun draw(canvas:Canvas,paint:Paint) {
        paint.color=tip.argb
        canvas.drawPath(path,paint)
        if(grain!=null) {
            if(path.fillType==Path.FillType.EVEN_ODD) {
                val layer=canvas.save()
                canvas.clipPath(path)
                canvas.drawPath(grain,paint)
                canvas.restoreToCount(layer)
            } else canvas.drawPath(grain,paint)
        }
    }
}

class InkTiles(capacity:Int=96) {
    internal var cards:CardCache?=null
    private data class Key(val page:Int,val level:Int,val x:Long,val y:Long) {
        val unit get()=2.0.pow(level)
        fun area()=Box(x*unit,y*unit,(x+1)*unit,(y+1)*unit)
    }
    private val cache=object:LruCache<Key,RenderNode>(capacity) {
        override fun entryRemoved(evicted:Boolean,key:Key,oldValue:RenderNode,newValue:RenderNode?) {
            oldValue.discardDisplayList()
        }
    }
    // Empty hardware tiles are common on a sparse board. Do not repeat
    // spatial queries until a change intersects this exact page and tile.
    private val empty=LruCache<Key,Boolean>(capacity*2)
    private val paint=Paint(Paint.ANTI_ALIAS_FLAG)
    fun dirty(b:Box?,page:Int?=null) {
        if(b==null) { cache.evictAll();empty.evictAll();return }
        fun hit(key:Key)=(page==null || key.page==page) && key.area().touches(b)
        for(key in cache.snapshot().keys) if(hit(key)) cache.remove(key)
        for(key in empty.snapshot().keys) if(hit(key)) empty.remove(key)
    }
    private fun record(canvas:Canvas,area:Box,scale:Double,strokes:List<Stroke>,hidden:Set<String>) {
        for (s in strokes) if (s.id !in hidden) {
            val card=s.card
            if(card!=null) {
                cn.mojing.data.drawCard(canvas,card,cards?.get(s,scale),area.l,area.t,scale,true)
                continue
            }
            if(s.tip.mark!=null) {
                val path=Path()
                for(q in s.polygons()) {
                    for((i,p) in q.points().withIndex()) {
                        val x=((p.x-area.l)*scale).toFloat()
                        val y=((p.y-area.t)*scale).toFloat()
                        if(i==0) path.moveTo(x,y) else path.lineTo(x,y)
                    }
                    path.close()
                }
                paint.color=s.tip.argb
                canvas.drawPath(path,paint)
                continue
            }
            val ribbon=Ribbon(s.tip,area.l,area.t,scale)
            ribbon.load(s)
            ribbon.draw(canvas,paint)
        }
    }
    fun draw(canvas:Canvas,c:Camera,space:Space,hidden:Set<String>,page:Int=0) {
        val area=c.area()
        if (!canvas.isHardwareAccelerated) {
            record(canvas,area,c.scale,space.query(area),hidden)
            return
        }
        val level=round(log2(512/c.scale)).toInt()
        val step=2.0.pow(level)
        val scale=512/step
        for (y in floor(area.t/step).toLong()..floor(area.b/step).toLong()) {
            for (x in floor(area.l/step).toLong()..floor(area.r/step).toLong()) {
                val key=Key(page,level,x,y)
                if(empty.get(key)==true) continue
                val box=key.area()
                var node=cache.get(key)
                if (node==null || !node.hasDisplayList()) {
                    val strokes=space.query(box)
                    if (strokes.isEmpty()) { empty.put(key,true);continue }
                    node=RenderNode("ink").apply {
                        setPosition(0,0,512,512)
                        setClipToBounds(true)
                    }
                    val recorder=node.beginRecording()
                    try { record(recorder,box,scale,strokes,hidden) }
                    finally { node.endRecording() }
                    cache.put(key,node)
                }
                canvas.save()
                canvas.translate(c.sx(box.l),c.sy(box.t))
                val ratio=(c.scale/scale).toFloat()
                canvas.scale(ratio,ratio)
                canvas.drawRenderNode(node)
                canvas.restore()
            }
        }
    }
}
