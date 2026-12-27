package cn.mojing.editor

import android.graphics.*
import android.graphics.pdf.PdfRenderer
import android.util.LruCache
import cn.mojing.core.Box
import cn.mojing.core.Stroke
import cn.mojing.data.renderCard
import kotlin.math.*
import kotlinx.coroutines.*
import kotlinx.coroutines.channels.Channel

/** A single decoder per viewport keeps simultaneous large photos out of the heap. */
internal class CardCache(context:android.content.Context,private val refresh:(Stroke)->Unit,
                         private val failure:(String)->Unit,private val resolve:suspend (Stroke)->Stroke={it}) {
    private val ctx=context.applicationContext
    private data class Preview(val edge:Int,val image:Bitmap)
    private val cache=object:LruCache<String,Preview>(min(24L*1024*1024,
        Runtime.getRuntime().maxMemory()/12).toInt()) {
        override fun sizeOf(key:String,value:Preview)=value.image.allocationByteCount
    }
    private val pending=mutableSetOf<String>()
    private val failed=mutableSetOf<String>()
    private val queue=Channel<Pair<Stroke,Int>>(64)
    private var epoch=0L
    private val worker=CoroutineScope(Dispatchers.Main.immediate).launch {
        for((s,edge) in queue) {
            val started=epoch
            val image=try { withContext(Dispatchers.IO) { renderCard(ctx,resolve(s),edge) } }
            catch(e:CancellationException) { throw e }
            catch(e:Exception) { if(started==epoch) { failed.add(s.id);failure(e.message ?: "无法读取图片") };null }
            if(started!=epoch) { image?.recycle();continue }
            pending.remove(s.id)
            if(image!=null) cache.put(s.id,Preview(edge,image))
            refresh(s)
        }
    }
    fun get(s:Stroke,scale:Double):Bitmap? {
        val card=requireNotNull(s.card)
        val pixels=max(card.width,card.height)*scale
        val edge=when {
            pixels<=128 -> 128
            pixels<=256 -> 256
            pixels<=512 -> 512
            else -> 1024
        }
        val preview=cache.get(s.id)
        if((preview==null || preview.edge<edge) && s.id !in failed && s.id !in pending &&
            queue.trySend(s to edge).isSuccess) pending.add(s.id)
        return preview?.image
    }
    fun trim() {
        epoch++
        while(queue.tryReceive().isSuccess) { }
        pending.clear()
        failed.clear()
        cache.evictAll()
    }
    fun close() { worker.cancel();queue.close();cache.evictAll() }
}

class ExcerptLayer {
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
