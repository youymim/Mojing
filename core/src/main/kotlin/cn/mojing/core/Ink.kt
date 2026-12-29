package cn.mojing.core

import java.nio.ByteBuffer
import java.util.zip.CRC32
import kotlin.math.*

enum class Pen { FOUNTAIN, BALL, PENCIL, MARKER }
data class Tip(val pen: Pen, val argb: Int, val width: Float, val mark:MarkStyle?=null,val dynamic:Boolean=false,
               /** Null replays the original brush algorithm. New fountain pens use 0–100% taper. */
               val taper:Int?=null) {
    init { require(width in .005f..10000f && (taper==null || taper in 0..100)) }
    fun diameter(p: Float) = width * when (pen) {
        Pen.FOUNTAIN -> .25f + .94f * sqrt(p.coerceIn(0f,1f))
        Pen.PENCIL -> .5f + .55f * p
        Pen.BALL -> .94f + .08f * p
        Pen.MARKER -> 1f
    }
}
data class Dot(val x: Double, val y: Double, val pressure: Float = .6f, val ms: Int = 0) {
    init {
        require(abs(x) <= 1e12 && abs(y) <= 1e12 && pressure in 0f..1f && ms >= 0)
    }
}
data class Box(val l: Double, val t: Double, val r: Double, val b: Double) {
    fun touches(o: Box) = r >= o.l && b >= o.t && l <= o.r && t <= o.b
    fun contains(o: Box) = l <= o.l && t <= o.t && r >= o.r && b >= o.b
    fun expand(d: Double) = Box(l-d,t-d,r+d,b+d)
    fun union(o: Box) = Box(min(l,o.l),min(t,o.t),max(r,o.r),max(b,o.b))
    companion object {
        fun between(a: Dot, b: Dot) = Box(min(a.x,b.x),min(a.y,b.y),max(a.x,b.x),max(a.y,b.y))
    }
}

data class Stroke(val id: String, val tip: Tip, val points: List<Dot>,
                  val contours:List<List<Dot>> = emptyList(),val figure:Figure?=null,val card:Card?=null,val meta:Item?=null) {
    val item get()=meta ?: Item(figure?.id?.toString() ?: id)
    init { require(tip.taper==null || (tip.dynamic && card==null))
        require(points.size in 1..InkCodec.LIMIT && (tip.mark==null || points.size%4==0)) }
    init {
        require(card==null || (figure==null && contours.isEmpty() && tip.mark==null))
        require(figure==null || (tip.pen==Pen.BALL && tip.mark==null && !tip.dynamic && contours.isEmpty()))
        require(tip.mark==null || (!tip.dynamic && contours.isEmpty()))
        require(contours.all { it.size>=3 } && InkCodec.length(this)<=InkCodec.MAX_BYTES) { "轮廓过大，请分次擦除" }
    }
    val bounds: Box by lazy {
        if(contours.isNotEmpty()) return@lazy contours.map { ring ->
            Box(ring.minOf { it.x },ring.minOf { it.y },ring.maxOf { it.x },ring.maxOf { it.y })
        }.reduce(Box::union)
        var l = points[0].x
        var r = l
        var t = points[0].y
        var b = t
        for (p in points) {
            l = min(l,p.x); r = max(r,p.x); t = min(t,p.y); b = max(b,p.y)
        }
        if(card!=null) Box(l,t,r,b) else Box(l,t,r,b).expand(tip.width.toDouble())
    }
    fun hit(a: Dot, b: Dot, radius: Double): Boolean {
        if(tip.mark!=null) return false // Edit anchored marks in the annotations list.
        val d = radius + tip.width * .6
        var p = points.first()
        for (q in points) {
            if (near(p,a,b,d) || near(q,a,b,d) || near(a,p,q,d) || near(b,p,q,d) ||
                (side(a,b,p)*side(a,b,q)<0 && side(p,q,a)*side(p,q,b)<0)) return true
            p = q
        }
        return false
    }
    private fun side(a: Dot,b: Dot,p: Dot) = (p.x-a.x)*(b.y-a.y)-(p.y-a.y)*(b.x-a.x)
    private fun near(p: Dot,a: Dot,b: Dot,d: Double): Boolean {
        val x = b.x-a.x; val y = b.y-a.y
        val u = (((p.x-a.x)*x+(p.y-a.y)*y)/max(x*x+y*y,1e-24)).coerceIn(0.0,1.0)
        val dx = p.x-a.x-x*u; val dy = p.y-a.y-y*u
        return dx*dx+dy*dy <= d*d
    }
}

object InkCodec {
    const val LIMIT = 60000 // keep each SQLite blob well below 2 MiB
    private const val MAGIC = 0x4D4A494E
    private const val HEADER = 18
    private const val SAMPLE = 24
    private fun crc(bytes: ByteArray) = CRC32().run { update(bytes,0,bytes.size-4); value.toInt() }
    const val MAX_BYTES=1800000
    fun length(s:Stroke):Int = if(s.card!=null) HEADER+s.card.bytes().size+4 else if(s.figure!=null) HEADER+64+4 else HEADER + SAMPLE*s.points.size + 4 +
        if(!s.tip.dynamic && s.contours.isEmpty()) 0 else 5+s.contours.sumOf { 4+16*it.size }

    fun encode(s: Stroke): ByteArray {
        s.card?.let { card ->
            val bytes=card.bytes()
            val out=ByteBuffer.allocate(HEADER+bytes.size+4)
            out.putInt(MAGIC).put(5).put(card.kind.ordinal.toByte()).putInt(s.tip.argb)
                .putFloat(1f).putInt(bytes.size).put(bytes)
            out.putInt(crc(out.array()))
            return out.array()
        }
        val out = ByteBuffer.allocate(length(s))
        val style=s.tip.mark
        val f=s.figure
        val kind=f?.kind?.ordinal ?: style?.ordinal ?: s.tip.pen.ordinal
        val extended=s.tip.dynamic || s.contours.isNotEmpty()
        // v6 retains the v3 layout. Its flag byte stores the new dynamic profile's taper.
        val version=when {
            f!=null -> 4
            s.tip.taper!=null -> 6
            extended -> 3
            style==null -> 1
            else -> 2
        }
        out.putInt(MAGIC).put(version.toByte()).put(kind.toByte()).putInt(s.tip.argb)
            .putFloat(s.tip.width).putInt(if(f==null) s.points.size else 0)
        if(f!=null) {
            out.putLong(f.id.mostSignificantBits).putLong(f.id.leastSignificantBits)
            out.putDouble(f.center.x).putDouble(f.center.y).putDouble(f.rx).putDouble(f.ry)
            out.putDouble(f.angle).putDouble(f.apex)
        } else for (p in s.points) out.putDouble(p.x).putDouble(p.y).putFloat(p.pressure).putInt(p.ms)
        if(extended) {
            out.put((s.tip.taper ?: if(s.tip.dynamic) 1 else 0).toByte()).putInt(s.contours.size)
            for(ring in s.contours) {
                out.putInt(ring.size)
                for(p in ring) out.putDouble(p.x).putDouble(p.y)
            }
        }
        out.putInt(crc(out.array()))
        return out.array()
    }
    fun decode(id: String, bytes: ByteArray): Stroke {
        require(bytes.size >= HEADER+SAMPLE+4)
        val buf = ByteBuffer.wrap(bytes)
        require(buf.int==MAGIC)
        val version=buf.get().toInt()
        require(version in 1..6) { "笔迹版本不受支持" }
        require(buf.getInt(bytes.size-4)==crc(bytes)) { "笔迹校验失败" }
        val kind=buf.get().toInt()
        if(version==5) {
            val type=requireNotNull(CardKind.entries.getOrNull(kind))
            val color=buf.int
            require(buf.float==1f && buf.int==bytes.size-HEADER-4 && bytes.size<=MAX_BYTES)
            return Card.read(type,bytes.copyOfRange(HEADER,bytes.size-4)).stroke(id,color)
        }
        if(version==4) {
            val type=requireNotNull(ShapeKind.entries.getOrNull(kind))
            val tip=Tip(Pen.BALL,buf.int,buf.float)
            require(buf.int==0 && buf.remaining()==68)
            val objectId=java.util.UUID(buf.long,buf.long)
            return Figure(type,Dot(buf.double,buf.double),buf.double,buf.double,buf.double,objectId,buf.double).stroke(id,tip)
        }
        val mark=if(version==2) requireNotNull(MarkStyle.entries.getOrNull(kind)) else null
        val pen=if(mark==null) requireNotNull(Pen.entries.getOrNull(kind)) else Pen.MARKER
        val tip = Tip(pen,buf.int,buf.float,mark)
        val n = buf.int
        require(n in 1..LIMIT && bytes.size in (HEADER+n*SAMPLE+4)..MAX_BYTES)
        val points=List(n) { Dot(buf.double,buf.double,buf.float,buf.int) }
        if(version!=3 && version!=6) {
            require(buf.remaining()==4)
            return Stroke(id,tip,points)
        }
        val flags=buf.get().toInt()
        require(flags in 0..(if(version==6) 100 else 1))
        val count=buf.int
        require(count in 0..buf.remaining()/52)
        val contours=List(count) {
            val size=buf.int
            require(size in 3..(buf.remaining()-4)/16)
            List(size) { Dot(buf.double,buf.double) }
        }
        require(buf.remaining()==4)
        return Stroke(id,tip.copy(dynamic=version==6 || flags==1,taper=flags.takeIf { version==6 }),points,contours)
    }
}
