package cn.mojing

import android.content.Context
import android.view.MotionEvent
import android.view.View
import android.widget.FrameLayout
import androidx.test.core.app.ApplicationProvider
import cn.mojing.core.*
import cn.mojing.data.*
import cn.mojing.editor.*
import java.io.File
import kotlinx.coroutines.*
import org.junit.Assert.*
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config

@RunWith(RobolectricTestRunner::class)
@Config(sdk=[34])
class LinkInputTest {
    @Test fun selectDropMoveAndLocate() {
        val ctx=ApplicationProvider.getApplicationContext<Context>()
        val name=uid()
        val db=Library.open(ctx,name)
        val scope=CoroutineScope(SupervisorJob()+Dispatchers.Main)
        val pdf=Document(name="几何",kind=Kind.PDF,pages=1001,page=1000)
        val board=Document(name="复习",kind=Kind.BOARD)
        runBlocking {
            db.catalog().create(pdf)
            db.catalog().create(board)
        }
        // Exercise transforms, routing and persistence. The Android renderer is tested on device.
        val p=Session(pdf,File(ctx.cacheDir,"source.pdf"),db.catalog(),scope,600,800,null)
        val b=Session(board,null,db.catalog(),scope,0,0,Pose(-140.0,220.0,1.8))
        fun sheet(session:Session):SheetView {
            val view=SheetView(ctx,session)
            val host=FrameLayout(ctx)
            host.addView(view)
            fun exact(size:Int)=View.MeasureSpec.makeMeasureSpec(size,View.MeasureSpec.EXACTLY)
            host.measure(exact(600),exact(400))
            host.layout(0,0,600,400)
            return view
        }
        val reader=sheet(p);val canvas=sheet(b)
        fun SheetView.gesture(ax:Float,ay:Float,bx:Float,by:Float) {
            listOf(MotionEvent.ACTION_DOWN,MotionEvent.ACTION_MOVE,MotionEvent.ACTION_UP).forEachIndexed { i,action ->
                val e=MotionEvent.obtain(100,100+i*15L,action,if(i==0) ax else bx,if(i==0) ay else by,0)
                e.setSource(android.view.InputDevice.SOURCE_TOUCHSCREEN)
                onTouchEvent(e)
                e.recycle()
            }
        }
        try {
            var target:Excerpt?=null
            reader.selecting=true
            reader.onDrop={box,x,y->
                target=canvas.place(pdf,box,x?.minus(600),y)
                target!=null
            }
            reader.gesture(204f,104f,348f,248f)
            reader.gesture(250f,160f,900f,200f)
            val clip=requireNotNull(target)
            assertEquals(1000,clip.page)
            assertEquals("几何",clip.title)
            assertEquals(100.0,clip.crop.l,.01)
            assertEquals(200.0,clip.crop.t,.01)
            assertEquals(400.0,clip.crop.r,.01)
            assertEquals(500.0,clip.crop.b,.01)
            assertEquals(-140.0,clip.x+clip.width/2,.01)
            assertEquals(220.0,clip.y+clip.height/2,.01)
            assertNull(canvas.place(pdf,clip.crop,-20f,20f))
            canvas.clips=listOf(clip)
            var visited:String?=null
            var moved:Excerpt?=null
            canvas.onVisit={ visited=it.id }
            canvas.onMove={ moved=it }
            canvas.gesture(300f,200f,300f,200f)
            assertEquals(clip.id,visited)
            canvas.gesture(300f,200f,354f,254f)
            assertEquals(clip.x+54.0/(1.8*ctx.resources.displayMetrics.density),requireNotNull(moved).x,.01)
            reader.selecting=false
            reader.exporting=true
            canvas.exporting=true
            var selected:Box?=null
            canvas.onArea={ selected=it }
            canvas.gesture(400f,300f,200f,100f)
            val extent=100.0/(1.8*ctx.resources.displayMetrics.density)
            assertEquals(-140-extent,requireNotNull(selected).l,.0001)
            assertEquals(220+extent,requireNotNull(selected).b,.0001)
            val previous=selected
            reader.gesture(200f,50f,400f,300f)
            assertNull(reader.exportArea)
            canvas.layout(0,0,400,600)
            assertEquals(previous,canvas.exportArea)
            canvas.exporting=false
            reader.exporting=false
            reader.locate(clip.crop)
            assertEquals(250.0,requireNotNull(p.pose).x,.01)
            assertEquals(350.0,requireNotNull(p.pose).y,.01)
            assertEquals(-140.0,requireNotNull(b.pose).x,.01)
            val pdfPose=p.pose
            val item=Bookmark(board.id,"极远处",Pose(-9.8e9,8.1e9,3.25))
            assertFalse(reader.visitBookmark(item.copy(doc=pdf.id)))
            assertFalse(canvas.visitBookmark(item.copy(doc=uid())))
            assertTrue(canvas.visitBookmark(item))
            assertEquals(item.pose,b.pose)
            canvas.layout(0,0,800,400)
            assertEquals(item.pose,b.pose)
            assertEquals(pdfPose,p.pose)
            assertEquals(1000,p.page)
            // Persist both viewports before closing. This exercises the normal
            // owner checks on the camera rows as well as the independent poses.
            p.flush()
            b.flush()
            val loop=org.robolectric.Shadows.shadowOf(android.os.Looper.getMainLooper())
            for(i in 0 until 500) {
                loop.idle()
                assertNull(p.state.value.error)
                assertNull(b.state.value.error)
                if(!p.state.value.busy && !b.state.value.busy) break
                Thread.sleep(10)
            }
            assertFalse(p.state.value.busy || b.state.value.busy)
            runBlocking {
                assertEquals(pdfPose,db.catalog().camera(pdf.id,1000)?.pose)
                assertEquals(item.pose,db.catalog().camera(board.id,0)?.pose)
            }
        } finally {
            p.close()
            b.close()
            scope.cancel()
            db.close()
            ctx.deleteDatabase(name)
        }
    }
}
