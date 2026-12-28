package cn.mojing

import android.content.Context
import android.graphics.*
import com.tom_roush.pdfbox.android.PDFBoxResourceLoader
import com.tom_roush.pdfbox.pdmodel.*
import com.tom_roush.pdfbox.pdmodel.graphics.image.LosslessFactory
import androidx.test.core.app.ApplicationProvider
import cn.mojing.core.*
import cn.mojing.data.*
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.runBlocking
import org.junit.Assert.*
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.*
import java.io.*

@RunWith(RobolectricTestRunner::class)
@Config(sdk=[34])
@SQLiteMode(SQLiteMode.Mode.NATIVE)
@GraphicsMode(GraphicsMode.Mode.NATIVE)
class RecognitionTest {
    private val app get()=ApplicationProvider.getApplicationContext<Context>()
    private val tip=Tip(Pen.BALL,-1,2f)
    private fun sample(offset:Double)=Stroke(uid(),tip,List(16) { Dot(it*2+offset,it*2.0) })
    @Test fun correctionResumeInvalidationAndBackup()=runBlocking {
        val lib=Library.open(app,uid())
        val fresh=Library.open(app,uid())
        try {
            val dao=lib.catalog()
            val d=Document(name="离线样本",kind=Kind.BOARD)
            dao.create(d)
            val s=sample(-100.0)
            dao.record(Edit(token=uid(),doc=d.id,page=0,draw=true,ids=s.id),s.row(d.id,0))
            var calls=0
            val worker=IndexWorker(app,lib,Recognizer { _,_->calls++;emptyList() })
            assertTrue(worker.index(d,0,null))
            assertFalse(worker.index(d,0,null))
            assertEquals(1,calls)
            val hit=dao.lookup("","").first().single()
            assertEquals(TextBlock.HAND,hit.type)
            assertEquals(1,dao.correct(hit.id,"斜线"))
            val saved=dao.lookup(d.id,"斜线").first().single()
            val trace=penTrace(listOf(sample(355.0)),sample(355.0).bounds)
            assertEquals("斜线",nearestLabel(trace,listOf(saved)))
            assertNull(nearestLabel(trace,listOf(saved,saved.copy(value="另一个"))))
            val out=ByteArrayOutputStream()
            Archive(app,lib).save(out)
            Archive(app,fresh).restore(out.toByteArray().inputStream())
            val other=fresh.catalog().documents().first().single()
            assertTrue(fresh.catalog().lookup("","").first().isEmpty())
            IndexWorker(app,fresh,Recognizer { _,_->emptyList() }).index(other,0,null)
            assertEquals("斜线",fresh.catalog().lookup(other.id,"").first().single().value)
            dao.step(requireNotNull(dao.undoTop(d.id,0)),true)
            assertTrue(dao.lookup(d.id,"").first().isEmpty())
            assertTrue(worker.index(d,0,null))
            assertFalse(dao.inkBatch(d.id,0).single().visible)
            dao.dropText(d.id)
            assertTrue(dao.proofs(d.id,0).isEmpty())
        } finally { lib.close();fresh.close() }
    }
    @Test fun wordBoxesSelectionAndReadingOrder() {
        val rows=words("doc",4,TextBlock.SCAN,"scan",listOf(
            OcrWord("本地",91,Box(4.0,8.0,40.0,28.0),1),
            OcrWord("识别",90,Box(42.0,8.0,82.0,28.0),1),
            OcrWord("Word",80,Box(4.0,40.0,82.0,60.0),2)
        )) { x,y->Dot(x/2,y/2) }
        val layout=scanLayout(4,rows)
        assertEquals("本地识别\nWord",layout.text)
        assertEquals(Box(21.0,4.0,41.0,14.0),layout.matches("识别").first().first.bounds)
        assertEquals(4,layout.matches("word").first().first.page)
        assertEquals(90,rows.first().score)
        assertEquals(4,layout.passage(0..1).stroke(uid(),MarkStyle.HIGHLIGHT,-1).points.size)
    }
    @Test fun mixedPdfKeepsGlyphsAndAddsOnlyImageText()=runBlocking {
        PDFBoxResourceLoader.init(app)
        val db=Library.open(app,uid())
        val d=Document(name="混排",kind=Kind.PDF,pages=4)
        val dao=db.catalog()
        val dest=Originals(app,dao).file(d.id)
        try {
            dest.parentFile!!.mkdirs()
            PDDocument.load(File("src/androidTest/assets/rotations.pdf")).use { pdf->
                val page=pdf.getPage(0)
                val image=Bitmap.createBitmap(225,70,Bitmap.Config.ARGB_8888)
                image.eraseColor(Color.BLUE)
                PDPageContentStream(pdf,page,PDPageContentStream.AppendMode.APPEND,true,true).use {
                    it.drawImage(LosslessFactory.createFromImage(pdf,image),150f,260f)
                }
                pdf.save(dest)
            }
            dao.create(d)
            val native=PdfText(app).read(dest,0)
            assertTrue(native.hasImages)
            val base=requireNotNull(native.layout)
            var calls=0
            val worker=IndexWorker(app,db,Recognizer { pixels,_->
                calls++
                val first=base.spans.first().quad.bounds
                assertEquals(Color.WHITE,pixels.getPixel(((first.l+first.r)*1.5).toInt(),((first.t+first.b)*1.5).toInt()))
                listOf(OcrWord("图中文字",87,Box(96.0,210.0,390.0,255.0),1))
            }) { file,index->
                PDDocument.load(file).use { pdf->
                    val size=pdf.getPage(index).geometry().size
                    val b=Bitmap.createBitmap(size.width*3,size.height*3,Bitmap.Config.ARGB_8888)
                    b.eraseColor(Color.WHITE)
                    com.tom_roush.pdfbox.rendering.PDFRenderer(pdf).renderPageToGraphics(index,Paint(),Canvas(b),3f)
                    ScanPage(b,size.width,size.height)
                }
            }
            assertTrue(worker.index(d,0,dao.plan(d)))
            assertEquals(1,calls)
            val mix=combinedLayout(base,scanLayout(0,dao.scan(d.id,0)))
            assertEquals(base.spans.size+1,mix.spans.size)
            assertEquals(base.matches("Mojing").count(),mix.matches("Mojing").count())
            assertEquals(1,mix.matches("图中文字").count())
            assertEquals(1,dao.lookup("","图中文字").first().size)
        } finally { dest.delete();db.close() }
        Unit
    }
    @Test fun segmentedFractionMatrixAndMissingCell()=runBlocking {
        val b=Bitmap.createBitmap(240,200,Bitmap.Config.ARGB_8888)
        val ink=Paint().apply { color=Color.BLACK }
        fun block(x:Float,y:Float)=Canvas(b).drawRect(x,y,x+21f,y+36f,ink)
        var n=0
        fun cell(bitmap:Bitmap):List<OcrWord> {
            assertTrue(bitmap.width<240)
            return listOf(OcrWord((++n).toString(),90-n,Box(1.0,1.0,10.0,20.0),1))
        }
        b.eraseColor(Color.WHITE)
        block(95f,22f);block(98f,130f)
        Canvas(b).drawRect(36f,89f,185f,93f,ink)
        val fraction=FormulaScan(b).read(false,::cell)!!
        assertEquals("(1)/(2)",fraction.expression)
        assertTrue(MathText.latex(fraction.expression)!!.startsWith("\\frac"))
        b.eraseColor(Color.WHITE)
        block(32f,26f);block(159f,26f);block(32f,126f)
        assertNull(FormulaScan(b).read(true,::cell))
        block(159f,126f)
        n=0
        val matrix=FormulaScan(b).read(true,::cell)!!
        assertEquals("[1,2;3,4]",matrix.expression)
        assertEquals(86,matrix.score)
        assertEquals("\\begin{bmatrix}1 & 2\\\\3 & 4\\end{bmatrix}",MathText.latex(matrix.expression))
        assertNull(MathText.latex("[1,2;3]"))
        assertNull(MathText.latex("[1,;3,4]"))
    }
    @Test fun skewRotationAndInverseWordBounds()=runBlocking {
        val b=Bitmap.createBitmap(760,600,Bitmap.Config.ARGB_8888)
        b.eraseColor(Color.WHITE)
        assertEquals(0.0,skew(b),0.0)
        val pen=Paint().apply { color=Color.BLACK }
        Canvas(b).apply {
            rotate(6f,380f,300f)
            for(line in 100..500 step 40) for(x in 100..650 step 20)
                drawRect(x.toFloat(),line.toFloat(),x+11f,line+9f,pen)
        }
        assertEquals(6.0,skew(b),.51)
        val scan=readScan(b,Recognizer { image,_->
            val x=image.width*.5
            val y=image.height*.5
            listOf(OcrWord("倾斜",93,Box(x,y,x+90,y+20),1))
        },"image",0,"source",.5,.5)
        val q=scanLayout(0,scan).spans.first().quad
        assertEquals(190.0,q.a.x,.01)
        assertEquals(150.0,q.a.y,.01)
        assertTrue(q.b.y>q.a.y+4)
        val card=readScan(b,Recognizer { image,_->
            val x=image.width*.5
            val y=image.height*.5
            listOf(OcrWord("图片",91,Box(x,y,x+90,y+20),1))
        },"doc",0,"card",1.0,1.0,TextBlock.IMAGE) { x,y->Dot(300-y,x-380) }
        assertEquals(TextBlock.IMAGE,card.single().type)
        val rotated=scanLayout(0,card).spans.single().quad
        assertEquals(0.0,rotated.a.x,.01)
        assertEquals(0.0,rotated.a.y,.01)
        assertTrue(rotated.b.x < -8 && rotated.b.y > 88)
    }
    @Test fun reliableNativePageBypassesRecognizer()=runBlocking {
        val lib=Library.open(app,uid())
        val d=Document(name="教材",kind=Kind.PDF,pages=4)
        val dao=lib.catalog()
        val target=Originals(app,dao).file(d.id)
        target.parentFile!!.mkdirs()
        File("src/androidTest/assets/rotations.pdf").copyTo(target)
        try {
            dao.create(d)
            val worker=IndexWorker(app,lib,Recognizer { _,_->error("原生文字页不应栅格识别") })
            worker.index(d,0,dao.plan(d))
            assertTrue(dao.lookup("","Mojing").first().isNotEmpty())
            dao.setTrash(d.id,true)
            assertTrue(dao.lookup("","Mojing").first().isEmpty())
        } finally { target.delete();lib.close() }
        Unit
    }
}
