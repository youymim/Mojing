package cn.mojing.editor

import cn.mojing.core.*
import kotlin.math.roundToInt

data class Brush(val pen:Pen=Pen.FOUNTAIN,val erase:Boolean=false,val argb:Int=0xff213451.toInt(),
                 val width:Float=2.4f,val opacity:Float=1f,val hand:Boolean=false,val lasso:Boolean=false,
                 val rubber:Eraser=Eraser(),val shape:ShapeKind?=null,
                 val ruler:Boolean=false,val snap:Boolean=true,val pressure:Float=1f,val smoothing:Float?=null,
                 val taper:Int=82,val straight:Boolean=false) {
    companion object {
        fun default(pen:Pen)=when(pen) {
            Pen.FOUNTAIN -> Brush()
            Pen.BALL -> Brush(pen=pen,width=2f)
            Pen.PENCIL -> Brush(pen=pen,argb=0xff383c42.toInt(),width=2.8f)
            Pen.MARKER -> Brush(pen=pen,argb=0xffffda55.toInt(),width=3.2f)
        }
    }

    fun sense(value:Float)=(.6f+(value-.6f)*pressure).coerceIn(0f,1f)
    fun tip(pdf:Boolean=false):Tip {
        val alpha=opacity*when(pen) {
            Pen.MARKER -> .33f
            Pen.PENCIL -> .38f
            else -> 1f
        }
        return Tip(pen,(argb and 0xffffff) or ((255*alpha).roundToInt() shl 24),
            width*(if(pdf) .65f else 1f)*(if(pen==Pen.MARKER) 5f else 1f),dynamic=true,taper=if(pen==Pen.FOUNTAIN) taper else 0)
    }
}
