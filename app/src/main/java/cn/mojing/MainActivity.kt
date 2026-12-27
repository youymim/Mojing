package cn.mojing

import android.os.Bundle
import android.view.KeyEvent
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
    override fun onPause() {
        vm.flush()
        super.onPause()
    }
    override fun dispatchKeyEvent(event:KeyEvent):Boolean {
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
