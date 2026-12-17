package cn.mojing.editor

import android.graphics.*
import android.graphics.pdf.PdfRenderer
import android.util.LruCache
import cn.mojing.core.Camera
import cn.mojing.data.openPdf
import kotlinx.coroutines.*
import kotlinx.coroutines.channels.Channel
import java.io.File
import kotlin.math.*

/** All native page and descriptor ownership is restricted to one coroutine. */
class PdfTiles(
    private val file:File, private val page:Int, private val width:Int, private val height:Int,
    private val redraw:()->Unit, private val failed:(String)->Unit
) {
    private data class Tile(val level:Int,val x:Int,val y:Int) {
        val scale get() = 2.0.pow(level*.5)
    }
    private val side=512
    private val images=object:LruCache<Tile,Bitmap>(
        min(48L*1024*1024,Runtime.getRuntime().maxMemory()/7).toInt()) {
        override fun sizeOf(key:Tile,value:Bitmap) = value.allocationByteCount
    }
    private val views=Channel<List<Tile>>(Channel.CONFLATED)
    @Volatile private var wanted=emptySet<Tile>()
    private var previous=emptyList<Tile>()
    private val job=CoroutineScope(Dispatchers.IO).launch {
        try {
            file.openPdf().use { renderer ->
                renderer.openPage(page).use { pg ->
                    for (keys in views) {
                        for (key in keys) {
                            ensureActive()
                            if (key !in wanted || images.get(key)!=null) continue
                            val bitmap=render(pg,side,key.x,key.y,key.scale.toFloat())
                            ensureActive()
                            if (key in wanted) {
                                images.put(key,bitmap)
                                withContext(Dispatchers.Main) { redraw() }
                            }
                        }
                    }
                }
            }
        } catch (e: CancellationException) { throw e }
        catch (e: Exception) { withContext(Dispatchers.Main) { failed(e.shortReason()) } }
        finally { images.evictAll() }
    }
    private val paint=Paint(Paint.FILTER_BITMAP_FLAG)
    fun draw(canvas:Canvas,c:Camera) {
        var z=ceil(log2(c.scale)*2).toInt().coerceIn(-24,20)
        // Leave enough slots for a complete visible level, including the partial edge tiles.
        val slots=images.maxSize()/(side*side*4)
        while (z > -24) {
            val ratio=2.0.pow(z*.5)/c.scale/side
            if ((ceil(c.w*ratio)+1)*(ceil(c.h*ratio)+1)<=slots) break
            z--
        }
        val unit=side/2.0.pow(z*.5)
        val a=c.area()
        val keys=mutableListOf<Tile>()
        val dest=RectF()
        val src=Rect(0,0,side,side)
        for (y in floor(max(0.0,a.t)/unit).toInt() until ceil(min(height.toDouble(),a.b)/unit).toInt()) {
            for (x in floor(max(0.0,a.l)/unit).toInt() until ceil(min(width.toDouble(),a.r)/unit).toInt()) {
                val k=Tile(z,x,y)
                keys.add(k)
                val image=images.get(k) ?: continue
                dest.set(c.sx(x*unit),c.sy(y*unit),c.sx((x+1)*unit),c.sy((y+1)*unit))
                canvas.drawBitmap(image,src,dest,paint)
            }
        }
        if (keys!=previous) {
            previous=keys
            wanted=keys.toSet()
            views.trySend(keys.sortedBy {
                abs((it.x+.5)*unit-c.pose.x)+abs((it.y+.5)*unit-c.pose.y)
            })
        }
    }
    fun close() { job.cancel(); views.close() }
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
