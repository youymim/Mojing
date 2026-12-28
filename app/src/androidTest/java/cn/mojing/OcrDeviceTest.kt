package cn.mojing

import android.graphics.*
import androidx.test.platform.app.InstrumentationRegistry
import androidx.test.ext.junit.runners.AndroidJUnit4
import cn.mojing.data.*
import com.tom_roush.pdfbox.android.PDFBoxResourceLoader
import com.tom_roush.pdfbox.pdmodel.*
import com.tom_roush.pdfbox.pdmodel.graphics.image.LosslessFactory
import kotlinx.coroutines.runBlocking
import org.junit.Assert.*
import org.junit.Test
import org.junit.runner.RunWith

@RunWith(AndroidJUnit4::class)
class OcrDeviceTest {
    @Test fun mixedPageThroughSystemRendererAndNativeOcr()=runBlocking {
        val instrument=InstrumentationRegistry.getInstrumentation()
        val app=instrument.targetContext
        PDFBoxResourceLoader.init(app)
        val name=uid()
        val db=Library.open(app,name)
        val dao=db.catalog()
        val doc=Document(name="混排测试",kind=Kind.PDF,pages=4)
        val file=Originals(app,dao).file(doc.id)
        val bitmap=Bitmap.createBitmap(900,400,Bitmap.Config.ARGB_8888)
        try {
            val pen=Paint(Paint.ANTI_ALIAS_FLAG).apply { color=Color.BLACK;textSize=64f }
            Canvas(bitmap).apply {
                drawColor(Color.WHITE)
                rotate(5f,450f,200f)
                for(y in 100..340 step 80) drawText("Study Notes",180f,y.toFloat(),pen)
            }
            file.parentFile!!.mkdirs()
            instrument.context.assets.open("rotations.pdf").use { input->
                PDDocument.load(input).use { pdf->
                    PDPageContentStream(pdf,pdf.getPage(0),PDPageContentStream.AppendMode.APPEND,true,true).use {
                        it.drawImage(LosslessFactory.createFromImage(pdf,bitmap),120f,210f,360f,160f)
                    }
                    pdf.save(file)
                }
            }
            dao.create(doc)
            LocalOcr(app).use { ocr->
                val worker=IndexWorker(app,db,ocr)
                assertTrue(worker.index(doc,0,dao.plan(doc)))
                assertFalse(worker.index(doc,0,dao.plan(doc)))
            }
            val native=requireNotNull(PdfText(app).read(file,0).layout)
            val scan=scanLayout(0,dao.scan(doc.id,0))
            val result=combinedLayout(native,scan)
            assertTrue(scan.text.contains("Study",ignoreCase=true))
            assertTrue(scan.spans.any { it.quad.b.y>it.quad.a.y+1 })
            assertEquals(native.matches("Mojing").count(),result.matches("Mojing").count())
        } finally {
            bitmap.recycle()
            db.close()
            file.delete()
            app.deleteDatabase(name)
        }
        Unit
    }

    @Test fun recognizeWithoutNetwork() {
        val context=InstrumentationRegistry.getInstrumentation().targetContext
        val b=Bitmap.createBitmap(960,136,Bitmap.Config.ARGB_8888)
        val canvas=Canvas(b)
        val paint=Paint(Paint.ANTI_ALIAS_FLAG).apply { textSize=64f;color=Color.BLACK }
        LocalOcr(context).use { ocr->
            for(sample in listOf("Study Notes","中文学习笔记")) {
                canvas.drawColor(Color.WHITE)
                canvas.drawText(sample,32f,93f,paint)
                val words=ocr.read(b,true)
                assertEquals(sample.replace(" ",""),words.joinToString("") { it.text }.replace(" ",""))
                assertTrue(words.all { it.score in 0..100 && it.area.r<=960 && it.area.b<=136 })
            }
        }
        b.recycle()
    }
}
