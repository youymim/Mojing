package cn.mojing

import android.content.Context
import android.os.Looper
import android.view.MotionEvent
import android.view.View
import android.widget.FrameLayout
import cn.mojing.editor.Session
import cn.mojing.editor.SheetView
import kotlinx.coroutines.*
import org.robolectric.Shadows.shadowOf
import androidx.test.core.app.ApplicationProvider
import cn.mojing.core.*
import cn.mojing.data.*
import com.tom_roush.pdfbox.pdmodel.PDDocument
import java.io.*
import java.security.MessageDigest
import kotlinx.coroutines.flow.first
import org.junit.Assert.*
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.*

@RunWith(RobolectricTestRunner::class)
@Config(sdk=[34])
@SQLiteMode(SQLiteMode.Mode.NATIVE)
@GraphicsMode(GraphicsMode.Mode.NATIVE)
class TextLayerTest {
    private val ctx get()=ApplicationProvider.getApplicationContext<Context>()
    private val paper=File("src/androidTest/assets/text.pdf")
    private val rotations=File("src/androidTest/assets/rotations.pdf")

    @Test fun longPressExtendAndDragWithoutWriting() {
        val name=uid()
        val db=Library.open(ctx,name)
        val scope=CoroutineScope(SupervisorJob()+Dispatchers.Main)
        val doc=Document(name="选字",kind=Kind.PDF,pages=3)
        runBlocking { db.catalog().create(doc) }
        val session=Session(doc,paper,db.catalog(),scope,600,800,null)
        val view=SheetView(ctx,session)
        val host=FrameLayout(ctx)
        host.addView(view)
        fun exact(n:Int)=View.MeasureSpec.makeMeasureSpec(n,View.MeasureSpec.EXACTLY)
        host.measure(exact(1200),exact(1600))
        host.layout(0,0,1200,1600)
        view.brush=view.brush.copy(hand=true)
        val cam=Camera(1200,1600,1.92,Pose(300.0,400.0))
        fun touch(action:Int,x:Double,y:Double) {
            val e=MotionEvent.obtain(0,100,action,cam.sx(x),cam.sy(y),0)
            view.onTouchEvent(e)
            e.recycle()
        }
        val main=shadowOf(Looper.getMainLooper())
        val controller=view.textSelection
        try {
            touch(0,94.0,64.0)
            main.idleFor(700,java.util.concurrent.TimeUnit.MILLISECONDS)
            touch(1,94.0,64.0)
            for(i in 0..500) {
                main.idle()
                if(controller.selected.value!=null) break
                Thread.sleep(10)
            }
            val word=requireNotNull(controller.selected.value)
            assertEquals("alpha",word.text)
            val handle=word.quads.last().c
            touch(0,handle.x,handle.y)
            touch(2,111.0,96.0)
            touch(1,111.0,96.0)
            val extended=requireNotNull(controller.selected.value)
            assertEquals("alpha\nleft beta",extended.text)
            var drop:Passage?=null
            controller.drop={ value,_,_ -> drop=value;true }
            touch(0,75.0,94.0)
            touch(2,700.0,400.0)
            touch(1,700.0,400.0)
            assertEquals(extended,drop)
            assertNull(controller.selected.value)
            assertTrue(runBlocking { session.annotations().isEmpty() })
        } finally { controller.clear();session.close();scope.cancel();db.close();ctx.deleteDatabase(name) }
    }

    @Test fun columnsVerticalScanAndOutline()=runBlocking {
        val reader=PdfText(ctx)
        assertEquals("left alpha\nleft beta\nright alpha\nright beta",reader.read(paper,0).pageText)
        val hits=reader.read(paper,0,"ALPHA").matches
        assertEquals(2,hits.size)
        assertTrue(hits.first().hit.bounds.r<hits.last().hit.bounds.l)
        assertEquals("墨境fi",reader.read(paper,1).pageText)
        assertTrue(reader.read(paper,2).warning!!.contains("扫描件"))
        val outline=readOutline(ctx,paper)
        assertFalse(outline.damaged)
        assertEquals(listOf(null,0),outline.rows.map { it.parent })
        val target=outline.rows.last().target!!
        assertEquals(1,target.page)
        assertEquals(90.0,target.point!!.x,.001)
        assertEquals(120.0,target.point!!.y,.001)
        assertEquals(2.0,target.zoom!!,.001)
        val loop=File(ctx.cacheDir,"cycle.pdf")
        loop.writeText(paper.readText().replace("/Count 1 >>","/Next 11 0 R >>"))
        assertTrue(readOutline(ctx,loop).damaged)
        assertTrue(readOutline(ctx,rotations).rows.isEmpty())
    }

    @Test fun allPageRotationsRetainSearchAndAnchors()=runBlocking {
        val reader=PdfText(ctx)
        val matches=reader.read(rotations,0,"Mojing").matches
        assertEquals(4,matches.size)
        val name=uid()
        val db=Library.open(ctx,name)
        val dao=db.catalog()
        val d=Document(name="旋转",kind=Kind.PDF,pages=4)
        try {
            dao.create(d)
            PDDocument.load(rotations).use { pdf ->
                for((i,match) in matches.withIndex()) {
                    val geo=pdf.getPage(i).geometry()
                    val start=match.hit.quads.first().a
                    assertEquals(88.0,geo.original(start).x,.01)
                    assertEquals(716+22*.84,geo.original(start).y,.01)
                    for(scale in listOf(.4,1.0,4.0)) {
                        val cam=Camera(1400,900,scale,geo.size.center)
                        val p=cam.world(cam.sx(start.x),cam.sy(start.y))
                        assertEquals(0,reader.read(rotations,i).layout!!.nearest(p,1.0))
                    }
                    val stroke=match.hit.stroke(uid(),MarkStyle.HIGHLIGHT,0xffdd00)
                    dao.recordPdf(Edit(token=uid(),doc=d.id,page=i,draw=true,ids=stroke.id),
                        listOf(InkRow(stroke.id,d.id,i,stroke.bounds,InkCodec.encode(stroke))))
                }
            }
            val output=File("build/verification/text-annotated.pdf")
            output.parentFile!!.mkdirs()
            PdfExport(ctx,dao).compose(rotations,output,d,dao.markedPages(d.id),{}) {
                if(it%2==0) 540 to 720 else 720 to 540
            }
            assertEquals(matches,reader.read(output,0,"Mojing").matches)
        } finally { db.close();ctx.deleteDatabase(name) }
        Unit
    }

    @Test fun editUndoDeleteAndRestoreLinkedText()=runBlocking {
        val name=uid()
        val db=Library.open(ctx,name)
        val dao=db.catalog()
        val rel=db.relations()
        val digest=MessageDigest.getInstance("SHA-256").digest(paper.readBytes()).joinToString("") { "%02x".format(it) }
        val pdf=Document(name="文",kind=Kind.PDF,pages=3,sha256=digest)
        val board=Document(name="板",kind=Kind.BOARD)
        val files=Originals(ctx,dao)
        val originals=mutableListOf(files.file(pdf.id))
        try {
            paper.copyTo(originals.first())
            dao.create(pdf)
            dao.create(board)
            rel.connect(Pairing(pdf.id,board.id))
            val hit=PdfText(ctx).read(paper,0,"alpha left").matches.single().hit
            val clip=Excerpt(pdf=pdf.id,board=board.id,title="文",page=0,crop=hit.bounds,
                x=3.0,y=10.0,width=400.0,original=hit.text,content=hit.text,
                coordinates=hit.coordinates(),textHeight=50.0)
            rel.insert(clip)
            val edited=clip.withText("新的文字")
            assertEquals(1,rel.editText(clip.id,edited.content!!,edited.textHeight!!))
            val link=dao.liveObject(board.id,clip.id)!!.stroke()
            val answer=Stroke(uid(),Tip(Pen.BALL,0xff000000.toInt(),2f),listOf(Dot(15.0,300.0),Dot(34.0,310.0)))
            dao.mixed(board.id,0,emptyList(),listOf(answer))
            val before=listOf(link,answer)
            val bundle=uid()
            val moved=InkGroup(before.map { it.copy(meta=it.item.copy(bundle=bundle)) })
                .transform(100.0,80.0,1.0,0.0,::uid).strokes
            dao.mixed(board.id,0,before,moved)
            val tiny=Lasso(listOf(Dot(114.0,379.0),Dot(120.0,379.0),Dot(120.0,388.0),Dot(114.0,388.0)))
            assertEquals(2,dao.selectObjects(board.id,0,tiny)!!.strokes.size)
            val a=hit.stroke(uid(),MarkStyle.UNDERLINE,0xff0000)
            val b=hit.stroke(uid(),MarkStyle.STRIKE,0x123456)
            fun row(s:Stroke)=InkRow(s.id,pdf.id,0,s.bounds,InkCodec.encode(s))
            fun op(s:Stroke)=Edit(token=uid(),doc=pdf.id,page=0,draw=true,ids=s.id)
            dao.recordPdf(op(a),listOf(row(a)))
            dao.recordPdf(op(b).copy(priorIds=a.id),listOf(row(b)))
            assertEquals("123456",dao.annotations(pdf.id).single().rgb)
            dao.stepPdf(pdf.id,true)
            assertEquals(MarkStyle.UNDERLINE,dao.annotations(pdf.id).single().style)
            dao.stepPdf(pdf.id,false)
            dao.recordPdf(op(b).copy(draw=false),emptyList())
            assertTrue(dao.annotations(pdf.id).isEmpty())
            dao.stepPdf(pdf.id,true)
            val archive=Archive(ctx,db) { f->PDDocument.load(f).use { it.numberOfPages } }
            val bytes=ByteArrayOutputStream().also { archive.save(it,board.id) }.toByteArray()
            assertTrue(runCatching { archive.restore(bytes.copyOf(bytes.size-1).inputStream()) }.isFailure)
            val shifted=edited.copy(x=103.0,y=90.0)
            assertEquals(shifted,rel.excerpts().first().single())
            assertEquals(2,archive.restore(bytes.inputStream()))
            val copy=rel.excerpts().first().single { it.id!=clip.id }
            originals.add(files.file(copy.pdf))
            assertNotEquals(board.id,copy.board)
            assertNotEquals(pdf.id,copy.pdf)
            assertEquals(shifted.copy(id=copy.id,pdf=copy.pdf,board=copy.board),copy)
            assertEquals(2,dao.selectObjects(copy.board,0,tiny)!!.strokes.size)
            dao.step(dao.undoTop(copy.board,0)!!,true)
            assertEquals(edited.copy(id=copy.id,pdf=copy.pdf,board=copy.board),rel.excerpts().first().single { it.id==copy.id })
            assertEquals(hit.quads,copy.coordinates!!.sourceQuads())
            assertEquals(MarkStyle.STRIKE,dao.annotations(copy.pdf).single().style)
            dao.stepPdf(copy.pdf,true)
            assertEquals(MarkStyle.UNDERLINE,dao.annotations(copy.pdf).single().style)
            assertEquals(MarkStyle.STRIKE,dao.annotations(pdf.id).single().style)
        } finally { db.close();ctx.deleteDatabase(name);originals.forEach { it.delete() } }
        Unit
    }
}
