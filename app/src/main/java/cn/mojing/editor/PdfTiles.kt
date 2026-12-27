package cn.mojing.editor

import android.graphics.*
import android.graphics.pdf.PdfRenderer
import android.util.LruCache
import cn.mojing.core.*
import cn.mojing.core.Camera
import cn.mojing.core.Insets
import cn.mojing.data.openPdf
import cn.mojing.data.measure
import cn.mojing.data.PdfAccess
import cn.mojing.data.protectedTile
import cn.mojing.data.geometry
import kotlinx.coroutines.*
import kotlinx.coroutines.channels.Channel
import java.io.File
import java.util.concurrent.atomic.AtomicBoolean
import kotlin.math.*

/** All native page and descriptor ownership is restricted to one coroutine. */
class PdfTiles(
    file:File, private val redraw:()->Unit, private val failed:(String)->Unit,
    private val measured:(Int,PageSize)->Unit,private val plan:PagePlan?=null,private val access:PdfAccess?=null
) {
    private data class Tile(val page:Int,val level:Int,val x:Int,val y:Int) {
        val scale get()=2.0.pow(level*.5)
    }
    // Half-open tile ranges change far less often than the screen coordinates.
    private data class Range(val page:Int,val left:Int,val top:Int,val right:Int,val bottom:Int) {
        val count get()=max(0,right-left).toLong()*max(0,bottom-top)
    }
    private class Request(
        val sizes:List<Int>,val level:Int,val ranges:List<Range>,val viewportBytes:Int,
        val groups:List<List<Tile>>,val visible:Set<Tile>,val keys:Set<Tile>
    )
    private val side=256
    private val ceiling=min(48L*1024*1024,Runtime.getRuntime().maxMemory()/7).toInt()
    // One shared cache hit for completely white paper. Charge a nonzero weight
    // so even a long sequence of blank pages cannot accumulate unbounded keys.
    private class Block(val bitmap:Bitmap?,var checked:Boolean=true,val top:Int=0,val trimmed:Boolean=false)
    private val paper=Block(null)

    private fun compact(bitmap:Bitmap,white:WhiteTileCheck):Block {
        val rows=white.contentRows(bitmap) ?: return paper
        if(rows.first==0 && rows.last==bitmap.height-1) return Block(bitmap)
        val strip=Bitmap.createBitmap(bitmap,0,rows.first,bitmap.width,rows.last-rows.first+1)
        return Block(strip,top=rows.first,trimmed=true)
    }
    private val images=object:LruCache<Tile,Block>(ceiling) {
        override fun sizeOf(key:Tile,value:Block)=value.bitmap?.allocationByteCount ?: 4096
    }
    private val redrawPending=AtomicBoolean()
    private val requests=Channel<Request>(Channel.CONFLATED)
    @Volatile private var current:Request?=null
    @Volatile private var moving=false
    internal val inMotion get()=moving
    // Raster opens only, excluding calls that measure unknown dimensions.
    internal var rasterPageOpens=0
        private set

    // Called on the same UI thread as plan(). Resume even when the last visible
    // tiles are already cached and no further draw or pointer event is due.
    internal fun setMoving(value:Boolean) {
        if(moving==value) return
        moving=value
        if(!value) current?.let { requests.trySend(it) }
    }

    private val worker=CoroutineScope(Dispatchers.IO).launch {
        val white=WhiteTileCheck()
        try {
            access?.open(file).use { locked ->
                (if(locked==null) file.openPdf() else null).use { renderer ->
                    var measuredFor:Request?=null
                    for(request in requests) {
                        if(request!==current) continue
                        // Reserve enough for every visible and prefetched tile. Shrink old
                        // offscreen history on the worker, never on the drawing thread.
                        val capacity=max(request.viewportBytes,request.keys.size*side*side*4)
                        if(images.maxSize()!=capacity) images.resize(capacity)
                        // Reuse one native page across consecutive tiles. A bad neighbor must
                        // never stop the visible page from completing.
                        if(measuredFor!==request) for(n in request.sizes) {
                            if(request!==current) break
                            try {
                                val size=locked?.getPage(n)?.geometry()?.size ?: requireNotNull(renderer).measure(plan?.byId?.getValue(n) ?: Leaf(n))
                                withContext(Dispatchers.Main) { if(current===request) measured(n,size) }
                            } catch(e:CancellationException) { throw e }
                            catch(e:Exception) { withContext(Dispatchers.Main) { failed(e.shortReason()) } }
                        }
                        measuredFor=request
                        var pendingChecks=false
                        var opened:PdfRenderer.Page?=null
                        try {
                            for(key in request.keys) {
                                ensureActive()
                                if(request!==current) break
                                if(moving && key !in request.visible) break
                                val cached=images.get(key)
                                if(cached!=null) {
                                    if(!cached.checked) pendingChecks=true
                                    continue
                                }
                                val source=plan?.byId?.getValue(key.page)?.source ?: key.page
                                if(source<0) { publish(key,paper);continue }
                                if(renderer!=null && opened?.index!=source) {
                                    opened?.close()
                                    opened=null
                                    opened=renderer.openPage(source)
                                    rasterPageOpens++
                                }
                                val bitmap=locked?.protectedTile(source,side,key.x,key.y,key.scale.toFloat()) ?: render(requireNotNull(opened),side,key.x,key.y,key.scale.toFloat())
                                // Native rendering may have outlived its request. Never recycle
                                // a published bitmap: the UI or RenderThread may still use it.
                                var published=false
                                try {
                                    ensureActive()
                                    if(current?.keys?.contains(key)!=true) continue
                                    val block=if(moving) Block(bitmap,false) else compact(bitmap,white)
                                    if(current?.keys?.contains(key)!=true) {
                                        if(block.trimmed) block.bitmap?.recycle()
                                        continue
                                    }
                                    if(!publish(key,block)) {
                                        if(block.trimmed) block.bitmap?.recycle()
                                        continue
                                    }
                                    published=block.bitmap===bitmap
                                    // During a pan, publish visible pixels without reading
                                    // them back. The idle pass compacts any blank rasters.
                                    if(block!==paper && current?.visible?.contains(key)==true &&
                                        redrawPending.compareAndSet(false,true)) redraw()
                                } finally {
                                    if(!published) bitmap.recycle()
                                }
                            }
                        } catch(e:CancellationException) { throw e }
                        catch(e:Exception) { withContext(Dispatchers.Main) { failed(e.shortReason()) } }
                        finally { opened?.close() }

                        // A delayed white check must not keep a new visible tile waiting.
                        // Never recycle a published bitmap: a display list may still use it.
                        if(pendingChecks) for(key in request.keys) {
                            ensureActive()
                            if(moving || request!==current) break
                            val block=images.get(key) ?: continue
                            if(block.checked) continue
                            val replacement=compact(requireNotNull(block.bitmap),white)
                            if(replacement.bitmap===block.bitmap) block.checked=true
                            else if(!publish(key,replacement) && replacement.trimmed) replacement.bitmap?.recycle()
                        }
                    }
                }
            }
        } catch(e:CancellationException) { throw e }
        catch(e:Exception) { withContext(Dispatchers.Main) { failed(if(access==null) e.shortReason() else "无法显示受保护的页面") } }
        finally { images.evictAll() }
    }
    private val paint=Paint(Paint.FILTER_BITMAP_FLAG)
    private val placeholder=Paint().apply { color=Color.WHITE }
    private val dest=RectF()
    private val slots=ceiling/(side*side*4)
    // UI only. Hold a consistent per-page snapshot while the worker compacts
    // blocks. Never retain evicted bitmaps between frames.
    private val drawing=arrayOfNulls<Block>(slots)
    private fun plan(c:Camera,visible:List<Frame>,neighbors:List<Frame>,missing:List<Int>):Request {
        val area=c.area()
        var level=ceil(log2(c.scale)*2).toInt().coerceIn(-36,20)
        val ranges=ArrayList<Range>(visible.size+neighbors.size)
        var unit:Double
        while(true) {
            unit=side/2.0.pow(level*.5)
            ranges.clear()
            var count=0L
            for(f in visible) {
                val a=f.local(area)
                val r=Range(f.page,floor(max(0.0,a.l)/unit).toInt(),floor(max(0.0,a.t)/unit).toInt(),
                    ceil(min(f.paper.raw.width.toDouble(),a.r)/unit).toInt(),
                    ceil(min(f.paper.raw.height.toDouble(),a.b)/unit).toInt())
                ranges.add(r)
                count+=r.count
            }
            if(count<=slots || level<=-36 || count<=visible.size) break
            level--
        }
        for(f in neighbors) {
            val w=f.paper.raw.width.toDouble()
            val h=f.paper.raw.height.toDouble()
            val x=((c.pose.x-f.x).coerceIn(0.0,w-.001)/unit).toInt()
            val y=((c.pose.y-f.y).coerceIn(0.0,h-.001)/unit).toInt()
            ranges.add(Range(f.page,max(0,x-1),max(0,y-1),
                min(x+2,ceil(w/unit).toInt()),min(y+2,ceil(h/unit).toInt())))
        }
        val viewportBytes=viewportBudget(c.w,c.h,ceiling)
        current?.let {
            if(it.level==level && it.groups.size==visible.size && it.ranges==ranges &&
                it.sizes==missing && it.viewportBytes==viewportBytes)
                return it
        }
        val groups=List(visible.size) { i ->
            val r=ranges[i]
            buildList {
                for(y in r.top until r.bottom) for(x in r.left until r.right)
                    add(Tile(r.page,level,x,y))
            }
        }
        // PdfRenderer can have only one open page. A global sort by tile
        // distance interleaves neighboring pages at every seam. Visit the nearest
        // sheet first and finish its visible tiles before switching native pages.
        val onScreen=LinkedHashSet<Tile>()
        val order=visible.indices.sortedBy { i ->
            val bounds=visible[i].bounds
            abs(c.pose.x-c.pose.x.coerceIn(bounds.l,bounds.r))+
                abs(c.pose.y-c.pose.y.coerceIn(bounds.t,bounds.b))
        }
        for(i in order) {
            val f=visible[i]
            val x=(c.pose.x-f.x)/unit-.5
            val y=(c.pose.y-f.y)/unit-.5
            val group=groups[i].sortedBy { abs(it.x-x)+abs(it.y-y) }
            for(key in group) {
                if(onScreen.size==slots) break
                onScreen.add(key)
            }
            if(onScreen.size==slots) break
        }
        // Preserve visible-first order and keep prefetch within the same byte budget.
        val keys=LinkedHashSet(onScreen)
        prefetch@ for(i in visible.size until ranges.size) {
            val r=ranges[i]
            for(y in r.top until r.bottom) for(x in r.left until r.right) {
                if(keys.size==slots) break@prefetch
                keys.add(Tile(r.page,level,x,y))
            }
        }
        val next=Request(missing.toList(),level,ranges,viewportBytes,groups,onScreen,keys)
        current=next
        requests.trySend(next)
        return next
    }

    fun draw(canvas:Canvas,c:Camera,visible:List<Frame>,neighbors:List<Frame>,missing:List<Int>) {
        // Reset before the first lookup so a completion racing this draw can
        // still schedule a frame for an already visited tile.
        redrawPending.set(false)
        val request=plan(c,visible,neighbors,missing)
        val unit=side/2.0.pow(request.level*.5)
        for((i,f) in visible.withIndex()) {
            canvas.save()
            val left=c.sx(f.x)
            val top=c.sy(f.y)
            val right=c.sx(f.bounds.r)
            val bottom=c.sy(f.bounds.b)
            canvas.clipRect(left,top,right,bottom)
            val group=request.groups[i]
            var paperNeeded=f.paper.edges!=Insets() || group.isEmpty()
            for(j in group.indices) {
                val block=images.get(group[j])
                drawing[j]=block
                if(block?.bitmap==null || block.trimmed) paperNeeded=true
            }
            // All missing and verified white rows share one opaque background.
            if(paperNeeded) canvas.drawRect(left,top,right,bottom,placeholder)
            val origin=f.document(Dot(0.0,0.0))
            canvas.translate(c.sx(origin.x),c.sy(origin.y))
            canvas.rotate(90f*f.paper.turn)
            for(j in group.indices) {
                val block=drawing[j]
                drawing[j]=null
                val bitmap=block?.bitmap ?: continue
                val key=group[j]
                val x=key.x*unit
                val y=key.y*unit+block.top*unit/side
                dest.set((x*c.scale).toFloat(),(y*c.scale).toFloat(),
                    ((x+bitmap.width*unit/side)*c.scale).toFloat(),((y+bitmap.height*unit/side)*c.scale).toFloat())
                canvas.drawBitmap(bitmap,null,dest,paint)
            }
            canvas.restore()
        }
    }
    private fun publish(key:Tile,value:Block)=synchronized(images) {
        if(current?.keys?.contains(key)!=true) false
        else { images.put(key,value);true }
    }
    internal val usedBytes get()=images.size()
    internal fun trim() {
        synchronized(images) {
            current=null
            images.evictAll()
        }
        moving=false
        redrawPending.set(false)
    }
    fun close() { trim();worker.cancel();requests.close() }
    companion object {
        // Allow four screens of ARGB pixels for reversals, with the existing hard limit.
        internal fun viewportBudget(width:Int,height:Int,ceiling:Int):Int =
            min(ceiling.toLong(),max(8L*1024*1024,width.toLong()*height*16)).toInt()

        internal fun render(pg:PdfRenderer.Page,side:Int,x:Int,y:Int,scale:Float):Bitmap {
            // PdfRenderer uses the same scale and translation for all tiles. Round the
            // extent outwards so a fractional last pixel survives at non-integer zoom.
            fun extent(points:Int,index:Int)=(ceil(points.toDouble()*scale).toLong()-index.toLong()*side)
                .coerceIn(1L,side.toLong()).toInt()
            val bitmap=Bitmap.createBitmap(extent(pg.width,x),extent(pg.height,y),Bitmap.Config.ARGB_8888)
            bitmap.eraseColor(Color.WHITE)
            val transform=Matrix().apply {
                setScale(scale,scale)
                postTranslate(-x*side.toFloat(),-y*side.toFloat())
            }
            pg.render(bitmap,null,transform,PdfRenderer.Page.RENDER_MODE_FOR_DISPLAY)
            bitmap.setHasAlpha(false)
            return bitmap
        }
    }
}

/** Compare the opaque sRGB raster in short strips on the rendering worker.
 * A single faint pixel, even in a partial last strip, must keep the bitmap. */
internal class WhiteTileCheck {
    companion object {
        private const val PIXELS=2048
        const val BUFFER_BYTES=2*PIXELS*4
    }
    private val pixels=IntArray(PIXELS)
    private val white=IntArray(PIXELS) { Color.WHITE }

    // null means entirely white. Keep one guard row on either side for
    // bilinear filtering. Scan from both ends so dense pages exit early.
    fun contentRows(tile:Bitmap):IntRange? {
        val width=tile.width
        val height=tile.height
        val full=0 until height
        if(tile.allocationByteCount<=4096 || width>PIXELS) return full
        val rows=PIXELS/width
        fun blank(y:Int,n:Int):Boolean {
            tile.getPixels(pixels,0,width,0,y,width,n)
            if(width*n<PIXELS) pixels.fill(Color.WHITE,width*n)
            return pixels.contentEquals(white)
        }
        var start=0
        while(start<height && blank(start,min(rows,height-start))) start+=rows
        if(start>=height) return null
        // Avoid extra reads and copies for marginal savings on narrow edges.
        if(width*height*4<32768) return full
        var end=height
        while(end-rows>start && blank(end-rows,rows)) end-=rows
        val top=max(0,start-1)
        val bottom=min(height,end+1)
        return if((bottom-top)*2<=height) top until bottom else full
    }
}
