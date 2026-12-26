package cn.mojing.core

import java.util.UUID
import kotlin.math.*

enum class ShapeKind(val label:String) {
    LINE("直线"), CIRCLE("圆"), ELLIPSE("椭圆"), RECT("矩形"), ARROW("箭头"), TRIANGLE("三角形");
    val open get()=this==LINE || this==ARROW
}

/** Half extents in local axes. The object survives edits, while each undo revision has its own Stroke.id. */
data class Figure(val kind:ShapeKind,val center:Dot,val rx:Double,val ry:Double,val angle:Double,
                  val id:UUID=UUID.randomUUID(),val apex:Double=0.0) {
    init {
        require(rx in 0.0..1e12 && ry in 0.0..1e12 && angle.isFinite() && apex in -1.0..1.0)
        require(kind!=ShapeKind.CIRCLE || rx==ry)
    }
    fun at(x:Double,y:Double)=Dot(center.x+x*cos(angle)-y*sin(angle),center.y+x*sin(angle)+y*cos(angle),.75f)
    fun local(p:Dot):Dot {
        val x=p.x-center.x; val y=p.y-center.y
        return Dot(x*cos(angle)+y*sin(angle),y*cos(angle)-x*sin(angle))
    }
    val axial get()=kind.open || kind==ShapeKind.CIRCLE
    val start get()=at(-rx,if(axial) 0.0 else -ry)
    val end get()=at(rx,if(axial) 0.0 else ry)
    fun transformed(origin:Dot,scale:Double,rotation:Double)=
        copy(center=origin,rx=rx*scale,ry=ry*scale,angle=angle+rotation)
    fun resize(p:Dot,first:Boolean=false):Figure {
        if(axial) return (if(first) between(kind,p,end) else between(kind,start,p)).copy(id=id)
        val fixed=if(first) end else start
        val a=local(fixed); val b=local(p)
        return copy(center=mid(fixed,p),rx=abs(a.x-b.x)/2,ry=abs(a.y-b.y)/2)
    }
    private fun outline():List<Dot> = when(kind) {
        ShapeKind.LINE -> listOf(start,end)
        ShapeKind.ARROW -> {
            val wing=rx*.36
            listOf(start,end,at(rx-wing,wing*.55),end,at(rx-wing,-wing*.55))
        }
        ShapeKind.RECT -> listOf(start,at(rx,-ry),end,at(-rx,ry),start)
        ShapeKind.TRIANGLE -> listOf(at(rx*apex,-ry),end,at(-rx,ry),at(rx*apex,-ry))
        else -> {
            val n=(ceil(sqrt(max(rx,ry))*2).toInt().coerceIn(16,256))*4
            List(n+1) { i ->
                val t=(i%n)*2*PI/n
                at(rx*cos(t),ry*sin(t))
            }
        }
    }
    fun stroke(revision:String,tip:Tip)=Stroke(revision,Tip(Pen.BALL,tip.argb,tip.width),outline(),figure=this)
    companion object {
        private fun mid(a:Dot,b:Dot)=Dot((a.x+b.x)/2,(a.y+b.y)/2)
        fun between(kind:ShapeKind,a:Dot,b:Dot):Figure {
            val dx=b.x-a.x; val dy=b.y-a.y
            val radius=hypot(dx,dy)/2
            return if(kind.open || kind==ShapeKind.CIRCLE)
                Figure(kind,mid(a,b),radius,if(kind.open) 0.0 else radius,atan2(dy,dx))
            else Figure(kind,mid(a,b),abs(dx)/2,abs(dy)/2,0.0)
        }
    }
}

/** Screen thresholds are converted by the caller. Projection and angle snaps never change the ink model. */
object Guides {
    fun angle(radians:Double):Double {
        val unit=PI/12
        val near=round(radians/unit)*unit
        return if(abs(near-radians)<=PI/45) near else radians
    }
    fun constrained(a:Dot,p:Dot):Dot {
        val length=hypot(p.x-a.x,p.y-a.y)
        val theta=angle(atan2(p.y-a.y,p.x-a.x))
        return Dot(a.x+length*cos(theta),a.y+length*sin(theta))
    }
    fun project(origin:Dot,angle:Double,p:Dot):Dot {
        val x=cos(angle); val y=sin(angle)
        val d=(p.x-origin.x)*x+(p.y-origin.y)*y
        return Dot(origin.x+x*d,origin.y+y*d)
    }
}
