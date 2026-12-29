package cn.mojing.editor

import android.graphics.Paint
import android.graphics.Path
import cn.mojing.core.*
import cn.mojing.data.uid
import kotlinx.coroutines.currentCoroutineContext
import kotlinx.coroutines.ensureActive
import kotlin.math.*

enum class EraseMode(val label:String) {
    WHOLE("整笔"), LOCAL("局部"), RECT("矩形"), FREE("自由区域")
}

data class Eraser(val mode:EraseMode=EraseMode.WHOLE,val radius:Float=14f,val markersOnly:Boolean=false)
internal data class Cut(val page:Int,val before:Stroke,val after:Stroke?,val dirty:Box)

/** Coordinates are relative to the gesture, so large canvas offsets never enter a Float path. */
internal class VectorEraser(private val tool:Eraser,private val trace:List<Dot>,private val radius:Double,
                            private val pageBounds:Box?=null) {
    val markersOnly get()=tool.markersOnly
    private val start=trace.first()
    private val end=trace.last()
    private val round=tool.mode==EraseMode.LOCAL || tool.mode==EraseMode.WHOLE
    private val sweep=when(tool.mode) {
        EraseMode.RECT -> Box.between(start,end)
        else -> Box(trace.minOf { it.x },trace.minOf { it.y },trace.maxOf { it.x },trace.maxOf { it.y })
            .expand(if(round) radius else 0.0)
    }
    val area=pageBounds?.let {
        Box(max(sweep.l,it.l),max(sweep.t,it.t),min(sweep.r,it.r),min(sweep.b,it.b))
    } ?: sweep
    val empty get()=area.r<=area.l || area.b<=area.t || (tool.mode==EraseMode.FREE && trace.size<3)

    private fun editable(s:Stroke)=s.card==null && !s.item.locked && s.tip.mark==null &&
        (!markersOnly || s.tip.pen==Pen.MARKER) && s.bounds.touches(area)

    // A ribbon segment contains its narrower capsule, including both round ends.
    // Positive hits here are exact. Pressure edges, holes or a cropped page edge
    // not covered by the fast test use the filled Path intersection at commit.
    fun certainHit(s:Stroke):Boolean {
        if(tool.mode!=EraseMode.WHOLE || !editable(s) || s.contours.isNotEmpty() ||
            pageBounds?.contains(s.bounds)==false) return false
        val path=s.points
        fun near(p:Dot,a:Dot,b:Dot,r:Double):Boolean {
            val dx=b.x-a.x;val dy=b.y-a.y
            val x=p.x-a.x;val y=p.y-a.y
            val k=((x*dx+y*dy)/max(dx*dx+dy*dy,1e-24)).coerceIn(0.0,1.0)
            val u=x-dx*k;val v=y-dy*k
            return u*u+v*v<r*r
        }
        fun side(a:Dot,b:Dot,p:Dot)=(b.x-a.x)*(p.y-a.y)-(b.y-a.y)*(p.x-a.x)
        var a=path.first()
        var left=s.tip.sizeAt(path,0)*.5
        for(i in (if(path.size>1) 1 else 0)..path.lastIndex) {
            val b=path[i]
            val right=s.tip.sizeAt(path,i)*.5
            val width=min(left,right)+radius
            var u=trace.first()
            for(j in (if(trace.size>1) 1 else 0)..trace.lastIndex) {
                val v=trace[j]
                if(near(a,u,v,left+radius) || near(b,u,v,right+radius) ||
                    near(u,a,b,width) || near(v,a,b,width) ||
                    (side(a,b,u)*side(a,b,v)<0 && side(u,v,a)*side(u,v,b)<0)) return true
                u=v
            }
            a=b
            left=right
        }
        return false
    }
    private fun x(p:Dot)=(p.x-start.x).toFloat()
    private fun y(p:Dot)=(p.y-start.y).toFloat()
    private fun mask():Path {
        val path=Path()
        if(tool.mode==EraseMode.RECT) {
            path.addRect(min(0f,x(end)),min(0f,y(end)),max(0f,x(end)),max(0f,y(end)),Path.Direction.CW)
            return path
        }
        path.moveTo(0f,0f)
        for(p in trace) path.lineTo(x(p),y(p))
        if(!round) {
            path.close()
            path.fillType=Path.FillType.EVEN_ODD
            return path
        }
        if(trace.all { x(it)==0f && y(it)==0f }) {
            path.addCircle(0f,0f,radius.toFloat(),Path.Direction.CW)
            return path
        }
        val pen=Paint().apply {
            style=Paint.Style.STROKE
            strokeWidth=(radius*2).toFloat()
            strokeCap=Paint.Cap.ROUND
            strokeJoin=Paint.Join.ROUND
        }
        return Path().also { check(pen.getFillPath(path,it)) }
    }

    // Bound the number of overlapping circles in each native path operation. Keep
    // both endpoints at block boundaries so the pressure ribbon has no seams.
    private suspend fun outline(s:Stroke):Path {
        if(s.contours.isNotEmpty() || s.points.size<=96)
            return Ribbon(s.tip,start.x,start.y,1.0).load(s).path
        val stack=mutableListOf<Path?>()
        for(first in 0 until s.points.lastIndex step 95) {
            currentCoroutineContext().ensureActive()
            val ribbon=Ribbon(s.tip,start.x,start.y,1.0)
            for(i in first..min(s.points.lastIndex,first+95))
                ribbon.append(s.points[i],s.tip.sizeAt(s.points,i))
            var level=0
            while(level<stack.size) {
                val left=stack[level] ?: break
                check(ribbon.path.op(left,Path.Op.UNION)) { "笔迹合并失败" }
                stack[level]=null
                level++
            }
            if(level==stack.size) stack.add(ribbon.path) else stack[level]=ribbon.path
        }
        return stack.filterNotNull().reduce { left,right ->
            check(left.op(right,Path.Op.UNION)) { "笔迹合并失败" }
            left
        }
    }

    suspend fun apply(page:Int,candidates:List<Stroke>):List<Cut> {
        if(empty) return emptyList()
        require(trace.size<=4096) { "擦除轨迹太长，请分次擦除" }
        val mask by lazy {
            mask().also { cut->
                // Cropped-away ink does not belong to the neighbouring page or gutter.
                if(pageBounds!=null && !pageBounds.contains(sweep)) {
                    val clip=Path()
                    clip.addRect((pageBounds.l-start.x).toFloat(),(pageBounds.t-start.y).toFloat(),
                        (pageBounds.r-start.x).toFloat(),(pageBounds.b-start.y).toFloat(),Path.Direction.CW)
                    check(cut.op(clip,Path.Op.INTERSECT)) { "无法确定页面边界" }
                }
            }
        }
        val changes=mutableListOf<Cut>()
        var bytes=0L
        for(s in candidates) {
            currentCoroutineContext().ensureActive()
            if(!editable(s)) continue
            val fast=s.points.size.toLong()*trace.size<=32000 && certainHit(s)
            val remains=if(fast) null else {
                val ink=outline(s)
                val hit=Path()
                check(hit.op(ink,mask,Path.Op.INTERSECT)) { "笔迹相交计算失败" }
                if(hit.isEmpty) continue
                if(tool.mode==EraseMode.WHOLE) null else subtract(s,ink,mask)
            }
            bytes+=remains?.let(InkCodec::length) ?: 0
            require(bytes<=32L*1024*1024 && changes.size<2000) { "擦除范围过大，请分次操作" }
            val dirty=if(remains==null) s.bounds else Box(max(area.l,s.bounds.l),max(area.t,s.bounds.t),
                min(area.r,s.bounds.r),min(area.b,s.bounds.b))
            changes.add(Cut(page,s,remains,dirty))
        }
        return changes
    }

    private fun subtract(s:Stroke,ink:Path,mask:Path):Stroke? {
        val result=Path()
        check(result.op(ink,mask,Path.Op.DIFFERENCE)) { "笔迹切割失败" }
        if(result.isEmpty) return null
        val rings=contours(result)
        check(rings.isNotEmpty()) { "轮廓精度不足，请缩小擦除范围" }
        return s.copy(id=uid(),contours=rings,figure=null,meta=s.item)
    }

    // Path.approximate emits equal distance fractions on either side of a moveTo.
    private fun contours(path:Path):List<List<Dot>> {
        val samples=path.approximate(.015f)
        val rings=mutableListOf<List<Dot>>()
        var ring=mutableListOf<Dot>()
        fun close() {
            if(ring.size>1 && ring.last()==ring.first()) ring.removeAt(ring.lastIndex)
            if(ring.size>=3) rings.add(ring)
            ring=mutableListOf()
        }
        for(i in samples.indices step 3) {
            val dot=Dot(start.x+samples[i+1],start.y+samples[i+2])
            if(dot==ring.lastOrNull()) continue
            if(i>0 && samples[i]==samples[i-3]) close()
            ring.add(dot)
        }
        close()
        return rings
    }
}
