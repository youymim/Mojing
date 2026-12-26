package cn.mojing.editor

import android.view.MotionEvent
import kotlin.math.hypot

/** A chord is committed only on the last lift. Track ids, not shifting indices. */
internal class FingerTaps(private val slop:Float) {
    private val starts=mutableMapOf<Int,Pair<Float,Float>>()
    private var first=0L
    private var lifting=false
    private var valid=false
    val waiting get()=valid && starts.size>=2
    fun cancel() { valid=false;starts.clear() }

    fun feed(e:MotionEvent,enabled:Boolean):Int {
        if(e.actionMasked==MotionEvent.ACTION_DOWN) {
            cancel()
            valid=enabled
            first=e.eventTime
            lifting=false
        }
        if(!valid) return 0
        if(!enabled || e.actionMasked==MotionEvent.ACTION_CANCEL || e.eventTime-first !in 0L..250L ||
            e.pointerCount>3 || e.flags and MotionEvent.FLAG_CANCELED!=0) {
            cancel()
            return 0
        }
        if(e.actionMasked==MotionEvent.ACTION_DOWN || e.actionMasked==MotionEvent.ACTION_POINTER_DOWN) {
            val i=e.actionIndex
            if(lifting || e.eventTime-first>150L || starts.containsKey(e.getPointerId(i))) {
                cancel()
                return 0
            }
            starts[e.getPointerId(i)]=e.getX(i) to e.getY(i)
        }
        for(i in 0 until e.pointerCount) {
            val start=starts[e.getPointerId(i)]
            if(start==null || e.getToolType(i)!=MotionEvent.TOOL_TYPE_FINGER ||
                hypot(e.getX(i)-start.first,e.getY(i)-start.second)>slop ||
                (0 until e.historySize).any { h ->
                    hypot(e.getHistoricalX(i,h)-start.first,e.getHistoricalY(i,h)-start.second)>slop
                }) {
                cancel()
                return 0
            }
        }
        if(e.actionMasked==MotionEvent.ACTION_POINTER_UP) lifting=true
        if(e.actionMasked!=MotionEvent.ACTION_UP) return 0
        val count=starts.size
        cancel()
        return if(lifting) count else 0
    }
}
