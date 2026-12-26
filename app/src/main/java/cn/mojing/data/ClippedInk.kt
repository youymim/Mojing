package cn.mojing.data

import cn.mojing.core.Box
import cn.mojing.core.Stroke
import cn.mojing.core.sizeAt
import com.tom_roush.pdfbox.pdmodel.PDPageContentStream
import kotlin.math.*

private data class Point(val x:Double,val y:Double)

// Sutherland–Hodgman clipping of individual convex pieces of a Ribbon. A PDF clipping
// mask alone would leave the original, potentially private, path outside the page.
private inline fun List<Point>.cut(distance:(Point)->Double):List<Point> {
    if(isEmpty()) return this
    val result=ArrayList<Point>(size+1)
    var a=last()
    var da=distance(a)
    for(b in this) {
        val db=distance(b)
        if((da<0)!=(db<0)) {
            val t=da/(da-db)
            result.add(Point(a.x+t*(b.x-a.x),a.y+t*(b.y-a.y)))
        }
        if(db>=0) result.add(b)
        a=b
        da=db
    }
    return result
}

internal fun PDPageContentStream.drawClippedInk(stroke:Stroke,area:Box) {
    val w=area.r-area.l
    val h=area.b-area.t
    fun polygon(points:List<Point>) {
        val path=points.cut { it.x }.cut { w-it.x }.cut { it.y }.cut { h-it.y }
        if(path.size<3) return
        moveTo(path.first().x.toFloat(),path.first().y.toFloat())
        for(i in 1 until path.size) lineTo(path[i].x.toFloat(),path[i].y.toFloat())
        closePath()
    }
    if(stroke.contours.isNotEmpty()) {
        for(ring in stroke.contours) polygon(ring.map { Point(it.x-area.l,it.y-area.t) })
        fillEvenOdd()
        return
    }
    var x=0.0
    var y=0.0
    var radius=0.0
    for((i,p) in stroke.points.withIndex()) {
        val u=p.x-area.l
        val v=p.y-area.t
        val r=stroke.tip.sizeAt(stroke.points,i)*.5
        val dx=u-x
        val dy=v-y
        val len=hypot(dx,dy)
        if(radius>0 && len>.0001) {
            val nx=dy/len
            val ny=-dx/len
            polygon(listOf(Point(x+nx*radius,y+ny*radius),Point(u+nx*r,v+ny*r),
                Point(u-nx*r,v-ny*r),Point(x-nx*radius,y-ny*radius)))
        }
        if(u+r>0 && v+r>0 && u-r<w && v-r<h) {
            polygon(List(32) { i ->
                val angle=i*PI/16
                Point(u+r*cos(angle),v+r*sin(angle))
            })
        }
        x=u
        y=v
        radius=r
    }
    // One fill per stroke keeps the overlapping samples of a marker translucent.
    fill()
}
