package cn.mojing

import android.view.MotionEvent
import android.view.FrameMetrics

internal fun writingRate(rates:FloatArray,current:Float):Float {
    if(!current.isFinite() || current>144f) return 0f
    return rates.filter { it.isFinite() && it>0f && it<=144f && it>=current }.maxOrNull() ?: 0f
}

/** Main thread only. Keep aggregate timings in RAM, never coordinates or document IDs. */
internal class Performance {
    var enabled=false
    var requested=0f
    var observed=0f
    private class Samples {
        private val samples=LongArray(2048)
        var count=0L
        fun add(value:Long) {
            if(value<0) return
            samples[(count++%samples.size).toInt()]=value
        }
        fun summary():String {
            if(count==0L) return "—"
            val list=samples.copyOf(minOf(count,samples.size.toLong()).toInt()).sortedArray()
            return listOf(50,95,99).joinToString(" / ") { p->
                ((list[(p*list.size+99)/100-1]/100000L)/10.0).toString()
            }+" ms"
        }
    }
    private var frame=Samples()
    private var first=Samples()
    private var move=Samples()
    private var up=Samples()
    private var gpu=Samples()
    private var missed=0L
    private var lost=0L
    private var min=Float.POSITIVE_INFINITY
    private var max=0f
    private var points=0L
    private var cancel=0L
    private var keys=0
    private var third=false
    private var tail=false
    fun clear() {
        frame=Samples();first=Samples();move=Samples();up=Samples();gpu=Samples()
        min=Float.POSITIVE_INFINITY;max=0f;points=0;cancel=0;keys=0;tail=false;third=false
        lost=0;missed=0;requested=0f;observed=0f
    }
    fun metrics(data:FrameMetrics,missing:Int,rate:Float) {
        if(!enabled) return
        val duration=data.getMetric(FrameMetrics.TOTAL_DURATION)
        frame.add(duration)
        lost+=missing
        if(rate>0f && duration>1e9/rate) missed++
        if(android.os.Build.VERSION.SDK_INT>=31) gpu.add(data.getMetric(FrameMetrics.GPU_DURATION))
    }
    fun key(code:Int) {
        if(!enabled) return
        when(code) {
            android.view.KeyEvent.KEYCODE_STYLUS_BUTTON_PRIMARY -> keys=keys or MotionEvent.BUTTON_STYLUS_PRIMARY
            android.view.KeyEvent.KEYCODE_STYLUS_BUTTON_SECONDARY -> keys=keys or MotionEvent.BUTTON_STYLUS_SECONDARY
            android.view.KeyEvent.KEYCODE_STYLUS_BUTTON_TERTIARY -> third=true
            android.view.KeyEvent.KEYCODE_STYLUS_BUTTON_TAIL -> tail=true
        }
    }
    fun event(e:MotionEvent) {
        if(!enabled) return
        if(e.actionMasked==MotionEvent.ACTION_CANCEL ||
            (android.os.Build.VERSION.SDK_INT>=33 && e.flags and MotionEvent.FLAG_CANCELED!=0)) cancel++
        for(i in 0 until e.pointerCount) {
            val tool=e.getToolType(i)
            if(tool!=MotionEvent.TOOL_TYPE_STYLUS && tool!=MotionEvent.TOOL_TYPE_ERASER) continue
            if(tool==MotionEvent.TOOL_TYPE_ERASER) tail=true
            keys=keys or e.buttonState
            for(h in 0..e.historySize) {
                val p=if(h==e.historySize) e.getPressure(i) else e.getHistoricalPressure(i,h)
                if(p.isFinite() && p>0f) { min=minOf(min,p);max=maxOf(max,p) }
                points++
            }
        }
    }
    fun draw(action:Int,ms:Long) {
        if(!enabled) return
        val batch=when(action) {
            MotionEvent.ACTION_DOWN,MotionEvent.ACTION_POINTER_DOWN->first
            MotionEvent.ACTION_UP,MotionEvent.ACTION_POINTER_UP->up
            else->move
        }
        batch.add(ms*1000000L)
    }
    fun report()=listOf(
        "请求峰值 "+requested+" Hz · 最近显示模式 "+observed+" Hz",
        "触笔样本 "+points+" · 取消事件 "+cancel,
        "非零压力 "+(if(min.isFinite()) min.toString()+" – "+max else "—"),
        "检测到的按键 "+listOfNotNull(
            "主键".takeIf { keys and MotionEvent.BUTTON_STYLUS_PRIMARY!=0 },
            "副键".takeIf { keys and MotionEvent.BUTTON_STYLUS_SECONDARY!=0 },
            "第三侧键".takeIf { third },
            "笔尾".takeIf { tail }).joinToString().ifEmpty { "—" },
        "最近 2048 次 · P50 / P95 / P99",
        "窗口帧 "+frame.summary(),"GPU "+gpu.summary(),
        "超刷新周期 "+missed+" / "+frame.count+" · 未采集帧 "+lost,
        "落笔至绘制 "+first.summary(),"移动至绘制 "+move.summary(),"抬笔至绘制 "+up.summary()
    ).joinToString("\n")
}
