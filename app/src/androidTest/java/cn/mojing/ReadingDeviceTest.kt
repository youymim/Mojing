package cn.mojing

import android.graphics.Bitmap
import android.graphics.Canvas
import android.graphics.Color
import android.os.Debug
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
import kotlin.math.abs

@RunWith(AndroidJUnit4::class)
class ReadingDeviceTest {
    @Test fun latestPageWinsAndIdleRedraws()=runBlocking {
        val runner=InstrumentationRegistry.getInstrumentation()
        val file=File.createTempFile("reading-",".pdf",runner.targetContext.cacheDir)
        val changes=Channel<Unit>(Channel.CONFLATED)
        val buffer=Bitmap.createBitmap(224,224,Bitmap.Config.ARGB_8888)
        val canvas=Canvas(buffer)
        var tiles:PdfTiles?=null
        try {
            runner.context.assets.open("reading.pdf").use { input -> file.outputStream().use { input.copyTo(it) } }
            val pages=listOf(0,1000,1,999,2,998,3,499,0)+
                (0..16).toList()+(16 downTo 0).toList()+
                kotlin.random.Random(1001).let { rng->List(32) { rng.nextInt(1001) } }
            val index=PageIndex("reading",1001)
            file.openPdf().use { pdf ->
                assertEquals(1001,pdf.pageCount)
                for(n in pages) pdf.openPage(n).use { index[n]=PageSize(it.width,it.height) }
            }
            val renderer=PdfTiles(file,{changes.trySend(Unit)},{changes.close(AssertionError(it))},{_,_->})
            tiles=renderer
            var peak=0L
            suspend fun draw(n:Int):Int=withContext(Dispatchers.Main) {
                val size=index[n]!!
                val camera=Camera(224,224,1.0,size.center)
                renderer.draw(canvas,camera,listOf(Frame(index.id(n),size)),emptyList(),emptyList())
                buffer.getPixel(119,119)
            }
            for((i,n) in pages.withIndex()) {
                // Reverse the queue before the last page finishes and wait only for real invalidations.
                draw(pages[pages.lastIndex-i])
                if(i==4) withContext(Dispatchers.Main) {
                    renderer.trim()
                    assertEquals(0,renderer.usedBytes)
                }
                withTimeout(60000) {
                    var color=draw(n)
                    while(color==Color.WHITE) {
                        changes.receive()
                        color=draw(n)
                    }
                    assertTrue("wrong source $n: $color",abs(Color.red(color)-(n%32+1)*255/34)<=2 &&
                        abs(Color.green(color)-(n/32+1)*255/34)<=2 && abs(Color.blue(color)-64)<=2)
                }
                peak=maxOf(peak,Debug.getPss())
            }
            Log.i("MojingReading","samples=${pages.size}, wrong=0, maxSampledPssKiB=$peak")
        } finally {
            tiles?.close()
            file.delete()
            buffer.recycle()
        }
        Unit
    }
}
