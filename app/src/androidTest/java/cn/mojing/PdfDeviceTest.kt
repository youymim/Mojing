package cn.mojing

import android.content.Context
import android.graphics.*
import android.graphics.pdf.PdfDocument
import android.net.Uri
import androidx.test.core.app.ApplicationProvider
import androidx.test.ext.junit.runners.AndroidJUnit4
import cn.mojing.core.*
import cn.mojing.data.*
import cn.mojing.editor.PdfTiles
import cn.mojing.editor.ExcerptLayer
import java.io.ByteArrayOutputStream
import kotlinx.coroutines.flow.first
import java.io.File
import kotlinx.coroutines.*
import org.junit.*
import org.junit.Assert.*
import org.junit.runner.RunWith

@RunWith(AndroidJUnit4::class)
class PdfDeviceTest {
    @Test fun importPageTilesAndAnnotation() = runBlocking {
        val context = ApplicationProvider.getApplicationContext<Context>()
        val name=uid()
        val db=Library.open(context,name)
        val originals=Originals(context,db.catalog())
        val source=File(context.cacheDir,"$name.pdf")
        var copy:File?=null
        var restored:File?=null
        try {
            val pdf=PdfDocument()
            try {
                repeat(3) { n ->
                    val page=pdf.startPage(PdfDocument.PageInfo.Builder(600,800,n+1).create())
                    val ink=Paint().apply { color=if(n==2) Color.RED else Color.BLUE }
                    page.canvas.drawRect(320f,300f,360f,380f,ink)
                    pdf.finishPage(page)
                }
                source.outputStream().use { pdf.writeTo(it) }
            } finally { pdf.close() }
            val doc=originals.import(Uri.fromFile(source),null)
            val target=originals.file(doc.id)
            copy=target
            assertEquals(3,doc.pages)
            val plan=PagePlan(doc.pages).insert(0,true).insert(3,false)
            val detected=plan.trim(target,null,null)
            assertEquals(detected.byId.getValue(0).edges,detected.byId.getValue(3).edges)
            assertEquals(cn.mojing.core.Insets(),detected.byId.getValue(4).edges)
            val e=detected.byId.getValue(2).edges
            assertTrue(e.left in 300..320 && e.top in 280..300 && e.right in 220..240 && e.bottom in 400..420)
            val expanded=plan.trim(target,2,cn.mojing.core.Insets(-30,0,0,-20))
            assertEquals(PageSize(630,820),expanded.byId.getValue(2).transform(PageSize(600,800)).size)
            assertEquals(plan,expanded.trim(target,2,cn.mojing.core.Insets()))
            target.openPdf().use { pdf ->
                pdf.openPage(2).use { page ->
                    val bitmap=PdfTiles.render(page,512,1,1,2f)
                    assertEquals(Color.RED,bitmap.getPixel(168,168))
                    assertEquals(Color.WHITE,bitmap.getPixel(32,32))
                    val crop=ExcerptLayer.preview(page,Box(300.0,280.0,380.0,400.0))
                    assertEquals(Color.RED,crop.getPixel(crop.width/2,crop.height/2))
                    assertEquals(Color.WHITE,crop.getPixel(2,2))
                }
            }
            val stroke=Stroke(uid(),Tip(Pen.BALL,Color.BLACK,1f),listOf(Dot(340.0,340.0)))
            db.catalog().record(Edit(token=uid(),doc=doc.id,page=2,draw=true,ids=stroke.id),
                InkRow(stroke.id,doc.id,2,stroke.bounds,InkCodec.encode(stroke)))
            db.close()
            val reopened=Library.open(context,name)
            try {
                val row=reopened.catalog().region(doc.id,2,320.0,300.0,360.0,380.0).single()
                assertEquals(stroke,InkCodec.decode(row.id,row.data))
                assertArrayEquals(source.readBytes(),target.readBytes())
                val sheet=Document(name="公式",kind=Kind.BOARD)
                reopened.catalog().create(sheet)
                reopened.relations().connect(Pairing(doc.id,sheet.id))
                val cut=Excerpt(pdf=doc.id,board=sheet.id,title=doc.name,page=2,
                    crop=Box(300.0,280.0,380.0,400.0),x=-50.0,y=12.0,width=150.0)
                reopened.relations().insert(cut)
                val exporter=BoardExport(context,reopened)
                val area=Box(-25.0,12.0,125.0,237.0)
                val size=BoardSize.forArea(area)
                val sample=File(context.cacheDir,"$name-board.pdf")
                try {
                    val png=ByteArrayOutputStream()
                    exporter.writeVerified(sheet.id,area,BoardFormat.PNG,{}) { png }
                    val bitmap=BitmapFactory.decodeByteArray(png.toByteArray(),0,png.size())
                    assertEquals(Color.RED,bitmap.getPixel(size.width/3,size.height/2))
                    bitmap.recycle()
                    exporter.writeVerified(sheet.id,area,BoardFormat.PDF,{}) { sample.outputStream() }
                    sample.openPdf().use { reader ->
                        assertEquals(1,reader.pageCount)
                        reader.openPage(0).use { page ->
                            val output=Bitmap.createBitmap(size.width,size.height,Bitmap.Config.ARGB_8888)
                            page.render(output,null,null,android.graphics.pdf.PdfRenderer.Page.RENDER_MODE_FOR_DISPLAY)
                            assertEquals(Color.RED,output.getPixel(size.width/3,size.height/2))
                            output.recycle()
                        }
                    }
                    assertArrayEquals(source.readBytes(),target.readBytes())
                } finally { sample.delete() }
                val archive=Archive(context,reopened)
                val out=ByteArrayOutputStream()
                assertEquals(2,archive.save(out,sheet.id))
                val damaged=out.toByteArray().also { it[it.lastIndex]=(it.last().toInt() xor 1).toByte() }
                assertTrue(runCatching { archive.restore(damaged.inputStream()) }.isFailure)
                assertEquals(2,reopened.catalog().documents().first().size)
                assertEquals(2,archive.restore(out.toByteArray().inputStream()))
                val duplicate=reopened.relations().excerpts().first().single { it.id!=cut.id }
                restored=originals.file(duplicate.pdf)
                assertArrayEquals(source.readBytes(),originals.file(duplicate.pdf).readBytes())
                assertNotEquals(cut.pdf,duplicate.pdf)
                assertNotEquals(cut.board,duplicate.board)
                assertEquals(cut.crop,duplicate.crop)
                assertEquals(cut.created,duplicate.created)
                assertEquals(cut.title,duplicate.title)
                val recovered=reopened.catalog().region(duplicate.pdf,2,320.0,300.0,360.0,380.0).single()
                assertArrayEquals(row.data,recovered.data)
            } finally { reopened.close() }
        } finally {
            db.close()
            context.deleteDatabase(name)
            source.delete()
            copy?.delete()
            restored?.delete()
        }
        Unit
    }
}
