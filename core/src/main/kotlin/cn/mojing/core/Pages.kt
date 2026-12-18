package cn.mojing.core

import kotlin.math.*

enum class Reading(val vertical:Boolean,val continuous:Boolean,val label:String) {
    DOWN(true,true,"纵向连续"), RIGHT(false,true,"横向连续"),
    VERTICAL(true,false,"纵向分页"), HORIZONTAL(false,false,"横向分页")
}

// Source identity is independent of the slot occupied in the current layout.
data class PageId(val document:String,val source:Int)
data class PageSize(val width:Int,val height:Int) {
    init { require(width in 1..1000000 && height in 1..1000000) { "页面尺寸无效" } }
    val center get()=Pose(width*.5,height*.5)
    fun fit(w:Int,h:Int)=min(w.toDouble()/width,h.toDouble()/height)*.96
}

/** PDF bottom-left user space <-> the rotated, cropped coordinates reported by PdfRenderer. */
class PageGeometry(val size:PageSize,val crop:Box,val rotation:Int) {
    private val w=crop.r-crop.l
    private val h=crop.b-crop.t
    init { require(w>0 && h>0 && rotation in listOf(0,90,180,270)) }
    fun original(p:Dot):Dot {
        val u=p.x/size.width
        val v=p.y/size.height
        return when(rotation) {
            0 -> p.copy(x=crop.l+u*w,y=crop.b-v*h)
            90 -> p.copy(x=crop.l+v*w,y=crop.t+u*h)
            180 -> p.copy(x=crop.r-u*w,y=crop.t+v*h)
            else -> p.copy(x=crop.r-v*w,y=crop.b-u*h)
        }
    }
    fun local(p:Dot):Dot {
        val u=(p.x-crop.l)/w
        val v=(p.y-crop.t)/h
        val (x,y)=when(rotation) {
            0 -> u to 1-v
            90 -> v to u
            180 -> 1-u to v
            else -> 1-v to 1-u
        }
        return p.copy(x=x*size.width,y=y*size.height)
    }
}

data class Frame(val id:PageId,val size:PageSize,val x:Double=0.0,val y:Double=0.0) {
    val bounds=Box(x,y,x+size.width,y+size.height)
    val page get()=id.source
    fun local(p:Dot)=p.copy(x=p.x-x,y=p.y-y)
    fun document(p:Dot)=p.copy(x=p.x+x,y=p.y+y)
    fun local(box:Box)=Box(box.l-x,box.t-y,box.r-x,box.b-y)
    fun camera(c:Camera)=Camera(c.w,c.h,c.base,c.pose.copy(x=c.pose.x-x,y=c.pose.y-y))
    fun clamp(p:Dot)=p.copy(x=p.x.coerceIn(x,bounds.r),y=p.y.coerceIn(y,bounds.b))
    fun contains(p:Dot)=p.x in x..bounds.r && p.y in y..bounds.b

    /** Clip even a sparsely sampled segment that crosses both edges. Keep lift/reentry separate. */
    fun split(points:List<Dot>):List<List<Dot>> {
        if(points.size==1) return if(contains(points[0])) listOf(listOf(local(points[0]))) else emptyList()
        val result=mutableListOf<MutableList<Dot>>()
        for(i in 1 until points.size) {
            val a=points[i-1]
            val b=points[i]
            var start=0.0
            var end=1.0
            fun cut(p:Double,d:Double,lo:Double,hi:Double):Boolean {
                if(d==0.0) return p in lo..hi
                val u=(lo-p)/d
                val v=(hi-p)/d
                start=max(start,min(u,v))
                end=min(end,max(u,v))
                return start<=end
            }
            if(!cut(a.x,b.x-a.x,x,bounds.r) || !cut(a.y,b.y-a.y,y,bounds.b)) continue
            fun sample(t:Double)=local(clamp(Dot(a.x+(b.x-a.x)*t,a.y+(b.y-a.y)*t,
                (a.pressure+(b.pressure-a.pressure)*t).toFloat().coerceIn(0f,1f),
                (a.ms+(b.ms-a.ms)*t).roundToInt())))
            if(result.isEmpty() || !contains(a) || result.last().size>=InkCodec.LIMIT)
                result.add(mutableListOf(sample(start)))
            if(end>start) result.last().add(sample(end))
        }
        return result
    }
}

/** Anchor-relative layout avoids floating point loss and prefix scans on random seeks.
 * Unknown dimensions stop traversal. A measured neighbor extends only its side. */
class PageIndex(val document:String,val count:Int) {
    private val sizes=mutableMapOf<PageId,PageSize>()
    fun id(slot:Int)=PageId(document,slot).also { require(slot in 0 until count) }
    operator fun set(slot:Int,size:PageSize) { sizes[id(slot)]=size }
    operator fun get(slot:Int)=sizes[id(slot)]
    fun layout(anchor:Int,mode:Reading,area:Box,missing:(Int)->Unit={}):List<Frame> {
        val center=Frame(id(anchor),requireNotNull(get(anchor)))
        val frames=mutableListOf(center)
        val vertical=mode.vertical
        for(step in listOf(-1,1)) {
            var prev=center
            var slot=anchor+step
            while(slot in 0 until count && frames.size<128) {
                val size=get(slot) ?: run { missing(slot); null } ?: break
                val x=if(vertical) (center.size.width-size.width)*.5
                    else if(step<0) prev.x-size.width-16 else prev.bounds.r+16
                val y=if(!vertical) (center.size.height-size.height)*.5
                    else if(step<0) prev.y-size.height-16 else prev.bounds.b+16
                prev=Frame(id(slot),size,x,y)
                frames.add(prev)
                if(!mode.continuous || !prev.bounds.touches(area)) break
                slot+=step
            }
        }
        return frames
    }
}
