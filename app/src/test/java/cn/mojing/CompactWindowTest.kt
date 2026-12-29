package cn.mojing

import android.graphics.Bitmap
import android.graphics.Canvas
import androidx.compose.ui.test.*
import androidx.compose.ui.test.junit4.createAndroidComposeRule
import androidx.lifecycle.ViewModelProvider
import cn.mojing.data.*
import org.junit.*
import org.junit.Assert.*
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.Shadows.shadowOf
import org.robolectric.annotation.*
import java.io.File

@RunWith(RobolectricTestRunner::class)
@Config(sdk=[34],qualifiers="zh-rCN-w412dp-h720dp-port-mdpi")
@GraphicsMode(GraphicsMode.Mode.NATIVE)
class CompactWindowTest {
    @get:Rule val ui=createAndroidComposeRule<MainActivity>()
    private val vm get()=ViewModelProvider(ui.activity)[Workspace::class.java]
    private fun settle(ready:()->Boolean) {
        repeat(340) {
            shadowOf(android.os.Looper.getMainLooper()).idle()
            ui.waitForIdle()
            if(ready()) return
            Thread.sleep(15)
        }
        fail("界面未完成切换 "+vm.message.value+" "+vm.session.value?.state?.value)
    }
    @Test
    fun compactWindowKeepsWritingAndDocumentMenusReachable() {
        settle { !vm.busy.value }
        ui.onNodeWithText("无限画布").assertIsDisplayed()
        ui.runOnIdle { vm.create("草图",Kind.BOARD,null) }
        settle { !vm.busy.value && vm.session.value?.state?.value?.busy==false }
        ui.onNodeWithContentDescription("分栏与摘录").assertDoesNotExist()
        ui.onNodeWithContentDescription("更多操作").assertIsDisplayed().performClick()
        ui.onNodeWithText("分栏与摘录").assertIsDisplayed()
        ui.onNodeWithText("专注模式").performClick()
        ui.onNodeWithContentDescription("退出专注").assertIsDisplayed().performClick()
        ui.onNodeWithContentDescription("整笔擦除").performScrollTo().assertIsDisplayed().performClick()
        settle { vm.brush.value.erase }
        ui.onNodeWithContentDescription("选择画笔").performScrollTo().performClick()
        ui.onNodeWithText("圆珠笔").performClick()
        settle { !vm.brush.value.erase && vm.brush.value.pen==cn.mojing.core.Pen.BALL }
        ui.onNodeWithContentDescription("画布与图层").assertIsDisplayed()
        ui.runOnIdle {
            val root=ui.activity.window.decorView
            val image=Bitmap.createBitmap(root.width,root.height,Bitmap.Config.ARGB_8888)
            root.draw(Canvas(image))
            val target=File("build/verification/compact.png")
            target.parentFile!!.mkdirs()
            target.outputStream().use { assertTrue(image.compress(Bitmap.CompressFormat.PNG,100,it)) }
            image.recycle()
        }
    }
}
