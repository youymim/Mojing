package cn.mojing.core

import java.text.BreakIterator
import java.text.Normalizer
import java.util.Locale
import kotlin.math.*

/** Corners in reading order, starting above the first character. */
data class Quad(val a:Dot,val b:Dot,val c:Dot,val d:Dot) {
    val bounds=Box.between(a,c).union(Box.between(b,d))
    fun points()=listOf(a,b,c,d)
    fun extend(other:Quad)=Quad(a,other.b,other.c,d)
}
enum class MarkStyle(val label:String) { HIGHLIGHT("高亮"), UNDERLINE("下划线"), STRIKE("删除线") }

fun Stroke.polygons():List<Quad> {
    val style=tip.mark ?: return emptyList()
    return points.chunked(4) { (a,b,c,d) ->
        fun at(p:Dot,q:Dot,t:Double)=Dot(p.x+(q.x-p.x)*t,p.y+(q.y-p.y)*t)
        val y=if(style==MarkStyle.UNDERLINE) .94 else .52
        if(style==MarkStyle.HIGHLIGHT) Quad(a,b,c,d)
        else Quad(at(a,d,y-.045),at(b,c,y-.045),at(b,c,y+.045),at(a,d,y+.045))
    }
}

// x and y are baseline coordinates in the writing direction, independent of /Rotate.
data class Glyph(val value:String,val quad:Quad,val x:Double,val y:Double,
                 val width:Double,val em:Double,val direction:Int=0)
data class Span(val start:Int,val end:Int,val quad:Quad,val line:Int)
data class Passage(val page:Int,val text:String,val quads:List<Quad>) {
    val bounds=quads.map { it.bounds }.reduce(Box::union)
    fun stroke(id:String,style:MarkStyle,rgb:Int)=Stroke(id,
        Tip(Pen.MARKER,(rgb and 0xffffff) or ((if(style==MarkStyle.HIGHLIGHT) 88 else 255) shl 24),1f,style),
        quads.flatMap(Quad::points))
}

class TextPage(val page:Int,val text:String,val spans:List<Span>) {
    fun nearest(p:Dot,limit:Double=Double.MAX_VALUE):Int? {
        var best=limit*limit
        var index:Int?=null
        spans.forEachIndexed { i,s ->
            val b=s.quad.bounds
            val x=p.x-p.x.coerceIn(b.l,b.r)
            val y=p.y-p.y.coerceIn(b.t,b.b)
            val dist=x*x+y*y
            if(dist<best) { best=dist;index=i }
        }
        return index
    }
    fun word(index:Int):IntRange {
        val start=spans[index].start
        val words=BreakIterator.getWordInstance(Locale.CHINA)
        words.setText(text)
        return range(words.preceding(start+1),words.following(start)) ?: index..index
    }
    private fun range(start:Int,end:Int):IntRange? {
        val first=spans.indexOfFirst { it.end>start }
        val last=spans.indexOfLast { it.start<end }
        return if(first>=0 && first<=last) first..last else null
    }
    fun passage(range:IntRange):Passage {
        val result=mutableListOf<Quad>()
        var line=-1
        for(i in range) {
            val s=spans[i]
            if(s.line!=line) result.add(s.quad) else result[result.lastIndex]=result.last().extend(s.quad)
            line=s.line
        }
        return Passage(page,text.substring(spans[range.first].start,spans[range.last].end),result)
    }

    /** Keep offsets through whitespace folding, discretionary hyphens and expanded ligatures. */
    fun matches(query:String):Sequence<Pair<Passage,String>> = sequence {
        val term=Normalizer.normalize(query,Normalizer.Form.NFKC).filterNot(Char::isWhitespace)
        if(term.isEmpty()) return@sequence
        val offsets=IntArray(text.length)
        val compact=buildString {
            for(i in text.indices) {
                if(text[i].isWhitespace() || text[i]=='\u00ad' || (text[i]=='-' && text.getOrNull(i+1)=='\n')) continue
                offsets[length]=i
                append(text[i])
            }
        }
        var from=0
        while(true) {
            val i=compact.indexOf(term,from,ignoreCase=true)
            if(i<0) break
            from=i+term.length
            val a=offsets[i]
            val b=offsets[from-1]+1
            val r=range(a,b) ?: continue
            yield(passage(r) to text.substring(max(0,a-26),min(text.length,b+54)).replace(Regex("\\s+")," "))
        }
    }
}

private class Line(val glyphs:List<Glyph>) {
    val left=glyphs.first().x
    val right=glyphs.maxOf { it.x+it.width }
    val em=glyphs.first().em
}

/** Split lines at gutters, then read each overlapping column top-down. Full-width
 * headings separate column bands. Irregular tables do not have a unique reading order. */
fun layoutText(page:Int,input:List<Glyph>):TextPage {
    val text=StringBuilder()
    val spans=mutableListOf<Span>()
    var lineNo=0
    fun emit(line:Line) {
        var previous:Glyph?=null
        for(g in line.glyphs) {
            val value=Normalizer.normalize(g.value,Normalizer.Form.NFKC)
            if(value.isBlank()) {
                if(previous!=null && text.lastOrNull()!=' ') text.append(' ')
                continue
            }
            if(previous==null) {
                if(text.isNotEmpty()) text.append('\n')
            } else if(g.x-previous.x-previous.width>g.em*.18 && text.last()!=' ') text.append(' ')
            val start=text.length
            text.append(value)
            spans.add(Span(start,text.length,g.quad,lineNo))
            previous=g
        }
        while(text.lastOrNull()==' ') text.setLength(text.length-1)
        lineNo++
    }
    for(group in input.groupBy { it.direction }.values) {
        val sorted=group.sortedBy { it.y }
        var i=0
        val band=mutableListOf<Line>()
        fun flush() {
            if(band.isEmpty()) return
            val columns=mutableListOf<MutableList<Line>>()
            var edge=Double.NEGATIVE_INFINITY
            for(line in band.sortedBy { it.left }) {
                if(line.left>edge+line.em) columns.add(mutableListOf())
                columns.last().add(line)
                edge=max(edge,line.right)
            }
            for(column in columns) column.sortedBy { it.glyphs.first().y }.forEach(::emit)
            band.clear()
        }
        val width=group.maxOf { it.x+it.width }-group.minOf { it.x }
        while(i<sorted.size) {
            val first=sorted[i]
            var j=i+1
            while(j<sorted.size && sorted[j].y-first.y<first.em*.4) j++
            val row=sorted.subList(i,j).sortedBy { it.x }
            var k=0
            for(n in 1..row.size) {
                val prev=row[n-1]
                if(n==row.size || row[n].x-prev.x-prev.width>prev.em*1.5) {
                    val line=Line(row.subList(k,n))
                    if(line.right-line.left>width*.72) { flush();emit(line) }
                    else band.add(line)
                    k=n
                }
            }
            i=j
        }
        flush()
    }
    return TextPage(page,text.toString(),spans)
}
