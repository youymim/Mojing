package cn.mojing.core

import kotlin.math.*

/** Even-odd contour in document coordinates. Crossing a line selects that whole stroke. */
class Lasso(private val ring:List<Dot>) {
    init { require(ring.size>=3) }
    val bounds=Box(ring.minOf { it.x },ring.minOf { it.y },ring.maxOf { it.x },ring.maxOf { it.y })
    private data class Edge(val a:Dot,val b:Dot) {
        val box=Box.between(a,b)
        fun orientation(p:Dot)=(b.x-a.x)*(p.y-a.y)-(b.y-a.y)*(p.x-a.x)
        fun intersects(o:Edge):Boolean {
            if(!box.touches(o.box)) return false
            return orientation(o.a)*orientation(o.b)<=0 && o.orientation(a)*o.orientation(b)<=0
        }
    }
    private val buckets=Array(64) { ArrayList<Edge>() }
    private fun bucket(y:Double)=(((y-bounds.t)/max(1e-10,bounds.b-bounds.t))*64).toInt().coerceIn(0,63)
    init {
        var last=ring.last()
        for (p in ring) {
            if(last.x!=p.x || last.y!=p.y) {
                val edge=Edge(last,p)
                for (i in bucket(edge.box.t)..bucket(edge.box.b)) buckets[i].add(edge)
            }
            last=p
        }
    }

    private fun inside(p:Dot):Boolean {
        var odd=false
        for(edge in buckets[bucket(p.y)]) {
            val a=edge.a; val b=edge.b
            if(p.x>=edge.box.l && p.x<=edge.box.r && p.y>=edge.box.t && p.y<=edge.box.b &&
                edge.orientation(p)==0.0) return true
            if((a.y>p.y)!=(b.y>p.y) && p.x<a.x+(b.x-a.x)*(p.y-a.y)/(b.y-a.y)) odd=!odd
        }
        return odd
    }

    private fun crosses(segment:Edge):Boolean {
        if(bounds.touches(segment.box)) {
            for(bin in bucket(segment.box.t)..bucket(segment.box.b)) {
                for(edge in buckets[bin]) if(segment.intersects(edge)) return true
            }
        }
        return false
    }
    fun selects(stroke:Stroke):Boolean {
        if(!bounds.touches(stroke.bounds)) return false
        if(stroke.card?.contains(ring.first())==true) return true
        if(stroke.contours.isNotEmpty()) {
            var within=false
            for(path in stroke.contours) {
                if(Lasso(path).inside(ring.first())) within=!within
                if(inside(path.first())) return true
                var a=path.last()
                for(p in path) {
                    if(crosses(Edge(a,p))) return true
                    a=p
                }
            }
            return within
        }
        var last=stroke.points.first()
        if(inside(last)) return true
        for(i in 1 until stroke.points.size) {
            val point=stroke.points[i]
            val segment=Edge(last,point)
            if(crosses(segment)) return true
            last=point
        }
        return false
    }
}

/** Immutable snapshot for a selection or the private in-process clipboard. */
class InkGroup(val strokes:List<Stroke>) {
    init {
        require(strokes.isNotEmpty())
        require(strokes.size<=12000 && strokes.sumOf { it.points.size.toLong()+it.contours.sumOf { c->c.size } }<=1000000) {
            "选区过大，请分次圈选（最多 12000 项、100 万个采样点）"
        }
    }
    val bounds=strokes.map { it.bounds }.reduce(Box::union)
    val cx=(bounds.l+bounds.r)*.5
    val cy=(bounds.t+bounds.b)*.5

    fun transform(dx:Double,dy:Double,scale:Double,degrees:Double,id:()->String):InkGroup {
        require(scale.isFinite() && scale>0 && degrees.isFinite() && dx.isFinite() && dy.isFinite())
        val rad=Math.toRadians(degrees)
        val u=scale*cos(rad); val v=scale*sin(rad)
        return InkGroup(strokes.map { stroke ->
            val width=(stroke.tip.width*scale).toFloat()
            require(width in .005f..10000f) { "超出笔宽范围，请调整缩放比例" }
            fun move(p:Dot):Dot {
                val x=p.x-cx; val y=p.y-cy
                return p.copy(x=(cx+dx)+x*u-y*v,y=(cy+dy)+x*v+y*u)
            }
            val tip=stroke.tip.copy(width=width)
            val key=id()
            val result=stroke.card?.let {
                it.copy(center=move(it.center),width=it.width*scale,height=it.height*scale,angle=it.angle+rad)
                    .stroke(key,tip.argb)
            } ?: stroke.figure?.let { it.transformed(move(it.center),scale,rad).stroke(key,tip) }
                ?: Stroke(key,tip,stroke.points.map(::move),
                stroke.contours.map { it.map(::move) })
            // Revisions get fresh row IDs. Even a legacy stroke with implicit metadata keeps its logical key.
            result.copy(meta=stroke.item.takeUnless { it==result.item })
        })
    }
}
