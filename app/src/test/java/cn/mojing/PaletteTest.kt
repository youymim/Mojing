package cn.mojing

import android.graphics.Bitmap
import android.graphics.Canvas
import androidx.lifecycle.ViewModelProvider
import cn.mojing.data.Kind
import org.robolectric.shadows.ShadowDialog
import androidx.activity.compose.setContent
import androidx.compose.runtime.*
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.test.*
import androidx.compose.ui.test.junit4.createAndroidComposeRule
import cn.mojing.data.Palette
import cn.mojing.ui.ColorPicker
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.runBlocking
import org.junit.*
import org.junit.Assert.*
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config
import org.robolectric.annotation.GraphicsMode

@RunWith(RobolectricTestRunner::class)
@Config(sdk=[34],qualifiers="zh-rCN-w1200dp-h800dp-land-mdpi")
@GraphicsMode(GraphicsMode.Mode.NATIVE)
class PaletteTest {
    @get:Rule val ui=createAndroidComposeRule<MainActivity>()

    private fun settle(ready:()->Boolean) {
        repeat(300) {
            org.robolectric.Shadows.shadowOf(android.os.Looper.getMainLooper()).idle()
            ui.waitForIdle()
            if(ready()) return
            Thread.sleep(15)
        }
        fail("等待画笔或选色设置生效超时")
    }

    private fun captureDialog(name:String) {
        ui.runOnIdle {
            val root=requireNotNull(ShadowDialog.getLatestDialog()?.window?.decorView)
            val image=Bitmap.createBitmap(root.width,root.height,Bitmap.Config.ARGB_8888)
            root.draw(Canvas(image))
            val file=java.io.File("build/verification/$name.png")
            file.parentFile!!.mkdirs()
            file.outputStream().use { out-> assertTrue(image.compress(Bitmap.CompressFormat.PNG,100,out)) }
            image.recycle()
        }
    }

    @Test fun editorOpensRealPanels() {
        val vm=ui.runOnIdle { ViewModelProvider(ui.activity)[Workspace::class.java] }
        settle { !vm.busy.value }
        ui.runOnIdle { vm.create("试笔",Kind.BOARD,null) }
        settle { !vm.busy.value && vm.session.value?.state?.value?.busy==false }
        ui.onNodeWithText("钢笔").performScrollTo().performClick()
        ui.onNodeWithText("调笔 · 钢笔").assertIsDisplayed()
        ui.onNodeWithContentDescription("起收笔锋").assertExists()
        captureDialog("pen-panel")
        ui.onNodeWithText("取消").performClick()
        val prior=vm.brush.value
        val context=ui.activity.applicationContext
        runBlocking {
            val favorites=listOf(0xff265cd2.toInt(),0xff187550.toInt(),0xff7544ba.toInt())
            for(c in favorites) Palette.save(context,c,favorites)
        }
        ui.onNodeWithContentDescription("画笔颜色").performScrollTo().performClick()
        ui.onNodeWithText("原色").assertIsDisplayed()
        ui.onNodeWithContentDescription("红色").performClick()
        captureDialog("palette")
        ui.onNodeWithText("取消").performClick()
        ui.runOnIdle { assertEquals(prior,vm.brush.value) }
        ui.onNodeWithText("圆珠笔").performScrollTo().performClick()
        ui.onNodeWithText("圆珠笔").performClick()
        ui.onNodeWithText("调笔 · 圆珠笔").assertIsDisplayed()
        ui.onNodeWithContentDescription("起收笔锋").assertDoesNotExist()
        ui.onNodeWithContentDescription("压感强度").assertDoesNotExist()
        ui.onNodeWithText("取消").performClick()
        repeat(2) { ui.onNodeWithContentDescription("整笔擦除").performScrollTo().performClick() }
        ui.onNodeWithContentDescription("橡皮范围预览").assertIsDisplayed()
        captureDialog("eraser")
        ui.onNodeWithText("取消").performClick()
    }

    @Test fun reorderAndPersistRecent() {
        val a=Palette().toggle(-1).toggle(-2).toggle(-3)
        assertEquals(listOf(-2,-1,-3),a.move(-1,1).favorites)
        assertEquals(listOf(-3,-1),a.toggle(-2).move(-3,-1).favorites)
        assertEquals(a,a.move(-1,-1))
        runBlocking {
            val context=ui.activity.applicationContext
            Palette.save(context,-1,a.favorites)
            for(i in 1..15) Palette.save(context,i,null)
            Palette.save(context,14,null)
            val result=Palette.read(context).first()
            assertEquals(a.favorites,result.favorites)
            assertEquals(listOf(14,15,13),result.recent.take(3))
            assertEquals(12,result.recent.size)
        }
    }

    @Test fun previewTouchCancelAndApply() {
        var color by mutableIntStateOf(0x80213451.toInt())
        ui.runOnIdle {
            ui.activity.setContent { ColorPicker("调色",color,true) { color=it } }
        }
        fun click(name:String)=ui.onNodeWithText(name).performClick()
        click("调色")
        ui.onNodeWithText("十六进制颜色").assertDoesNotExist()
        ui.onNodeWithContentDescription("调节颜色，向右更鲜艳，向上更亮")
            .performScrollTo().performTouchInput { click(Offset(width*.75f,height*.25f)) }
        click("取消")
        assertEquals(0x80213451.toInt(),color)
        click("调色")
        ui.onNodeWithContentDescription("蓝色").performScrollTo().performClick()
        ui.onNodeWithText("收藏颜色").performScrollTo().performClick()
        click("确定")
        settle { color==0x80265cd2.toInt() }
        val stored=runBlocking { Palette.read(ui.activity.applicationContext).first() }
        assertTrue(color in stored.favorites)
        assertEquals(color,stored.recent.first())
    }
}
