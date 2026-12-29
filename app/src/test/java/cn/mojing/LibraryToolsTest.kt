package cn.mojing

import android.content.Context
import androidx.test.core.app.ApplicationProvider
import cn.mojing.core.*
import cn.mojing.data.*
import com.tom_roush.pdfbox.pdmodel.PDDocument
import kotlinx.coroutines.*
import kotlinx.coroutines.flow.first
import org.junit.Assert.*
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.*
import java.io.ByteArrayOutputStream
import java.io.File

@RunWith(RobolectricTestRunner::class)
@Config(sdk=[34])
@SQLiteMode(SQLiteMode.Mode.NATIVE)
@GraphicsMode(GraphicsMode.Mode.NATIVE)
class LibraryToolsTest {
    private val ctx get()=ApplicationProvider.getApplicationContext<Context>()
    private fun check(block:suspend CoroutineScope.(Library,Catalog)->Unit)=runBlocking {
        val name=uid()
        val db=Library.open(ctx,name)
        try { block(db,db.catalog()) }
        finally { db.close();ctx.deleteDatabase(name) }
    }

    @Test fun conflictsCancellationRetryAndIdempotentTrash()=check { db,dao->
        val ops=LibraryBatch(ctx,db)
        val top=Folder(name="课程")
        val sub=Folder(name="第一章",parent=top.id)
        val cycle=Folder("loop","无效","loop")
        listOf(top,sub,cycle).forEach { dao.folder(it) }
        val docs=List(5) { Document(name="练习"+it,kind=Kind.NOTE) }
        docs.forEach { dao.create(it) }
        val clash=Document(name="练习1",kind=Kind.BOARD,folder=sub.id)
        dao.create(clash)
        var status=BatchStatus(BatchAction.MOVE,sub.id,docs)
        val run=launch {
            ops.execute(status) {
                status=it
                if(it.done==3 && it.running) cancel()
            }
        }
        run.join()
        assertTrue(status.cancelled)
        assertEquals(listOf(docs[1],docs[3],docs[4]),status.retry)
        assertEquals(sub.id,dao.find(docs.first().id)?.folder)
        assertNull(dao.find(docs[1].id)?.folder)
        assertEquals(clash,dao.find(clash.id))
        dao.rename(clash.id,"旧资料")
        ops.execute(BatchStatus(BatchAction.MOVE,sub.id,status.retry)) { status=it }
        assertTrue(status.retry.isEmpty())
        assertTrue(dao.documents().first().all { it.folder==sub.id })
        assertTrue(runCatching { ops.apply(docs[0].id,BatchAction.MOVE,cycle.id) }.isFailure)
        val tag=Tag(name="微积分")
        dao.tag(tag)
        for(action in listOf(BatchAction.TAG,BatchAction.TRASH,BatchAction.TRASH,BatchAction.RESTORE)) {
            ops.execute(BatchStatus(action,tag.id,docs)) { status=it }
            assertTrue(status.retry.isEmpty())
            assertEquals(action==BatchAction.TRASH,dao.find(docs[0].id)!!.trash)
        }
        assertEquals(5,dao.memberships().first().size)
    }

    @Test fun paperArchiveAndExportOrder()=check { db,dao->
        val book=Notebooks(ctx,db).create("代数",null,SheetSize.A5,true,Paper.GRID,3)
        val file=Originals(ctx,dao).file(book.id)
        val base=dao.plan(book)
        assertEquals(1,base.originals)
        assertEquals(3,base.order.size)
        val s=Stroke(uid(),Tip(Pen.BALL,0xff173ac2.toInt(),4f),listOf(Dot(40.0,60.0),Dot(120.0,60.0)))
        dao.recordPdf(Edit(token=uid(),doc=book.id,page=1,draw=true,ids=s.id),listOf(s.row(book.id,1)))
        val plan=base.insert(1,true).insert(3,false).move(3,0).change(0){it.copy(removed=true)}
            .change(3){it.copy(turn=1)}
        dao.applyPlan(book,base,plan,3)
        dao.cover(book.id,3)
        val current=dao.find(book.id)!!
        assertEquals(listOf(3,1,4,2),plan.order)
        assertEquals(listOf(1,3),dao.markedPages(book.id).sorted())
        val output=File("build/verification/notebook.pdf")
        output.parentFile!!.mkdirs()
        PdfExport(ctx,dao,true).compose(file,output,current,listOf(1,3),{}) { 595 to 420 }
        PDDocument.load(output).use {
            assertEquals(4,it.numberOfPages)
            assertEquals(595f,it.getPage(0).mediaBox.width,0f)
            assertEquals(90,it.getPage(0).rotation)
            assertEquals(listOf(1,1,0,0),it.pages.map { p->p.annotations.size })
        }
        val board=Document(name="函数",kind=Kind.BOARD)
        dao.create(board)
        db.relations().connect(Pairing(book.id,board.id))
        val note=Document(name="笔记",kind=Kind.NOTE)
        dao.create(note)
        dao.create(Document(name="无关",kind=Kind.BOARD))
        val archive=Archive(ctx,db) { PDDocument.load(it).use { pdf->pdf.numberOfPages } }
        val bytes=ByteArrayOutputStream()
        assertEquals(3,archive.saveSelected(bytes,setOf(note.id,book.id)))
        val damaged=bytes.toByteArray().also { it[it.lastIndex]=it.last().inc() }
        assertTrue(runCatching { archive.restore(damaged.inputStream()) }.isFailure)
        assertEquals(4,dao.documents().first().size)
        assertEquals(3,archive.restore(bytes.toByteArray().inputStream()))
        val copy=dao.documents().first().single { it.template==0 && it.id!=book.id }
        assertEquals(3,copy.cover)
        assertEquals(plan,dao.plan(copy))
        assertEquals(2,dao.inkBatch(copy.id,0).size)
        val pair=db.relations().pairs().first().single { it.pdf==copy.id }
        assertNotEquals(board.id,pair.board)
        assertEquals("函数",dao.find(pair.board)?.name)
    }

    @Test fun newTemplateAndWireRoundTripWithoutRewritingPdf()=check { db,dao->
        val book=Notebooks(ctx,db).create("纸色",null,SheetSize.A4,false,Paper.GRID,1)
        val file=Originals(ctx,dao).file(book.id)
        val original=file.readBytes()
        assertEquals(Reading.DOWN,dao.reader(book.id)?.mode)
        val style=BoardStyle(book.id,0xffe0f0e3.toInt(),26,60,0xff52708b.toInt())
        dao.saveStyle(style)
        val page=File(ctx.cacheDir,"custom-paper.pdf")
        PdfExport(ctx,dao,false).compose(file,page,book,emptyList(),{}) { 595 to 842 }
        PDDocument.load(page).use { pdf ->
            val rendered=pdf.protectedTile(0,120,0,0,1f)
            val color=rendered.getPixel(10,10)
            assertTrue(kotlin.math.abs(android.graphics.Color.red(color)-224)<=2)
            assertNotEquals(color,rendered.getPixel(26,10))
            rendered.recycle()
        }
        assertArrayEquals(original,file.readBytes())
        val board=Document(name="线色",kind=Kind.BOARD)
        dao.create(board)
        val edge=Reference(Ref(board.id,uid(),ObjectType.POINT),Ref(board.id,uid(),ObjectType.POINT,90.0,60.0),
            wire=Wire.ARROW,lineColor=0xffb43543.toInt())
        dao.insertReference(edge)
        assertEquals(edge.lineColor,dao.diagram(board.id).paths.single().color)
        val archive=Archive(ctx,db) { 1 }
        val bytes=ByteArrayOutputStream()
        assertEquals(2,archive.save(bytes))
        assertEquals(2,archive.restore(bytes.toByteArray().inputStream()))
        val copies=dao.documents().first().filter { it.id!=book.id && it.id!=board.id }
        val copy=copies.single { it.template!=null }
        assertEquals(style.copy(doc=copy.id),dao.style(copy.id).first())
        assertEquals(edge.lineColor,dao.wires(copies.single { it.kind==Kind.BOARD }.id).first().single().lineColor)
    }

    @Test fun realPreviewsEvictionAndCanvasCopy()=check { db,dao->
        val cache=Covers(ctx,db,512*1024)
        val board=Document(name="负坐标",kind=Kind.BOARD,paper=Paper.PLAIN)
        dao.create(board)
        val blank=cache.load(board)
        val line=Stroke(uid(),Tip(Pen.BALL,0xff0000ff.toInt(),5f),
            listOf(Dot(-550.0,-220.0),Dot(-450.0,-220.0)))
        dao.insertStroke(line.row(board.id,0))
        val drawn=cache.load(board,revision=1)
        assertNotSame(blank,drawn)
        assertSame(drawn,cache.load(board,revision=1))
        val pixel=drawn.getPixel(drawn.width/2,drawn.height/2)
        assertTrue(android.graphics.Color.blue(pixel)>android.graphics.Color.red(pixel)+70)
        repeat(32) {
            val note=Document(name="笔记"+it,kind=Kind.NOTE)
            dao.create(note)
            assertTrue(cache.load(note).width<=256)
        }
        assertTrue(cache.used in 1..512*1024)
        cache.trim()
        assertEquals(0,cache.used)
        assertNotSame(drawn,cache.load(board,revision=1))
        val copy=Notebooks(ctx,db).create("另存",null,SheetSize.A4,false,Paper.LINES,1,board)
        assertEquals(1,copy.template)
        assertEquals(listOf(0,1),dao.plan(copy).order)
        assertEquals(line.id,dao.inkBatch(board.id,0).single().id)
        PDDocument.load(Originals(ctx,dao).file(copy.id)).use { pdf->
            assertEquals(2,pdf.numberOfPages)
            assertEquals(842f,pdf.getPage(1).mediaBox.height,0f)
        }
    }
}
