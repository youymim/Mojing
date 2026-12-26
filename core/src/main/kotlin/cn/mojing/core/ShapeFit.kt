package cn.mojing.core

import kotlin.math.*

/** Called only after a deliberate pause. Reject ambiguous paths rather than forcing a nearest class. */
object ShapeFit {
    private fun dist(a:Dot,b:Dot)=hypot(a.x-b.x,a.y-b.y)
    private fun error(p:Dot,a:Dot,b:Dot):Double {
        val x=b.x-a.x; val y=b.y-a.y
        val k=(((p.x-a.x)*x+(p.y-a.y)*y)/max(1e-16,x*x+y*y)).coerceIn(0.0,1.0)
        return hypot(p.x-a.x-k*x,p.y-a.y-k*y)
    }
    // Segment subdivision stops once the corner budget of the most complex polygon is exhausted.
    private fun simplify(path:List<Dot>,tolerance:Double):List<Dot> {
        val indices=sortedSetOf(0,path.lastIndex)
        while(indices.size<=5) {
            var best=tolerance; var next=-1
            for((i,j) in indices.zipWithNext()) for(k in i+1 until j) {
                val d=error(path[k],path[i],path[j])
                if(d>best) { best=d; next=k }
            }
            if(next<0) break
            indices.add(next)
        }
        return indices.map(path::get)
    }
    fun detect(path:List<Dot>,dpPerUnit:Double):Figure? {
        if(path.size !in 2..4096 || dpPerUnit<=0) return null
        val a=path.first(); val b=path.last()
        val length=path.zipWithNext { p,q->dist(p,q) }.sum()
        if(length*dpPerUnit<56) return null
        val span=dist(a,b)
        val dp=1/dpPerUnit
        if(span>=56*dp && length<=span*1.055 &&
            path.all { error(it,a,b)<=min(5*dp,span*.035) }) return Figure.between(ShapeKind.LINE,a,b)
        if(path.size<4) return null
        val far=path.maxBy { dist(it,a) }
        val size=dist(a,far)
        if(size<52*dp) return null
        val tol=min(size*.045,7*dp)
        if(span>min(14*dp,size*.12)) {
            val nodes=simplify(path,tol)
            if(nodes.size !in 4..5) return null
            val shaft=Figure.between(ShapeKind.ARROW,a,nodes[1])
            if(shaft.rx<28*dp || shaft.rx*2<size-tol) return null
            val l=shaft.local(nodes[2]); val r=shaft.local(nodes.last())
            if(nodes.size==5 && dist(nodes[3],shaft.end)>tol*1.5) return null
            if(l.y*r.y>=0 || abs(l.y+r.y)>shaft.rx*.14 || abs(l.x-r.x)>shaft.rx*.16) return null
            if(listOf(l,r).any { it.x/shaft.rx !in 0.32..0.86 || abs(it.y)/(shaft.rx-it.x) !in 0.27..0.95 }) return null
            return shaft
        }
        if(length/size !in 1.85..4.4) return null
        // Split the ring at an extreme, even if the stroke started halfway along an edge.
        val first=path.indices.maxBy { dist(path[it],far) }
        val ring=path.drop(first)+path.take(first+1)
        val corners=simplify(ring,tol).dropLast(1)
        if(corners.size in 3..4) {
            val perimeter=corners.indices.sumOf { dist(corners[it],corners[(it+1)%corners.size]) }
            if(length>perimeter*1.07 || length<perimeter*.9) return null
            val (p,q)=corners
            val base=Figure.between(ShapeKind.LINE,p,q)
            val h=base.local(corners[2])
            if(base.rx<16*dp || abs(h.y)<32*dp) return null
            if(corners.size==3) {
                val i=corners.indices.maxBy { dist(corners[it],corners[(it+1)%3]) }
                val edge=Figure.between(ShapeKind.LINE,corners[i],corners[(i+1)%3])
                val top=edge.local(corners[(i+2)%3])
                if(abs(top.y)<max(32*dp,size*.25)) return null
                val flip=if(top.y>0) -1 else 1
                return Figure(ShapeKind.TRIANGLE,edge.at(0.0,top.y/2).copy(pressure=.6f),
                    edge.rx,abs(top.y)/2,edge.angle+if(flip<0) PI else 0.0,apex=(flip*top.x/edge.rx).coerceIn(-1.0,1.0))
            }
            val k=base.local(corners[3])
            if(maxOf(abs(h.x-base.rx),abs(k.x+base.rx),abs(h.y-k.y))>min(2*tol,min(base.rx*2,abs(h.y))*.16)) return null
            val half=(h.y+k.y)/4
            return Figure(ShapeKind.RECT,base.at(0.0,half).copy(pressure=.6f),base.rx,abs(half),base.angle)
        }
        if(path.size<12) return null
        // Uniform arc samples keep a slow part of the gesture from biasing the principal axes.
        var index=1; var offset=0.0
        val samples=List(96) { i ->
            val d=length*i/96
            while(index<path.lastIndex && offset+dist(path[index-1],path[index])<d) {
                offset+=dist(path[index-1],path[index]); index++
            }
            val p=path[index-1]; val q=path[index]
            val u=(d-offset)/max(dist(p,q),1e-12)
            Dot(p.x+(q.x-p.x)*u,p.y+(q.y-p.y)*u)
        }
        val mid=Dot(samples.map { it.x }.average(),samples.map { it.y }.average())
        val xx=samples.sumOf { (it.x-mid.x).pow(2)-(it.y-mid.y).pow(2) }
        val xy=samples.sumOf { (it.x-mid.x)*(it.y-mid.y) }
        val axis=Figure(ShapeKind.ELLIPSE,mid,0.0,0.0,atan2(2*xy,xx)/2)
        val points=samples.map(axis::local)
        val left=points.minOf { it.x }; val right=points.maxOf { it.x }
        val top=points.minOf { it.y }; val bottom=points.maxOf { it.y }
        val x=(right-left)/2; val y=(bottom-top)/2
        if(min(x,y)<20*dp || min(x,y)<max(x,y)*.25) return null
        val center=axis.at((right+left)/2,(bottom+top)/2).copy(pressure=.6f)
        val f=if(abs(x-y)<.10*max(x,y)) Figure(ShapeKind.CIRCLE,center,(x+y)/2,(x+y)/2,0.0)
            else axis.copy(center=center,rx=x,ry=y)
        val radii=samples.map(f::local).map { hypot(it.x/f.rx,it.y/f.ry)-1 }
        val limit=min(.065,6*dp/max(x,y))
        if(radii.maxOf { abs(it) }>2.4*limit || radii.sumOf { it*it }>limit*limit*radii.size) return null
        val perimeter=PI*(3*(x+y)-sqrt((3*x+y)*(x+3*y)))
        return f.takeIf { length/perimeter in .91..1.09 }
    }
}
