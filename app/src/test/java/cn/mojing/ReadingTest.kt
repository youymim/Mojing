package cn.mojing

import android.content.Context
import android.os.Looper
import android.view.MotionEvent
import android.view.View
import android.widget.FrameLayout
import androidx.test.core.app.ApplicationProvider
import cn.mojing.core.*
import cn.mojing.data.*
import cn.mojing.editor.*
import com.tom_roush.pdfbox.pdmodel.PDDocument
import kotlinx.coroutines.*
import kotlinx.coroutines.flow.first
import org.junit.Assert.*
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.Shadows.shadowOf
import org.robolectric.annotation.*
import java.io.*
import java.security.MessageDigest
import kotlin.math.*

@RunWith(RobolectricTestRunner::class)
@Config(sdk=[34])
@SQLiteMode(SQLiteMode.Mode.NATIVE)
class ReadingTest {
    private val ctx get()=ApplicationProvider.getApplicationContext<Context>()
    private val source=File("src/androidTest/assets/reading.pdf")

    @Test fun mixedPagesAndRapidReversals() {
        val index=PageIndex("mixed",1001)
        val transforms=mutableListOf<PageGeometry>()
        PDDocument.load(source).use { pdf ->
            assertEquals(1001,pdf.numberOfPages)
            pdf.pages.forEachIndexed { i,page ->
                val b=page.cropBox
                val w=b.width.toInt()
                val h=b.height.toInt()
                val size=if(page.rotation%180==0) PageSize(w,h) else PageSize(h,w)
                index[i]=size
                assertEquals(i%4*90,page.rotation)
                transforms+=PageGeometry(size,Box(b.lowerLeftX.toDouble(),b.lowerLeftY.toDouble(),
                    b.upperRightX.toDouble(),b.upperRightY.toDouble()),page.rotation)
            }
        }
        var maxError=0.0
        var checked=0
        for(mode in Reading.entries) for(i in (0..1000)+(1000 downTo 0)+List(500) { (it*757)%1001 }) {
            val geo=transforms[i]
            val camera=Camera(1800,1200,geo.size.fit(1800,1200),geo.size.center)
            val frames=index.layout(i,mode,camera.area()) { fail("未加载第 $it 页") }
            assertEquals(i,frames.first().page)
            for(frame in frames) {
                val local=Dot(124.321,456.789)
                val world=frame.document(local)
                val round=frame.local(camera.world(camera.sx(world.x),camera.sy(world.y)))
                val g=transforms[frame.page]
                val restored=g.local(g.original(round))
                maxError=max(maxError,hypot(restored.x-local.x,restored.y-local.y))
            }
            checked++
        }
        assertTrue(maxError<.001)
        println("layout=$checked mismatches=0 maxErrorPt=$maxError")
    }

    @Test fun archiveRemapsPdfAndRollsBackOnDamage()=runBlocking {
        val name=uid()
        val db=Library.open(ctx,name)
        val dao=db.catalog()
        val digest=MessageDigest.getInstance("SHA-256").digest(source.readBytes()).joinToString("") { "%02x".format(it) }
        val d=Document(name="分页",kind=Kind.PDF,pages=1001,page=999,sha256=digest)
        val files=Originals(ctx,dao)
        val created=mutableListOf(files.file(d.id))
        try {
            source.copyTo(created.first())
            dao.create(d)
            val pose=Pose(276.2,380.8,3.2)
            dao.position(CameraRow(d.id,999,pose),Reading.RIGHT)
            val m=PdfMark(d.id,999,"要点",pose,true)
            dao.putMark(m)
            val rows=listOf(999,1000).map { n ->
                val s=Stroke(uid(),Tip(Pen.BALL,123,1f),listOf(Dot(220.0,10.0)))
                InkRow(s.id,d.id,n,s.bounds,InkCodec.encode(s))
            }
            val edit=Edit(token=uid(),doc=d.id,page=999,draw=true,ids=rows.joinToString(",") { it.id })
            val duplicate=listOf(rows.first(),rows.first())
            assertTrue(runCatching { dao.recordPdf(edit.copy(ids=duplicate.joinToString(",") { it.id }),duplicate) }.isFailure)
            assertTrue(dao.inkBatch(d.id,0).isEmpty())
            dao.recordPdf(edit,rows)
            // Use the real PDFBox parser for page counts on the host. Device tests use PdfRenderer.
            val archive=Archive(ctx,db) { f->PDDocument.load(f).use { it.numberOfPages } }
            val bytes=ByteArrayOutputStream().also { archive.save(it,d.id) }.toByteArray()
            val before=created.first().parentFile!!.list()!!.toSet()
            assertTrue(runCatching { archive.restore(bytes.copyOf(bytes.size-2).inputStream()) }.isFailure)
            assertEquals(before,created.first().parentFile!!.list()!!.toSet())
            assertEquals(1,dao.documents().first().size)
            archive.restore(bytes.inputStream())
            val copy=dao.documents().first().single { it.id!=d.id }
            created.add(files.file(copy.id))
            assertEquals(999,copy.page)
            assertEquals(pose,dao.camera(copy.id,999)!!.pose)
            assertEquals(Reading.RIGHT,dao.reader(copy.id)!!.mode)
            val restored=dao.pdfMarks(copy.id).first().single()
            assertNotEquals(m.id,restored.id)
            assertEquals(m.copy(id=restored.id,doc=copy.id),restored)
            assertTrue(dao.bookmarks(copy.id).first().isEmpty())
            assertTrue(dao.inkBatch(copy.id,0).none { it.id in edit.ids })
            dao.stepPdf(copy.id,true)
            assertEquals(emptyList<Int>(),dao.markedPages(copy.id))
            assertEquals(listOf(999,1000),dao.markedPages(d.id))
            dao.stepPdf(copy.id,false)
            assertEquals(listOf(999,1000),dao.markedPages(copy.id))
        } finally { db.close();ctx.deleteDatabase(name);created.forEach { it.delete() } }
    }

    @Test fun reuseInkWindowsUntilMissOrUndo() {
        val name=uid()
        val db=Library.open(ctx,name)
        val d=Document(name="缓存边界",kind=Kind.PDF,pages=1001)
        val dao=db.catalog()
        val scope=CoroutineScope(SupervisorJob()+Dispatchers.Main)
        val s=Session(d,source,dao,scope,540,720,null,Reading.DOWN)
        val near=Box(0.0,0.0,120.0,120.0)
        val far=Box(300.0,300.0,420.0,420.0)
        val tip=Tip(Pen.FOUNTAIN,0xff153245.toInt(),3f)
        fun dot(x:Double)=Stroke(uid(),tip,listOf(Dot(x,x)))
        var loads=0
        fun settle() {
            repeat(500) {
                shadowOf(Looper.getMainLooper()).idle()
                assertNull(s.state.value.error)
                if(!s.state.value.busy) return
                Thread.sleep(10)
            }
            fail("timeout: ${s.state.value}")
        }
        try {
            runBlocking { dao.create(d) }
            s.drawPdf(listOf(0 to dot(30.0),1 to dot(90.0),1 to dot(350.0)))
            settle()
            s.onChange={loads++}
            s.requestPdf(mapOf(0 to near))
            settle()
            val first=s.ink(0)
            assertEquals(1,first!!.size)
            s.requestPdf(mapOf(0 to near,1 to near))
            settle()
            val second=s.ink(1)
            assertSame(first,s.ink(0))
            assertEquals(1,second!!.size)
            // A reversing gesture must not discard pages merely because they just left the view.
            repeat(40) {
                s.requestPdf(mapOf(0 to near))
                s.requestPdf(mapOf(0 to near,1 to near))
            }
            assertFalse(s.state.value.loading)
            assertEquals(2,loads)
            assertSame(second,s.ink(1))
            s.requestPdf(mapOf(1 to far))
            s.requestPdf(mapOf(1 to near))
            settle()
            assertEquals(2,loads)
            assertSame(second,s.ink(1))
            s.index[1]=PageSize(515,782)
            s.anchor(1,Pose(360.0,360.0,1.0))
            s.requestPdf(mapOf(1 to far))
            settle()
            assertNull(s.ink(0))
            assertEquals(350.0,s.ink(1)!!.query(far).single().points.single().x,0.0)
            s.history(true)
            settle()
            assertEquals(0,s.ink(1)!!.size)
            s.requestPdf(mapOf(0 to near,1 to near))
            settle()
            assertEquals(0,s.ink(0)!!.size)
            s.history(false)
            settle()
            assertEquals(1,s.ink(0)!!.size)
            assertEquals(1,s.ink(1)!!.size)
        } finally { s.close();scope.cancel();db.close();ctx.deleteDatabase(name) }
    }

    @Test fun touchSeamUndoResizeAndReopen() {
        val name=uid()
        val db=Library.open(ctx,name)
        val d=Document(name="书",kind=Kind.PDF,pages=1001)
        val dao=db.catalog()
        runBlocking { dao.create(d) }
        val scope=CoroutineScope(SupervisorJob()+Dispatchers.Main)
        val s=Session(d,source,dao,scope,540,720,null,Reading.DOWN)
        s.index[1]=PageSize(515,782)
        s.index[1000]=PageSize(540,720)
        val view=SheetView(ctx,s)
        val host=FrameLayout(ctx)
        host.addView(view)
        fun resize(w:Int,h:Int) {
            fun exact(n:Int)=View.MeasureSpec.makeMeasureSpec(n,View.MeasureSpec.EXACTLY)
            host.measure(exact(w),exact(h))
            host.layout(0,0,w,h)
        }
        fun drain(test:()->Boolean={true}) {
            repeat(500) {
                shadowOf(Looper.getMainLooper()).idle()
                if(!s.state.value.busy && test()) return
                Thread.sleep(10)
            }
            fail("page=${s.page}, ${s.state.value}")
        }
        fun gesture(x:Float,y:Float,u:Float,v:Float,pen:Boolean=false) {
            val prop=MotionEvent.PointerProperties().apply {
                id=0
                toolType=if(pen) MotionEvent.TOOL_TYPE_STYLUS else MotionEvent.TOOL_TYPE_FINGER
            }
            for(action in listOf(MotionEvent.ACTION_DOWN,MotionEvent.ACTION_MOVE,MotionEvent.ACTION_UP)) {
                val coord=MotionEvent.PointerCoords().apply {
                    this.x=if(action==0) x else u
                    this.y=if(action==0) y else v
                    pressure=.65f
                }
                val e=MotionEvent.obtain(1000,1100,action,1,arrayOf(prop),arrayOf(coord),0,0,1f,1f,0,0,0,0)
                view.onTouchEvent(e)
                e.recycle()
            }
        }
        try {
            resize(600,800)
            drain()
            for(mode in Reading.entries) {
                view.reading(mode)
                view.reset()
                if(mode.vertical) gesture(300f,710f,300f,50f)
                else gesture(590f,400f,0f,400f)
                drain { s.page==1 }
                s.seek(0,s.index[0]!!.center)
                drain { s.page==0 }
                resize(601,800)
                resize(600,800)
            }
            for(n in listOf(1,0,1000,1,0,1,1000)) s.seek(n)
            drain { s.page==1000 }
            s.seek(0,s.index[0]!!.center)
            drain { s.page==0 }
            resize(601,800)
            resize(600,800)
            view.reading(Reading.DOWN)
            view.reset()
            gesture(300f,600f,300f,250f)
            drain()
            gesture(300f,370f,300f,540f,true)
            drain()
            runBlocking {
                assertEquals(listOf(0,1),dao.markedPages(d.id))
                assertEquals(1,dao.historyBatch(d.id,0).size)
                val rows=dao.inkBatch(d.id,0)
                assertEquals(720.0,InkCodec.decode("a",rows.first().data).points.last().y,1e-7)
                assertEquals(0.0,InkCodec.decode("b",rows.last().data).points.first().y,1e-7)
            }
            s.history(true)
            drain()
            runBlocking { assertTrue(dao.markedPages(d.id).isEmpty()) }
            s.history(false)
            drain()
            view.zoom(2.0)
            val at=s.pose
            resize(800,600)
            drain()
            assertEquals(at,s.pose)
            s.flush()
            drain()
            s.close()
            db.close()
            val reopened=Library.open(ctx,name)
            try {
                runBlocking {
                    assertEquals(at,reopened.catalog().camera(d.id,0)!!.pose)
                    assertEquals(0,reopened.catalog().find(d.id)!!.page)
                    assertEquals(Reading.DOWN,reopened.catalog().reader(d.id)!!.mode)
                    assertEquals(listOf(0,1),reopened.catalog().markedPages(d.id))
                }
            } finally { reopened.close() }
        } finally { scope.cancel();db.close();ctx.deleteDatabase(name) }
    }
}
