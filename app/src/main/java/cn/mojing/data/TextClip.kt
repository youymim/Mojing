package cn.mojing.data

import android.graphics.Canvas
import android.graphics.Paint
import android.text.StaticLayout
import android.text.TextPaint
import cn.mojing.core.*

const val MAX_CLIP_TEXT=16000
const val MAX_CLIP_LINES=512

/** Store just the source polygons. Editing the displayed text never changes these. */
fun Passage.coordinates()=quads.flatMap(Quad::points).joinToString(",") { "${it.x},${it.y}" }
fun String.sourceQuads():List<Quad> {
    require(length<=MAX_CLIP_LINES*208)
    val values=split(',')
    require(values.size%8==0 && values.size in 8..MAX_CLIP_LINES*8)
    return values.map { it.toDouble().also { n->require(n in 0.0..1e6) } }.chunked(8) { p ->
        Quad(Dot(p[0],p[1]),Dot(p[2],p[3]),Dot(p[4],p[5]),Dot(p[6],p[7]))
    }
}

// Lay out at a fixed logical width. Both interactive and exported copies use identical wrapping.
internal fun clipLayout(value:String):StaticLayout {
    val paint=TextPaint(Paint.ANTI_ALIAS_FLAG).apply { textSize=16f;color=0xff213451.toInt() }
    return StaticLayout.Builder.obtain(value,0,value.length,paint,376)
        .setLineSpacing(2f,1f).build()
}
fun Excerpt.withText(value:String):Excerpt {
    require(value.isNotBlank() && value.length<=MAX_CLIP_TEXT)
    val height=(clipLayout(value).height+24)*width/400
    require(height in .01..100000.0) { "文字摘录过长，请分段摘录" }
    return copy(content=value,textHeight=height)
}
internal fun drawTextClip(canvas:Canvas,layout:StaticLayout,x:Float,y:Float,width:Float) {
    canvas.save()
    canvas.translate(x,y)
    canvas.scale(width/400f,width/400f)
    canvas.drawRect(0f,0f,400f,layout.height+24f,Paint().apply { color=android.graphics.Color.WHITE })
    canvas.translate(12f,12f)
    layout.draw(canvas)
    canvas.restore()
}
