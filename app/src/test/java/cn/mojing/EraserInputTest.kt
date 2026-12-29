package cn.mojing

import android.content.Context
import android.graphics.Bitmap
import android.graphics.Canvas
import android.os.Looper
import android.view.MotionEvent
import android.view.MotionEvent.*
import android.view.View
import androidx.test.core.app.ApplicationProvider
import cn.mojing.core.*
import cn.mojing.data.*
import cn.mojing.editor.*
import kotlinx.coroutines.*
import org.junit.*
import org.junit.Assert.*
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.Shadows.shadowOf
import org.robolectric.annotation.*
import java.io.ByteArrayOutputStream
import java.io.File
import com.tom_roush.pdfbox.pdmodel.PDDocument

/** Real touch stream, framework paths/pixels, an isolated database and the normal save queue. */
@RunWith(RobolectricTestRunner::class)
@Config(sdk=[34])
@GraphicsMode(GraphicsMode.Mode.NATIVE)
@SQLiteMode(SQLiteMode.Mode.NATIVE)
class EraserInputTest {
    private val ctx=ApplicationProvider.getApplicationContext<Context>()
    private val name=uid()
    private val db=Library.open(ctx,name)
    private val dao=db.catalog()
    private val scope=CoroutineScope(SupervisorJob()+Dispatchers.Main)
    private val sessions=mutableListOf<Session>()
    private val errors=mutableListOf<String>()
    private var t=1000L
    private var down=0L
    private fun drain(also:()->Boolean={true}) {
        repeat(600) {
            shadowOf(Looper.getMainLooper()).idle()
            sessions.forEach { assertNull(it.state.value.error) }
            if(sessions.none { it.state.value.busy } && also()) return
            Thread.sleep(8)
        }
        fail("保存超时 ${sessions.map { it.state.value }} $errors")
    }
    @After fun dispose() {
        sessions.forEach { it.close() }
        scope.cancel()
        db.close()
        ctx.deleteDatabase(name)
    }
    private fun doc(kind:Kind)=Document(name=uid(),kind=kind,paper=Paper.PLAIN).also { runBlocking { dao.create(it) } }
    private inner class Pad(val d:Document,val file:File?=null,plan:PagePlan=PagePlan(d.pages),
                            reading:Reading=Reading.HORIZONTAL,w:Int=600,h:Int=400) {
        val session=Session(d,file,dao,scope,w,h,null,reading,plan)
        val view=SheetView(ctx,session)
        init {
            sessions.add(session)
            for(i in 0 until d.pages) session.index[i]=PageSize(w,h)
            fun exact(n:Int)=View.MeasureSpec.makeMeasureSpec(n,View.MeasureSpec.EXACTLY)
            view.measure(exact(600),exact(400))
            view.layout(0,0,600,400)
            view.options=Options(finger=true)
            view.onError={ errors.add(it) }
            drain()
        }
        var receiver:View=view
        var offset=0f
        fun event(action:Int,x:Float,y:Float,tool:Int=TOOL_TYPE_STYLUS,buttons:Int=0,history:Pair<Float,Float>?=null) {
            t+=10
            if(action==ACTION_DOWN) down=t
            val props=arrayOf(PointerProperties().apply { id=5;toolType=tool })
            fun coords(u:Float,v:Float)=arrayOf(PointerCoords().apply { this.x=u+offset;this.y=v;pressure=.8f })
            val first=history ?: (x to y)
            val e=MotionEvent.obtain(down,t,action,1,props,coords(first.first,first.second),0,buttons,1f,1f,0,0,0,0)
            if(history!=null) e.addBatch(++t,coords(x,y),0)
            try { assertTrue(receiver.dispatchTouchEvent(e)) } finally { e.recycle() }
        }
        fun line(y:Float=200f,tool:Int=TOOL_TYPE_STYLUS) {
            event(ACTION_DOWN,180f,y,tool)
            event(ACTION_MOVE,300f,y,tool)
            event(ACTION_UP,420f,y,tool)
        }
        fun cross(y:Float=200f,tool:Int=TOOL_TYPE_STYLUS,buttons:Int=0) {
            event(ACTION_DOWN,300f,y-42,tool,buttons)
            event(ACTION_UP,300f,y+42,tool,buttons)
        }
        fun pixel(x:Int=300,y:Int=200):Int {
            val image=Bitmap.createBitmap(600,400,Bitmap.Config.ARGB_8888)
            view.draw(Canvas(image))
            return image.getPixel(x,y).also { image.recycle() }
        }
    }

    @Test fun rapidContactsAreNotLostAndUndoSeparately() {
        val pad=Pad(doc(Kind.NOTE))
        with(pad) {
            val blank=pixel(300,120)
            line(120f);line(280f);drain()
            assertNotEquals(blank,pixel(300,120))
            view.brush=Brush(erase=true)
            cross(120f);cross(280f) // second DOWN before first Dispatchers.Default result
            drain()
            assertEquals(0,session.space.size)
            assertEquals(blank,pixel(300,120))
            session.history(true);drain()
            assertEquals(1,session.space.size)
            assertNotEquals(blank,pixel(300,280))
            assertEquals(blank,pixel(300,120))
            session.history(false);drain()
            assertEquals(0,session.space.size)
            session.close()
            val again=Pad(d)
            assertEquals(0,again.session.space.size)
            assertEquals(blank,again.pixel(300,280))
        }
    }

    @Test fun draftsDoNotTurnAnEraserIntoAnotherPen() {
        with(Pad(doc(Kind.BOARD))) {
            val watch=scope.launch { view.study.observe() }
            line();drain()
            view.study.select(StudyMode.SKETCH)
            line()
            drain { view.study.drafts.size==1 }
            view.brush=Brush(erase=true)
            cross()
            drain { view.study.drafts.size!=1 }
            assertEquals(0,view.study.drafts.size)
            assertEquals(1,session.space.size)
            session.history(true)
            drain { view.study.drafts.size==1 }
            session.history(false)
            drain { view.study.drafts.isEmpty() }
            watch.cancel()
        }
    }

    @Test fun barrelAndTailOverrideHandAndLassoForOneContact() {
        with(Pad(doc(Kind.BOARD))) {
            line();drain()
            view.brush=Brush(hand=true)
            cross(tool=TOOL_TYPE_ERASER);drain()
            assertEquals(0,session.space.size)
            assertTrue(view.brush.hand)
            session.history(true);drain()
            view.brush=Brush(lasso=true)
            cross(buttons=BUTTON_STYLUS_PRIMARY);drain()
            assertEquals(0,session.space.size)
            assertTrue(view.brush.lasso)
        }
    }
    @Test fun previewIsReversibleAndHistoricalSamplesCanHitThinInk() {
        with(Pad(doc(Kind.BOARD))) {
            val blank=pixel(360,200)
            view.brush=Brush(pen=Pen.BALL,width=1f)
            line();drain()
            assertNotEquals(blank,pixel(360,200))
            view.brush=Brush(erase=true)
            event(ACTION_DOWN,300f,110f)
            event(ACTION_MOVE,300f,250f)
            // Outside the translucent eraser trail, before UP.
            assertEquals(blank,pixel(360,200))
            event(ACTION_CANCEL,300f,260f)
            assertNotEquals(blank,pixel(360,200))
            assertEquals(1,session.space.size)
            event(ACTION_DOWN,250f,120f)
            event(ACTION_MOVE,350f,120f,history=300f to 230f)
            event(ACTION_UP,380f,120f)
            drain()
            assertEquals(0,session.space.size)
            assertEquals(blank,pixel(360,200))
        }
    }

    @Test fun transformedInkFingerMarkerFilterAndDiagnosis() {
        with(Pad(doc(Kind.BOARD))) {
            assertFalse(EraserTrace.enabled)
            line();drain()
            val original=InkGroup(session.space.query(Box(-500.0,-500.0,500.0,500.0)))
            val dx=76.0/ctx.resources.displayMetrics.density
            session.replaceGroup(original,original.transform(dx,0.0,.7,90.0,::uid))
            drain()
            view.brush=Brush(pen=Pen.MARKER)
            line();drain()
            view.brush=Brush(erase=true,rubber=Eraser(markersOnly=true))
            cross();drain()
            assertEquals(1,session.space.size)
            assertTrue(EraserTrace.report().isEmpty())
            EraserTrace.enabled=true
            try {
                view.brush=Brush(erase=true)
                view.showInk=false
                cross();drain()
                assertTrue(errors.last().contains("隐藏"))
                view.showInk=true
                session.layers.value=listOf(Layer(d.id,locked=true))
                cross();drain()
                assertTrue(errors.last().contains("锁定"))
                assertEquals(1,session.space.size)
                session.layers.value=listOf(Layer(d.id))
                t+=400
                event(ACTION_DOWN,320f,200f,TOOL_TYPE_FINGER)
                event(ACTION_UP,420f,200f,TOOL_TYPE_FINGER)
                drain()
                assertEquals(0,session.space.size)
                val report=EraserTrace.report()
                assertTrue(report.contains("命中 1"))
                assertTrue(report.contains("半径="))
                assertFalse(report.contains(d.id) || report.contains(d.name))
            } finally { EraserTrace.enabled=false }
            assertTrue(EraserTrace.report().isEmpty())
        }
    }

    @Test fun rectangleAndFreehandOnlyCutTheirInteriorAndRejectHiddenInk() {
        with(Pad(doc(Kind.BOARD))) {
            val blank=pixel()
            line();drain()
            for(mode in listOf(EraseMode.RECT,EraseMode.FREE)) {
                view.brush=Brush(erase=true,rubber=Eraser(mode))
                event(ACTION_DOWN,275f,180f)
                if(mode==EraseMode.FREE) event(ACTION_MOVE,325f,180f)
                event(ACTION_MOVE,325f,220f)
                if(mode==EraseMode.FREE) event(ACTION_MOVE,275f,220f)
                event(ACTION_UP,if(mode==EraseMode.RECT) 325f else 275f,220f)
                drain()
                assertEquals(blank,pixel())
                assertNotEquals(blank,pixel(240,200))
                session.history(true);drain()
                assertNotEquals(blank,pixel())
            }
        }
        val stroke=Stroke(uid(),Tip(Pen.BALL,0xff202020.toInt(),2f),listOf(Dot(8.0,5.0)))
        val page=Box(10.0,0.0,20.0,20.0)
        val tool=VectorEraser(Eraser(),listOf(Dot(11.0,5.0)),5.0,page)
        assertTrue(runBlocking { tool.apply(0,listOf(stroke)).isEmpty() })
    }

    @Test fun draftPartialCutSurvivesReopeningAndCanBePromoted() {
        val d=doc(Kind.NOTE)
        with(Pad(d)) {
            val watch=scope.launch { view.study.observe() }
            val blank=pixel()
            view.study.select(StudyMode.SKETCH)
            line()
            // Do not wait for the overlay observer before issuing another gesture.
            view.brush=Brush(erase=true,rubber=Eraser(EraseMode.LOCAL))
            cross()
            drain { view.study.rows.singleOrNull()?.second?.contours?.size==2 }
            assertEquals(blank,pixel())
            assertNotEquals(blank,pixel(240,200))
            view.study.drafts.single().validate()
            watch.cancel()
            session.close()
        }
        with(Pad(d)) {
            val watch=scope.launch { view.study.observe() }
            drain { view.study.rows.singleOrNull()?.second?.contours?.size==2 }
            view.study.promote()
            drain { session.space.size==1 && view.study.drafts.isEmpty() }
            assertEquals(2,session.space.query(Box(-400.0,-400.0,400.0,400.0)).single().contours.size)
            watch.cancel()
        }
    }

    @Test fun repeatedCutsPreserveBothGapsAfterUndoReopenAndExport() {
        with(Pad(doc(Kind.BOARD))) {
            view.brush=Brush(pen=Pen.BALL,width=7f)
            line();drain()
            view.brush=Brush(erase=true,rubber=Eraser(EraseMode.LOCAL,9f))
            for(x in listOf(260f,340f)) {
                event(ACTION_DOWN,x,160f)
                event(ACTION_UP,x,240f)
            }
            drain()
            val area=Box(-175.0,-45.0,175.0,45.0)
            fun count()=session.space.query(area).single().contours.size
            assertEquals(3,count())
            session.history(true);drain()
            assertEquals(2,count())
            session.history(false);drain()
            assertEquals(3,count())
            session.close()
            val reopened=Pad(d)
            assertEquals(3,reopened.session.space.query(area).single().contours.size)
            assertEquals(reopened.pixel(260,140),reopened.pixel(260,200))
            assertEquals(reopened.pixel(340,140),reopened.pixel(340,200))
            assertNotEquals(reopened.pixel(300,140),reopened.pixel())
            val png=ByteArrayOutputStream()
            runBlocking { BoardExport(ctx,db).writeVerified(d.id,area,BoardFormat.PNG,{}) { png } }
            val image=android.graphics.BitmapFactory.decodeByteArray(png.toByteArray(),0,png.size())
            val center=image.width/2
            val offset=(40.0/ctx.resources.displayMetrics.density*BoardSize.forArea(area).scale).toInt()
            val paper=image.getPixel(center,10)
            assertNotEquals(paper,image.getPixel(center,image.height/2))
            for(side in listOf(-1,1)) assertEquals(paper,image.getPixel(center+side*offset,image.height/2))
            image.recycle()
        }
    }

    @Test fun cropRotationZoomAndEachPenRespectTheSelectedTool() {
        val file=File("src/androidTest/assets/rotations.pdf")
        for(turn in 0..3) {
            val d=Document(name=uid(),kind=Kind.PDF,pages=4)
            val plan=PagePlan(4).change(0) { it.copy(turn=turn,edges=Insets(9,12,20,35)) }
            runBlocking { dao.create(d);dao.savePages(plan.rows(d.id)) }
            with(Pad(d,file,plan,w=540,h=720)) {
                view.zoom(1.0+.25*turn);drain()
                val background=pixel()
                view.brush=Brush(pen=Pen.entries[turn],width=6f)
                line();drain()
                assertEquals(1,session.space.size)
                assertNotEquals(background,pixel())
                view.brush=Brush(lasso=true)
                view.study.select(StudyMode.MATH)
                view.brush=view.brush.copy(erase=true)
                assertFalse(view.brush.lasso)
                assertEquals(StudyMode.OFF,view.study.mode)
                cross();drain()
                assertEquals(0,session.space.size)
                assertEquals(background,pixel())
                assertTrue(runBlocking { dao.markedPages(d.id).isEmpty() })
            }
        }
    }

    @Test fun bothPanesReceiveLocalInputAndOnlyTheTouchedSideChanges() {
        val d=Document(name=uid(),kind=Kind.PDF,pages=4)
        runBlocking { dao.create(d) }
        val pdf=Pad(d,File("src/androidTest/assets/rotations.pdf"),w=540,h=720)
        val board=Pad(doc(Kind.BOARD))
        runBlocking { db.relations().connect(Pairing(pdf.d.id,board.d.id)) }
        val parent=android.widget.FrameLayout(ctx)
        var focus:Pad?=null
        for((i,pane) in listOf(pdf,board).withIndex()) {
            pane.view.onActive={ focus=pane }
            pane.receiver=parent
            pane.offset=i*620f
            parent.addView(pane.view,android.widget.FrameLayout.LayoutParams(600,400).apply { leftMargin=i*620 })
        }
        fun exact(n:Int)=View.MeasureSpec.makeMeasureSpec(n,View.MeasureSpec.EXACTLY)
        parent.measure(exact(1220),exact(400))
        parent.layout(0,0,1220,400)
        pdf.line();board.line();drain()
        assertEquals(1,board.session.space.size)
        assertEquals(1,pdf.session.space.size)
        for(pane in listOf(pdf,board)) pane.view.brush=Brush(erase=true)
        board.cross();drain()
        assertSame(board,focus)
        assertEquals(0,board.session.space.size)
        assertEquals(1,pdf.session.space.size)
        pdf.cross();drain()
        assertSame(pdf,focus)
        assertEquals(0,pdf.session.space.size)
    }

    @Test fun notebookContinuousAndFacingPagesUndoInOneStepAndExportNoErasedInk() {
        val d=runBlocking { Notebooks(ctx,db).create(uid(),null,SheetSize.A5,false,Paper.PLAIN,2) }
        val source=Originals(ctx,dao).file(d.id)
        val bytes=source.readBytes()
        val plan=runBlocking { dao.plan(d) }
        fun marked()=runBlocking { dao.markedPages(d.id).sorted() }
        with(Pad(d,source,plan,Reading.DOWN,420,595)) {
            view.zoom(.5);drain()
            fun through() {
                event(ACTION_DOWN,300f,245f)
                event(ACTION_UP,300f,350f)
                drain()
            }
            through()
            assertEquals(listOf(0,1),marked())
            view.brush=Brush(erase=true)
            through()
            assertTrue(marked().isEmpty())
            session.history(true);drain()
            assertEquals(listOf(0,1),marked())
            session.history(false);drain()
            assertTrue(marked().isEmpty())
            session.close()
        }
        val pairs=plan.copy(spread=Spread.PAIRS)
        runBlocking { dao.savePages(pairs.rows(d.id)) }
        with(Pad(d,source,pairs,w=420,h=595)) {
            line();drain()
            assertEquals(listOf(0,1),marked())
            view.brush=Brush(erase=true)
            line();drain()
            assertTrue(marked().isEmpty())
            val output=File(ctx.cacheDir,uid()+".pdf")
            fun exportedCounts():List<Int> {
                runBlocking { PdfExport(ctx,dao,true).compose(source,output,d,marked(),{}) { 420 to 595 } }
                return PDDocument.load(output).use { pdf->pdf.pages.map { it.annotations.size } }
            }
            assertEquals(listOf(0,0),exportedCounts())
            session.history(true);drain()
            assertEquals(listOf(1,1),exportedCounts())
            session.history(false);drain()
            assertEquals(listOf(0,0),exportedCounts())
            assertArrayEquals(bytes,source.readBytes())
        }
    }
}
