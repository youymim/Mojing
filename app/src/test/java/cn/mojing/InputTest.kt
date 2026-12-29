package cn.mojing

import android.content.Context
import android.graphics.Bitmap
import android.graphics.Canvas
import android.view.MotionEvent
import androidx.test.core.app.ApplicationProvider
import cn.mojing.data.*
import cn.mojing.editor.*
import kotlinx.coroutines.*
import org.junit.*
import org.junit.Assert.*
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config
import org.robolectric.annotation.GraphicsMode

@RunWith(RobolectricTestRunner::class)
@Config(sdk=[34])
@GraphicsMode(GraphicsMode.Mode.NATIVE)
class InputTest {
    @Test fun cancelledInputAndPenPriority() {
        val ctx=ApplicationProvider.getApplicationContext<Context>()
        val name=uid()
        val db=Library.open(ctx,name)
        val board=Document(name="笔记",kind=Kind.BOARD)
        runBlocking { db.catalog().create(board) }
        val scope=CoroutineScope(SupervisorJob()+Dispatchers.Main)
        val s=Session(board,null,db.catalog(),scope,0,0,null)
        val sheet=SheetView(ctx,s)
        val container=android.widget.FrameLayout(ctx)
        container.addView(sheet)
        fun exact(size:Int) = android.view.View.MeasureSpec.makeMeasureSpec(size,android.view.View.MeasureSpec.EXACTLY)
        container.measure(exact(600),exact(400))
        container.layout(0,0,600,400)
        val loop=org.robolectric.Shadows.shadowOf(android.os.Looper.getMainLooper())
        fun drain() {
            repeat(500) {
                loop.idle()
                assertNull(s.state.value.error)
                if (!s.state.value.busy) {
                    val saved=runBlocking { db.catalog().visibleBatch(board.id,0,0L) }
                    assertEquals(s.space.size,saved.size)
                    return
                }
                Thread.sleep(10)
            }
            fail(s.state.value.toString())
        }
        drain()
        fun send(action:Int,x:Float,stylus:Boolean) {
            val prop=MotionEvent.PointerProperties().apply {
                id=0
                toolType=if (stylus) MotionEvent.TOOL_TYPE_STYLUS else MotionEvent.TOOL_TYPE_FINGER
            }
            val coord=MotionEvent.PointerCoords().apply {this.x=x;y=200f;pressure=.6f}
            val e=MotionEvent.obtain(1000,1100,action,1,arrayOf(prop),arrayOf(coord),0,0,1f,1f,0,0,0,0)
            sheet.onTouchEvent(e)
            e.recycle()
        }
        send(MotionEvent.ACTION_DOWN,100f,false)
        send(MotionEvent.ACTION_UP,100f,false)
        assertEquals(0,s.space.size)
        send(MotionEvent.ACTION_DOWN,100f,true)
        send(MotionEvent.ACTION_CANCEL,110f,true)
        assertEquals(0,s.space.size)
        send(MotionEvent.ACTION_DOWN,200f,true)
        send(MotionEvent.ACTION_MOVE,300f,true)
        send(MotionEvent.ACTION_UP,400f,true)
        drain()
        assertEquals(1,s.space.size)
        val output=Bitmap.createBitmap(600,400,Bitmap.Config.ARGB_8888)
        sheet.draw(Canvas(output))
        assertNotEquals(output.getPixel(250,200),output.getPixel(250,221))
        sheet.showInk=false
        sheet.draw(Canvas(output))
        assertEquals(output.getPixel(250,200),output.getPixel(250,221))
        send(MotionEvent.ACTION_DOWN,300f,true)
        send(MotionEvent.ACTION_UP,300f,true)
        drain()
        assertEquals(1,s.space.size)
        sheet.showInk=true
        sheet.draw(Canvas(output))
        assertNotEquals(output.getPixel(250,200),output.getPixel(250,221))
        sheet.brush=Brush(erase=true)
        send(MotionEvent.ACTION_DOWN,300f,true)
        send(MotionEvent.ACTION_UP,300f,true)
        drain()
        assertEquals(0,s.space.size)
        s.history(true)
        drain()
        assertEquals(1,s.space.size)
        s.history(false)
        drain()
        assertEquals(0,s.space.size)
        output.recycle()
        s.close()
        scope.cancel()
        db.close()
        ctx.deleteDatabase(name)
    }
}
