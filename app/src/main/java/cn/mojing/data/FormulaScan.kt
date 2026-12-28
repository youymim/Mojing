package cn.mojing.data

import android.graphics.Bitmap
import android.graphics.Color
import android.graphics.Rect
import kotlinx.coroutines.currentCoroutineContext
import kotlinx.coroutines.ensureActive

internal data class FormulaGuess(val raw:String,val expression:String,val score:Int)

/** Segment a tightly selected fraction or matrix before running the printed recognizer.
 * Never infer missing entries. Coordinates and source bitmap are left untouched. */
internal class FormulaScan(private val source:Bitmap) {
    private val w=source.width
    private val h=source.height
    private val black=BooleanArray(w*h)
    private val bounds=Rect()
    init {
        require(w in 1..1280 && h in 1..1280)
        val row=IntArray(w)
        for(y in 0 until h) {
            source.getPixels(row,0,w,0,y,w,1)
            for((x,c) in row.withIndex()) {
                if(Color.alpha(c)>110 && Color.red(c)+2*Color.green(c)+Color.blue(c)<536) {
                    black[y*w+x]=true
                    bounds.union(x,y,x+1,y+1)
                }
            }
        }
    }

    private fun groups(values:BooleanArray,base:Int,gap:Int):List<IntRange> {
        val ranges=mutableListOf<IntRange>()
        var start=-1
        var last=-1
        for(i in values.indices) if(values[i]) {
            if(start<0) start=i
            else if(i-last>gap) {
                ranges+=base+start..base+last
                start=i
            }
            last=i
        }
        if(start>=0) ranges+=base+start..base+last
        return ranges
    }

    private fun count(area:Rect,x:Int)= (area.top until area.bottom).count { black[it*w+x] }
    private fun band():IntRange? {
        if(bounds.width()<12 || bounds.height()<20) return null
        val bars=BooleanArray(bounds.height())
        for(y in bounds.top until bounds.bottom) {
            var streak=0
            for(x in bounds.left until bounds.right) {
                streak=if(black[y*w+x]) streak+1 else 0
                if(streak>=bounds.width()*.78) { bars[y-bounds.top]=true;break }
            }
        }
        return groups(bars,bounds.top,2).singleOrNull()?.takeIf {
            it.last-it.first<bounds.height()*.13 &&
                it.first-bounds.top>bounds.height()*.18 && bounds.bottom-it.last>bounds.height()*.18
        }
    }

    private fun cells():List<List<Rect>>? {
        val inner=Rect(bounds)
        if(inner.height()<24 || inner.width()<20) return null
        val rails=(inner.left until inner.right).filter { count(inner,it)>inner.height()*.75 }
        // Drop bracket strokes only when there is a matching vertical on each side.
        if(rails.isNotEmpty() && rails.first()<=inner.left+inner.width()/8 && rails.last()>=inner.right-inner.width()/8-1) {
            val ink=BooleanArray(inner.width()) { count(inner,inner.left+it)>0 }
            val segments=groups(ink,inner.left,2)
            if(segments.size<4) return null
            inner.left=segments[1].first
            inner.right=segments[segments.lastIndex-1].last+1
        }
        val rows=groups(BooleanArray(inner.height()) { y->
            (inner.left until inner.right).any { x->black[(inner.top+y)*w+x] }
        },inner.top,maxOf(5,inner.height()/16))
        if(rows.size !in 2..6) return null
        val strokeHeight=rows.maxOf { it.last-it.first+1 }
        val cols=groups(BooleanArray(inner.width()) { count(inner,inner.left+it)>0 },inner.left,maxOf(5,strokeHeight/2))
        if(cols.size !in 2..6) return null
        return rows.map { row->cols.map { col->
            val rect=Rect(col.first,row.first,col.last+1,row.last+1)
            if(col.none { count(rect,it)>0 }) return null
            rect
        } }
    }
    suspend fun read(matrix:Boolean,recognize:(Bitmap)->List<OcrWord>):FormulaGuess? {
        var score=100
        fun section(r:Rect):Pair<String,String>? {
            val bitmap=Bitmap.createBitmap(r.width()+24,r.height()+24,Bitmap.Config.ARGB_8888)
            try {
                val canvas=android.graphics.Canvas(bitmap)
                canvas.drawColor(Color.WHITE)
                canvas.drawBitmap(source,r,Rect(12,12,r.width()+12,r.height()+12),null)
                val words=recognize(bitmap)
                if(words.isEmpty()) return null
                score=minOf(score,words.minOf { it.score })
                return words.joinToString("") { it.text } to MathText.suggest(words)
            } finally { bitmap.recycle() }
        }
        if(bounds.isEmpty) return null
        if(matrix) {
            val cells=cells() ?: return null
            val pairs=cells.map { row->row.map {
                currentCoroutineContext().ensureActive()
                section(it) ?: return null
            } }
            fun format(raw:Boolean)=pairs.joinToString(";","[","]") { row->
                row.joinToString(",") { if(raw) it.first else it.second }
            }
            return FormulaGuess(format(true),format(false),score)
        }
        val bar=band()
        if(bar!=null) {
            val a=section(Rect(bounds.left,bounds.top,bounds.right,bar.first)) ?: return null
            currentCoroutineContext().ensureActive()
            val b=section(Rect(bounds.left,bar.last+1,bounds.right,bounds.bottom)) ?: return null
            return FormulaGuess("("+a.first+")/("+b.first+")","("+a.second+")/("+b.second+")",score)
        }
        val values=recognize(source)
        if(values.isEmpty()) return null
        return FormulaGuess(values.joinToString("") { it.text },MathText.suggest(values),values.minOf { it.score })
    }
}
