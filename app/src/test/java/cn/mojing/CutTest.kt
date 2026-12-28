package cn.mojing

import android.content.Context
import android.graphics.Bitmap
import android.graphics.Canvas
import android.graphics.Paint
import androidx.test.core.app.ApplicationProvider
import cn.mojing.core.*
import cn.mojing.data.*
import cn.mojing.editor.*
import java.io.ByteArrayOutputStream
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.runBlocking
import org.junit.Assert.*
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.*

@RunWith(RobolectricTestRunner::class)
@Config(sdk=[34])
@GraphicsMode(GraphicsMode.Mode.NATIVE)
@SQLiteMode(SQLiteMode.Mode.NATIVE)
class CutTest {
    private val marker=Tip(Pen.MARKER,0x550000ff,16f)
    private val line=Stroke("original",marker,listOf(Dot(10.0,50.0,.24f),Dot(90.0,50.0,.94f,400)))
    private val dot=Stroke("dot",marker.copy(width=3f),listOf(Dot(50.0,50.0)))
    private val across=Stroke("cross",Tip(Pen.BALL,0xff223344.toInt(),3f),
        listOf(Dot(50.0,0.0),Dot(50.0,100.0)))
    private val sample=listOf(Dot(50.0,20.0),Dot(50.0,80.0))
    private fun draw(s:Stroke,scale:Int):Bitmap {
        val bitmap=Bitmap.createBitmap(100*scale,100*scale,Bitmap.Config.ARGB_8888)
        Ribbon(s.tip,0.0,0.0,scale.toDouble()).load(s).draw(Canvas(bitmap),Paint(Paint.ANTI_ALIAS_FLAG))
        return bitmap
    }
    @Test fun transientPreviewPreservesTaperAndRestoresPaint() {
        val pts=List(10) { i->Dot(10.0+8*i,32.0+(i%2)*3,.12f+.09f*i,10*i) }
        val tip=Tip(Pen.FOUNTAIN,0xff173e67.toInt(),3f,dynamic=true)
        val live=Ribbon(tip,0.0,0.0,3.0)
        pts.forEachIndexed { i,p->live.append(p,tip.sizeAt(pts,i,false)) }
        val before=Bitmap.createBitmap(300,300,Bitmap.Config.ARGB_8888)
        val after=Bitmap.createBitmap(300,300,Bitmap.Config.ARGB_8888)
        val paint=Paint(Paint.ANTI_ALIAS_FLAG).apply { strokeWidth=5f }
        live.draw(Canvas(before),paint)
        assertTrue(live.drawPreview(Canvas(after),paint,pts))
        assertEquals(Paint.Style.FILL,paint.style)
        assertEquals(Paint.Cap.BUTT,paint.strokeCap)
        assertEquals(5f,paint.strokeWidth,0f)
        for(y in 80..120) for(x in 0..280) {
            val a=before.getPixel(x,y) ushr 24
            val b=after.getPixel(x,y) ushr 24
            assertFalse(a>220 && b<32 || b>220 && a<32)
        }
        assertFalse(Ribbon(marker,0.0,0.0,3.0).drawPreview(Canvas(after),paint,pts))
        assertFalse(live.drawPreview(Canvas(after),paint,pts.take(1)))
    }

    @Test fun rotatedFigureCutCannotRestoreHiddenGeometry()=runBlocking {
        val s=Figure(ShapeKind.ELLIPSE,Dot(50.0,50.0),38.0,24.0,.6).stroke(uid(),across.tip)
        val point=s.points.first()
        val result=VectorEraser(Eraser(EraseMode.LOCAL,5f),listOf(point),6.0).apply(0,listOf(s)).single().after!!
        assertNull(result.figure)
        assertTrue(result.contours.isNotEmpty())
        assertEquals(result.copy(meta=null),InkCodec.decode(result.id,InkCodec.encode(result)))
        assertTrue(VectorEraser(Eraser(EraseMode.LOCAL,5f),listOf(point),2.0).apply(0,listOf(result)).isEmpty())
    }
    @Test fun sweptPressureSamplesAndEdges()=runBlocking {
        val pen=Eraser(EraseMode.LOCAL,5f,true)
        for(trace in listOf(sample,List(61) { Dot(50.0,20.0+it,.4f,it*12) })) {
            val cuts=VectorEraser(pen,trace,5.0).apply(0,listOf(line,dot,across))
            assertEquals(2,cuts.size)
            assertNull(cuts[1].after)
            val out=cuts.first().after!!
            assertEquals(line.item.key,out.item.key)
            assertEquals(line.points,out.points)
            assertEquals(out.copy(meta=null),InkCodec.decode(out.id,InkCodec.encode(out)))
            assertEquals(2,out.contours.size)
            assertTrue(VectorEraser(pen,listOf(Dot(50.0,50.0)),2.0).apply(0,listOf(out)).isEmpty())
            for(k in listOf(1,3,8)) {
                val bitmap=draw(out,k)
                assertEquals(0,bitmap.getPixel(50*k,50*k))
                assertEquals(0x55,bitmap.getPixel(44*k,50*k) ushr 24)
                assertEquals(0x55,bitmap.getPixel(56*k,50*k) ushr 24)
                bitmap.recycle()
            }
        }
        val hole=VectorEraser(pen,listOf(Dot(50.0,50.0)),3.0).apply(0,listOf(line)).single().after!!
        val bitmap=draw(hole,3)
        assertEquals(0,bitmap.getPixel(150,150))
        assertEquals(0x55,bitmap.getPixel(150,165) ushr 24)
        bitmap.recycle()
    }
    @Test fun denseLineAtLargeWorldOffset()=runBlocking {
        val k=1e10
        val dense=Stroke("dense",marker.copy(dynamic=true),
            List(401) { i->Dot(k+i*.2+10,-k+50,.72f,i*2) })
        val trace=sample.map { it.copy(x=it.x+k,y=it.y-k) }
        val cut=VectorEraser(Eraser(EraseMode.LOCAL),trace,5.0).apply(0,listOf(dense)).single()
        val out=cut.after!!
        assertEquals(2,out.contours.size)
        assertEquals(800,out.points.last().ms)
        assertEquals(k+45,cut.dirty.l,.001)
        assertEquals(k+55,cut.dirty.r,.001)
        assertEquals(out.copy(meta=null),InkCodec.decode(out.id,InkCodec.encode(out)))
    }
    @Test fun rectangleFreehandCrossingsAndTextSafety()=runBlocking {
        val ring=listOf(Dot(40.0,40.0),Dot(60.0,40.0),Dot(60.0,60.0),Dot(40.0,60.0))
        val mark=Stroke("text",marker.copy(mark=MarkStyle.HIGHLIGHT),ring)
        for(mode in listOf(EraseMode.RECT,EraseMode.FREE)) {
            val eraser=VectorEraser(Eraser(mode),if(mode==EraseMode.FREE) ring else listOf(ring[2],ring[0]),1.0)
            val c=eraser.apply(3,listOf(mark,line,across))
            assertEquals(listOf(line,across),c.map { it.before })
            assertTrue(c.all { it.page==3 && it.after!!.contours.size==2 })
        }
        val whole=VectorEraser(Eraser(),sample,4.0).apply(0,listOf(line,across,mark))
        assertEquals(2,whole.size)
        assertTrue(whole.all { it.after==null })
    }
    @Test fun pdfCutAcrossPagesRollsBackAsOneEdit()=runBlocking {
        val ctx=ApplicationProvider.getApplicationContext<Context>()
        val name=uid()
        val db=Library.open(ctx,name)
        try {
            val dao=db.catalog()
            val doc=Document(name="相邻页",kind=Kind.PDF,pages=2)
            dao.create(doc)
            fun row(n:Int,s:Stroke)=InkRow(s.id,doc.id,n,s.bounds,InkCodec.encode(s))
            val original=Edit(token=uid(),doc=doc.id,page=0,draw=true,ids="original,dot")
            dao.recordPdf(original,listOf(row(0,line),row(1,dot)))
            val changed=VectorEraser(Eraser(EraseMode.LOCAL),sample,5.0).apply(0,listOf(line)).single().after!!
            val cut=original.copy(token=uid(),ids=changed.id,priorIds=original.ids,cut=true)
            val bad=cut.copy(priorIds="original,missing")
            assertTrue(runCatching { dao.recordPdf(bad,listOf(row(0,changed))) }.isFailure)
            assertEquals(listOf(0,1),dao.markedPages(doc.id))
            dao.recordPdf(cut,listOf(row(0,changed)))
            assertEquals(listOf(0),dao.markedPages(doc.id))
            assertEquals("荧光笔",dao.annotations(doc.id).single().label)
            dao.stepPdf(doc.id,true)
            assertEquals(listOf(0,1),dao.markedPages(doc.id))
            dao.stepPdf(doc.id,false)
            assertEquals(changed.id,dao.annotations(doc.id).single().id)
        } finally { db.close();ctx.deleteDatabase(name) }
    }
    @Test fun exportVisibleHoleAndClippedEdges()=runBlocking {
        val ctx=ApplicationProvider.getApplicationContext<Context>()
        val name=uid()
        val db=Library.open(ctx,name)
        try {
            val doc=Document(name="孔洞",kind=Kind.BOARD,paper=Paper.PLAIN)
            val dao=db.catalog()
            dao.create(doc)
            val stroke=VectorEraser(Eraser(EraseMode.LOCAL),listOf(Dot(50.0,50.0)),4.0)
                .apply(0,listOf(line)).single().after!!
            dao.record(Edit(token=uid(),doc=doc.id,page=0,draw=true,ids=stroke.id),
                InkRow(stroke.id,doc.id,0,stroke.bounds,InkCodec.encode(stroke)))
            for(format in BoardFormat.entries) {
                val file=java.io.File("build/verification/cut."+format.name.lowercase())
                file.parentFile!!.mkdirs()
                BoardExport(ctx,db).writeVerified(doc.id,Box(18.0,18.0,82.0,82.0),format,{}) { file.outputStream() }
            }
        } finally { db.close();ctx.deleteDatabase(name) }
        Unit
    }
    @Test fun preserveOrderUndoAndRestorePartialPlusFullRemoval()=runBlocking {
        val ctx=ApplicationProvider.getApplicationContext<Context>()
        val name=uid()
        val db=Library.open(ctx,name)
        try {
            val dao=db.catalog()
            dao.create(Document("board","擦除样本",Kind.BOARD))
            fun row(s:Stroke)=InkRow(s.id,"board",0,s.bounds,InkCodec.encode(s))
            for(s in listOf(line,dot,across))
                dao.record(Edit(token=uid(),doc="board",page=0,draw=true,ids=s.id),row(s))
            val out=VectorEraser(Eraser(EraseMode.LOCAL),sample,5.0).apply(0,listOf(line)).single().after!!
            val edit=Edit(token=uid(),doc="board",page=0,draw=true,ids=out.id,priorIds="original,dot",cut=true)
            dao.recordGroup(edit,listOf(row(out)))
            dao.recordGroup(edit,listOf(row(out)))
            val archive=Archive(ctx,db)
            val data=ByteArrayOutputStream().also { archive.save(it,"board") }.toByteArray()
            assertTrue(runCatching { archive.restore(data.dropLast(1).toByteArray().inputStream()) }.isFailure)
            assertEquals(1,archive.restore(data.inputStream()))
            val copy=dao.documents().first().single { it.id!="board" }.id
            for(id in listOf(copy,"board")) {
                suspend fun visible()=dao.region(id,0,0.0,0.0,100.0,100.0).map { InkCodec.decode(it.id,it.data) }
                repeat(3) {
                    val before=visible()
                    assertEquals(listOf(marker,across.tip),before.map { it.tip })
                    assertEquals(out.contours,before.first().contours)
                    val top=dao.undoTop(id,0)!!
                    assertTrue(top.cut)
                    if(id==copy) assertNotEquals(edit.priorIds,top.priorIds)
                    dao.step(top,true)
                    assertEquals(listOf(line.points,dot.points,across.points),visible().map { it.points })
                    dao.step(dao.redoTop(id,0)!!,false)
                    assertEquals(before,visible())
                }
            }
        } finally { db.close();ctx.deleteDatabase(name) }
    }
}
