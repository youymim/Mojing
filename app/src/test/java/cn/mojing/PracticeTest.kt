package cn.mojing

import android.content.Context
import android.graphics.*
import android.view.MotionEvent
import androidx.test.core.app.ApplicationProvider
import cn.mojing.core.*
import cn.mojing.core.Camera
import cn.mojing.data.*
import cn.mojing.editor.WritingLens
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
@GraphicsMode(GraphicsMode.Mode.NATIVE)
class PracticeTest {
    private val ctx get()=ApplicationProvider.getApplicationContext<Context>()
    private val sample=StudyItem(doc="d",page=0,kind=QUESTION,area=Box(0.0,0.0,100.0,100.0),
        title="求 x + 3 的值",answer="SECRET_SOLUTION",category="代数",tags="一次")
    @Test fun seedAndFilters() {
        val bank=List(30) { sample.copy(id=it.toString()) }
        val p=Plan("代","一",1,9,30)
        val ids=p.pick(bank+bank,setOf("2","5"))
        assertEquals(ids,p.pick(bank,setOf("2","5")))
        assertEquals(9,ids.ids.distinct().size)
        assertFalse("2" in ids.ids)
        assertEquals(listOf("2"),p.copy(history=2).pick(bank,setOf("2")).ids)
        assertEquals(ids,Plan.read(ids.json()))
    }
    @Test fun screenOffAndProcessRestore()=runBlocking {
        val p=Planner(ctx)
        val start=Moment(1200,"6",5000)
        val run=ClockRun("代数","d","q",start.wall).resume(start)
        p.change(null,run)
        val saved=Planner(ctx).active.first()!!
        val after=start.copy(elapsed=1001200,wall=1)
        assertEquals(1000000L,saved.current(after))
        val paused=saved.paused(after)
        assertEquals(1000000L,paused.current(after.copy(elapsed=5011200)))
        assertEquals(1000000L,paused.resume(after).current(after.copy(boot="7",elapsed=9999999)))
        p.change(saved,paused)
        p.change(paused,null)
        assertNull(p.active.first())
        assertEquals(paused,p.history.first().first())
    }
    @Test fun guardsAndTwoPdfs()=runBlocking {
        val b=Bitmap.createBitmap(400,400,Bitmap.Config.ARGB_8888)
        Canvas(b).apply {
            drawColor(Color.RED)
            drawRect(0f,0f,400f,200f,Paint().apply { color=Color.BLUE })
        }
        val bytes=ByteArrayOutputStream().also { b.compress(Bitmap.CompressFormat.PNG,100,it) }.toByteArray()
        val bank=List(5) { sample.copy(id="q"+it,payload=bytes,answer=sample.answer+"x".repeat(950)) }
        val q=bank.first()
        val p=Plan(blank=10,ids=bank.map { it.id })
        assertTrue(runCatching { Worksheet.create(p,bank,emptyMap(),false) }.isFailure)
        assertTrue(runCatching { q.approve(Crop(bottom=100)) }.isFailure)
        assertTrue(runCatching { q.copy(title="答案：123").approve(null) }.isFailure)
        for(stem in listOf("答 \u200b案", "ＡＮＳＷＥＲ", "值为 １ ２ ３")) {
            assertTrue(runCatching { q.copy(title=stem,answer="123").approve(null) }.isFailure)
        }
        val allowed=bank.associate { it.id to it.approve(Crop()) }
        assertTrue(runCatching { Worksheet.create(p,bank+q.copy(answer="新答案"),allowed,false) }.isFailure)
        assertTrue(runCatching { Worksheet.create(p,bank+q.copy(title="已变更"),allowed,false) }.isFailure)
        val folder=File("build/verification").apply { mkdirs() }
        for(answer in listOf(false,true)) {
            val doc=Worksheet.create(p,bank,allowed,answer)
            assertTrue(doc.size>=2)
            doc.export(ctx) { File(folder,if(answer) "solutions.pdf" else "practice.pdf").outputStream() }
        }
    }
    @Test fun originalPageAnchorSurvivesRotation() {
        val lens=WritingLens()
        val camera=Camera(600,600,1.0,Pose(300.0,300.0))
        val size=PageSize(600,600)
        var anchor:Dot?=null
        for(turn in 0..3) {
            val frame=Frame(PageId("pdf",5),size,paper=PaperTransform(size,turn,cn.mojing.core.Insets()))
            lens.place(camera,listOf(frame),1f)
            val point=frame.local(camera.world(lens.source.centerX(),lens.source.centerY()))
            val expected=anchor ?: point
            assertEquals(expected.x,point.x,.001)
            assertEquals(expected.y,point.y,.001)
            anchor=point
        }
    }
    @Test fun singleDispatchAfterResize() {
        val lens=WritingLens()
        val points=mutableListOf<Dot>()
        for(c in listOf(Camera(1500,900,1.0,Pose(-90.0,30.0,1.0)),Camera(600,1200,1.0,Pose(-90.0,30.0,1.0)))) {
            lens.place(c,emptyList(),1f)
            for(action in listOf(MotionEvent.ACTION_DOWN,MotionEvent.ACTION_UP)) {
                val event=MotionEvent.obtain(1,2,action,lens.window.centerX()+30,lens.window.centerY(),0)
                assertTrue(lens.route(event,c,emptyList(),1f) { points.add(c.world(it.x,it.y)) })
                event.recycle()
            }
        }
        assertEquals(4,points.size)
        for(p in points) {
            assertEquals(-80.0,p.x,.01)
            assertEquals(points.first().y,p.y,.01)
        }
    }
}
