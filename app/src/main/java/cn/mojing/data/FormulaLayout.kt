package cn.mojing.data

import android.graphics.*
import java.io.ByteArrayOutputStream
import kotlin.math.*

/** Typeset only the small, validated grammar emitted by MathText. No external font,
 * network, script interpreter or document-supplied layout code. */
internal object FormulaLayout {
    private class Box(val w:Float,val h:Float,val draw:(Canvas,Float,Float)->Unit)
    private const val GAP=8f
    private val rule=Paint(Paint.ANTI_ALIAS_FLAG).apply { color=Color.BLACK;strokeWidth=2.4f }

    private fun text(s:String,size:Float):Box {
        val p=Paint(Paint.ANTI_ALIAS_FLAG).apply { typeface=Typeface.SERIF;textSize=size;color=Color.BLACK }
        return Box(p.measureText(s),p.descent()-p.ascent()) { c,x,y -> c.drawText(s,x,y-p.ascent(),p) }
    }
    private fun row(boxes:List<Box>):Box {
        val h=boxes.maxOf { it.h }
        return Box(boxes.sumOf { it.w.toDouble() }.toFloat(),h) { c,left,y ->
            var x=left
            for(b in boxes) { b.draw(c,x,y+(h-b.h)/2);x+=b.w }
        }
    }
    private fun fraction(a:Box,b:Box):Box {
        val w=max(a.w,b.w)+GAP*2
        return Box(w,a.h+b.h+GAP*2) { c,x,y ->
            a.draw(c,x+(w-a.w)/2,y)
            c.drawLine(x,y+a.h+GAP,x+w,y+a.h+GAP,rule)
            b.draw(c,x+(w-b.w)/2,y+a.h+GAP*2)
        }
    }
    private fun radix(a:Box):Box=Box(a.w+35,a.h+GAP) {c,x,y->
        val bottom=y+a.h+GAP
        c.drawLines(floatArrayOf(x,y+a.h*.55f,x+9,bottom-8,x+9,bottom-8,x+23,y+3,
            x+23,y+3,x+32+a.w,y+3),rule)
        a.draw(c,x+30,y+GAP)
    }
    private fun script(a:Box,b:Box,upper:Boolean):Box {
        val shift=b.h*.55f
        val h=max(a.h+shift,b.h)
        return Box(a.w+b.w,h) {c,x,y->
            a.draw(c,x,if(upper) y+shift else y)
            b.draw(c,x+a.w,if(upper) y else y+h-b.h)
        }
    }
    private class Typesetter(val s:String) {
        var i=0
        fun accept(token:String):Boolean {
            if(!s.startsWith(token,i)) return false
            i+=token.length
            return true
        }
        fun group(size:Float,depth:Int):Box {
            require(accept("{"))
            val part=sequence(size,depth+1)
            require(accept("}"))
            return part
        }
        fun sequence(size:Float=52f,depth:Int=0):Box {
            require(depth<=48)
            val boxes=mutableListOf<Box>()
            while(i<s.length && s[i]!='}') {
                val small=max(20f,size*.76f)
                boxes+=when {
                    accept("\\frac") -> fraction(group(small,depth),group(small,depth))
                    accept("\\sqrt") -> radix(group(size,depth))
                    accept("^") -> script(boxes.removeAt(boxes.lastIndex),group(small,depth),true)
                    accept("_") -> script(boxes.removeAt(boxes.lastIndex),group(small,depth),false)
                    accept("\\left(") -> text("(",size)
                    accept("\\right)") -> text(")",size)
                    accept("\\pi ") -> text("π",size)
                    accept("\\times ") -> text(" × ",size)
                    accept("\\le ") -> text(" ≤ ",size)
                    accept("\\ge ") -> text(" ≥ ",size)
                    else -> text(s[i++].toString(),size)
                }
            }
            return row(boxes)
        }
    }
    private fun matrix(tex:String):Box {
        val cells=tex.removePrefix("\\begin{bmatrix}").removeSuffix("\\end{bmatrix}").split("\\\\").map {
            it.split(" & ").map { cell -> Typesetter(cell).sequence(43f) }
        }
        val widths=cells.first().indices.map { j->cells.maxOf {it[j].w}+32f }
        val heights=cells.map {r->r.maxOf {it.h}+12f}
        val w=widths.sum()
        val h=heights.sum()
        return Box(w,h) {c,x,y->
            var top=y
            cells.forEachIndexed { i,r->
                var left=x
                r.forEachIndexed { j,b->
                    b.draw(c,left+(widths[j]-b.w)/2,top+(heights[i]-b.h)/2)
                    left+=widths[j]
                }
                top+=heights[i]
            }
            for(dir in listOf(1,-1)) {
                val l=if(dir==1) x+2 else x+w-2
                c.drawLines(floatArrayOf(l+dir*12,y,l,y,l,y,l,y+h,l,y+h,l+dir*12,y+h),rule)
            }
        }
    }
    fun bitmap(expression:String):Bitmap? {
        val code=MathText.latex(expression) ?: return null
        val b=try {
            if(code.startsWith("\\begin")) matrix(code) else Typesetter(code).sequence()
        } catch(_:IllegalArgumentException) {return null}
        val k=minOf(1f,3584f/(b.w+32),1536f/(b.h+32))
        return Bitmap.createBitmap(ceil((b.w+32)*k).toInt(),ceil((b.h+32)*k).toInt(),Bitmap.Config.ARGB_8888).also {
            val c=Canvas(it)
            c.drawColor(Color.WHITE)
            c.scale(k,k)
            b.draw(c,16f,16f)
        }
    }
    fun png(bitmap:Bitmap)=ByteArrayOutputStream().use {
        check(bitmap.compress(Bitmap.CompressFormat.PNG,100,it))
        it.toByteArray()
    }
}

internal fun recognitionHint(score:Int)=when(score) {
    in 80..100 -> "识别较清晰"
    in 45..79 -> "部分符号可能有误"
    in 0..44 -> "建议重新框选"
    else -> "请对照原图校对"
}
