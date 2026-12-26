package cn.mojing

import android.content.Context
import androidx.test.core.app.ApplicationProvider
import cn.mojing.core.*
import cn.mojing.data.*
import com.tom_roush.pdfbox.pdmodel.PDDocument
import kotlinx.coroutines.runBlocking
import org.junit.Assert.*
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.*
import java.io.File

@RunWith(RobolectricTestRunner::class)
@Config(sdk=[34])
@SQLiteMode(SQLiteMode.Mode.NATIVE)
class PdfExportTest {
    @Test fun rotatedPagesKeepTextAndOnlyCommittedVisibleInk()=runBlocking {
        val ctx=ApplicationProvider.getApplicationContext<Context>()
        val name=uid()
        val db=Library.open(ctx,name)
        val dao=db.catalog()
        val source=File("src/androidTest/assets/rotations.pdf")
        val original=source.readBytes()
        val output=File("build/verification/rotations-annotated.pdf")
        output.parentFile!!.mkdirs()
        try {
            val d=Document(name="旋转校对",kind=Kind.PDF,pages=4)
            dao.create(d)
            for(i in 0..3) {
                suspend fun mark(tip:Tip,vararg pts:Dot) {
                    val s=Stroke(uid(),tip,pts.toList())
                    dao.record(Edit(token=uid(),doc=d.id,page=i,draw=true,ids=s.id),
                        InkRow(s.id,d.id,i,s.bounds,InkCodec.encode(s)))
                }
                val shape=Figure(ShapeKind.RECT,Dot(280.0,230.0),40.0,20.0,Math.PI/2)
                    .stroke(uid(),Tip(Pen.BALL,0xff00aa22.toInt(),8f))
                dao.recordPdf(Edit(token=uid(),doc=d.id,page=i,draw=true,ids=shape.id),
                    listOf(InkRow(shape.id,d.id,i,shape.bounds,InkCodec.encode(shape))))
                mark(Tip(Pen.FOUNTAIN,0xffcc2020.toInt(),10f),
                    Dot(90.0,130.0,.12f),Dot(110.0,140.0,1f),Dot(155.0,102.0,.8f))
                mark(Tip(Pen.MARKER,0x80ffcc00.toInt(),12f),
                    Dot(80.0,164.0),Dot(155.0,164.0))
                repeat(17) { j -> mark(Tip(Pen.PENCIL,0xff245c82.toInt(),4f),Dot(84.0+4*j,186.0)) }
                mark(Tip(Pen.BALL,0xff000000.toInt(),16f),Dot(88.0,220.0))
                dao.step(dao.undoTop(d.id,i)!!,true)
            }
            val export=PdfExport(ctx,dao)
            val pages=dao.markedPages(d.id)
            assertEquals(listOf(0,1,2,3),pages)
            export.compose(source,output,d,pages,{}) { if(it%2==0) 540 to 720 else 720 to 540 }
            assertArrayEquals(original,source.readBytes())
            PDDocument.load(output).use { pdf ->
                assertEquals(4,pdf.numberOfPages)
                for(i in 0..3) {
                    val page=pdf.getPage(i)
                    assertEquals(90*i,page.rotation)
                    val content=page.contents.bufferedReader(Charsets.US_ASCII).use { it.readText() }
                    assertTrue(content.contains("Mojing   ${i+1} / 4"))
                    assertEquals(19,content.lineSequence().count { it.trim()=="f" })
                    assertFalse(content.contains("220 m"))
                    assertTrue(content.contains("164 l"))
                    assertFalse(page.resources.xObjectNames.iterator().hasNext())
                }
            }
            val bad=InkRow(uid(),d.id,0,Box(0.0,0.0,9.0,9.0),byteArrayOf(3,9))
            dao.insertStroke(bad)
            assertTrue(runCatching {
                export.compose(source,File(ctx.cacheDir,"bad.pdf"),d,pages,{}) { 540 to 720 }
            }.isFailure)
            assertArrayEquals(original,source.readBytes())
        } finally { db.close(); ctx.deleteDatabase(name) }
        Unit
    }
}
