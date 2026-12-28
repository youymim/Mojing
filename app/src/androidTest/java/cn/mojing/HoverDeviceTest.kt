package cn.mojing

import android.content.Intent
import android.os.SystemClock
import android.view.*
import androidx.test.ext.junit.runners.AndroidJUnit4
import androidx.test.platform.app.InstrumentationRegistry
import cn.mojing.data.*
import cn.mojing.editor.Session
import cn.mojing.editor.SheetView
import kotlinx.coroutines.*
import org.junit.Assert.*
import org.junit.Assume.assumeTrue
import org.junit.Test
import org.junit.runner.RunWith

@RunWith(AndroidJUnit4::class)
class HoverDeviceTest {
    @Test fun dwellAndCancel() {
        val runner=InstrumentationRegistry.getInstrumentation()
        val app=runner.targetContext
        assumeTrue(InstrumentationRegistry.getArguments().getString("mojingHover")=="synthetic")
        assumeTrue(app.packageName!="cn.mojing" &&
            app.applicationInfo.flags and android.content.pm.ApplicationInfo.FLAG_TEST_ONLY!=0)
        val dbName="hover-"+uid()
        val db=Library.open(app,dbName)
        val scope=CoroutineScope(Dispatchers.Main.immediate+SupervisorJob())
        var activity:MainActivity?=null
        try {
            val doc=Document(name="悬停测试",kind=Kind.BOARD)
            runBlocking(Dispatchers.IO) { db.catalog().create(doc) }
            val host=runner.startActivitySync(Intent(app,MainActivity::class.java)
                .addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)) as MainActivity
            activity=host
            runBlocking(Dispatchers.Main) {
                val s=Session(doc,null,db.catalog(),scope,0,0,null)
                try {
                    var opened=0
                    var selected=0
                    val view=SheetView(host,s)
                    host.window.addFlags(WindowManager.LayoutParams.FLAG_KEEP_SCREEN_ON)
                    host.setContentView(view)
                    view.onPalette={_,_->opened++}
                    view.onActive={selected++}
                    withTimeout(15000) {
                        while(view.width==0 || !view.hasWindowFocus() || s.state.value.busy) delay(50)
                    }
                    fun motion(action:Int,x:Float=.4f,tool:Int=MotionEvent.TOOL_TYPE_STYLUS) {
                        val now=SystemClock.uptimeMillis()
                        val p=MotionEvent.PointerProperties().apply { id=0;toolType=tool }
                        val c=MotionEvent.PointerCoords().apply { this.x=view.width*x;y=view.height*.4f }
                        val source=if(tool==MotionEvent.TOOL_TYPE_MOUSE) InputDevice.SOURCE_MOUSE else InputDevice.SOURCE_STYLUS
                        val event=MotionEvent.obtain(now,now,action,1,arrayOf(p),arrayOf(c),0,0,1f,1f,0,0,source,0)
                        try {
                            if(action==MotionEvent.ACTION_DOWN || action==MotionEvent.ACTION_CANCEL)
                                view.dispatchTouchEvent(event)
                            else view.dispatchGenericMotionEvent(event)
                        } finally { event.recycle() }
                    }
                    val enter=MotionEvent.ACTION_HOVER_ENTER
                    val move=MotionEvent.ACTION_HOVER_MOVE
                    val exit=MotionEvent.ACTION_HOVER_EXIT
                    motion(enter);delay(950);motion(exit)
                    assertEquals("off by default",0,opened)
                    view.options=Options(tools=ToolKit(hoverMenu=true))
                    motion(enter);delay(480);motion(move,.75f);delay(450)
                    assertEquals("movement restarts dwell",0,opened)
                    delay(500)
                    assertEquals("stationary stylus",1,opened)
                    assertEquals(1,selected)
                    motion(move,.75f);delay(920);motion(exit,.75f)
                    assertEquals("no repeat",1,opened)
                    motion(enter);delay(400);motion(exit);delay(550)
                    motion(enter);delay(400);motion(MotionEvent.ACTION_DOWN);motion(MotionEvent.ACTION_CANCEL);delay(550)
                    motion(enter);delay(400);view.options=Options();delay(550)
                    view.options=Options(tools=ToolKit(hoverMenu=true))
                    motion(enter,tool=MotionEvent.TOOL_TYPE_MOUSE);delay(950)
                    assertEquals("exit, contact, settings and mouse",1,opened)
                    assertEquals(0,s.space.size)
                } finally { s.close() }
            }
        } finally {
            runner.runOnMainSync { activity?.finish() }
            runBlocking { scope.coroutineContext.job.cancelAndJoin() }
            db.close()
            app.deleteDatabase(dbName)
        }
    }
}
