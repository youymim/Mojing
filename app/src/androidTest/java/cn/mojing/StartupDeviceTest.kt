package cn.mojing

import android.content.Intent
import android.os.Bundle
import android.os.SystemClock
import android.view.View
import android.view.ViewGroup
import androidx.lifecycle.ViewModelProvider
import androidx.test.ext.junit.runners.AndroidJUnit4
import androidx.test.platform.app.InstrumentationRegistry
import cn.mojing.editor.SheetView
import kotlinx.coroutines.*
import org.junit.Assert.*
import org.junit.Assume.assumeTrue
import org.junit.Test
import org.junit.runner.RunWith

/** Use the dual-pane fixture created by RecoveryDeviceTest on a disposable AVD.
 * Retain the real Compose UI until both sheets have layout and their ink is ready.
 * This measures instrumentation launch and readiness, not first pixel presentation. */
@RunWith(AndroidJUnit4::class)
class StartupDeviceTest {
    private fun countSheets(v:View):Int = when {
        !v.isShown || v.width==0 || v.height==0 -> 0
        v is SheetView -> 1
        v is ViewGroup -> (0 until v.childCount).sumOf { countSheets(v.getChildAt(it)) }
        else -> 0
    }

    @Test fun launchRestoredPair() {
        assumeTrue(InstrumentationRegistry.getArguments().getString("mojingRecovery")=="verify")
        val runner=InstrumentationRegistry.getInstrumentation()
        val start=SystemClock.elapsedRealtime()
        val activity=runner.startActivitySync(Intent(runner.targetContext,MainActivity::class.java)
            .addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)) as MainActivity
        val launched=SystemClock.elapsedRealtime()-start
        try {
            runBlocking {
                withTimeout(90000) {
                    withContext(Dispatchers.Main) {
                        val vm=ViewModelProvider(activity)[Workspace::class.java]
                        while(vm.busy.value) delay(20)
                        assertNull(vm.message.value)
                        val pdf=requireNotNull(vm.session.value)
                        val board=requireNotNull(vm.secondary.value)
                        assertEquals(1001,pdf.doc.pages)
                        assertEquals(1000,pdf.page)
                        while(true) {
                            assertNull(pdf.state.value.error)
                            assertNull(board.state.value.error)
                            if(countSheets(activity.window.decorView)==2 &&
                                !pdf.state.value.busy && !board.state.value.busy &&
                                pdf.space.size>0 && board.space.size>0) break
                            delay(20)
                        }
                        assertEquals(1000,pdf.page)
                    }
                }
            }
            val ready=SystemClock.elapsedRealtime()-start
            runner.sendStatus(2,Bundle().apply {
                putString("stream","MOJING_START launchMs=$launched readyMs=$ready sheets=2 page=1001\n")
            })
        } finally { runner.runOnMainSync { activity.finish() } }
    }
}
