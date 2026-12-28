package cn.mojing

import android.content.Intent
import android.graphics.Color
import android.os.Bundle
import android.view.*
import android.widget.*
import androidx.test.ext.junit.runners.AndroidJUnit4
import androidx.test.platform.app.InstrumentationRegistry
import org.junit.Assume.assumeTrue
import org.junit.Test
import org.junit.runner.RunWith
import java.util.concurrent.CountDownLatch
import java.util.concurrent.TimeUnit

/** Manual isolated-window measurement. No handwriting, text or coordinates are logged. */
@RunWith(AndroidJUnit4::class)
class PenProbeDeviceTest {
    private val steps=listOf("悬停，再由轻到重画两条线","悬停时轻捏笔身","悬停时双击笔身",
        "沿笔身向笔尖滑动","沿笔身向笔尾滑动","按住可用的侧键再画线，没有就跳过")
    private class Reading {
        var contacts=0
        var samples=0
        var hover=false
        var buttons=0
        var tail=false
        var low=Float.POSITIVE_INFINITY
        var high=0f
        val keys=linkedSetOf<String>()
        fun summary()="落笔 $contacts · 悬停 "+(if(hover) "有" else "无")+
            " · 压力 "+(if(samples>0) "$low – $high ($samples)" else "—")+
            "\n按钮 $buttons · 笔尾 "+(if(tail) "有" else "无")+" · 按键 "+keys.joinToString().ifEmpty { "—" }
    }

    @Test fun manual() {
        assumeTrue(InstrumentationRegistry.getArguments().getString("mojingPen")=="manual")
        val runner=InstrumentationRegistry.getInstrumentation()
        val app=runner.targetContext
        assumeTrue(app.packageName!="cn.mojing" &&
            app.applicationInfo.flags and android.content.pm.ApplicationInfo.FLAG_TEST_ONLY!=0)
        val host=runner.startActivitySync(Intent(app,MainActivity::class.java)
            .addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)) as MainActivity
        val done=CountDownLatch(1)
        val rows=steps.map { Reading() }
        var index=0
        val original=requireNotNull(host.window.callback)
        try {
            runner.runOnMainSync {
                host.window.addFlags(WindowManager.LayoutParams.FLAG_KEEP_SCREEN_ON)
                fun label(size:Float)=TextView(host).apply { textSize=size;setTextColor(Color.rgb(30,55,58)) }
                val title=label(23f)
                val status=label(17f)
                val next=Button(host)
                val pad=label(18f).apply {
                    gravity=Gravity.CENTER
                    setBackgroundColor(Color.rgb(219,237,234))
                    text="在此区域试笔 · 笔尖距屏幕约 5 毫米\n不显示或保存轨迹。没反应也可以继续。"
                    setOnTouchListener { _,_->true }
                    setOnHoverListener { _,_->true }
                }
                fun show() {
                    title.text="墨境测试 · "+(index+1)+" / "+steps.size+"   "+steps[index]
                    next.text=if(index==steps.lastIndex) "完成检测" else "下一步"
                    status.text=rows[index].summary()
                }
                next.setOnClickListener {
                    if(index<steps.lastIndex) { index++;show() }
                    else { next.isEnabled=false;done.countDown() }
                }
                val content=LinearLayout(host).apply {
                    orientation=LinearLayout.VERTICAL
                    setBackgroundColor(Color.WHITE)
                    val gap=(resources.displayMetrics.density*40).toInt()
                    setPadding(gap,gap,gap,gap)
                    addView(title)
                    addView(status)
                    addView(pad,LinearLayout.LayoutParams(-1,0,1f))
                    addView(next)
                }
                host.setContentView(content)
                show()
                var refreshAt=0L
                fun observe(e:MotionEvent) {
                    val i=e.actionIndex
                    if(i>=e.pointerCount) return
                    val tool=e.getToolType(i)
                    if(tool!=MotionEvent.TOOL_TYPE_STYLUS && tool!=MotionEvent.TOOL_TYPE_ERASER) return
                    val r=rows[index]
                    if(tool==MotionEvent.TOOL_TYPE_ERASER) r.tail=true
                    r.buttons=r.buttons or e.buttonState or e.actionButton
                    when(e.actionMasked) {
                        MotionEvent.ACTION_HOVER_ENTER,MotionEvent.ACTION_HOVER_MOVE -> r.hover=true
                        MotionEvent.ACTION_DOWN,MotionEvent.ACTION_POINTER_DOWN -> r.contacts++
                    }
                    for(h in 0..e.historySize) {
                        val p=if(h==e.historySize) e.getPressure(i) else e.getHistoricalPressure(i,h)
                        if(p.isFinite() && p>0) {
                            r.low=minOf(r.low,p);r.high=maxOf(r.high,p);r.samples++
                        }
                    }
                    if(e.eventTime>=refreshAt || e.actionMasked==MotionEvent.ACTION_UP) {
                        refreshAt=e.eventTime+120
                        status.text=r.summary()
                    }
                }
                host.window.callback=object:Window.Callback by original {
                    override fun dispatchTouchEvent(e:MotionEvent):Boolean {
                        observe(e)
                        return original.dispatchTouchEvent(e)
                    }
                    override fun dispatchGenericMotionEvent(e:MotionEvent):Boolean {
                        observe(e)
                        return original.dispatchGenericMotionEvent(e)
                    }
                    override fun dispatchKeyEvent(e:KeyEvent):Boolean {
                        val code=e.keyCode
                        if(code in KeyEvent.KEYCODE_STYLUS_BUTTON_PRIMARY..KeyEvent.KEYCODE_STYLUS_BUTTON_TAIL ||
                            (e.isFromSource(InputDevice.SOURCE_STYLUS) && code==KeyEvent.KEYCODE_UNKNOWN) ||
                            code>KeyEvent.getMaxKeyCode()) {
                            val r=rows[index]
                            if(r.keys.size<12) r.keys.add("$code/"+e.scanCode+"/"+e.action)
                            status.text=r.summary()
                            return true
                        }
                        return original.dispatchKeyEvent(e)
                    }
                }
            }
            val finished=done.await(5,TimeUnit.MINUTES)
            runner.runOnMainSync {
                val report=rows.mapIndexed { n,r->"step="+(n+1)+" "+r.summary() }.joinToString("\n")
                runner.sendStatus(0,Bundle().apply {putString("stream","\nfinished=$finished\n$report\n")})
            }
            check(finished) { "Manual probe timed out" }
        } finally {
            runner.runOnMainSync {
                host.window.callback=original
                host.window.clearFlags(WindowManager.LayoutParams.FLAG_KEEP_SCREEN_ON)
                host.finish()
            }
        }
    }
}
