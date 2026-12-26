package cn.mojing

import android.graphics.Bitmap
import android.graphics.Canvas
import android.graphics.Color
import android.graphics.Matrix
import android.graphics.pdf.PdfRenderer
import android.util.Log
import androidx.test.ext.junit.runners.AndroidJUnit4
import androidx.test.platform.app.InstrumentationRegistry
import cn.mojing.core.*
import cn.mojing.data.openPdf
import cn.mojing.editor.PdfTiles
import cn.mojing.editor.WhiteTileCheck
import java.util.concurrent.atomic.AtomicInteger
import kotlinx.coroutines.*
import kotlinx.coroutines.channels.Channel
import org.junit.Assert.*
import org.junit.Test
import org.junit.runner.RunWith
import java.io.File
import kotlin.math.ceil
import kotlin.math.min

@RunWith(AndroidJUnit4::class)
class PdfEdgeDeviceTest {
    private fun diagnostics(tiles:PdfTiles,cache:android.util.LruCache<*,*>)=
        "opens=${tiles.rasterPageOpens} moving=${tiles.inMotion} inserts=${cache.putCount()} "+
        "tiles=${cache.snapshot().size} bytes=${cache.size()}/${cache.maxSize()} heap=${Runtime.getRuntime().maxMemory()}"

    private fun fixture(block:(File)->Unit) {
        val runner=InstrumentationRegistry.getInstrumentation()
        val file=File.createTempFile("edge-", ".pdf",runner.targetContext.cacheDir)
        try {
            runner.context.assets.open("reading.pdf").use { src ->
                file.outputStream().use { src.copyTo(it) }
            }
            block(file)
        } finally { file.delete() }
    }

    @Test fun neverDiscardFaintPixels() {
        val check=WhiteTileCheck()
        for((w,h) in listOf(256 to 256,28 to 208,256 to 256,201 to 87)) {
            val bitmap=Bitmap.createBitmap(w,h,Bitmap.Config.ARGB_8888)
            try {
                bitmap.setHasAlpha(false)
                bitmap.eraseColor(Color.WHITE)
                assertNull(check.contentRows(bitmap))
                bitmap.setPixel(w-1,h-1,Color.rgb(255,254,255))
                assertEquals(h-1,check.contentRows(bitmap)?.last)
                bitmap.eraseColor(Color.rgb(254,254,254))
                assertEquals(0 until h,check.contentRows(bitmap))
            } finally { bitmap.recycle() }
        }
    }

    @Test fun sparseBandsPreserveEveryMarkedRow() {
        val check=WhiteTileCheck()
        for((w,h) in listOf(256 to 256,201 to 87,256 to 249,126 to 256)) {
            val bitmap=Bitmap.createBitmap(w,h,Bitmap.Config.ARGB_8888)
            try {
                bitmap.setHasAlpha(false)
                for(y in listOf(0,1,7,8,9,h/2,h-2,h-1)) {
                    bitmap.eraseColor(Color.WHITE)
                    bitmap.setPixel(w-1,y,Color.rgb(254,255,255))
                    val rows=requireNotNull(check.contentRows(bitmap))
                    assertTrue(rows.first<=maxOf(0,y-1))
                    assertTrue(rows.last>=minOf(h-1,y+1))
                    assertTrue("strip $rows of $h",rows.count()<=h/2)
                }
                bitmap.setPixel(0,0,Color.BLACK)
                assertEquals(0 until h,check.contentRows(bitmap))
            } finally { bitmap.recycle() }
        }
    }

    @Test fun visibleBurstSchedulesOneFrameAndPrefetchStaysQuiet()=fixture { file ->
        runBlocking {
            val signals=AtomicInteger()
            val buffer=Bitmap.createBitmap(540,720,Bitmap.Config.ARGB_8888)
            val canvas=Canvas(buffer)
            val tiles=PdfTiles(file,{signals.incrementAndGet()},{fail(it)},{_,_->})
            try {
                val page=Frame(PageId("burst",0),PageSize(540,720))
                val next=Frame(PageId("burst",1),PageSize(515,782),0.0,736.0)
                val camera=Camera(540,720,1.0,page.size.center)
                val cache=PdfTiles::class.java.getDeclaredField("images").apply {
                    isAccessible=true
                }.get(tiles) as android.util.LruCache<*,*>
                suspend fun show(neighbors:List<Frame>)=withContext(Dispatchers.Main) {
                    buffer.eraseColor(Color.MAGENTA)
                    tiles.draw(canvas,camera,listOf(page),neighbors,emptyList())
                }
                suspend fun awaitCount(count:Int) {
                    try {
                        withTimeout(60000) { while(cache.putCount()<count) delay(10) }
                    } catch(timeout:TimeoutCancellationException) {
                        throw AssertionError("Expected $count inserts. ${diagnostics(tiles,cache)}",timeout)
                    }
                    assertEquals(count,cache.putCount())
                }
                show(emptyList())
                awaitCount(9)
                assertEquals(1,signals.get())
                show(listOf(next))
                awaitCount(15)
                assertEquals(1,signals.get())
                assertTrue(cache.size()<4*(540*720+515*512))
                assertEquals(Color.WHITE,buffer.getPixel(80,200))
                assertTrue(Color.blue(buffer.getPixel(522,712))>Color.red(buffer.getPixel(522,712)))
                // Match the untrimmed tile renderer over the entire sheet, including
                // internal seams, cropped edge tiles, white rows and page markers.
                val reference=Bitmap.createBitmap(540,720,Bitmap.Config.ARGB_8888)
                try {
                    val original=Canvas(reference)
                    file.openPdf().use { renderer ->
                        renderer.openPage(0).use { pg ->
                            for(y in 0..2) for(x in 0..2) {
                                val tile=PdfTiles.render(pg,256,x,y,1f)
                                original.drawBitmap(tile,x*256f,y*256f,null)
                                tile.recycle()
                            }
                        }
                    }
                    assertTrue("compacted pixels changed",reference.sameAs(buffer))
                } finally { reference.recycle() }
                // The first six tiles of page two are already cached. Its remaining
                // rows contain non-white marks and need a new refresh.
                withContext(Dispatchers.Main) {
                    val second=next.copy(y=0.0)
                    tiles.draw(canvas,Camera(515,782,1.0,second.size.center),listOf(second),emptyList(),emptyList())
                }
                awaitCount(21)
                assertEquals(2,signals.get())
                // No eviction at this size. The previous implementation retained
                // every cropped ARGB pixel. Count the worker reference separately.
                val rasterBytes=(540*720+515*782)*4
                val referenceBytes=WhiteTileCheck.BUFFER_BYTES
                assertEquals(0,cache.evictionCount())
                assertTrue("cache=${cache.size()} reference=$referenceBytes raster=$rasterBytes",
                    cache.size()+referenceBytes<rasterBytes/2)
                Log.i("MojingBurst","inserts=${cache.putCount()} callbacks=${signals.get()} "+
                    "cacheBytes=${cache.size()} rasterBytes=$rasterBytes referenceBytes=$referenceBytes")
            } finally { tiles.close();buffer.recycle() }
        }
    }

    @Test fun panGroupsPagesAndResumesPrefetchWithoutDraw()=fixture { file ->
        runBlocking {
            val signals=AtomicInteger()
            val buffer=Bitmap.createBitmap(1080,800,Bitmap.Config.ARGB_8888)
            val canvas=Canvas(buffer)
            val tiles=PdfTiles(file,{signals.incrementAndGet()},{fail(it)},{_,_->})
            val cache=PdfTiles::class.java.getDeclaredField("images").apply {
                isAccessible=true
            }.get(tiles) as android.util.LruCache<*,*>
            val left=Frame(PageId("pan",0),PageSize(540,720),0.0,31.0)
            val right=Frame(PageId("pan",1),PageSize(515,782),556.0,0.0)
            val next=Frame(PageId("pan",2),PageSize(420,640),1087.0,71.0)
            val camera=Camera(1080,800,1.0,Pose(536.0,391.0))
            suspend fun draw()=withContext(Dispatchers.Main) {
                tiles.draw(canvas,camera,listOf(right,left),listOf(next),emptyList())
            }
            suspend fun awaitTiles(n:Int) {
                try {
                    withTimeout(60000) { while(cache.snapshot().size<n) delay(15) }
                } catch(timeout:TimeoutCancellationException) {
                    throw AssertionError("Expected $n tiles. ${diagnostics(tiles,cache)}",timeout)
                }
            }
            try {
                withContext(Dispatchers.Main) { tiles.setMoving(true) }
                draw()
                awaitTiles(21)
                delay(150)
                assertEquals(21,cache.snapshot().size)
                assertEquals(2,tiles.rasterPageOpens)
                val during=cache.size()
                assertEquals((540*720+515*782)*4,during)
                assertEquals(1,signals.get())
                // No draw after the gesture. Cached white areas must compact and
                // only the six tiles at the leading edge should be prefetched.
                withContext(Dispatchers.Main) { tiles.setMoving(false) }
                awaitTiles(27)
                assertEquals(27,cache.snapshot().size)
                assertEquals(3,tiles.rasterPageOpens)
                assertEquals(1,signals.get())
                // Deferred checks run after all missing rasters, including prefetch.
                // The six new blocks may themselves include white paper.
                withTimeout(60000) {
                    while(cache.putCount()<=27) delay(15)
                }
                assertTrue(cache.size()<during+420*640*4)
                draw()
                assertEquals(Color.WHITE,buffer.getPixel(80,200))
                val first=buffer.getPixel(283,409)
                val second=buffer.getPixel(826,409)
                assertTrue(Color.red(first) in 5..10)
                assertTrue(Color.red(second) in 13..18)
                Log.i("MojingPan","visible=21 prefetched=6 opens=${tiles.rasterPageOpens} "+
                    "callbacks=${signals.get()} duringBytes=$during idleBytes=${cache.size()}")
            } finally { tiles.close();buffer.recycle() }
        }
    }

    @Test fun trimmedPixelsMatchFullTiles()=fixture { file ->
        val side=256
        val full=Bitmap.createBitmap(side,side,Bitmap.Config.ARGB_8888)
        val expected=IntArray(side*side)
        val actual=IntArray(side*side)
        var count=0
        var bytes=0L
        var pixels=0L
        try {
            file.openPdf().use { src ->
                for(n in 0..3) src.openPage(n).use { pg ->
                    for(k in listOf(1f,1.4142135f)) {
                        val width=ceil(pg.width*k.toDouble()).toInt()
                        val height=ceil(pg.height*k.toDouble()).toInt()
                        for(y in 0 until height step side) for(x in 0 until width step side) {
                            val tile=PdfTiles.render(pg,side,x/side,y/side,k)
                            try {
                                val w=min(side,width-x)
                                val h=min(side,height-y)
                                assertEquals(w,tile.width)
                                assertEquals(h,tile.height)
                                count++
                                bytes+=tile.allocationByteCount
                                if(w==side && h==side) continue
                                full.eraseColor(Color.WHITE)
                                val matrix=Matrix().apply { setScale(k,k);postTranslate(-x.toFloat(),-y.toFloat()) }
                                pg.render(full,null,matrix,PdfRenderer.Page.RENDER_MODE_FOR_DISPLAY)
                                full.getPixels(expected,0,w,0,0,w,h)
                                tile.getPixels(actual,0,w,0,0,w,h)
                                val mismatch=(0 until w*h).firstOrNull { expected[it]!=actual[it] }
                                assertNull("page=$n x=$x y=$y scale=$k offset=$mismatch",mismatch)
                                pixels+=w*h
                            } finally { tile.recycle() }
                        }
                    }
                }
            }
            val padded=count.toLong()*full.allocationByteCount
            assertTrue(bytes<padded)
            assertTrue(pixels>0)
            Log.i("MojingEdge","tiles=$count edgePixels=$pixels paddedBytes=$padded trimmedBytes=$bytes")
        } finally { full.recycle() }
    }

    @Test fun bottomRightIsNotStretched()=fixture { file ->
        runBlocking {
            val changes=Channel<Unit>(Channel.CONFLATED)
            val buffer=Bitmap.createBitmap(96,96,Bitmap.Config.ARGB_8888)
            val canvas=Canvas(buffer)
            val tiles=PdfTiles(file,{changes.trySend(Unit)},{changes.close(AssertionError(it))},{_,_->})
            try {
                val page=Frame(PageId("edge",0),PageSize(540,720))
                val camera=Camera(96,96,1.0,Pose(500.0,680.0))
                // Crop ends at (88,88), with the lower-right cross centred at (70,80).
                suspend fun ready()=withContext(Dispatchers.Main) {
                    buffer.eraseColor(Color.MAGENTA)
                    tiles.draw(canvas,camera,listOf(page),emptyList(),emptyList())
                    buffer.getPixel(70,80)!=Color.WHITE && buffer.getPixel(10,10)!=Color.MAGENTA
                }
                withTimeout(60000) {
                    while(!ready()) changes.receive()
                }
                assertTrue(Color.blue(buffer.getPixel(70,80))>Color.red(buffer.getPixel(70,80)))
                assertEquals(Color.MAGENTA,buffer.getPixel(88,79))
                assertEquals(Color.MAGENTA,buffer.getPixel(70,88))
                // Check both sides of the full-tile / short-column boundary.
                for(x in 58..61) assertEquals(Color.WHITE,buffer.getPixel(x,25))
            } finally { tiles.close();buffer.recycle() }
        }
    }
}
