package cn.mojing

import android.os.Bundle
import android.view.*
import android.os.Handler
import android.os.Looper
import androidx.activity.ComponentActivity
import androidx.activity.compose.setContent
import androidx.activity.enableEdgeToEdge
import androidx.activity.viewModels
import cn.mojing.ui.Mojing

class MainActivity:ComponentActivity() {
    private val vm by viewModels<Workspace>()
    override fun onCreate(savedInstanceState:Bundle?) {
        super.onCreate(savedInstanceState)
        enableEdgeToEdge()
        setContent { Mojing(vm) }
    }
    private var original:Float?=null
    private var tracking=false
    private val metrics=Window.OnFrameMetricsAvailableListener { _,data,missing->
        val perf=vm.performance
        if(perf.enabled && vm.session.value!=null) {
            val rate=window.decorView.display?.refreshRate ?: 0f
            perf.observed=rate
            perf.metrics(data,missing,rate)
        }
    }
    private fun restoreRate() {
        val old=original ?: return
        original=null
        val attrs=window.attributes
        attrs.preferredRefreshRate=old
        window.attributes=attrs
    }
    private val idle=Runnable { restoreRate() }
    private fun beginContact() {
        val display=window.decorView.display ?: return
        val mode=display.mode
        val rates=display.supportedModes.filter {
            it.physicalWidth==mode.physicalWidth && it.physicalHeight==mode.physicalHeight
        }.map { it.refreshRate }.toFloatArray()
        val rate=if(vm.options.value.fastInk) writingRate(rates,display.refreshRate) else 0f
        if(vm.performance.enabled) {
            if(!tracking) {
                window.addOnFrameMetricsAvailableListener(metrics,Handler(Looper.getMainLooper()))
                tracking=true
            }
            vm.performance.requested=maxOf(vm.performance.requested,rate)
            vm.performance.observed=display.refreshRate
        } else if(tracking) stopTracking()
        window.decorView.removeCallbacks(idle)
        if(rate==0f) { restoreRate();return }
        val attrs=window.attributes
        if(original==null) original=attrs.preferredRefreshRate
        if(attrs.preferredRefreshRate!=rate) {
            attrs.preferredRefreshRate=rate
            window.attributes=attrs
        }
    }
    private fun stopTracking() {
        if(tracking) window.removeOnFrameMetricsAvailableListener(metrics)
        tracking=false
    }
    override fun dispatchTouchEvent(ev:MotionEvent):Boolean {
        if(ev.actionMasked==MotionEvent.ACTION_DOWN && vm.session.value!=null) beginContact()
        if(original!=null && (ev.actionMasked==MotionEvent.ACTION_CANCEL || ev.actionMasked==MotionEvent.ACTION_UP))
            window.decorView.postDelayed(idle,350)
        return super.dispatchTouchEvent(ev)
    }
    override fun onStop() {
        vm.voice.stop()
        vm.covers.trim()
        super.onStop()
    }
    override fun onPause() {
        vm.session.value?.onPenKey?.invoke(null)
        vm.secondary.value?.onPenKey?.invoke(null)
        window.decorView.removeCallbacks(idle)
        restoreRate()
        stopTracking()
        vm.flush()
        super.onPause()
    }
    override fun dispatchKeyEvent(event:KeyEvent):Boolean {
        if(event.keyCode in KeyEvent.KEYCODE_STYLUS_BUTTON_PRIMARY..KeyEvent.KEYCODE_STYLUS_BUTTON_TAIL) {
            val main=vm.session.value
            val other=vm.secondary.value
            if(event.action==KeyEvent.ACTION_UP) {
                // A press can outlive a pane change or opening a menu.
                val a=main?.onPenKey?.invoke(event)==true
                val b=other?.onPenKey?.invoke(event)==true
                if(a || b) return true
            } else if(event.action==KeyEvent.ACTION_DOWN && currentFocus?.onCheckIsTextEditor()!=true &&
                !vm.busy.value && vm.selection.value==null && main?.penDown!=true && other?.penDown!=true) {
                val target=other?.takeIf { it.doc.id==vm.activeId.value } ?: main
                if(target?.onPenKey?.invoke(event)==true) return true
            }
        }
        // Give focused Compose text fields and platform editors first refusal.
        if(super.dispatchKeyEvent(event)) return true
        if(currentFocus?.onCheckIsTextEditor()==true || vm.busy.value) return false
        if(event.action==KeyEvent.ACTION_DOWN && !event.isCtrlPressed && vm.session.value?.pdf!=null &&
            vm.activeId.value==vm.session.value?.doc?.id && vm.selection.value==null) {
            val s=vm.session.value ?: return false
            when(event.keyCode) {
                KeyEvent.KEYCODE_PAGE_DOWN -> { vm.page(s.plan.next(s.page,1));return true }
                KeyEvent.KEYCODE_PAGE_UP -> { vm.page(s.plan.next(s.page,-1));return true }
            }
        }
        if (event.action==KeyEvent.ACTION_DOWN && event.isCtrlPressed &&
            vm.shortcut(event.keyCode,event.isShiftPressed)) return true
        return false
    }
}
