package cn.mojing

import android.content.Context
import android.os.Looper
import android.view.MotionEvent
import android.view.KeyEvent
import android.view.MotionEvent.*
import android.view.View
import androidx.test.core.app.ApplicationProvider
import androidx.room.withTransaction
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

@RunWith(RobolectricTestRunner::class)
@Config(sdk=[34])
@GraphicsMode(GraphicsMode.Mode.NATIVE)
@SQLiteMode(SQLiteMode.Mode.NATIVE)
class GestureTest {
    private val ctx=ApplicationProvider.getApplicationContext<Context>()
    private val db=Library.open(ctx,uid())
    private val scope=CoroutineScope(SupervisorJob()+Dispatchers.Main)
    private val doc=Document(name="合成样本",kind=Kind.BOARD)
    private val s=Session(doc,null,db.catalog(),scope,0,0,null)
    private val view=SheetView(ctx,s)
    private var time=1000L
    private var down=0L
    private fun drain() {
        repeat(800) {
            shadowOf(Looper.getMainLooper()).idle()
            if(!s.state.value.busy) return
            Thread.sleep(8)
        }
        fail(s.state.value.toString())
    }
    @Before fun setup() {
        runBlocking { db.catalog().create(doc) }
        fun exact(n:Int)=View.MeasureSpec.makeMeasureSpec(n,View.MeasureSpec.EXACTLY)
        view.measure(exact(600),exact(400))
        view.layout(0,0,600,400)
        view.options=Options(finger=true)
        view.onError={ fail(it) }
        drain()
    }
    @After fun done() { s.close();scope.cancel();db.close() }

    private fun send(action:Int,n:Int=1,x:Float=300f,tool:Int=TOOL_TYPE_FINGER,buttons:Int=0,flags:Int=0,y0:Float=200f) {
        time+=12
        if(action==ACTION_DOWN) down=time
        val props=Array(n) { i->PointerProperties().apply { id=i*3+1;toolType=if(i==0) tool else TOOL_TYPE_FINGER } }
        val coords=Array(n) { i->PointerCoords().apply { this.x=if(i==0) x else 340f+i*32;y=y0;pressure=.7f } }
        val encoded=if(action==ACTION_POINTER_UP || action==ACTION_POINTER_DOWN) action or ((n-1) shl ACTION_POINTER_INDEX_SHIFT) else action
        val e=MotionEvent.obtain(down,time,encoded,n,props,coords,0,buttons,1f,1f,0,0,0,flags)
        view.onTouchEvent(e)
        e.recycle()
    }
    private fun chord(n:Int,move:Boolean=false,delay:Boolean=false,cancel:Boolean=false) {
        time+=400
        send(ACTION_DOWN)
        for(i in 2..n) send(ACTION_POINTER_DOWN,i)
        if(move) send(ACTION_MOVE,n,200f)
        if(delay) time+=300
        if(cancel) send(ACTION_CANCEL,n) else {
            for(i in n downTo 2) send(ACTION_POINTER_UP,i)
            send(ACTION_UP)
        }
        drain()
    }
    private fun all()=s.space.query(Box(-2000.0,-2000.0,2000.0,2000.0))
    @Test fun lensWritesOnlyOnceAndErasesThroughHistory() {
        view.toggleLens()
        fun write() {
            send(ACTION_DOWN,x=280f,y0=308f,tool=TOOL_TYPE_STYLUS)
            send(ACTION_MOVE,x=310f,y0=308f,tool=TOOL_TYPE_STYLUS)
            send(ACTION_UP,x=340f,y0=308f,tool=TOOL_TYPE_STYLUS)
            drain()
        }
        write()
        val single=all().single()
        val scale=ctx.resources.displayMetrics.density
        assertEquals(-84.0/scale,single.points.first().y,1.0)
        view.brush=Brush(erase=true)
        write()
        assertTrue(all().isEmpty())
        s.history(true);drain()
        assertEquals(single,all().single())
        s.history(false);drain()
        assertTrue(all().isEmpty())
    }
    @Test fun draftAndQuestionFollowTouchWithoutWritingToFormalLayer() {
        val study=view.study
        val watching=scope.launch { study.observe() }
        fun waitFor(done:()->Boolean) {
            repeat(600) {
                shadowOf(Looper.getMainLooper()).idle()
                if(done()) return
                assertNull(s.state.value.error)
                Thread.sleep(8)
            }
            fail("等待学习记录超时")
        }
        try {
            fun draw() {
                send(ACTION_DOWN,x=100f,y0=130f,tool=TOOL_TYPE_STYLUS)
                send(ACTION_MOVE,x=200f,y0=210f,tool=TOOL_TYPE_STYLUS)
                send(ACTION_UP,x=380f,y0=300f,tool=TOOL_TYPE_STYLUS)
                drain()
            }
            study.select(StudyMode.SKETCH);draw()
            waitFor { study.drafts.size==1 }
            assertTrue(all().isEmpty())
            study.select(StudyMode.RECT);draw()
            waitFor { study.masks.size==1 }
            assertEquals(StudyMode.RECALL,study.mode)
            study.change(study.drafts,emptyList())
            waitFor { study.drafts.isEmpty() }
            drain()
            s.history(true)
            waitFor { study.drafts.size==1 }
            drain()
            s.history(false)
            waitFor { study.drafts.isEmpty() }
            drain()
            s.history(true)
            waitFor { study.drafts.size==1 }
            study.select(StudyMode.COLLECT);draw()
            waitFor { study.editing!=null }
            assertTrue(requireNotNull(study.editing).payload.isNotEmpty())
            assertTrue(all().isEmpty())
        } finally { watching.cancel() }
    }

    @Test fun measuredStylusDoesNotConsumeFingerOrCancelledStroke() {
        val perf=Performance()
        view.performance=perf
        send(ACTION_DOWN,tool=TOOL_TYPE_STYLUS)
        send(ACTION_CANCEL,tool=TOOL_TYPE_STYLUS)
        assertTrue(perf.report().contains("触笔样本 0"))
        perf.enabled=true
        send(ACTION_DOWN,tool=TOOL_TYPE_STYLUS)
        send(ACTION_MOVE,n=2,x=333f,tool=TOOL_TYPE_STYLUS)
        send(ACTION_UP,x=355f,tool=TOOL_TYPE_STYLUS,flags=FLAG_CANCELED)
        assertTrue(all().isEmpty())
        send(ACTION_DOWN,tool=TOOL_TYPE_ERASER,buttons=BUTTON_STYLUS_PRIMARY)
        send(ACTION_CANCEL,tool=TOOL_TYPE_ERASER)
        assertTrue(perf.report(),perf.report().contains("触笔样本 5"))
        assertTrue(perf.report().contains("主键") && perf.report().contains("笔尾"))
        repeat(2050) { perf.draw(ACTION_DOWN,if(it<2) 999 else 6) }
        assertTrue(perf.report().contains("6.0 / 6.0 / 6.0"))
        perf.clear()
        assertFalse(perf.report().contains("笔尾"))
    }
    @Test fun holdPreviewUndoRawRedoAndDisable() {
        view.options=view.options.copy(recognize=true)
        fun drag(cancel:Boolean=false) {
            send(ACTION_DOWN,x=120f)
            for(i in 1..12) send(ACTION_MOVE,x=120+i*12f)
            shadowOf(Looper.getMainLooper()).idleFor(600,java.util.concurrent.TimeUnit.MILLISECONDS)
            send(ACTION_MOVE,x=310f)
            send(if(cancel) ACTION_CANCEL else ACTION_UP,x=310f)
            drain()
        }
        drag(true)
        assertTrue(all().isEmpty())
        drag()
        val line=all().single()
        assertEquals(ShapeKind.LINE,line.figure?.kind)
        s.history(true);drain()
        val original=all().single()
        assertNull(original.figure)
        assertTrue(original.tip.dynamic && original.points.size>5)
        assertTrue(original.bounds.r<line.bounds.r)
        s.history(false);drain()
        assertEquals(line,all().single())
        view.options=view.options.copy(recognize=false)
        drag()
        assertNull(all().last().figure)
    }
    @Test fun pageLocalDrawingAndEndpointSnap() {
        val pdf=Document(name="图形页",kind=Kind.PDF,pages=2)
        val paper=Session(pdf,java.io.File("src/androidTest/assets/rotations.pdf"),db.catalog(),scope,500,300,null)
        runBlocking { db.catalog().create(pdf) }
        val shapes=ShapeTool(paper,1f)
        val cam=Camera(1200,600,2.0,Pose(300.0,150.0))
        val frames=listOf(Frame(PageId(pdf.id,1),PageSize(500,300),100.0,0.0))
        fun drag(x:Double,y:Double,snap:Boolean):Figure {
            val brush=Brush(shape=ShapeKind.ARROW,snap=snap)
            assertTrue(shapes.begin(cam,frames,Dot(x,y),brush))
            shapes.update(cam,Dot(x+100,y+4),brush)
            shapes.finish(cam,brush)
            shapes.clear()
            return paper.ink(1)!!.query(Box(0.0,0.0,500.0,300.0)).last().figure!!
        }
        val first=drag(240.0,100.0,true)
        assertEquals(20.0,first.start.x,.001)
        assertEquals(0.0,first.angle,.001)
        val second=drag(344.0,104.0,true)
        assertEquals(first.end.x,second.start.x,.001)
        assertEquals(first.end.y,second.start.y,.001)
        val third=drag(448.0,104.0,false)
        assertEquals(124.0,third.start.x,.001)
        assertTrue(third.angle>0)
        assertFalse(shapes.recognize(cam,frames,listOf(Dot(50.0,0.0),Dot(300.0,0.0)),Brush().tip(true),Dot(600.0,0.0)))
        repeat(400) {
            shadowOf(Looper.getMainLooper()).idle()
            if(paper.state.value.busy) Thread.sleep(8)
        }
        assertFalse(paper.state.value.busy)
        runBlocking {
            val rows=db.catalog().annotations(pdf.id)
            assertEquals(3,rows.size)
            assertTrue(rows.all { it.page==1 && it.label=="图形" })
        }
        paper.close()
    }
    @Test fun controlsColorUndoAndRuler() {
        fun drag(x:Float,y:Float,u:Float,v:Float) {
            send(ACTION_DOWN,x=x,y0=y);send(ACTION_MOVE,x=u,y0=v);send(ACTION_UP,x=u,y0=v);drain()
        }
        view.brush=Brush(shape=ShapeKind.RECT)
        drag(120f,100f,240f,200f)
        val box=all().single().figure!!
        drag(240f,200f,278f,240f)
        val wider=all().single().figure!!
        assertEquals(box.id,wider.id)
        assertTrue(wider.rx>box.rx && wider.ry>box.ry)
        drag(199f,66f,300f,170f)
        assertEquals(Math.PI/2,all().single().figure!!.angle,.01)
        view.brush=view.brush.copy(width=7f,argb=0xff556677.toInt())
        view.applyShapeStyle();drain()
        assertEquals(7f,all().single().tip.width,0f)
        assertEquals(view.brush.argb,all().single().tip.argb)
        s.history(true);drain()
        assertEquals(2.4f,all().single().tip.width,0f)
        view.brush=Brush(ruler=true)
        drag(300f,221f,300f,310f)
        assertEquals(1,all().size)
        drag(160f,290f,440f,350f)
        val line=all().last().figure!!
        assertEquals(0.0,line.angle,.001)
        drag(463f,310f,290f,369f)
        drag(300f,170f,310f,355f)
        assertEquals(Math.PI/2,all().last().figure!!.angle,.001)
    }
    @Test fun chordsAndNavigationDoNotLeakFingerInk() {
        send(ACTION_DOWN);send(ACTION_UP);drain()
        assertEquals(1,s.space.size)
        chord(2);assertEquals(0,s.space.size)
        chord(3);assertEquals(1,s.space.size)
        chord(4);chord(2,delay=true);chord(2,cancel=true)
        assertEquals(1,s.space.size)
        view.options=view.options.copy(gestures=false)
        chord(2);assertEquals(1,s.space.size)
        view.options=view.options.copy(gestures=true)
        chord(2,move=true)
        assertTrue(s.pose!!.zoom>1.1)
        assertEquals(1,s.space.size)
        assertNull(runBlocking { db.catalog().redoTop(doc.id,0) })
    }
    @Test fun denseBoardWindowDropsDistantRowsAndReloadsOnReturn() {
        val area=Box(-300.0,-200.0,300.0,200.0)
        assertEquals(Box(-570.0,-470.0,570.0,470.0),area.boardWindow(false))
        assertEquals(Box(-510.0,-340.0,510.0,340.0),area.boardWindow(true))
        assertEquals(Box(-340.0,-510.0,340.0,510.0),Box(-200.0,-300.0,200.0,300.0).boardWindow(true))
        assertEquals(Box(-120.0,-350.0,220.0,1350.0),Box(0.0,0.0,100.0,1000.0).boardWindow(true))
        val dao=db.catalog()
        runBlocking {
            db.withTransaction {
                val tip=Tip(Pen.BALL,-123,2f)
                for(i in 0 until 520) {
                    val p=Dot((i%40)*10.0-200.0,(i/40)*10.0-75.0)
                    dao.insertStroke(Stroke("seed-$i",tip,listOf(p)).row(doc.id,0))
                }
                for((id,y) in listOf("up" to -409.0,"down" to 409.0,"edge" to 341.0)) {
                    dao.insertStroke(Stroke(id,tip,listOf(Dot(0.0,y))).row(doc.id,0))
                }
            }
        }
        s.request(area,true);drain()
        assertEquals(523,s.space.size)
        s.request(area,true);drain()
        assertEquals(521,s.space.size)
        assertNotNull(s.space["edge"])
        assertNull(s.space["up"])
        assertNull(s.space["down"])
        val above=Box(-300.0,-480.0,300.0,-80.0)
        val below=Box(-300.0,80.0,300.0,480.0)
        s.request(above);s.request(below);drain()
        assertNotNull(s.space["down"])
        assertNull(s.space["up"])
        s.request(above);drain()
        assertNotNull(s.space["up"])
        s.request(area);drain()
        for(i in 0 until 520) assertNotNull(s.space["seed-$i"])
        assertEquals(523,runBlocking { dao.objectKeys(doc.id,0,"base",-500.0,-500.0,500.0,500.0,0).size })
    }
    @Test fun standalonePressAndButtonStateAreOneShortcut() {
        var opens=0
        view.onPalette={_,_->opens++}
        view.options=view.options.copy(tools=ToolKit(primary=PenAction.MENU))
        val code=KeyEvent.KEYCODE_STYLUS_BUTTON_PRIMARY
        fun press()=view.penKey(KeyEvent(KeyEvent.ACTION_DOWN,code))
        assertTrue(press())
        assertTrue(press())
        for(a in listOf(ACTION_DOWN,ACTION_UP)) send(a,tool=TOOL_TYPE_STYLUS,buttons=BUTTON_STYLUS_PRIMARY)
        assertEquals(1,opens)
        assertEquals(0,s.space.size)
        assertTrue(view.penKey(KeyEvent(KeyEvent.ACTION_UP,code)))
        for(a in listOf(ACTION_DOWN,ACTION_UP)) send(a,tool=TOOL_TYPE_STYLUS,buttons=BUTTON_STYLUS_PRIMARY)
        assertEquals(2,opens)
        assertFalse(view.penKey(KeyEvent(KeyEvent.ACTION_DOWN,KeyEvent.KEYCODE_A)))
        view.showInk=false
        assertFalse(press())
        view.showInk=true
        view.exporting=true
        assertFalse(press())
        view.exporting=false
        assertTrue(view.penKey(KeyEvent(KeyEvent.ACTION_DOWN,KeyEvent.KEYCODE_STYLUS_BUTTON_TERTIARY)))
        assertEquals(3,opens)
    }
    @Test fun temporaryEraseOnlyAtContactAndClearsOnLostFocus() {
        val code=KeyEvent.KEYCODE_STYLUS_BUTTON_TAIL
        fun key(action:Int)=view.penKey(KeyEvent(action,code))
        fun line() {
            send(ACTION_DOWN,x=270f,tool=TOOL_TYPE_STYLUS)
            send(ACTION_UP,x=340f,tool=TOOL_TYPE_STYLUS)
            drain()
        }
        line()
        assertEquals(1,s.space.size)
        assertTrue(key(KeyEvent.ACTION_DOWN))
        send(ACTION_DOWN,tool=TOOL_TYPE_STYLUS)
        assertTrue(key(KeyEvent.ACTION_UP))
        send(ACTION_UP,tool=TOOL_TYPE_STYLUS)
        drain()
        assertEquals(0,s.space.size)
        assertFalse(view.brush.erase)
        assertTrue(key(KeyEvent.ACTION_DOWN))
        view.onWindowFocusChanged(false)
        line()
        assertEquals(1,s.space.size)
        send(ACTION_DOWN,x=240f,tool=TOOL_TYPE_STYLUS)
        assertFalse(key(KeyEvent.ACTION_DOWN))
        send(ACTION_UP,x=360f,tool=TOOL_TYPE_STYLUS)
        drain()
        assertEquals(2,s.space.size)
    }
    @Test fun penPalmSideKeyAndTail() {
        send(ACTION_DOWN,tool=TOOL_TYPE_STYLUS)
        send(ACTION_POINTER_DOWN,2,tool=TOOL_TYPE_STYLUS)
        send(ACTION_MOVE,2,360f,TOOL_TYPE_STYLUS)
        send(ACTION_POINTER_UP,2,360f,TOOL_TYPE_STYLUS,flags=FLAG_CANCELED)
        send(ACTION_UP,x=400f,tool=TOOL_TYPE_STYLUS)
        send(ACTION_DOWN);send(ACTION_UP);drain()
        assertEquals(1,s.space.size)
        val source=s.space.query(Box(-1.0,-1.0,110.0,1.0)).single()
        view.brush=Brush(rubber=Eraser(EraseMode.LOCAL,6f))
        for(action in listOf(ACTION_DOWN,ACTION_UP)) send(action,x=350f,tool=TOOL_TYPE_STYLUS,buttons=BUTTON_STYLUS_PRIMARY)
        drain()
        val after=s.space.query(source.bounds).single()
        assertEquals(2,after.contours.size)
        assertEquals(source.points,after.points)
        s.history(true);drain();assertEquals(source,s.space.query(source.bounds).single())
        s.history(false);drain();assertEquals(after,s.space.query(source.bounds).single())
        view.brush=Brush()
        send(ACTION_DOWN,x=325f,tool=TOOL_TYPE_ERASER)
        send(ACTION_UP,x=325f,tool=TOOL_TYPE_ERASER,flags=FLAG_CANCELED)
        drain()
        assertEquals(1,s.space.size)
        for(action in listOf(ACTION_DOWN,ACTION_UP)) send(action,x=325f,tool=TOOL_TYPE_ERASER)
        drain()
        assertEquals(0,s.space.size)
    }
    @Test fun historyAndUptimeSurviveLift() {
        send(ACTION_DOWN,x=210f,tool=TOOL_TYPE_STYLUS)
        val prop=PointerProperties().apply { id=1;toolType=TOOL_TYPE_STYLUS }
        fun coord(u:Float,p:Float)=PointerCoords().apply { x=u;y=200f;pressure=p }
        val e=MotionEvent.obtain(down,down+4,ACTION_MOVE,1,arrayOf(prop),arrayOf(coord(220f,.22f)),0,0,1f,1f,0,0,0,0)
        e.addBatch(down+8,arrayOf(coord(230f,.83f)),0)
        view.onTouchEvent(e)
        e.recycle()
        send(ACTION_UP,x=240f,tool=TOOL_TYPE_STYLUS)
        drain()
        val stroke=s.space.query(Box(-200.0,-10.0,20.0,10.0)).single()
        assertEquals(listOf(0,4,8,12),stroke.points.map { it.ms })
        assertEquals(listOf(.7f,.22f,.83f,.7f),stroke.points.map { it.pressure })
        assertTrue(stroke.tip.dynamic)
    }
    @Test fun lockedAndHiddenIgnoreEraser() {
        send(ACTION_DOWN);send(ACTION_UP);drain()
        view.brush=Brush(erase=true)
        val notices=mutableListOf<String>()
        view.onError={ notices.add(it) }
        for(layer in listOf(Layer(doc.id,locked=true),Layer(doc.id,shown=false))) {
            s.layers.value=listOf(layer)
            for(action in listOf(ACTION_DOWN,ACTION_UP)) send(action,tool=TOOL_TYPE_ERASER)
            drain()
            assertEquals(1,s.space.size)
            assertEquals(if(layer.locked) "当前图层已锁定" else "当前图层已隐藏",notices.single())
            notices.clear()
        }
    }
}
