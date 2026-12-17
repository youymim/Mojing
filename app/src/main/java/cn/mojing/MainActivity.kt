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
        if (event.action==KeyEvent.ACTION_DOWN && event.isCtrlPressed &&
            vm.shortcut(event.keyCode,event.isShiftPressed)) return true
        return super.dispatchKeyEvent(event)
    }
}
