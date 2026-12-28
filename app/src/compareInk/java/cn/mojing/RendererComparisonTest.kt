package cn.mojing

import android.content.Intent
import android.graphics.*
import android.os.SystemClock
import android.view.*
import androidx.graphics.lowlatency.CanvasFrontBufferedRenderer
import androidx.ink.authoring.*
import androidx.ink.authoring.latency.LatencyDataCallback
import androidx.ink.brush.Brush
import androidx.ink.brush.StockBrushes
import androidx.ink.strokes.Stroke
import androidx.test.ext.junit.runners.AndroidJUnit4
import androidx.test.platform.app.InstrumentationRegistry
import cn.mojing.core.Dot
import cn.mojing.core.Pen
import cn.mojing.core.Tip
import cn.mojing.editor.Ribbon
import org.junit.Assert.assertTrue
import org.junit.Assume.assumeTrue
import org.junit.Test
import org.junit.runner.RunWith
import java.util.concurrent.CountDownLatch
import java.util.concurrent.TimeUnit
import kotlin.math.sin

/** Opt-in, synthetic tablet trace. Draw callback delays are not physical pixel latencies. */
@RunWith(AndroidJUnit4::class)
@OptIn(ExperimentalLatencyDataApi::class)
class RendererComparisonTest {
    private val runner=InstrumentationRegistry.getInstrumentation()
    private fun ui(block:()->Unit)=runner.runOnMainSync(block)
    private data class Sample(val i:Int,val sent:Long,val x:Float,val y:Float,val pressure:Float)
    private val last=120
    private fun paint(c:Canvas,s:Sample,p:Paint) {
        if(s.i==0) c.drawColor(Color.WHITE)
        c.drawCircle(s.x,s.y,1f+3*s.pressure,p)
    }

    @Test fun sameTrace() {
        assumeTrue(InstrumentationRegistry.getArguments().getString("mojingCompare")=="synthetic")
        val activity=runner.startActivitySync(Intent(runner.targetContext,MainActivity::class.java)
            .addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)) as MainActivity
        try {
            for(path in listOf("canvas","front","ink")) {
                val delays=linkedMapOf<Int,Long>()
                val sent=linkedMapOf<Long,Sample>()
                val drawTimes=linkedMapOf<Int,Long>()
                val finished=CountDownLatch(1)
                val ready=CountDownLatch(1)
                val pen=Paint(Paint.ANTI_ALIAS_FLAG).apply { color=Color.BLACK }
                fun record(i:Int,ns:Long) {
                    if(ns>=0) synchronized(delays) { delays.putIfAbsent(i,ns/1000) }
                }
                lateinit var target:View
                lateinit var submit:(Sample)->Unit
                var close:()->Unit={}
                var lift=0L
                var handoff=-1L
                ui {
                    when(path) {
                        "canvas"->{
                            val ribbon=Ribbon(Tip(Pen.BALL,Color.BLACK,4f),0.0,0.0,1.0)
                            var pending:Sample?=null
                            target=object:View(activity) {
                                override fun onDraw(canvas:Canvas) {
                                    canvas.drawColor(Color.WHITE)
                                    ribbon.draw(canvas,pen)
                                    pending?.let {
                                        record(it.i,System.nanoTime()-it.sent)
                                        if(it.i==last) { handoff=(System.nanoTime()-lift)/1000;finished.countDown() }
                                    }
                                    pending=null
                                }
                            }
                            submit={ s->
                                ribbon.append(Dot(s.x.toDouble(),s.y.toDouble(),s.pressure),2f+6*s.pressure)
                                pending=s;target.invalidate()
                            }
                        }
                        "front"->{
                            val surface=SurfaceView(activity)
                            target=surface
                            val renderer=CanvasFrontBufferedRenderer(surface,object:CanvasFrontBufferedRenderer.Callback<Sample> {
                                override fun onDrawFrontBufferedLayer(canvas:Canvas,width:Int,height:Int,param:Sample) {
                                    paint(canvas,param,pen)
                                    record(param.i,System.nanoTime()-param.sent)
                                }
                                override fun onDrawMultiBufferedLayer(canvas:Canvas,width:Int,height:Int,params:Collection<Sample>) {
                                    params.forEach { paint(canvas,it,pen) }
                                    if(params.any { it.i==last }) {handoff=(System.nanoTime()-lift)/1000;finished.countDown()}
                                }
                            })
                            submit={ s->renderer.renderFrontBufferedLayer(s);if(s.i==last) renderer.commit() }
                            close={renderer.release(true)}
                        }
                        else->{
                            val ink=InProgressStrokesView(activity)
                            target=ink
                            val brush=Brush.createWithColorIntArgb(StockBrushes.pressurePen(),Color.BLACK,4f,.1f)
                            ink.setLatencyDataCallback(LatencyDataCallback { data->
                                val received=System.nanoTime()
                                val start=data.osDetectsEvent
                                val sample=synchronized(sent) { sent[start/1000000] }
                                if(sample!=null) {
                                    // Some render helpers leave the draw timestamp at Long.MIN_VALUE.
                                    // Subtracting first would overflow into a huge positive latency.
                                    record(sample.i,received-sample.sent)
                                    val end=data.strokesViewFinishesDrawCalls
                                    if(end in start..received) synchronized(drawTimes) {
                                        drawTimes.putIfAbsent(sample.i,(end-start)/1000)
                                    }
                                }
                            })
                            ink.addFinishedStrokesListener(object:InProgressStrokesFinishedListener {
                                override fun onStrokesFinished(strokes:Map<InProgressStrokeId,Stroke>) {
                                    handoff=(System.nanoTime()-lift)/1000
                                    ink.removeFinishedStrokes(strokes.keys)
                                    finished.countDown()
                                }
                            })
                            lateinit var id:InProgressStrokeId
                            var down=0L
                            submit={ s->
                                val now=SystemClock.uptimeMillis()
                                if(s.i==0) down=now
                                synchronized(sent) { sent[now]=s }
                                val a=when(s.i) { 0->MotionEvent.ACTION_DOWN;last->MotionEvent.ACTION_UP;else->MotionEvent.ACTION_MOVE }
                                val props=MotionEvent.PointerProperties().apply { this.id=0;toolType=MotionEvent.TOOL_TYPE_STYLUS }
                                val coords=MotionEvent.PointerCoords().apply { x=s.x;y=s.y;pressure=s.pressure }
                                val event=MotionEvent.obtain(down,now,a,1,arrayOf(props),arrayOf(coords),0,0,1f,1f,
                                    0,0,InputDevice.SOURCE_STYLUS,0)
                                try {
                                    when(s.i) {
                                        0->id=ink.startStroke(event,0,brush)
                                        last->ink.finishStroke(event,0,id)
                                        else->ink.addToStroke(event,0,id)
                                    }
                                } finally {event.recycle()}
                            }
                        }
                    }
                    activity.setContentView(target)
                    target.post { target.postOnAnimation { ready.countDown() } }
                }
                try {
                    assertTrue("$path layout",ready.await(30,TimeUnit.SECONDS))
                    SystemClock.sleep(350)
                    for(i in 0..last) {
                        ui {
                            val t=System.nanoTime()
                            if(i==last) lift=t
                            submit(Sample(i,t,50+i*3.5f,165+60*sin(i*.12f),.5f+.35f*sin(i*.21f)))
                        }
                        SystemClock.sleep(8)
                    }
                    assertTrue("$path handoff",finished.await(30,TimeUnit.SECONDS))
                    SystemClock.sleep(250)
                    val data=synchronized(delays) { delays.toMap() }
                    val moves=data.filterKeys { it in 1 until last }.values.sorted()
                    fun p(n:Int)=moves.getOrNull((moves.size-1)*n/100) ?: -1
                    val drawCount=if(path=="ink") synchronized(drawTimes) { drawTimes.size } else data.size
                    val event=if(path=="ink") "latencyCallback" else "drawCallback"
                    android.util.Log.i("MojingCompare","$path event=$event drawCount=$drawCount sent=${last+1} callbacks=${data.size} first_us=${data[0] ?: -1} p50_us=${p(50)} p95_us=${p(95)} p99_us=${p(99)} handoff_us=$handoff")
                    assertTrue("$path did not report moves",moves.isNotEmpty())
                    assertTrue("$path invalid callback delay",data.values.all { it in 0..30000000L })
                } finally { ui(close) }
            }
        } finally {ui { activity.finish() }}
    }
}
