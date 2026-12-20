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
