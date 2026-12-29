package cn.mojing

import android.content.Context
import androidx.test.core.app.ApplicationProvider
import com.tom_roush.pdfbox.pdmodel.PDDocument
import java.io.ByteArrayOutputStream
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.runBlocking
import org.robolectric.annotation.SQLiteMode
import android.graphics.Bitmap
import android.graphics.Canvas
import android.graphics.Paint
import cn.mojing.core.*
import cn.mojing.data.*
import cn.mojing.editor.*
import org.junit.*
import org.junit.Assert.*
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config
import org.robolectric.annotation.GraphicsMode

@RunWith(RobolectricTestRunner::class)
@Config(sdk=[34])
@GraphicsMode(GraphicsMode.Mode.NATIVE)
@SQLiteMode(SQLiteMode.Mode.NATIVE)
class PenRenderingTest {
    private fun render(s:Stroke,repeats:Int=1):Bitmap {
        val dst=Bitmap.createBitmap(280,50,Bitmap.Config.ARGB_8888)
        val ribbon=Ribbon(s.tip,0.0,0.0,2.0).load(s)
        repeat(repeats) { ribbon.draw(Canvas(dst),Paint(Paint.ANTI_ALIAS_FLAG)) }
        return dst
    }

    @Test fun markerTakesOnePassAndPencilKeepsPressureTexture() {
        val points=List(61) { Dot(it*2.0+10,12.0,if(it<30) .1f else .95f,it*4) }
        val marker=Brush.default(Pen.MARKER).tip()
        val twice=render(Stroke("marker",marker,points+points.reversed()))
        assertEquals(marker.argb ushr 24,twice.getPixel(100,24) ushr 24)
        val lead=Brush.default(Pen.PENCIL).copy(width=8f).tip()
        val s=Stroke("lead",lead,points)
        val once=render(s)
        assertTrue(once.sameAs(render(InkCodec.decode("new",InkCodec.encode(s)))))
        val layered=render(s,2)
        assertTrue((layered.getPixel(160,24) ushr 24)>(once.getPixel(160,24) ushr 24))
        fun density(from:Int)=(from until from+96).sumOf { once.getPixel(it,24) ushr 24 }
        assertTrue(density(145)>density(24))
        val cut=s.copy(contours=listOf(listOf(Dot(8.0,4.0),Dot(60.0,4.0),Dot(60.0,20.0),Dot(8.0,20.0))))
        assertEquals(0,render(cut).getPixel(160,24))
    }

    @Test fun oldAndNewInkShareAnArchiveAndClipToExport()=runBlocking {
        val context=ApplicationProvider.getApplicationContext<Context>()
        val database=Library.open(context,uid())
        val dao=database.catalog()
        try {
            val doc=Document(name="混合笔型往返",kind=Kind.BOARD)
            dao.create(doc)
            val points=List(24) { Dot(it*6.0-10,24.0,it/24f,3*it) }
            val old=Tip(Pen.FOUNTAIN,-1,3f,dynamic=true)
            val strokes=(Pen.entries.map { Brush.default(it).tip() }+old).map { Stroke(uid(),it,points) }
            val cut=strokes[2].copy(id=uid(),contours=listOf(
                listOf(Dot(45.0,23.0),Dot(65.0,23.0),Dot(65.0,25.0),Dot(45.0,25.0))))
            val originals=strokes+cut
            for(s in originals) dao.record(Edit(token=uid(),doc=doc.id,page=0,draw=true,ids=s.id),s.row(doc.id,0))
            val archive=Archive(context,database)
            val bytes=ByteArrayOutputStream()
            archive.save(bytes)
            assertEquals(1,archive.restore(bytes.toByteArray().inputStream()))
            val copy=dao.documents().first().single { it.id!=doc.id }
            val rows=dao.inkBatch(copy.id,0).map { InkCodec.decode(it.id,it.data) }
            assertEquals(originals.size,rows.size)
            for(s in originals) {
                val restored=rows.single { it.tip==s.tip && it.contours==s.contours }
                assertTrue(render(s).sameAs(render(restored)))
            }
            val target=ByteArrayOutputStream()
            BoardExport(context,database).writeVerified(copy.id,Box(0.0,0.0,110.0,60.0),BoardFormat.PDF,{}) { target }
            PDDocument.load(target.toByteArray()).use { pdf->
                val commands=pdf.getPage(0).contents.bufferedReader().use { it.readText() }
                val path=commands.lineSequence().filter { it.endsWith(" m") || it.endsWith(" l") }.toList()
                assertTrue(path.size>100)
                for(command in path) assertTrue(command.substringBefore(' ').toFloat() in 0f..110f)
            }
        } finally { database.close() }
    }

    @Test fun eraserSettingsSurviveWithoutArmingOnReopen() {
        val marker=FavoritePen.capture("高亮",Brush.default(Pen.MARKER).copy(straight=true),.3f)
        val initial=ToolKit().rememberPen(marker)
        for(mode in EraseMode.entries) {
            val rubber=Eraser(mode,24.5f,true)
            val kit=ToolKit.decode(initial.copy(rubber=rubber).encode())
            val writing=kit.restore(Brush(erase=true))
            assertEquals(rubber,writing.rubber)
            assertFalse(writing.erase)
            assertTrue(writing.straight)
            assertEquals(rubber,kit.select(writing,Pen.BALL).rubber)
        }
        assertEquals(Eraser(),ToolKit.decode("""{"rubber":{"mode":"old","radius":99}}""").rubber)
        assertEquals(Brush(),ToolKit.decode("{}").restore(Brush(erase=true)))
    }

    @Test fun legacyFavoriteSurvivesAndNewPensRestoreIndependently() {
        val old=ToolKit.decode("""{"pens":[["标题","FOUNTAIN",-1,4,0.8,1,0.2,true]]}""")
        assertTrue(old.palm)
        assertEquals(82,old.pens.single().taper)
        val marker=FavoritePen.capture("批注",Brush.default(Pen.MARKER).copy(straight=true),.3f)
        val fountain=old.pens.single().copy(taper=13)
        val kit=old.rememberPen(fountain).rememberPen(marker).copy(palm=false)
        val saved=ToolKit.decode(kit.encode())
        assertEquals(kit,saved)
        assertTrue(saved.restore(Brush()).straight)
        val writing=saved.select(saved.restore(Brush()),Pen.FOUNTAIN)
        assertFalse(writing.straight)
        assertEquals(13,writing.taper)
        assertEquals(4f,writing.width)
        assertEquals(Brush.default(Pen.PENCIL),saved.select(writing,Pen.PENCIL))
    }
}
