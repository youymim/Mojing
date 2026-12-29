package cn.mojing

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
@Config(sdk=[34],qualifiers="zh-rCN-w960dp-h800dp-land-mdpi")
@GraphicsMode(GraphicsMode.Mode.NATIVE)
class PaletteTest {
    @get:Rule val ui=createAndroidComposeRule<MainActivity>()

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
        ui.waitUntil(5_000) { color==0x80265cd2.toInt() }
        val stored=runBlocking { Palette.read(ui.activity.applicationContext).first() }
        assertTrue(color in stored.favorites)
        assertEquals(color,stored.recent.first())
    }
}
