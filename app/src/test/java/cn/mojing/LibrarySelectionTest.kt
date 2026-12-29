package cn.mojing

import androidx.compose.ui.test.*
import androidx.compose.ui.test.junit4.createAndroidComposeRule
import androidx.lifecycle.ViewModelProvider
import cn.mojing.data.*
import org.junit.*
import org.junit.Assert.*
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.*

@RunWith(RobolectricTestRunner::class)
@Config(sdk=[34],qualifiers="zh-rCN-w960dp-h640dp-land-mdpi")
@GraphicsMode(GraphicsMode.Mode.NATIVE)
class LibrarySelectionTest {
    @get:Rule val ui=createAndroidComposeRule<MainActivity>()
    @Test fun longPressTrashAndRestore() {
        val vm=ui.runOnIdle { ViewModelProvider(ui.activity)[Workspace::class.java] }
        fun settle(ready:()->Boolean) {
            repeat(250) {
                org.robolectric.Shadows.shadowOf(android.os.Looper.getMainLooper()).idle()
                ui.waitForIdle()
                if(ready()) return
                Thread.sleep(15)
            }
            fail("批处理超时 "+vm.message.value)
        }
        fun click(label:String)=ui.onNodeWithText(label).performClick()
        settle { !vm.busy.value }
        click("新建笔记")
        ui.onNodeWithText("创建笔记").assertIsNotEnabled()
        click("取消")
        for(i in 1..2) {
            ui.runOnIdle { vm.create("选择样本"+i,Kind.NOTE,null) }
            settle { !vm.busy.value && vm.session.value?.state?.value?.busy==false }
            ui.runOnIdle { vm.leave() }
            settle { !vm.busy.value && vm.session.value==null && vm.documents.value.size==i }
        }
        ui.onNodeWithText("选择样本1").performTouchInput { longClick() }
        click("全选")
        ui.onNodeWithText("已选 2").assertExists()
        ui.onNodeWithText("移入回收站").performScrollTo().performClick()
        click("确定")
        settle { vm.batch.value?.running==false && vm.documents.value.all { it.trash } }
        click("完成")
        click("回收站")
        ui.onNodeWithText("选择样本1").performTouchInput { longClick() }
        click("全选")
        click("批量恢复")
        settle { vm.batch.value?.running==false && vm.documents.value.none { it.trash } }
        assertEquals(2,vm.batch.value!!.done)
        click("完成")
    }
}
