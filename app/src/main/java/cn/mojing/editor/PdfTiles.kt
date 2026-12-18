package cn.mojing.editor

import android.graphics.*
import android.graphics.pdf.PdfRenderer
import android.util.LruCache
import cn.mojing.core.*
import cn.mojing.core.Camera
import cn.mojing.data.openPdf
import kotlinx.coroutines.*
import kotlinx.coroutines.channels.Channel
import java.io.File
import kotlin.math.*

/** All native page and descriptor ownership is restricted to one coroutine. */
class PdfTiles(
    file:File, private val redraw:()->Unit, private val failed:(String)->Unit,
    private val measured:(Int,PageSize)->Unit
) {
    private data class Tile(val page:Int,val level:Int,val x:Int,val y:Int) {
        val scale get()=2.0.pow(level*.5)
    }
    private data class Request(val sizes:List<Int>,val keys:List<Tile>)
    private val side=256
    private val images=object:LruCache<Tile,Bitmap>(
        min(48L*1024*1024,Runtime.getRuntime().maxMemory()/7).toInt()) {
        override fun sizeOf(key:Tile,value:Bitmap)=value.allocationByteCount
    }
    private val requests=Channel<Request>(Channel.CONFLATED)
    @Volatile private var current:Request?=null
    private val worker=CoroutineScope(Dispatchers.IO).launch {
        try {
            file.openPdf().use { renderer ->
                for(request in requests) {
                    // Reuse one native page across consecutive tiles. A bad neighbor must
                    // never stop the visible page from completing.
                    for(n in request.sizes) {
                        if(request!==current) break
                        try {
                            val size=renderer.openPage(n).use { PageSize(it.width,it.height) }
                            withContext(Dispatchers.Main) { measured(n,size) }
                        } catch(e:CancellationException) { throw e }
                        catch(e:Exception) { withContext(Dispatchers.Main) { failed(e.shortReason()) } }
                    }
                    var opened:PdfRenderer.Page?=null
                    try {
                        for(key in request.keys) {
                            ensureActive()
                            if(request!==current) break
                            if(images.get(key)!=null) continue
                            if(opened?.index!=key.page) {
                                opened?.close()
                                opened=null
                                opened=renderer.openPage(key.page)
                            }
                            val bitmap=render(requireNotNull(opened),side,key.x,key.y,key.scale.toFloat())
                            ensureActive()
                            if(current?.keys?.contains(key)==true) {
                                images.put(key,bitmap)
                                redraw()
                            } else bitmap.recycle()
                        }
                    } catch(e:CancellationException) { throw e }
                    catch(e:Exception) { withContext(Dispatchers.Main) { failed(e.shortReason()) } }
                    finally { opened?.close() }
                }
            }
        } catch(e:CancellationException) { throw e }
        catch(e:Exception) { withContext(Dispatchers.Main) { failed(e.shortReason()) } }
        finally { images.evictAll() }
    }
    private val paint=Paint(Paint.FILTER_BITMAP_FLAG)
    fun draw(canvas:Canvas,c:Camera,visible:List<Frame>,neighbors:List<Frame>,missing:List<Int>) {
        val slots=images.maxSize()/(side*side*4)
        var level=ceil(log2(c.scale)*2).toInt().coerceIn(-36,20)
        fun tiles(z:Int):List<Tile> {
            val unit=side/2.0.pow(z*.5)
            val keys=mutableListOf<Tile>()
            for(frame in visible) {
                val a=frame.local(c.area())
                for(y in floor(max(0.0,a.t)/unit).toInt() until ceil(min(frame.size.height.toDouble(),a.b)/unit).toInt())
                    for(x in floor(max(0.0,a.l)/unit).toInt() until ceil(min(frame.size.width.toDouble(),a.r)/unit).toInt()) {
                        keys.add(Tile(frame.page,z,x,y))
                        if(keys.size>slots) return keys
                    }
            }
            return keys
        }
        var keys=tiles(level)
        while(keys.size>slots && level> -36 && keys.size>visible.size) keys=tiles(--level)
        val frames=visible.associateBy { it.page }
        val unit=side/2.0.pow(level*.5)
        val dest=RectF()
        for(f in visible) {
            canvas.save()
            canvas.clipRect(c.sx(f.x),c.sy(f.y),c.sx(f.bounds.r),c.sy(f.bounds.b))
            canvas.drawColor(Color.WHITE)
            for(key in keys) {
                if(key.page!=f.page) continue
                val bitmap=images.get(key) ?: continue
                val x=f.x+key.x*unit
                val y=f.y+key.y*unit
                dest.set(c.sx(x),c.sy(y),c.sx(x+unit),c.sy(y+unit))
                canvas.drawBitmap(bitmap,null,dest,paint)
            }
            canvas.restore()
        }
        val sorted=keys.sortedBy {
            val f=frames.getValue(it.page)
            abs(f.x+(it.x+.5)*unit-c.pose.x)+abs(f.y+(it.y+.5)*unit-c.pose.y)
        }.toMutableList()
        // Reuse the same keys on entry to an adjacent page. Never evict visible tiles to prefetch.
        for(f in neighbors) {
            val x=(c.pose.x-f.x).coerceIn(0.0,f.size.width-.001)
            val y=(c.pose.y-f.y).coerceIn(0.0,f.size.height-.001)
            val u=(x/unit).toInt()
            val v=(y/unit).toInt()
            for(i in u-1..u+1) for(j in v-1..v+1)
                if(i>=0 && j>=0 && i*unit<f.size.width && j*unit<f.size.height && sorted.size<slots)
                    sorted.add(Tile(f.page,level,i,j))
        }
        val next=Request(missing,sorted.take(slots))
        if(current!=next) {
            current=next
            requests.trySend(next)
        }
    }
    fun close() { current=null;worker.cancel();requests.close() }
    companion object {
        internal fun render(pg:PdfRenderer.Page,side:Int,x:Int,y:Int,scale:Float):Bitmap {
            val bitmap=Bitmap.createBitmap(side,side,Bitmap.Config.ARGB_8888)
            bitmap.eraseColor(Color.WHITE)
            val transform=Matrix().apply {
                setScale(scale,scale)
                postTranslate(-x*side.toFloat(),-y*side.toFloat())
            }
            pg.render(bitmap,null,transform,PdfRenderer.Page.RENDER_MODE_FOR_DISPLAY)
            return bitmap
        }
    }
}
