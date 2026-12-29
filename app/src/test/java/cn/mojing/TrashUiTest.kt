package cn.mojing

import android.graphics.Bitmap
import android.graphics.Canvas
import org.robolectric.shadows.ShadowDialog
import androidx.compose.ui.test.*
import androidx.compose.ui.test.junit4.createAndroidComposeRule
import androidx.lifecycle.ViewModelProvider
import cn.mojing.data.*
import org.junit.*
import org.junit.Assert.*
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.*
import java.io.File

@RunWith(RobolectricTestRunner::class)
@Config(sdk=[34],qualifiers="zh-rCN-w960dp-h640dp-land-mdpi")
@GraphicsMode(GraphicsMode.Mode.NATIVE)
class TrashUiTest {
    @get:Rule val ui=createAndroidComposeRule<MainActivity>()

    @Test fun permanentDeleteRequiresConfirmationAndCancelKeepsData() {
        val vm=ui.runOnIdle { ViewModelProvider(ui.activity)[Workspace::class.java] }
        fun settle(ready:()->Boolean) {
            repeat(250) {
                org.robolectric.Shadows.shadowOf(android.os.Looper.getMainLooper()).idle()
                ui.waitForIdle()
                if(ready()) return
                Thread.sleep(15)
            }
            fail("等待回收站操作超时 "+vm.message.value)
        }
        fun click(label:String)=ui.onNodeWithText(label).performClick()
        val title="高等数学笔记"
        settle { !vm.busy.value }
        ui.runOnIdle { vm.create(title,Kind.NOTE,null) }
        settle { !vm.busy.value && vm.session.value?.state?.value?.busy==false }
        ui.runOnIdle { vm.leave() }
        settle { !vm.busy.value && vm.session.value==null && vm.documents.value.size==1 }
        ui.runOnIdle { vm.trash(vm.documents.value.single()) }
        settle { vm.documents.value.single().trash }
        click("回收站")
        click(title)
        ui.onNodeWithText("恢复文件").assertExists()
        click("彻底删除")
        val label="彻底删除《"+title+"》？"
        settle { ui.onAllNodesWithText(label).fetchSemanticsNodes().isNotEmpty() }
        ui.onNodeWithText("彻底删除").assertIsNotFocused()
        ui.runOnIdle {
            val root=requireNotNull(ShadowDialog.getLatestDialog()?.window?.decorView)
            val image=Bitmap.createBitmap(root.width,root.height,Bitmap.Config.ARGB_8888)
            root.draw(Canvas(image))
            val file=File("build/verification/trash-confirm.png")
            file.parentFile!!.mkdirs()
            file.outputStream().use { assertTrue(image.compress(Bitmap.CompressFormat.PNG,100,it)) }
            image.recycle()
        }
        click("取消")
        assertEquals(title,vm.documents.value.single().name)
        click("清空回收站")
        settle { ui.onAllNodesWithText("清空整个回收站？").fetchSemanticsNodes().isNotEmpty() }
        click("确认清空")
        settle { !vm.busy.value && vm.documents.value.isEmpty() }
        assertTrue(vm.message.value!!.contains("已彻底删除"))
    }
}
