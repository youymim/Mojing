package cn.mojing.core

import kotlin.math.*

/** Speed is in document units/ms. A missing pressure axis never creates a hairline. */
object Nib {
    fun sample(raw:Dot,previous:Dot?,before:Dot?,smooth:Float,up:Boolean):Dot {
        if(previous==null || up) return raw
        val x=raw.x-previous.x; val y=raw.y-previous.y
        val a=previous.x-(before?.x ?: previous.x)
        val b=previous.y-(before?.y ?: previous.y)
        val turn=(a*x+b*y)/max(1e-9,hypot(a,b)*hypot(x,y))
        val lag=smooth.coerceIn(0f,.82f)*(.25+.75*max(0.0,turn))*
            (8.0/max(8,raw.ms-previous.ms))
        return raw.copy(x=raw.x-lag*x,y=raw.y-lag*y)
    }

    fun pressure(p:Float,stylus:Boolean,up:Boolean,previous:Dot?) = when {
        !stylus || !p.isFinite() -> .6f
        p<=0f -> if(up) previous?.pressure ?: .6f else .6f
        else -> p.coerceIn(.02f,1f)
    }
}

fun Tip.sizeAt(points:List<Dot>,i:Int,finished:Boolean=true):Float {
    val p=points[i]
    if(!dynamic) return diameter(p.pressure)
    if(taper!=null) {
        if(pen==Pen.BALL || pen==Pen.MARKER) return width
        val prev=points.getOrNull(i-1)
        // At a corner the travelled distance stays meaningful, even when vectors cancel.
        val earlier=points.getOrNull(i-2)
        val speed=if(prev==null) 0f else {
            val d=hypot(p.x-prev.x,p.y-prev.y)+
                (if(earlier==null) 0.0 else hypot(prev.x-earlier.x,prev.y-earlier.y))
            val v=d/max(2,p.ms-(earlier ?: prev).ms)
            (v/(1.0+v)).toFloat()
        }
        val force=p.pressure*.65f+(prev?.pressure ?: p.pressure)*.35f
        if(pen==Pen.PENCIL) return width*(.46f+.68f*force)*(1f-.11f*speed)
        val edge=when {
            finished && points.size==1 -> 0f
            finished -> max(.78f*(1f-i/3f),.88f*(1f-(points.lastIndex-i)/4f)).coerceAtLeast(0f)
            else -> .78f*(1f-i/3f).coerceAtLeast(0f)
        }
        return width*(.22f+1.52f*force)*(1f-.39f*speed)*(1f-edge*taper/100f)
    }
    // Keep v3's width calculation intact for old documents and backups.
    val prev=points.getOrNull(i-1)
    val v=if(prev==null) 0.0 else hypot(p.x-prev.x,p.y-prev.y)/max(2,p.ms-prev.ms)
    val speed=(v/(1.0+v)).toFloat()
    val force=(p.pressure*.72f+(prev?.pressure ?: p.pressure)*.28f)
    val taper=if(finished && points.size==1) 1f else {
        val lead=min(1f,i*.5f)
        val tail=if(finished) min(1f,(points.lastIndex-i)*.5f) else 1f
        min(lead,tail)
    }
    return width * when(pen) {
        Pen.FOUNTAIN -> (.18f+1.14f*sqrt(force))*(1-.34f*speed)*(.42f+.58f*taper)
        Pen.BALL -> (.83f+.22f*force)*(1-.08f*speed)*(.87f+.13f*taper)
        Pen.PENCIL -> (.32f+.86f*force*force)*(1-.26f*speed)*(.68f+.32f*taper)
        Pen.MARKER -> (.94f+.08f*force)*(1-.035f*speed)*(.96f+.04f*taper)
    }
}

val Tip.textured get()=pen==Pen.PENCIL && taper!=null

/**
 * Graphite fragments inside the nib. All positions are relative to document samples,
 * independent of tile origin, display density, zoom and revision ID. One extra fill
 * gives pressure-dependent tone without repeatedly darkening coincident samples.
 */
inline fun pencilGrains(index:Int,previous:Dot?,point:Dot,fromRadius:Double,radius:Double,
                        emit:(x:Double,y:Double,radius:Double)->Unit) {
    val start=previous ?: point
    val dx=point.x-start.x
    val dy=point.y-start.y
    val length=hypot(dx,dy)
    val nx=if(length>0) dy/length else 1.0
    val ny=if(length>0) -dx/length else 0.0
    val first=if(previous==null) radius else fromRadius
    val rows=ceil(length/(first+radius)*3).toInt().coerceIn(1,12)
    var seed=index*0x4c957f2d+214013
    for(j in 0 until rows) {
        val t=(j+.5)/rows
        val force=start.pressure+(point.pressure-start.pressure)*t
        val r=first+(radius-first)*t
        repeat(1+(3*force).roundToInt()) {
            seed=seed*1664525+1013904223
            val lateral=((seed ushr 8)/16777216.0-.5)*1.38*r
            seed=seed*1664525+1013904223
            val along=((seed ushr 8)/16777216.0-.5)*.48*r
            val size=(.07+.21*force)*r
            emit(start.x+t*dx+nx*lateral-ny*along,start.y+t*dy+ny*lateral+nx*along,size)
        }
    }
}
