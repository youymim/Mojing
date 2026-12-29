package cn.mojing.data

import android.graphics.Canvas
import android.graphics.Paint
import android.graphics.Path
import android.graphics.RectF
import cn.mojing.core.*
import com.tom_roush.pdfbox.pdmodel.PDPageContentStream
import kotlinx.coroutines.*
import kotlinx.coroutines.flow.*
import kotlin.math.*

private const val BLUE=0x335c90
private val Box.center get()=Dot((l+r)/2,(t+b)/2)

private fun Box.dock(toward:Dot):Dot {
    val c=center
    val x=toward.x-c.x
    val y=toward.y-c.y
    val k=1/max(1.0,max(abs(x)/max(.01,(r-l)/2),abs(y)/max(.01,(b-t)/2)))
    return Dot(c.x+x*k,c.y+y*k)
}

data class Connector(val page:Int,val line:List<Dot>,val color:Int=0) {
    val bounds=line.map { Box(it.x,it.y,it.x,it.y) }.reduce(Box::union).expand(2.0)
}

fun connect(page:Int,a:Box,b:Box,kind:Wire,dx:Double=0.0,dy:Double=0.0):Connector {
    val curve=kind==Wire.CURVE || (kind==Wire.ARROW && (dx!=0.0 || dy!=0.0))
    val control=Dot((a.center.x+b.center.x)/2+dx,(a.center.y+b.center.y)/2+dy)
    val p=a.dock(if(curve) control else b.center)
    val q=b.dock(if(curve) control else a.center)
    val line=mutableListOf(p)
    if(curve) for(i in 1..31) {
        val t=i/32.0
        val v=1-t
        line.add(Dot(v*v*p.x+2*v*t*control.x+t*t*q.x,v*v*p.y+2*v*t*control.y+t*t*q.y))
    }
    val last=line.last()
    line.add(q)
    if(kind==Wire.ARROW) {
        val angle=atan2(last.y-q.y,last.x-q.x)
        for(side in listOf(-.48,.48)) {
            line.add(Dot(q.x+12*cos(angle+side),q.y+12*sin(angle+side)))
            line.add(q)
        }
    }
    return Connector(page,line)
}

data class Diagram(val topics:List<Topic> = emptyList(),val paths:List<Connector> = emptyList()) {
    val boxes=topics.map { it.box }+paths.map { it.bounds }
    fun draw(canvas:Canvas,page:Int,area:Box,k:Double) {
        if(boxes.isEmpty()) return
        fun x(v:Double)=((v-area.l)*k).toFloat()
        fun y(v:Double)=((v-area.t)*k).toFloat()
        val paint=Paint(Paint.ANTI_ALIAS_FLAG).apply {
            color=BLUE or -0x1000000
            style=Paint.Style.STROKE
            strokeWidth=max(1f,2f*k.toFloat())
            strokeJoin=Paint.Join.ROUND
        }
        for(path in paths) if(path.page==page && path.bounds.touches(area)) {
            paint.color=path.color.takeUnless { it==0 } ?: (BLUE or -0x1000000)
            val p=Path()
            path.line.forEachIndexed { i,d->if(i==0) p.moveTo(x(d.x),y(d.y)) else p.lineTo(x(d.x),y(d.y)) }
            canvas.drawPath(p,paint)
        }
        paint.style=Paint.Style.FILL
        paint.textAlign=Paint.Align.CENTER
        paint.textSize=(16*k).toFloat()
        for(t in topics) if(t.box.touches(area)) {
            val b=t.box
            paint.color=if(t.parent==null) 0xff284874.toInt() else 0xff306e69.toInt()
            val r=(10*k).toFloat()
            canvas.drawRoundRect(RectF(x(b.l),y(b.t),x(b.r),y(b.b)),r,r,paint)
            paint.color=-1
            val name=android.text.TextUtils.ellipsize(t.title,android.text.TextPaint(paint),(125*k).toFloat(),
                android.text.TextUtils.TruncateAt.END).toString()
            canvas.drawText(name+if(t.folded) " +" else "",x(t.x),y(t.y+6),paint)
        }
    }
    fun pdf(out:PDPageContentStream,page:Int) {
        val lines=paths.filter { it.page==page }
        if(lines.isEmpty()) return
        out.saveGraphicsState()
        out.setLineWidth(2f)
        lines.forEach { path->
            val c=path.color.takeUnless { it==0 } ?: BLUE
            out.setStrokingColor((c ushr 16 and 255)/255f,(c ushr 8 and 255)/255f,(c and 255)/255f)
            path.line.forEachIndexed { i,d->if(i==0) out.moveTo(d.x.toFloat(),d.y.toFloat())
                else out.lineTo(d.x.toFloat(),d.y.toFloat()) }
            out.stroke()
        }
        out.restoreGraphicsState()
    }
}

fun Mind.diagram():Diagram {
    val parents=visible.associateBy { it.id }
    return Diagram(visible,visible.mapNotNull { child->
        parents[child.parent]?.let { connect(0,it.box,child.box,Wire.LINE) }
    })
}

suspend fun Catalog.diagram(doc:String):Diagram=withContext(Dispatchers.IO) {
    val tree=Mind(topics(doc).first()).diagram()
    val links=wires(doc).first()
    if(links.isEmpty()) return@withContext tree
    val targets=resolve(links.flatMap { listOf(it.start,it.end) })
    Diagram(tree.topics,tree.paths+links.mapNotNull { link->
        val a=targets[link.start] ?: return@mapNotNull null
        val b=targets[link.end] ?: return@mapNotNull null
        if(!a.shown || !b.shown || a.page!=b.page) null
        else connect(a.page,a.box,b.box,link.wire,link.dx,link.dy).copy(color=link.lineColor)
    })
}
