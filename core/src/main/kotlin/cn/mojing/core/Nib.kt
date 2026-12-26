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
