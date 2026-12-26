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
    private val drawOrder=compareBy<Stroke>({ if(ranked) it.meta?.rank ?: 0L else 0L },{ z[it.id] })
    private data class Cell(val x: Long, val y: Long)
    private val cells = hashMapOf<Cell,MutableSet<String>>()
    private val large = mutableSetOf<String>()
    private val data = linkedMapOf<String,Stroke>()
    private val z = hashMapOf<String,Long>()
    private var next = 0L
    val size get() = data.size
    operator fun get(id:String)=data[id]
    private inline fun visit(box: Box, block: (Cell)->Unit): Boolean {
        val l = floor(box.l/256).toLong(); val t = floor(box.t/256).toLong()
        val r = floor(box.r/256).toLong(); val b = floor(box.b/256).toLong()
        if (r-l>1024 || b-t>1024 || (r-l+1)*(b-t+1)>1024) return false
        for (x in l..r) for (y in t..b) block(Cell(x,y))
        return true
    }
    fun add(s: Stroke) {
        if (s.id in data) return
        data[s.id] = s
        z[s.id] = next++
        if (!visit(s.bounds) { cells.getOrPut(it){mutableSetOf()}.add(s.id) }) large.add(s.id)
    }
    /** IDs are immutable. A history reload changes only removed/introduced IDs. */
    fun changed(other:Space,dirty:(Box)->Unit) {
        for((id,s) in data) if(id !in other.data) dirty(s.bounds)
        for((id,s) in other.data) if(id !in data) dirty(s.bounds)
    }
    fun replace(id:String,stroke:Stroke) {
        val order=requireNotNull(z[id])
        remove(id)
        add(stroke)
        z[stroke.id]=order
    }
    fun remove(id: String): Stroke? {
        val s = data.remove(id) ?: return null
        z.remove(id)
        large.remove(id)
        visit(s.bounds) { c ->
            cells[c]?.let { it.remove(id); if (it.isEmpty()) cells.remove(c) }
        }
        return s
    }
    fun query(area: Box): List<Stroke> {
        val found = large.toMutableSet()
        if (!visit(area) { c -> cells[c]?.let { found.addAll(it) } }) {
            return data.values.filter { it.bounds.touches(area) }.sortedWith(drawOrder)
        }
        return found.mapNotNull(data::get).filter { it.bounds.touches(area) }.sortedWith(drawOrder)
    }
}
