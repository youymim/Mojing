package cn.mojing

import android.content.Intent
import android.os.*
import android.util.Log
import android.util.LruCache
import android.view.*
import android.widget.FrameLayout
import androidx.test.ext.junit.runners.AndroidJUnit4
import androidx.test.platform.app.InstrumentationRegistry
import cn.mojing.core.*
import cn.mojing.data.*
import cn.mojing.editor.*
import kotlinx.coroutines.*
import kotlinx.coroutines.flow.first
import org.junit.Assert.*
import org.junit.Test
import org.junit.runner.RunWith
import java.io.File
import kotlin.math.roundToInt

/** Repeatable SheetView workload, with its own Room database and source. No performance
 * threshold: the host may run a software renderer. The page sequence is a hard assertion. */
@RunWith(AndroidJUnit4::class)
class ScrollDeviceTest {
    // Keep one instrumentation APK compatible with the unmodified baseline.
    // Only look up app fields on the UI thread; LruCache.size() is thread-safe.
    private fun tileCache(view:SheetView):LruCache<*,*> {
        val tiles=SheetView::class.java.getDeclaredField("pdf").apply { isAccessible=true }.get(view)
        return PdfTiles::class.java.getDeclaredField("images").apply {
            isAccessible=true
        }.get(tiles) as LruCache<*,*>
    }

    @Test fun reverseAcrossSeam() {
        val runner=InstrumentationRegistry.getInstrumentation()
        val ctx=runner.targetContext
        val name="scroll-"+uid()
        val file=File(ctx.cacheDir,"$name.pdf")
        val db=Library.open(ctx,name)
        val scope=CoroutineScope(SupervisorJob()+Dispatchers.Main.immediate)
        var host:MainActivity?=null
        try {
            runner.context.assets.open("reading.pdf").use { src ->
                file.outputStream().use { src.copyTo(it) }
            }
            val sizes=file.openPdf().use { pdf ->
                (0..6).map { n -> pdf.openPage(n).use { PageSize(it.width,it.height) } }
            }
            val activity=runner.startActivitySync(Intent(ctx,MainActivity::class.java)
                .addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)) as MainActivity
            host=activity
            runBlocking {
                // Keep the normal one-pass regression. The optional profile alternates
                // direction order to balance cold-start work without reinstalling.
                val profile=InstrumentationRegistry.getArguments().getString("mojingProfile")=="1"
                val directions=listOf(Reading.DOWN,Reading.RIGHT)
                val sequence=if(profile) (0..3).flatMap {
                    if(it%2==0) directions else directions.reversed()
                } else directions
                for((index,mode) in sequence.withIndex()) {
                    val doc=Document(name=name,kind=Kind.PDF,pages=1001)
                    db.catalog().create(doc)
                    val session=Session(doc,file,db.catalog(),scope,sizes[0].width,sizes[0].height,null,mode)
                    val times=ArrayList<Long>()
                    val draws=ArrayList<Long>()
                    val commands=ArrayList<Long>()
                    var reportsLost=0
                    var summary=""
                    var reads=0
                    val handler=Handler(Looper.getMainLooper())
                    val metrics=Window.OnFrameMetricsAvailableListener { _,m,lost ->
                        times.add(m.getMetric(FrameMetrics.TOTAL_DURATION))
                        if(profile) {
                            draws.add(m.getMetric(FrameMetrics.DRAW_DURATION))
                            commands.add(m.getMetric(FrameMetrics.COMMAND_ISSUE_DURATION))
                            reportsLost+=lost
                        }
                    }
                    val view=withContext(Dispatchers.Main) {
                        sizes.forEachIndexed { i,size -> session.index[i]=size }
                        val sheet=SheetView(activity,session)
                        activity.setContentView(FrameLayout(activity).apply {
                            addView(sheet,FrameLayout.LayoutParams(1080,540))
                        })
                        sheet
                    }
                    suspend fun idle() {
                        withTimeout(60000) { session.state.first { !it.busy || it.error!=null } }
                        assertNull(session.state.value.error)
                    }
                    try {
                        runner.waitForIdleSync()
                        idle()
                        // Room becoming idle does not imply a raster is ready. On
                        // Android 10 a second PdfRenderer can still own the native
                        // lock. Report that delay outside the steady scroll sample.
                        val cache=withContext(Dispatchers.Main) { tileCache(view) }
                        val startWait=SystemClock.elapsedRealtime()
                        withTimeout(60000) { while(cache.size()==0) delay(20) }
                        val waitMs=SystemClock.elapsedRealtime()-startWait
                        Log.i("MojingReady","mode=$mode firstBlockWaitMs=$waitMs bytes=${cache.size()}")
                        delay((1500L-waitMs).coerceAtLeast(0L))
                        withContext(Dispatchers.Main) {
                            val refresh=requireNotNull(session.onChange)
                            session.onChange={ region -> reads++;refresh(region) }
                            activity.window.addOnFrameMetricsAvailableListener(metrics,handler)
                        }
                        var peakBytes=cache.size()
                        assertTrue("no PDF tile before scroll in $mode",peakBytes>0)
                        var peak=Debug.getPss()
                        val pages=mutableListOf<Int>()
                        repeat(5) { pass ->
                            val start=SystemClock.uptimeMillis()
                            for(i in 0..13) {
                                val u=(if(pass%2==0) i else 12-i).coerceIn(0,12)/12f
                                val point=MotionEvent.PointerCoords().apply {
                                    x=if(mode.vertical) 530f else 800f-497f*u
                                    y=if(mode.vertical) 480f-434f*u else 270f
                                    pressure=if(i==13) 0f else .7f
                                }
                                val prop=MotionEvent.PointerProperties().apply {
                                    id=0;toolType=MotionEvent.TOOL_TYPE_FINGER
                                }
                                val action=when(i) { 0->MotionEvent.ACTION_DOWN;13->MotionEvent.ACTION_UP;else->MotionEvent.ACTION_MOVE }
                                withContext(Dispatchers.Main) {
                                    val e=MotionEvent.obtain(start,SystemClock.uptimeMillis(),action,1,arrayOf(prop),
                                        arrayOf(point),0,0,1f,1f,0,0,InputDevice.SOURCE_TOUCHSCREEN,0)
                                    try { view.dispatchTouchEvent(e) } finally { e.recycle() }
                                }
                                delay(25)
                            }
                            idle()
                            pages.add(session.currentPage.value+1)
                            peak=maxOf(peak,Debug.getPss())
                            peakBytes=maxOf(peakBytes,cache.size())
                            delay(100)
                        }
                        runner.waitForIdleSync()
                        withContext(Dispatchers.Main) {
                            val sorted=times.sorted()
                            assertTrue("no window frames",sorted.isNotEmpty())
                            val p95=sorted[((sorted.size-1)*.95).roundToInt()]/1000000.0
                            val report="mode=$mode pages=$pages inkReloads=$reads frames=${times.size} "+
                                "over16ms=${times.count { it>16666667 }} p95Ms=$p95 sampledPssKiB=$peak"
                            Log.i("MojingScroll",report)
                            if(profile) {
                                fun p95ms(samples:List<Long>)=samples.sorted()[((samples.size-1)*.95).roundToInt()]/1e6
                                summary="pass=${index/2+1} $report drawMs=${p95ms(draws)} "+
                                    "commandsMs=${p95ms(commands)} reportsLost=$reportsLost"
                            }
                        }
                        // Keep the slower breakdown out of the frame measurement.
                        val info=Debug.MemoryInfo().also { Debug.getMemoryInfo(it) }
                        val endBytes=cache.size()
                        peakBytes=maxOf(peakBytes,endBytes)
                        fun kib(key:String)=info.getMemoryStat("summary.$key")?.toIntOrNull() ?: -1
                        Log.i("MojingMemory","mode=$mode peakCacheBytes=$peakBytes endCacheBytes=$endBytes "+
                            "budgetBytes=${cache.maxSize()} javaKiB=${kib("java-heap")} nativeKiB=${kib("native-heap")} "+
                            "graphicsKiB=${kib("graphics")} codeKiB=${kib("code")} endPssKiB=${info.totalPss}")
                        if(profile) runner.sendStatus(2,Bundle().apply {
                            putString("stream","MOJING_PROFILE $summary peakCacheBytes=$peakBytes "+
                                "endCacheBytes=$endBytes budgetBytes=${cache.maxSize()}\n")
                        })
                        assertTrue(peakBytes>0)
                        assertTrue(cache.size()<=cache.maxSize())
                        assertEquals(listOf(2,1,2,1,2),pages)
                        if(!profile) {
                            val tiles=withContext(Dispatchers.Main) {
                                SheetView::class.java.getDeclaredField("pdf").apply {
                                    isAccessible=true
                                }.get(view) as PdfTiles
                            }
                            withTimeout(5000) { while(tiles.inMotion) delay(25) }
                        }
                    } finally {
                        withContext(Dispatchers.Main) {
                            activity.window.removeOnFrameMetricsAvailableListener(metrics)
                            activity.setContentView(FrameLayout(activity))
                            session.close()
                        }
                    }
                }
            }
        } finally {
            runner.runOnMainSync { host?.finish() }
            scope.cancel()
            db.close()
            ctx.deleteDatabase(name)
            file.delete()
        }
    }
}
