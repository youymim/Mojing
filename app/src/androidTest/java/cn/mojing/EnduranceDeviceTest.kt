package cn.mojing

import android.content.Intent
import android.content.ContextWrapper
import android.os.Bundle
import android.os.Debug
import android.os.SystemClock
import android.view.InputDevice
import android.view.MotionEvent
import androidx.room.withTransaction
import androidx.test.ext.junit.runners.AndroidJUnit4
import androidx.test.platform.app.InstrumentationRegistry
import cn.mojing.core.*
import cn.mojing.data.*
import cn.mojing.editor.*
import kotlinx.coroutines.*
import org.junit.Assert.*
import org.junit.Assume.assumeTrue
import org.junit.Test
import org.junit.runner.RunWith
import java.io.File
import kotlin.math.*

/** Explicit soak run on a dedicated installation. No changes to the normal library. */
@RunWith(AndroidJUnit4::class)
class EnduranceDeviceTest {
    @Test fun longWriteAndPan() {
        val args=InstrumentationRegistry.getArguments()
        assumeTrue(args.getString("mojingEndurance")=="isolated")
        val duration=(args.getString("mojingSampleSeconds")?.toLong() ?: 3600L)
        require(duration in 30..3600)
        val runner=InstrumentationRegistry.getInstrumentation()
        val app=runner.targetContext
        val name="endurance-"+uid()
        val temp=File(app.cacheDir,name).apply { check(mkdir()) }
        val db=Library.open(app,name)
        val scope=CoroutineScope(Dispatchers.Main.immediate+SupervisorJob())
        var host:MainActivity?=null
        try {
            val dao=db.catalog()
            val doc=Document(name="压力测试",kind=Kind.BOARD)
            val tip=Tip(Pen.BALL,-123,2f)
            runBlocking(Dispatchers.IO) {
                dao.create(doc)
                repeat(100) { batch->
                    db.withTransaction {
                        repeat(1000) { n->
                            val i=batch*1000+n
                            val x=(i%400-200)*39.0
                            val y=(i/400-125)*38.0
                            val s=Stroke("seed-"+i,tip,List(5) { Dot(x+it*11,y+(i+it*7)%19,.25f+it*.12f) })
                            dao.insertStroke(s.row(doc.id,0))
                        }
                    }
                }
            }
            val activity=runner.startActivitySync(Intent(app,MainActivity::class.java)
                .addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)) as MainActivity
            host=activity
            var written=0
            var elapsed=0L
            val waits=mutableListOf<Long>()
            runBlocking(Dispatchers.Main) {
                activity.window.addFlags(android.view.WindowManager.LayoutParams.FLAG_KEEP_SCREEN_ON)
                val s=Session(doc,null,dao,scope,0,0,null)
                s.journal=StrokeJournal(object:ContextWrapper(app) { override fun getFilesDir()=temp })
                val view=SheetView(activity,s)
                activity.setContentView(view)
                suspend fun ready()=withTimeout(90000L) {
                    while(view.width==0 || s.state.value.busy) {
                        check(s.state.value.error==null)
                        delay(10)
                    }
                }
                try {
                    ready()
                    val start=SystemClock.elapsedRealtime()
                    var report=start
                    while(SystemClock.elapsedRealtime()-start<duration*1000L) {
                        if(written%20==0) {
                            val before=SystemClock.elapsedRealtime()
                            view.panBoard(4600*sin(written*.01),2800*cos(written*.015))
                            view.zoom(if(written%40==0) 1.25 else .8)
                            ready()
                            waits.add(SystemClock.elapsedRealtime()-before)
                        }
                        val down=SystemClock.uptimeMillis()
                        val props=MotionEvent.PointerProperties().apply { id=0;toolType=MotionEvent.TOOL_TYPE_STYLUS }
                        for(i in 0..24) {
                            val action=when(i) { 0->0;24->1;else->2 }
                            val coord=MotionEvent.PointerCoords().apply {
                                x=view.width*(.25f+i/48f)
                                y=view.height*(.22f+written%50*.01f+.035f*sin(i*.5f))
                                pressure=.4f+i*.02f
                            }
                            val e=MotionEvent.obtain(down,SystemClock.uptimeMillis(),action,1,arrayOf(props),
                                arrayOf(coord),0,0,1f,1f,0,0,InputDevice.SOURCE_STYLUS,0)
                            try { check(view.onTouchEvent(e)) } finally { e.recycle() }
                            delay(8)
                        }
                        written++
                        if(SystemClock.elapsedRealtime()>=report) {
                            val pss=withContext(Dispatchers.IO) { Debug.getPss() }
                            runner.sendStatus(2,Bundle().apply {
                                putString("stream","elapsedMs="+(SystemClock.elapsedRealtime()-start)+
                                    " pssKiB="+pss+" written="+written+" pending="+s.state.value.pending+"\n")
                            })
                            report+=30000
                        }
                        if(s.state.value.pending>64) ready()
                        assertNull(s.state.value.error)
                    }
                    elapsed=SystemClock.elapsedRealtime()-start
                    s.flush()
                    ready()
                    assertEquals(0,s.state.value.pending)
                } finally { s.close() }
            }
            db.openHelper.readableDatabase.query("SELECT COUNT(*) FROM strokes WHERE visible=1").use {
                assertTrue(it.moveToFirst())
                assertEquals(100000+written,it.getInt(0))
            }
            waits.sort()
            runner.sendStatus(2,Bundle().apply {
                putString("stream","MOJING_TOTAL durationSeconds=$duration elapsedMs=$elapsed written=$written "+
                    "verifiedRows="+(100000+written)+" waits="+waits.size+
                    " medianWaitMs="+waits[waits.size/2]+" maxWaitMs="+waits.last()+"\n")
            })
        } finally {
            runner.runOnMainSync { host?.finish() }
            runBlocking { scope.coroutineContext.job.cancelAndJoin() }
            db.close()
            app.deleteDatabase(name)
            temp.deleteRecursively()
        }
    }
}
