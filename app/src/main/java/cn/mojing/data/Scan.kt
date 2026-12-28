package cn.mojing.data

import android.graphics.*
import cn.mojing.core.*
import kotlinx.coroutines.currentCoroutineContext
import kotlinx.coroutines.ensureActive
import kotlin.math.*

/** Preserve PDF reading order and individual character offsets. Interleave OCR lines without
 * turning nearby native spans into a single raster box. */
internal fun combinedLayout(native:TextPage?,scan:TextPage):TextPage {
    if(native==null || native.spans.isEmpty()) return scan
    if(scan.spans.isEmpty()) return native
    val text=StringBuilder()
    val spans=mutableListOf<Span>()
    var n=0
    fun append(page:TextPage,line:List<Span>) {
        if(text.isNotEmpty()) text.append('\n')
        val start=line.first().start
        val delta=text.length-start
        text.append(page.text,start,line.last().end)
        for(s in line) spans+=s.copy(start=s.start+delta,end=s.end+delta,line=n)
        n++
    }
    val lines=scan.spans.groupBy { it.line }.values.sortedBy { it.first().quad.bounds.t }
    var next=0
    for(line in native.spans.groupBy { it.line }.values) {
        while(next<lines.size && lines[next].first().quad.bounds.t<line.first().quad.bounds.t)
            append(scan,lines[next++])
        append(native,line)
    }
    while(next<lines.size) append(scan,lines[next++])
    return TextPage(scan.page,text.toString(),spans)
}

internal fun maskNative(bitmap:Bitmap,spans:List<Span>,sx:Double,sy:Double) {
    val canvas=Canvas(bitmap)
    val paint=Paint().apply { color=Color.WHITE }
    for(span in spans) {
        val b=span.quad.bounds
        canvas.drawRect((b.l/sx).toFloat()-1f,(b.t/sy).toFloat()-1f,
            (b.r/sx).toFloat()+1f,(b.b/sy).toFloat()+1f,paint)
    }
}

/** Maximise row concentration on a bounded, sparse sample of ink. Abstain on photos,
 * short snippets, graphics without a dominant orientation, and already level pages. */
internal suspend fun skew(bitmap:Bitmap):Double {
    val w=bitmap.width
    val h=bitmap.height
    if(min(w,h)<128) return 0.0
    val step=max(1,max(w,h)/720)
    val xs=IntArray(80000)
    val ys=IntArray(80000)
    val pixels=IntArray(w)
    var count=0
    for(y in 0 until h step step) {
        bitmap.getPixels(pixels,0,w,0,y,w,1)
        for(x in 0 until w step step) {
            val c=pixels[x]
            if(Color.green(c)*2+Color.red(c)+Color.blue(c)<540) {
                if(count==xs.size) return 0.0
                xs[count]=x;ys[count++]=y
            }
        }
    }
    if(count<250 || count*step*step>w*h*.20) return 0.0
    val hist=IntArray(w+h+4)
    fun score(angle:Double):Long {
        hist.fill(0)
        val slope=tan(Math.toRadians(angle))
        var result=0L
        for(i in 0 until count) {
            val row=((ys[i]-slope*(xs[i]-w*.5)+w*.5)/step).roundToInt()
            result+=hist[row]++
        }
        return result
    }
    val flat=score(0.0)
    var best=flat
    var angle=0.0
    for(i in -24..24) {
        currentCoroutineContext().ensureActive()
        val value=score(i*.5)
        if(value>best) {best=value;angle=i*.5}
    }
    return if(best>flat*1.14 && abs(angle)>=.5) angle else 0.0
}

internal suspend fun readScan(bitmap:Bitmap,ocr:Recognizer,doc:String,page:Int,key:String,
    sx:Double,sy:Double,type:Int=TextBlock.SCAN,
    project:(Double,Double)->Dot={ x,y->Dot(x*sx,y*sy) }):List<TextBlock> {
    val degrees=skew(bitmap)
    currentCoroutineContext().ensureActive()
    if(degrees==0.0) return words(doc,page,type,key,ocr.read(bitmap,false),project)
    val w=bitmap.width
    val h=bitmap.height
    val a=Math.toRadians(degrees)
    val sin=sin(a)
    val cos=cos(a)
    val width=ceil(w*cos+h*abs(sin)).toInt()
    val height=ceil(h*cos+w*abs(sin)).toInt()
    val rotated=Bitmap.createBitmap(width,height,Bitmap.Config.ARGB_8888)
    try {
        Canvas(rotated).apply {
            drawColor(Color.WHITE)
            translate(width/2f,height/2f)
            rotate(-degrees.toFloat())
            drawBitmap(bitmap,-w/2f,-h/2f,Paint(Paint.FILTER_BITMAP_FLAG))
        }
        return words(doc,page,type,"$key-tilt",ocr.read(rotated,false)) { x,y->
            val u=x-width*.5
            val v=y-height*.5
            project((u*cos-v*sin+w*.5).coerceIn(0.0,w.toDouble()),
                (u*sin+v*cos+h*.5).coerceIn(0.0,h.toDouble()))
        }
    } finally { rotated.recycle() }
}
