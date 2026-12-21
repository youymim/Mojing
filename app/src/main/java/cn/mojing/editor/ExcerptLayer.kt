package cn.mojing.editor

import android.graphics.*
import android.graphics.pdf.PdfRenderer
import android.util.LruCache
import cn.mojing.core.Box
import cn.mojing.core.Camera
import cn.mojing.data.clipLayout
import cn.mojing.data.drawTextClip
import cn.mojing.data.Excerpt
import cn.mojing.data.openPdf
import java.io.File
import kotlin.math.*
import kotlinx.coroutines.*
import kotlinx.coroutines.channels.Channel

/** Previews are derived from immutable source PDFs. One renderer is open at a time.
 * Sampling is bounded independently of the source page dimensions. */
class ExcerptLayer(private val folder:File,private val invalidate:()->Unit) {
    private val queue=Channel<List<Excerpt>>(Channel.CONFLATED)
    @Volatile private var visible=emptySet<String>()
    private val failed=mutableSetOf<String>()
    private val cache=object:LruCache<String,Bitmap>(min(24L*1024*1024,
        Runtime.getRuntime().maxMemory()/12).toInt()) {
        override fun sizeOf(key:String,value:Bitmap)=value.allocationByteCount
    }
    @Volatile private var pixelLimit=500000
    private val worker=CoroutineScope(Dispatchers.IO).launch {
        for (batch in queue) for (clip in batch) {
            ensureActive()
            if (clip.id !in visible || cache.get(clip.id)!=null) continue
            val src=File(folder,"${clip.pdf}.pdf")
            val image=try {
                src.openPdf().use { pdf ->
                    pdf.openPage(clip.page).use { page -> preview(page,clip.crop,pixelLimit) }
                }
            } catch(e:Exception) { null }
            withContext(Dispatchers.Main) {
                if (image==null) failed.add(clip.id) else cache.put(clip.id,image)
                invalidate()
            }
        }
    }
    private val layouts=LruCache<String,android.text.StaticLayout>(32)
    private val paint=Paint(Paint.ANTI_ALIAS_FLAG or Paint.FILTER_BITMAP_FLAG)
    private val dest=RectF()
    fun draw(canvas:Canvas,cam:Camera,items:List<Excerpt>,moving:Excerpt?) {
        val area=cam.area()
        val present=items.map { if(it.id==moving?.id) moving else it }.filter { it.bounds.touches(area) }
        val next=present.mapTo(mutableSetOf()){it.id}
        if (next!=visible) {
            val needed=(cache.maxSize()/max(1,next.size)/5).coerceIn(256,500000)
            if(needed<pixelLimit || needed>pixelLimit*3) {
                pixelLimit=needed
                cache.evictAll()
            }
            visible=next
            queue.trySend(present.filterNot { it.id in failed || it.content!=null })
        }
        for (clip in present) {
            val left=cam.sx(clip.x)
            val right=cam.sx(clip.x+clip.width)
            val top=cam.sy(clip.y)
            val bottom=cam.sy(clip.bounds.b)
            val footer=cam.sy(clip.y+clip.height)
            val bitmap=cache.get(clip.id)
            dest.set(left,top,right,footer)
            paint.style=Paint.Style.FILL
            paint.color=Color.WHITE
            canvas.drawRect(dest,paint)
            if(clip.content!=null) {
                val layout=layouts.get(clip.content) ?: clipLayout(clip.content).also { layouts.put(clip.content,it) }
                drawTextClip(canvas,layout,left,top,right-left)
            } else if (bitmap!=null) canvas.drawBitmap(bitmap,null,dest,paint)
            paint.color=0xffe6effa.toInt()
            canvas.drawRect(left,footer,right,bottom,paint)
            paint.color=0xff365b87.toInt()
            paint.textSize=(13*cam.scale).toFloat().coerceAtMost(64f)
            if (paint.textSize>=6f && right-left>24) {
                canvas.save()
                canvas.clipRect(left,top,right,bottom)
                val label=when {
                    clip.id in failed->"原件读取失败"
                    bitmap==null && clip.content==null->"正在载入摘录…"
                    else->"↗  第 ${clip.page+1} 页   ·   ${clip.title}"
                }
                canvas.drawText(label,left+paint.textSize*.6f,(footer+bottom)*.5f+paint.textSize*.34f,paint)
                canvas.restore()
            }
            paint.style=Paint.Style.STROKE
            paint.strokeWidth=if(clip.id==moving?.id) 3f else 1f
            paint.color=if(clip.id==moving?.id) 0xff376aac.toInt() else 0xffafc4dc.toInt()
            canvas.drawRect(left,top,right,bottom,paint)
        }
    }
    fun close() { worker.cancel();queue.close();cache.evictAll() }
    companion object {
        fun preview(page:PdfRenderer.Page,area:Box,pixels:Int=500000):Bitmap {
            val w=area.r-area.l
            val h=area.b-area.t
            require(w>0 && h>0 && area.l>=0 && area.t>=0 &&
                area.r<=page.width+.0001 && area.b<=page.height+.0001)
            val factor=min(1024.0/max(w,h),sqrt(pixels.toDouble()/(w*h)))
            val bitmap=Bitmap.createBitmap(ceil(w*factor).toInt().coerceIn(1,1024),
                ceil(h*factor).toInt().coerceIn(1,1024),Bitmap.Config.ARGB_8888)
            bitmap.eraseColor(Color.WHITE)
            val transform=Matrix().apply {
                setScale(factor.toFloat(),factor.toFloat())
                postTranslate((-area.l*factor).toFloat(),(-area.t*factor).toFloat())
            }
            page.render(bitmap,null,transform,PdfRenderer.Page.RENDER_MODE_FOR_DISPLAY)
            return bitmap
        }
    }
}
