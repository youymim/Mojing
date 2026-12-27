package cn.mojing.core

import kotlin.math.*

data class Pose(val x: Double, val y: Double, val zoom: Double = 1.0) {
    init { require(x.isFinite() && y.isFinite() && zoom.isFinite() && zoom>0) }
}
class Camera(val w: Int, val h: Int, val base: Double, var pose: Pose) {
    val scale get() = base * pose.zoom
    fun world(x: Float,y: Float) = Dot(pose.x+(x-w*.5)/scale,pose.y+(y-h*.5)/scale)
    fun sx(x: Double) = ((x-pose.x)*scale+w*.5).toFloat()
    fun sy(y: Double) = ((y-pose.y)*scale+h*.5).toFloat()
    fun area() = Box.between(world(0f,0f),world(w.toFloat(),h.toFloat()))
    fun move(fromX: Float, fromY: Float, toX: Float, toY: Float, factor: Double) {
        if (!factor.isFinite()) return
        val fixed = world(fromX,fromY)
        val z = (pose.zoom*factor).coerceIn(.08,48.0)
        pose = Pose((fixed.x-(toX-w*.5)/(z*base)).coerceIn(-1e10,1e10),
            (fixed.y-(toY-h*.5)/(z*base)).coerceIn(-1e10,1e10),z)
    }
}

/** Sparse cells. Oversize queries scan populated records, never all empty cells. */
class Space(ranked:Boolean=true) {
    private class Item(val stroke:Stroke,var order:Long)
    private val drawOrder=Comparator<Item> { a,b->
        val rank=if(ranked) (a.stroke.meta?.rank ?: 0L).compareTo(b.stroke.meta?.rank ?: 0L) else 0
        if(rank==0) a.order.compareTo(b.order) else rank
    }
    private data class Cell(val x: Long, val y: Long)
    private val cells = hashMapOf<Cell,MutableSet<Item>>()
    private val large = mutableSetOf<Item>()
    private val data = linkedMapOf<String,Item>()
    private var next = 0L
    val size get() = data.size
    operator fun get(id:String)=data[id]?.stroke
    private inline fun visit(box: Box, block: (Cell)->Unit): Boolean {
        val l = floor(box.l/256).toLong(); val t = floor(box.t/256).toLong()
        val r = floor(box.r/256).toLong(); val b = floor(box.b/256).toLong()
        if (r-l>1024 || b-t>1024 || (r-l+1)*(b-t+1)>1024) return false
        for (x in l..r) for (y in t..b) block(Cell(x,y))
        return true
    }
    fun add(s: Stroke) {
        if (s.id in data) return
        val item=Item(s,next++)
        data[s.id]=item
        if (!visit(s.bounds) { cells.getOrPut(it){mutableSetOf()}.add(item) }) large.add(item)
    }
    /** IDs are immutable. A history reload changes only removed/introduced IDs. */
    fun changed(other:Space,dirty:(Box)->Unit) {
        for((id,s) in data) if(id !in other.data) dirty(s.stroke.bounds)
        for((id,s) in other.data) if(id !in data) dirty(s.stroke.bounds)
    }
    fun replace(id:String,stroke:Stroke) {
        val order=data.getValue(id).order
        remove(id)
        add(stroke)
        data.getValue(stroke.id).order=order
    }
    fun remove(id: String): Stroke? {
        val item=data.remove(id) ?: return null
        val s=item.stroke
        large.remove(item)
        visit(s.bounds) { c ->
            cells[c]?.let { it.remove(item); if (it.isEmpty()) cells.remove(c) }
        }
        return s
    }
    fun query(area: Box): List<Stroke> {
        val found=ArrayList<Item>()
        // Only emit at the top-left cell of the intersection. Strokes on
        // cell boundaries can belong to several buckets, including at x=0.
        if(visit(area) { cell->
            cells[cell]?.let { bucket->
                for(item in bucket) {
                    val b=item.stroke.bounds
                    if(b.touches(area) && floor(max(area.l,b.l)/256).toLong()==cell.x &&
                        floor(max(area.t,b.t)/256).toLong()==cell.y) found.add(item)
                }
            }
        }) {
            for(item in large) if(item.stroke.bounds.touches(area)) found.add(item)
        } else {
            for(item in data.values) if(item.stroke.bounds.touches(area)) found.add(item)
        }
        found.sortWith(drawOrder)
        return found.map { it.stroke }
    }
}
