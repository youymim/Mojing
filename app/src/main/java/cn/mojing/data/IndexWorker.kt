package cn.mojing.data

import android.content.Context
import android.graphics.Bitmap
import android.graphics.Canvas
import android.graphics.Color
import android.graphics.Paint
import androidx.room.withTransaction
import cn.mojing.core.*
import kotlinx.coroutines.*
import kotlinx.coroutines.flow.first
import java.io.*
import java.security.MessageDigest
import kotlin.math.*

internal fun OcrWord.quad(map:(Double,Double)->Dot):Quad=with(area) {
    Quad(map(l,t),map(r,t),map(r,b),map(l,b))
}

internal fun scanLayout(page:Int,blocks:List<TextBlock>):TextPage {
    val content=StringBuilder()
    val spans=ArrayList<Span>()
    for((line,row) in blocks.withIndex()) {
        if(row.value.isBlank()) continue
        if(content.isNotEmpty()) content.append('\n')
        val offset=content.length
        content.append(row.value)
        if(row.geometry.isEmpty()) {
            val quad=OcrWord("",0,row.box,line).quad { x,y->Dot(x,y) }
            spans.add(Span(offset,content.length,quad,line))
        } else DataInputStream(row.geometry.inputStream()).use { input->
            repeat(input.readInt()) {
                val start=input.readInt()
                val end=input.readInt()
                fun dot()=Dot(input.readDouble(),input.readDouble())
                spans.add(Span(offset+start,offset+end,Quad(dot(),dot(),dot(),dot()),line))
            }
        }
    }
    return TextPage(page,content.toString(),spans)
}

internal fun words(doc:String,page:Int,type:Int,stamp:String,source:List<OcrWord>,
                   transform:(Double,Double)->Dot):List<TextBlock> =
    source.groupBy { it.line }.values.flatMap { it.chunked(30) }.mapIndexed { i,line->
        val bytes=ByteArrayOutputStream()
        val text=StringBuilder()
        val boxes=mutableListOf<Box>()
        DataOutputStream(bytes).use { data->
            data.writeInt(line.size)
            for(word in line) {
                if(text.isNotEmpty() && text.last().code<128 && word.text.first().code<128) text.append(' ')
                data.writeInt(text.length)
                text.append(word.text)
                data.writeInt(text.length)
                val q=word.quad(transform)
                for(p in q.points()) { data.writeDouble(p.x);data.writeDouble(p.y) }
                boxes+=q.bounds
            }
        }
        TextBlock(doc=doc,page=page,type=type,stamp=stamp+"-"+i,value=text.toString(),
            score=line.map { it.score }.average().toInt(),box=boxes.reduce(Box::union),geometry=bytes.toByteArray())
    }

/** Fixed-length sequence feature for user-corrected handwriting. Translation and scale independent. */
internal fun penTrace(lines:List<Stroke>,box:Box):ByteArray {
    val count=lines.sumOf { it.points.size }
    val step=max(box.r-box.l,box.b-box.t).coerceAtLeast(.01)
    val result=ByteArray(65)
    result[0]=min(127,lines.size).toByte()
    var offset=0
    var index=0
    for(line in lines) {
        while(index<32) {
            val i=((count-1).toLong()*index/31).toInt()-offset
            if(i>=line.points.size) break
            val p=line.points[i]
            result[1+index*2]=((p.x-box.l)*120/step).roundToInt().toByte()
            result[2+index*2]=((p.y-box.t)*120/step).roundToInt().toByte()
            index++
        }
        offset+=line.points.size
    }
    return result
}
internal fun nearestLabel(trace:ByteArray,examples:List<TextBlock>):String? {
    val ranked=examples.filter { it.trace.size==65 && it.trace[0]==trace[0] }.map { sample->
        sample.value to (1..64).sumOf { abs(sample.trace[it]-trace[it]) }/64.0
    }.sortedBy { it.second }
    val best=ranked.firstOrNull() ?: return null
    return best.first.takeIf { best.second<=5.0 && ranked.none { it.first!=best.first && it.second<best.second+2 } }
}

internal data class ScanPage(val bitmap:Bitmap,val width:Int,val height:Int)
internal fun rasterPage(file:File,source:Int)=file.openPdf().use { pdf->pdf.openPage(source).use { page->
    val k=min(3.0,2048.0/max(page.width,page.height))
    val bitmap=Bitmap.createBitmap(max(1,(page.width*k).toInt()),max(1,(page.height*k).toInt()),Bitmap.Config.ARGB_8888)
    try {
        bitmap.eraseColor(Color.WHITE)
        page.render(bitmap,null,null,android.graphics.pdf.PdfRenderer.Page.RENDER_MODE_FOR_DISPLAY)
        ScanPage(bitmap,page.width,page.height)
    } catch(e:Exception) {bitmap.recycle();throw e}
} }

internal class IndexWorker(private val ctx:Context,private val lib:Library,private val ocr:Recognizer,
    private val raster:(File,Int)->ScanPage=::rasterPage) {
    private val db=lib.catalog()
    private val version="v1-fast-87416418"
    private val completion="v2-mixed-87416418"
    private val empty=Box(.0,.0,.0,.0)
    private suspend fun original(d:Document,p:Int,plan:PagePlan,out:MutableList<TextBlock>) {
        val source=plan.byId.getValue(p).source
        if(source<0) return
        val file=Originals(ctx,db).file(d.id)
        val key=version+"-pdf-"+source
        val result=PdfText(ctx,plan=plan).read(file,p)
        val native=result.layout
        if(native!=null && native.text.isNotBlank() && native.spans.isNotEmpty()) {
            for((n,span) in native.spans.groupBy { it.line }.values.flatMap { it.chunked(500) }.withIndex()) {
                val value=native.text.substring(span.first().start,span.last().end).take(16000)
                out.add(TextBlock(doc=d.id,page=p,type=TextBlock.PDF,stamp=key+"-"+n,value=value,
                    score=-1,box=span.map { it.quad.bounds }.reduce(Box::union)))
            }
            if(!result.hasImages) return
        }
        val page=raster(file,source)
        val bitmap=page.bitmap
        try {
            val scaleX=page.width.toDouble()/bitmap.width
            val scaleY=page.height.toDouble()/bitmap.height
            val spans=native?.spans.orEmpty()
            if(spans.isNotEmpty()) maskNative(bitmap,spans,scaleX,scaleY)
            val scanKey=if(spans.isEmpty()) key else "$key-mixed"
            out+=readScan(bitmap,ocr,d.id,p,scanKey,scaleX,scaleY)
        } finally { bitmap.recycle() }
    }
    private suspend fun picture(d:Document,p:Int,s:Stroke,out:MutableList<TextBlock>) {
        val card=requireNotNull(s.card)
        val key=version+"-card-"+signature(listOf(s))
        if(card.text.isNotBlank()) {
            out+=TextBlock(doc=d.id,page=p,type=TextBlock.CARD,stamp=key,value=card.text,score=-1,box=s.bounds)
            return
        }
        val b=renderCard(ctx,s,1600)
        try {
            out+=readScan(b,ocr,d.id,p,key,1.0,1.0,TextBlock.IMAGE) { x,y->
                val u=(x/b.width-.5)*card.width
                val v=(y/b.height-.5)*card.height
                Dot(card.center.x+u*cos(card.angle)-v*sin(card.angle),card.center.y+u*sin(card.angle)+v*cos(card.angle))
            }
        } finally { b.recycle() }
    }
    private fun signature(lines:List<Stroke>):String {
        val hash=MessageDigest.getInstance("SHA-256")
        for(s in lines) hash.update(InkCodec.encode(s.copy(meta=null)))
        return hash.digest().take(16).joinToString("") { "%02x".format(it) }
    }
    private fun hand(d:Document,p:Int,lines:List<Stroke>,examples:List<TextBlock>):TextBlock {
        val b=lines.map { it.bounds }.reduce(Box::union)
        val trace=penTrace(lines,b)
        val learned=nearestLabel(trace,examples)
        val scale=min(10.0,min(1200.0/(b.r-b.l).coerceAtLeast(.1),220.0/(b.b-b.t).coerceAtLeast(.1)))
        val pixels=Bitmap.createBitmap(32+((b.r-b.l)*scale).toInt(),32+((b.b-b.t)*scale).toInt(),Bitmap.Config.ARGB_8888)
        val result=try {
            if(learned!=null) emptyList() else {
                val canvas=Canvas(pixels)
                canvas.drawColor(Color.WHITE)
                canvas.translate(16f,16f)
                val pen=Paint(Paint.ANTI_ALIAS_FLAG).apply {
                    color=Color.BLACK;strokeCap=Paint.Cap.ROUND;strokeWidth=3.5f
                }
                for(s in lines) {
                    var a=s.points.first()
                    for(dot in s.points) {
                        canvas.drawLine(((a.x-b.l)*scale).toFloat(),((a.y-b.t)*scale).toFloat(),
                            ((dot.x-b.l)*scale).toFloat(),((dot.y-b.t)*scale).toFloat(),pen)
                        a=dot
                    }
                }
                ocr.read(pixels,true)
            }
        } finally { pixels.recycle() }
        return TextBlock(doc=d.id,page=p,type=TextBlock.HAND,stamp=version+"-ink-"+signature(lines),
            value=learned ?: result.joinToString("") { it.text }.take(16000),
            score=if(result.isEmpty()) -1 else result.map { it.score }.average().toInt(),box=b,trace=trace)
    }
    suspend fun index(d:Document,p:Int,plan:PagePlan?,rebuild:Boolean=false):Boolean=withContext(Dispatchers.IO) {
        require(!d.trash && p in 0 until d.pages)
        if(!rebuild && db.indexed(d.id,p,completion)) return@withContext false
        val token=TextBlock(doc=d.id,page=p,type=0,stamp=completion,value="",score=0,box=empty,active=false)
        lib.withTransaction { db.clearPending(d.id,p);db.addBlocks(listOf(token)) }
        val rows=mutableListOf<TextBlock>()
        if(plan!=null) original(d,p,plan,rows)
        val examples=db.samples(d.id)
        val group=mutableListOf<Stroke>()
        fun flush() {
            if(group.isNotEmpty()) {
                rows+=hand(d,p,group,examples)
                group.clear()
            }
        }
        var after=0L
        while(true) {
            ensureActive()
            val batch=db.sourceRows(d.id,p,after)
            if(batch.isEmpty()) break
            for(row in batch) {
                ensureActive()
                val s=row.stroke()
                if(s.card!=null) { flush();picture(d,p,s,rows);continue }
                if(s.figure!=null || s.tip.mark!=null || s.contours.isNotEmpty() || s.tip.pen==Pen.MARKER) continue
                val prev=group.lastOrNull()?.bounds
                if(group.size>=40 || (prev!=null && !prev.expand(max(24.0,prev.b-prev.t)).touches(s.bounds))) flush()
                group+=s
            }
            require(rows.size<=30000) { "单页识别结果过多，请分拆页面" }
            after=db.ordinal(batch.last().id)
        }
        flush()
        ensureActive()
        lib.withTransaction {
            check(db.currentIndex(token.id)) { "页面已修改，请继续索引" }
            val saved=db.proofs(d.id,p).associateBy { it.stamp }.toMutableMap()
            val merged=rows.map { row->
                val proof=saved.remove(row.stamp)
                if(proof==null) row else row.copy(value=proof.value,proof=true,geometry=byteArrayOf())
            }
            db.dropPage(d.id,p)
            db.addBlocks(merged+saved.values.map { it.copy(active=false) }+token.copy(active=true))
        }
        true
    }
}
