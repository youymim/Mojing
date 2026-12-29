package cn.mojing

import android.view.KeyEvent
import android.view.MotionEvent
import android.view.View
import android.view.ViewGroup
import androidx.activity.compose.setContent
import androidx.compose.foundation.layout.*
import androidx.compose.runtime.*
import androidx.compose.ui.Modifier
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.unit.*
import androidx.compose.ui.test.*
import androidx.compose.ui.test.junit4.createAndroidComposeRule
import androidx.lifecycle.ViewModelProvider
import cn.mojing.core.Pen
import cn.mojing.data.*
import cn.mojing.editor.*
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.runBlocking
import org.junit.*
import org.junit.Assert.*
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config
import org.robolectric.annotation.GraphicsMode

@RunWith(RobolectricTestRunner::class)
@Config(sdk=[34],qualifiers="zh-rCN-w960dp-h640dp-land-mdpi")
@GraphicsMode(GraphicsMode.Mode.NATIVE)
class ToolKitTest {
    @get:Rule val ui=createAndroidComposeRule<MainActivity>()
    private fun View.sheet():SheetView? {
        if(this is SheetView) return this
        if(this is ViewGroup) for(i in 0 until childCount) getChildAt(i).sheet()?.let { return it }
        return null
    }
    @Test fun persistenceAndInvalidFields() {
        val b=Brush(pen=Pen.PENCIL,width=4.8f,pressure=0f,opacity=.54f,argb=0xff612456.toInt())
        val p=FavoritePen.capture("铅笔",b,.73f)
        val kit=ToolKit(listOf(p,p.copy(name="备选",starred=false)),ToolGroup.entries.reversed(),
            setOf(ToolGroup.PENS),true,true,PenAction.MENU,PenAction.UNDO,PenAction.IGNORE,
            mapOf(WindowKind.SMALL to Dock(.3f,1f)))
        assertEquals(kit,ToolKit.decode(kit.encode()))
        assertEquals(ToolKit(),ToolKit.decode("broken"))
        assertEquals(PenAction.MENU,ToolKit.decode("{}").tertiary)
        assertFalse(ToolKit.decode("{}").hoverMenu)
        val third=kit.copy(tertiary=PenAction.REDO,hoverMenu=true)
        assertEquals(third,ToolKit.decode(third.encode()))
        val recovered=ToolKit.decode(kit.encode().replace("PENCIL","UNKNOWN"))
        assertTrue(recovered.pens.isEmpty())
        assertEquals(kit.order,recovered.order)
        val applied=p.applyTo(Brush(hand=true))
        assertEquals(b.copy(smoothing=.73f),applied)
        assertEquals(applied.sense(.1f),applied.sense(.9f),0f)
        assertEquals(1f,b.copy(pressure=2f).sense(.99f),0f)
        runBlocking {
            PreferencesStore(ui.activity).tools { kit }
            assertEquals(kit,PreferencesStore(ui.activity).options.first().tools)
        }
    }
    @Test fun relativePlacement() {
        for((w,h) in listOf(960 to 640,640 to 960,480 to 640,320 to 240)) {
            val k=WindowKind.of(w.toFloat(),h.toFloat())
            val dock=Dock(-.4f,.99f).snap(w-174f,h-44f,24f)
            assertEquals(Dock(0f,1f),dock)
            val config=ToolKit(positions=mapOf(k to dock))
            assertEquals(Dock(1f,1f),config.handed(true).dock(k))
            assertEquals(dock,ToolKit.decode(config.encode()).dock(k))
            assertEquals(Dock(.5f,.5f),Dock(.5f,.5f).snap(w-174f,h-44f,24f))
        }
    }
    @Test fun smallAndRotatedWindowsKeepControlsInside() {
        val vm=ui.runOnIdle { ViewModelProvider(ui.activity)[Workspace::class.java] }
        var dims by mutableStateOf(960 to 640)
        var anchor by mutableStateOf<Offset?>(null)
        ui.runOnIdle {
            ui.activity.setContent {
                CompositionLocalProvider(LocalDensity provides Density(1f,1.4f)) {
                    Box(Modifier.requiredSize(dims.first.dp,dims.second.dp)) {
                        cn.mojing.ui.QuickTools(vm,ToolKit(floating=true),true,true,true,anchor,{anchor=it},{},{})
                    }
                }
            }
        }
        for(size in listOf(960 to 640,400 to 600,480 to 520,320 to 240)) {
            ui.runOnIdle { dims=size }
            val handle=ui.onNodeWithContentDescription("拖动悬浮栏")
            handle.assertIsDisplayed().performTouchInput { swipe(center,Offset(-900f,900f)) }
            ui.waitForIdle()
            val at=handle.fetchSemanticsNode().boundsInRoot
            assertEquals(0f,at.left,1f)
            assertTrue(at.bottom<=size.second)
            ui.runOnIdle { anchor=Offset(2000f,2000f) }
            val close=ui.onNodeWithContentDescription("收起快捷盘")
            val end=close.assertIsDisplayed().fetchSemanticsNode().boundsInRoot
            assertTrue(end.right<=size.first && end.bottom<=size.second)
            close.performClick()
        }
    }
    @Test fun presetsRecoveryShortcutsAndStylusMenu() {
        val root=ui.activity.window.decorView
        val vm=ui.runOnIdle { ViewModelProvider(ui.activity)[Workspace::class.java] }
        fun waitFor(ready:()->Boolean) {
            repeat(300) {
                org.robolectric.Shadows.shadowOf(android.os.Looper.getMainLooper()).idle()
                ui.waitForIdle()
                if(ready()) return
                Thread.sleep(15)
            }
            fail("等待编辑器更新超时 "+vm.message.value+" "+vm.options.value.tools)
        }
        fun icon(name:String)=ui.onNodeWithContentDescription(name).performClick()
        fun text(label:String)=ui.onNodeWithText(label).performClick()
        waitFor { !vm.busy.value }
        icon("收起导航")
        ui.onNodeWithContentDescription("收起导航").assertDoesNotExist()
        icon("文件导航")
        ui.runOnIdle { vm.create("工具测试",Kind.BOARD,null) }
        waitFor { !vm.busy.value && root.sheet()!=null && vm.session.value?.state?.value?.busy==false }
        icon("更多操作")
        ui.onNodeWithText("常用笔与工具栏").performScrollTo().performClick()
        ui.onNode(hasSetTextAction() and hasAnyAncestor(isDialog())).performTextInput("课堂")
        ui.onNodeWithText("＋ 保存当前笔并收藏").performScrollTo().performClick()
        text("保存设置")
        waitFor { vm.options.value.tools.pens.size==1 }
        ui.runOnIdle {
            vm.tools { it.copy(hidden=ToolGroup.entries.toSet(),floating=true,primary=PenAction.MENU) }
        }
        waitFor { root.sheet()?.options?.tools?.floating==true }
        ui.onNodeWithText("钢笔").assertDoesNotExist()
        icon("更多操作")
        ui.onNodeWithText("常用笔与工具栏").performScrollTo().performClick()
        text("工具栏")
        ui.onNodeWithText("恢复默认工具栏").performScrollTo().performClick()
        text("保存设置")
        waitFor { vm.options.value.tools.hidden.isEmpty() }
        ui.onNodeWithText("钢笔").assertExists()
        ui.runOnIdle {
            val event=KeyEvent(100,100,KeyEvent.ACTION_DOWN,KeyEvent.KEYCODE_3,0,KeyEvent.META_CTRL_ON)
            assertTrue(ui.activity.dispatchKeyEvent(event))
            assertEquals(Pen.PENCIL,vm.brush.value.pen)
            val view=requireNotNull(root.sheet())
            val tool=MotionEvent.PointerProperties().apply { id=0;toolType=MotionEvent.TOOL_TYPE_STYLUS }
            val point=MotionEvent.PointerCoords().apply { x=80f;y=90f;pressure=.6f }
            for(action in listOf(MotionEvent.ACTION_DOWN,MotionEvent.ACTION_MOVE,MotionEvent.ACTION_UP)) {
                val e=MotionEvent.obtain(5,15,action,1,arrayOf(tool),arrayOf(point),0,
                    MotionEvent.BUTTON_STYLUS_PRIMARY,1f,1f,0,0,android.view.InputDevice.SOURCE_STYLUS,0)
                view.dispatchTouchEvent(e);e.recycle()
            }
            assertFalse(vm.session.value!!.penDown)
            assertEquals(0,vm.session.value!!.space.size)
        }
        icon("切换到橡皮")
        assertTrue(vm.brush.value.erase)
        text("课堂")
        assertEquals(Pen.FOUNTAIN,vm.brush.value.pen)
        assertFalse(vm.brush.value.erase)
        ui.onNodeWithContentDescription("拖动悬浮栏").performTouchInput { swipeLeft() }
        waitFor { vm.options.value.tools.positions.isNotEmpty() }
        ui.runOnIdle {
            for(action in listOf(KeyEvent.ACTION_DOWN,KeyEvent.ACTION_UP)) {
                assertTrue(ui.activity.dispatchKeyEvent(KeyEvent(action,KeyEvent.KEYCODE_STYLUS_BUTTON_TERTIARY)))
            }
        }
        icon("收起快捷盘")
        icon("展开悬浮快捷盘")
        icon("收起快捷盘")
    }
}
