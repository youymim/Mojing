package cn.mojing

import androidx.compose.ui.test.*
import androidx.compose.ui.test.junit4.createAndroidComposeRule
import android.view.MotionEvent
import android.view.View
import android.view.ViewGroup
import androidx.lifecycle.ViewModelProvider
import cn.mojing.data.*
import cn.mojing.editor.SheetView
import cn.mojing.core.*
import org.junit.*
import org.junit.Assert.*
import org.junit.runner.RunWith
import org.robolectric.*
import org.robolectric.annotation.*


@RunWith(RobolectricTestRunner::class)
@Config(sdk=[34],qualifiers="zh-rCN-w960dp-h640dp-land-mdpi")
@GraphicsMode(GraphicsMode.Mode.NATIVE)
class ActivitySmokeTest {
    private fun View.sheet():SheetView? {
        if (this is SheetView) return this
        if (this is ViewGroup) for (i in 0 until childCount) {
            getChildAt(i).sheet()?.let { return it }
        }
        return null
    }
    @get:Rule val ui=createAndroidComposeRule<MainActivity>()

    @Test fun composeHostCreatesWritesAndReopensBoard() {
        val root=ui.activity.window.decorView
        val vm=ui.runOnIdle { ViewModelProvider(ui.activity)[Workspace::class.java] }
        fun settle(condition:()->Boolean) {
            repeat(200) {
                org.robolectric.Shadows.shadowOf(android.os.Looper.getMainLooper()).idle()
                ui.waitForIdle()
                if (condition()) return
                Thread.sleep(15)
            }
            fail("切换超时 busy=${vm.busy.value} message=${vm.message.value} state=${vm.session.value?.state?.value} view=${root.sheet()} tree="+ui.onRoot().printToString())
        }
        fun capture(name:String) {
            ui.runOnIdle {
                val image=android.graphics.Bitmap.createBitmap(root.width,root.height,android.graphics.Bitmap.Config.ARGB_8888)
                root.draw(android.graphics.Canvas(image))
                val target=java.io.File("build/verification/$name.png")
                target.parentFile!!.mkdirs()
                target.outputStream().use { image.compress(android.graphics.Bitmap.CompressFormat.PNG,100,it) }
                image.recycle()
            }
        }
        settle { !vm.busy.value }
        capture("home")
        ui.onNodeWithContentDescription("主题与备份").performClick()
        ui.onNodeWithText("本地自动备份").performClick()
        ui.onNodeWithText("选择本地文件夹").assertIsDisplayed()
        ui.onNodeWithText("返回").performClick()
        ui.onNodeWithText("无限画布").performClick()
        ui.onNode(hasSetTextAction() and hasAnyAncestor(isDialog())).performTextInput("函数图像")
        ui.onNodeWithText("确定").performClick()
        settle {
            !vm.busy.value && (root.sheet()?.width ?: 0)>0 && vm.session.value?.state?.value?.busy==false
        }
        var clock=100L
        fun gesture(vararg samples:Pair<Int,Int>,cancel:Boolean=false) {
            ui.runOnIdle {
                val surface=requireNotNull(root.sheet())
                val data=MotionEvent.PointerProperties().apply {id=0;toolType=MotionEvent.TOOL_TYPE_STYLUS}
                val down=clock
                for ((i,point) in samples.withIndex()) {
                    clock+=15L
                    val action=when(i) {
                        0 -> MotionEvent.ACTION_DOWN
                        samples.lastIndex -> if(cancel) MotionEvent.ACTION_CANCEL else MotionEvent.ACTION_UP
                        else -> MotionEvent.ACTION_MOVE
                    }
                    val pos=MotionEvent.PointerCoords().apply {
                        x=surface.width/2f+point.first
                        y=surface.height/2f+point.second
                        pressure=.6f
                    }
                    val event=MotionEvent.obtain(down,clock,action,1,arrayOf(data),arrayOf(pos),
                        0,0,1f,1f,0,0,android.view.InputDevice.SOURCE_STYLUS,0)
                    surface.dispatchTouchEvent(event)
                    event.recycle()
                }
            }
            settle { vm.session.value?.state?.value?.busy==false && vm.session.value?.penDown==false }
        }
        gesture(0 to 0,10 to 0,20 to 0)
        settle { vm.session.value?.state?.value?.busy==false }
        ui.runOnIdle { assertEquals(1,vm.session.value?.space?.size) }
        capture("editor")
        // Real toolbar transition from lasso, followed by a single stylus contact and undo.
        ui.onNodeWithContentDescription("套索").performClick()
        settle { root.sheet()!!.brush.lasso }
        ui.onNodeWithContentDescription("整笔擦除").performScrollTo().performClick()
        settle { root.sheet()!!.brush.run { erase && !lasso && !hand } }
        gesture(10 to -25,10 to 25)
        settle { vm.session.value!!.space.size==0 && !vm.session.value!!.state.value.busy }
        ui.onNodeWithContentDescription("撤销").performScrollTo().performClick()
        settle { vm.session.value!!.space.size==1 && !vm.session.value!!.state.value.busy }
        ui.onNodeWithText("钢笔").performScrollTo().performClick()
        fun show(menu:String,label:String) {
            ui.onNodeWithContentDescription(menu).performClick()
            ui.onNodeWithText(label).performScrollTo().performClick()
        }
        ui.onNodeWithContentDescription("插入").performScrollTo().performClick()
        ui.onNodeWithText("便签").performClick()
        ui.onNode(hasSetTextAction() and hasAnyAncestor(isDialog())).performTextInput("第一行\n第二行")
        ui.onNodeWithText("确定").performClick()
        settle { vm.session.value!!.space.size==2 && !vm.session.value!!.state.value.busy && !vm.session.value!!.penDown }
        capture("mixed-editor")
        ui.onNodeWithContentDescription("套索").performClick()
        settle { root.sheet()!!.brush.lasso }
        ui.onNodeWithText("自由套索 ▾").performScrollTo().performClick()
        gesture(-105 to -60,-65 to -20)
        assertEquals(1,root.sheet()!!.lasso.state.value.count)
        capture("mixed-editor")
        ui.onNodeWithText("编辑文字").performScrollTo().performClick()
        ui.onNode(hasSetTextAction() and hasAnyAncestor(isDialog())).performTextReplacement("更新后的便签")
        ui.onNodeWithText("确定").performClick()
        settle { !vm.session.value!!.penDown && !vm.session.value!!.state.value.busy }
        assertEquals("更新后的便签",root.sheet()!!.lasso.state.value.editableText!!.card!!.text)
        ui.onNodeWithText("框选 ▾").performScrollTo().performClick()
        ui.onNodeWithText("完成").performScrollTo().performClick()
        ui.onNodeWithContentDescription("撤销").performClick()
        settle { !vm.session.value!!.state.value.busy && vm.session.value!!.space.query(Box(-10.0,-10.0,10.0,10.0))
            .any { it.card?.text=="第一行\n第二行" } }
        ui.onNodeWithContentDescription("撤销").performClick()
        settle { vm.session.value!!.space.size==1 && !vm.session.value!!.state.value.busy }
        ui.onNodeWithText("图形").performClick()
        ui.onNodeWithText("显示直尺").assertExists()
        ui.onNodeWithText("椭圆").performClick()
        settle { root.sheet()?.brush?.shape==ShapeKind.ELLIPSE }
        gesture(-130 to -60,0 to 20,130 to 60)
        val ellipse=vm.session.value!!.space.query(Box(-200.0,-100.0,200.0,100.0)).last()
        assertEquals(ShapeKind.ELLIPSE,ellipse.figure?.kind)
        capture("shape")
        ui.onNodeWithText("✓ 椭圆").performClick()
        ui.onNodeWithText("返回手写").performClick()
        settle { root.sheet()?.brush?.shape==null }
        ui.onNodeWithContentDescription("撤销").performClick()
        settle { vm.session.value!!.space.size==1 && !vm.session.value!!.state.value.busy }
        show("更多操作","框选导出")
        ui.onNodeWithText("存为 PNG").assertIsNotEnabled()
        gesture(120 to 70,-120 to -70,cancel=true)
        assertNull(vm.selection.value?.area)
        gesture(120 to 70,-120 to -70)
        assertEquals(Box(-120.0,-70.0,120.0,70.0),vm.selection.value?.area)
        ui.onNodeWithText("存为 PDF").assertIsEnabled()
        ui.onNodeWithText("重选").performClick()
        ui.onNodeWithText("存为 PDF").assertIsNotEnabled()
        gesture(-150 to -80,150 to 80)
        ui.onNodeWithText("取消").performClick()
        ui.runOnIdle {
            assertNull(vm.selection.value)
            assertEquals(1,vm.session.value?.space?.size)
        }
        ui.onNodeWithContentDescription("返回资料库").performClick()
        settle { !vm.busy.value && root.sheet()==null }
        ui.onNodeWithText("函数图像").performClick()
        settle { vm.session.value?.space?.size==1 && root.sheet()!=null }
        ui.runOnIdle {
            val stroke=requireNotNull(vm.session.value).space.query(Box(-5.0,-5.0,5.0,5.0)).single()
            assertEquals(0.0,stroke.points.first().x,.01)
        }
        settle { vm.session.value?.state?.value?.busy==false }
        gesture(-80 to 30,-40 to -40,0 to 30)
        gesture(0 to 30,40 to -40,80 to 30)
        val session=vm.session.value!!
        val surface=root.sheet()!!
        ui.onNodeWithContentDescription("套索").performClick()
        settle { surface.brush.lasso }
        gesture(-110 to -70,110 to -70,110 to 65,-110 to 65,-110 to -70)
        assertEquals(3,surface.lasso.state.value.count)
        val area=Box(-500.0,-400.0,500.0,400.0)
        val before=session.space.query(area)
        gesture(0 to 0,10 to 10,50 to 25,cancel=true)
        assertEquals(before,session.space.query(area))
        gesture(0 to 0,20 to 10,120 to 40)
        assertEquals(120.0,session.space.query(area).first().points.first().x,.01)
        ui.onNodeWithText("复制").performClick()
        settle { vm.inkClipboard.value?.strokes?.size==3 }
        capture("lasso")
        ui.onNodeWithText("右转 15°").performScrollTo().performClick()
        settle { !session.penDown && !session.state.value.busy }
        ui.onNodeWithContentDescription("放大选区").performScrollTo().performClick()
        settle { !session.penDown && !session.state.value.busy }
        val transformed=session.space.query(area)
        assertEquals(before.first().tip.width*1.25f,transformed.first().tip.width,.001f)
        assertNotEquals(40.0,transformed.first().points.first().y,.01)
        ui.onNodeWithText("粘贴").performScrollTo().performClick()
        settle { !session.penDown && !session.state.value.busy && session.space.size==6 }
        ui.onNodeWithText("删除").performScrollTo().performClick()
        settle { !session.state.value.busy && session.space.size==3 }
        assertEquals(transformed,session.space.query(area))
        ui.onNodeWithContentDescription("撤销").performClick()
        settle { !session.state.value.busy && session.space.size==6 }
        ui.onNodeWithContentDescription("重做").performClick()
        settle { !session.state.value.busy && session.space.size==3 }
        ui.onNodeWithText("完成").performScrollTo().performClick()
        ui.onNodeWithContentDescription("返回资料库").performClick()
        settle { !vm.busy.value && root.sheet()==null }
        ui.onNodeWithText("函数图像").performClick()
        settle { vm.session.value?.space?.size==3 && root.sheet()!=null }
        assertEquals(transformed,vm.session.value!!.space.query(area))
        show("画布与图层","图层 · 底稿")
        ui.onNodeWithText("新建图层").performClick()
        ui.onNode(hasSetTextAction() and hasAnyAncestor(isDialog())).performTextInput("推导")
        ui.onNodeWithText("确定").performClick()
        settle { vm.session.value?.currentLayer?.name=="推导" && vm.session.value?.state?.value?.busy==false }
        assertEquals(3,vm.session.value!!.below.size)
        ui.onNodeWithText("完成").performClick()
        gesture(0 to 10,30 to 20,55 to 10)
        assertEquals(1,vm.session.value!!.space.size)
        show("画布与图层","图层 · 推导")
        ui.onAllNodesWithText("锁定")[0].performClick()
        settle { vm.session.value!!.currentLayer.locked && !vm.session.value!!.state.value.busy }
        ui.onNodeWithText("完成").performClick()
        gesture(20 to 10,40 to 10,55 to 30)
        assertEquals(1,vm.session.value!!.space.size)
        show("更多操作","框选导出")
        gesture(200 to 120,-200 to -120)
        ui.onNodeWithText("存为 PNG").assertIsEnabled()
        capture("board-selection")
        ui.runOnIdle { ui.activity.onBackPressedDispatcher.onBackPressed() }
        settle { vm.selection.value==null }
        assertEquals(1,vm.session.value!!.space.size)

        // Bookmarks remain available with a locked layer and restore the view independently of ink.
        fun click(text:String) {
            settle { ui.onAllNodes(hasText(text) and isEnabled()).fetchSemanticsNodes().isNotEmpty() }
            ui.onNodeWithText(text).performClick()
        }
        fun enter(text:String) {
            ui.onNode(hasSetTextAction() and hasAnyAncestor(isDialog())).performTextReplacement(text)
            click("确定")
        }
        fun waitForText(text:String)=settle {
            ui.onAllNodesWithText(text).fetchSemanticsNodes().isNotEmpty()
        }
        ui.runOnIdle { root.sheet()!!.locate(Box(1500.0,-2000.0,1700.0,-1800.0)) }
        val saved=vm.session.value!!.pose!!
        assertEquals(1600.0,saved.x,0.0)
        show("画布与图层","位置书签")
        click("收藏当前位置")
        enter("第二题")
        waitForText("第二题")
        click("完成")
        ui.onNodeWithContentDescription("视图缩放").performClick()
        click("回到原点")
        ui.onNodeWithContentDescription("返回资料库").performClick()
        settle { !vm.busy.value && root.sheet()==null }
        click("函数图像")
        settle { (root.sheet()?.width ?: 0)>0 && vm.session.value?.state?.value?.busy==false }
        assertEquals(Pose(0.0,0.0),vm.session.value!!.pose)
        show("画布与图层","位置书签")
        click("重命名")
        enter("二次函数")
        click("二次函数")
        ui.waitForIdle()
        assertEquals(saved,vm.session.value?.pose)
        settle { vm.session.value?.state?.value?.busy==false }
        show("画布与图层","位置书签")
        click("删除")
        click("取消")
        click("删除")
        click("删除")
        waitForText("收藏画布的中心位置和缩放比例，之后轻点书签即可返回。")
        assertEquals(saved,vm.session.value?.pose)
        click("完成")
        fun bottom(label:String) {
            show(if(label in listOf("思维导图","对象互链")) "更多操作" else "画布与图层",label)
        }
        bottom("缩略地图")
        settle { vm.session.value!!.mini.value }
        capture("board-map")
        bottom("关闭地图")
        bottom("命名区域")
        click("框选新区域")
        gesture(-150 to -80,150 to 80)
        click("命名区域")
        ui.onNode(hasSetTextAction() and hasAnyAncestor(isDialog())).performTextReplacement("边界检查")
        click("保存")
        settle { vm.selection.value==null && vm.session.value?.state?.value?.busy==false }
        bottom("思维导图")
        click("添加中心")
        waitForText("子节点")
        click("子节点")
        waitForText("新分支")
        click("关闭")
        bottom("对象互链")
        click("新建引用")
        click("中心主题")
        click("边界检查")
        click("箭头")
        click("保存引用")
        waitForText("解除")
        click("关闭")
        settle { root.sheet()?.diagram?.paths?.size==2 }
        capture("board-diagram")
    }
}
