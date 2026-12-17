package cn.mojing

import android.content.Context
import android.graphics.Color
import android.net.Uri
import androidx.test.core.app.ApplicationProvider
import androidx.test.ext.junit.runners.AndroidJUnit4
import androidx.test.platform.app.InstrumentationRegistry
import cn.mojing.core.*
import cn.mojing.data.*
import cn.mojing.editor.PdfTiles
import kotlinx.coroutines.runBlocking
import org.junit.Assert.*
import org.junit.Test
import org.junit.runner.RunWith
import java.io.File

@RunWith(AndroidJUnit4::class)
class PdfExportDeviceTest {
    @Test fun copyWithRotationsAndVerifyHashBeforeWriting()=runBlocking {
        val context=ApplicationProvider.getApplicationContext<Context>()
        val name=uid()
        val db=Library.open(context,name)
        val source=File(context.cacheDir,"$name.pdf")
        val copy=File(context.cacheDir,"$name-copy.pdf")
        var original:File?=null
        try {
            InstrumentationRegistry.getInstrumentation().context.assets.open("rotations.pdf").use { stream ->
                source.outputStream().use { out -> stream.copyTo(out) }
            }
            val store=Originals(context,db.catalog())
            val d=store.import(Uri.fromFile(source),null)
            val file=store.file(d.id)
            original=file
            val exporter=PdfExport(context,db.catalog())
            assertEquals(4,exporter.writeVerified(d.id,{}) { copy.outputStream() })
            assertArrayEquals(source.readBytes(),copy.readBytes())
            for(i in 0..3) {
                val s=Stroke(uid(),Tip(Pen.FOUNTAIN,Color.RED,12f),
                    listOf(Dot(90.0,130.0),Dot(110.0,140.0),Dot(155.0,102.0)))
                db.catalog().record(Edit(token=uid(),doc=d.id,page=i,draw=true,ids=s.id),
                    InkRow(s.id,d.id,i,s.bounds,InkCodec.encode(s)))
            }
            assertEquals(4,exporter.writeVerified(d.id,{}) { copy.outputStream() })
            assertArrayEquals(source.readBytes(),file.readBytes())
            copy.openPdf().use { pdf ->
                assertEquals(4,pdf.pageCount)
                repeat(4) { i ->
                    pdf.openPage(i).use { pg ->
                        val b=PdfTiles.render(pg,512,0,0,2f)
                        try {
                            assertEquals("rotation ${90*i}",Color.RED,b.getPixel(220,280))
                            assertEquals(Color.WHITE,b.getPixel(220,314))
                        } finally { b.recycle() }
                    }
                }
            }
            file.appendBytes(byteArrayOf(1))
            var written=false
            assertTrue(runCatching {
                exporter.writeVerified(d.id,{}) { written=true; copy.outputStream() }
            }.isFailure)
            assertFalse(written)
        } finally {
            db.close()
            context.deleteDatabase(name)
            original?.delete()
            source.delete()
            copy.delete()
        }
        Unit
    }
}
