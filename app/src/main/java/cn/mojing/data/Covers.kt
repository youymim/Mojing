package cn.mojing.data

import android.content.Context
import android.graphics.*
import android.graphics.pdf.PdfRenderer
import android.util.LruCache
import androidx.room.InvalidationTracker
import cn.mojing.core.Box
import cn.mojing.core.InkCodec
import cn.mojing.core.Stroke
import cn.mojing.editor.Ribbon
import kotlinx.coroutines.*
import kotlinx.coroutines.flow.*
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import kotlin.math.*

/** Only committed, visible content is sampled. Never write thumbnails to external storage. */
class Covers(private val context:Context,private val lib:Library,bytes:Int=8*1024*1024) {
    private val dao=lib.catalog()
    private val lock=Mutex()
    private data class Key(val id:String,val access:Long,val paper:Paper,val page:Int?,val generation:Long)
    private val cache=object:LruCache<Key,Bitmap>(bytes) {
        override fun sizeOf(key:Key,value:Bitmap)=value.allocationByteCount
    }
    val generation=MutableStateFlow(0L)
    private val observer=object:InvalidationTracker.Observer("strokes","layers","BoardStyle","Topic","Reference","pdf_pages") {
        override fun onInvalidated(tables:Set<String>) { generation.update { it+1 } }
    }
    suspend fun observe():Nothing=withContext(Dispatchers.IO) {
        lib.invalidationTracker.addObserver(observer)
        try { awaitCancellation() } finally { lib.invalidationTracker.removeObserver(observer) }
    }
    private var epoch=0L
    internal fun trim()=synchronized(cache) { epoch++;cache.evictAll() }
    internal val used get()=cache.size()

    suspend fun load(d:Document,page:Int?=d.cover,revision:Long=generation.value,opened:cn.mojing.core.PagePlan?=null):Bitmap=withContext(Dispatchers.IO) {
        val started=synchronized(cache) { epoch }
        lock.withLock {
            val current=requireNotNull(dao.find(d.id)) { "文档已移除" }
            val key=Key(current.id,current.access,current.paper,page,revision)
            cache.get(key) ?: (if(current.kind==Kind.PDF) pdf(current,page,opened) else board(current)).also {
                ensureActive()
                synchronized(cache) { if(started==epoch) cache.put(key,it) }
            }
        }
    }

    private fun image(w:Double,h:Double,k:Double)=Bitmap.createBitmap(
        (w*k).roundToInt().coerceIn(1,256),(h*k).roundToInt().coerceIn(1,256),Bitmap.Config.ARGB_8888)

    private fun draw(canvas:Canvas,item:Stroke,x:Double,y:Double,k:Double,paint:Paint) {
        val card=item.card
        if(card!=null) {
            val bitmap=renderCard(context,item,384)
            try { drawCard(canvas,card,bitmap,x,y,k) } finally { bitmap.recycle() }
        } else {
            val ribbon=Ribbon(item.tip,x,y,k)
            ribbon.load(item);ribbon.draw(canvas,paint)
        }
    }

    private suspend fun board(d:Document):Bitmap {
        val area=dao.contentArea(d.id)
        val w=area.r-area.l
        val h=area.b-area.t
        val k=256.0/max(w,h)
        val image=image(w,h,k)
        val canvas=Canvas(image)
        drawPaper(canvas,d.paper,area,BoardSize(image.width,image.height,k),dao.style(d.id).first())
        dao.diagram(d.id).draw(canvas,0,area,k)
        val paint=Paint(Paint.ANTI_ALIAS_FLAG)
        BoardExport(context,lib).ink(d.id,area) { draw(canvas,it,area.l,area.t,k,paint) }
        return image
    }

    private suspend fun pdf(d:Document,requested:Int?,opened:cn.mojing.core.PagePlan?):Bitmap {
        val plan=opened ?: dao.plan(d)
        val id=requested?.takeIf { plan.position(it)>=0 } ?: plan.order.first()
        val leaf=plan.byId.getValue(id)
        val file=Originals(context,dao).file(d.id)
        if(opened==null && inspectPdf(context,file) { throw SecurityException() }.access!=null) throw SecurityException()
        return file.openPdf().use { pdf->
            val t=leaf.transform(pdf.measure(leaf))
            val w=t.size.width.toDouble()
            val h=t.size.height.toDouble()
            val k=256.0/max(w,h)
            val image=image(w,h,k)
            image.eraseColor(Color.WHITE)
            val matrix=t.renderMatrix(k.toFloat())
            if(leaf.source>=0) pdf.openPage(leaf.source).use {
                it.render(image,null,matrix,PdfRenderer.Page.RENDER_MODE_FOR_DISPLAY)
            }
            val canvas=Canvas(image)
            canvas.concat(matrix)
            if(d.template==leaf.source) dao.style(d.id).first()?.let { style ->
                canvas.save()
                canvas.clipRect(0f,0f,t.raw.width.toFloat(),t.raw.height.toFloat())
                drawPaper(canvas,d.paper,Box(0.0,0.0,t.raw.width.toDouble(),t.raw.height.toDouble()),
                    BoardSize(t.raw.width,t.raw.height,1.0),style)
                canvas.restore()
            }
            dao.diagram(d.id).draw(canvas,id,Box(0.0,0.0,t.raw.width.toDouble(),t.raw.height.toDouble()),1.0)
            val paint=Paint(Paint.ANTI_ALIAS_FLAG)
            var offset=0L
            while(true) {
                val rows=dao.visibleBatch(d.id,id,offset)
                if(rows.isEmpty()) break
                for(row in rows) {
                    currentCoroutineContext().ensureActive()
                    draw(canvas,dao.previewSource(InkCodec.decode(row.id,row.data)),0.0,0.0,1.0,paint)
                    offset++
                }
            }
            image
        }
    }
}
