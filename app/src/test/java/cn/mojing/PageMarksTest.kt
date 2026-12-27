package cn.mojing

import android.content.Context
import androidx.compose.ui.test.*
import androidx.compose.ui.test.junit4.createAndroidComposeRule
import androidx.activity.compose.setContent
import androidx.test.core.app.ApplicationProvider
import cn.mojing.core.*
import cn.mojing.data.*
import cn.mojing.editor.Session
import cn.mojing.ui.PageMarks
import kotlinx.coroutines.*
import kotlinx.coroutines.flow.first
import org.junit.*
import org.junit.Assert.*
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config
import java.io.File

@RunWith(RobolectricTestRunner::class)
@Config(sdk=[34],qualifiers="zh-rCN-w960dp-h640dp-land-mdpi")
class PageMarksTest {
    @get:Rule val ui=createAndroidComposeRule<MainActivity>()
    @Test fun pageManagerStagesChangesUntilConfirmed() {
        val ctx=ApplicationProvider.getApplicationContext<Context>()
        val name=uid()
        val db=Library.open(ctx,name)
        val scope=CoroutineScope(SupervisorJob()+Dispatchers.Main)
        val d=Document(name="阅读",kind=Kind.PDF,pages=4)
        val s=Session(d,File("src/androidTest/assets/rotations.pdf"),db.catalog(),scope,540,720,null)
        var dismissed=false
        try {
            ui.runOnIdle {
                val vm=androidx.lifecycle.ViewModelProvider(ui.activity)[Workspace::class.java]
                ui.activity.setContent { cn.mojing.ui.PageManager(vm,s) { dismissed=true } }
            }
            fun tap(label:String)=ui.onNodeWithText(label).performScrollTo().performClick()
            tap("复制")
            ui.onNodeWithText("页面管理 · 第 2 页").assertExists()
            tap("旋转")
            ui.onNodeWithText("90°").assertExists()
            tap("删除")
            tap("恢复页面 #5 · 保留笔迹与引用")
            tap("插空白页")
            ui.onNodeWithText("页面管理 · 第 3 页").assertExists()
            ui.onNodeWithText("取消").performClick()
            ui.waitForIdle()
            assertTrue(dismissed)
            assertEquals(PagePlan(4),s.plan)
        } finally { scope.cancel();db.close();ctx.deleteDatabase(name) }
    }
    @Test fun addRenameArchiveJumpAndDelete() {
        val ctx=ApplicationProvider.getApplicationContext<Context>()
        val name=uid()
        val db=Library.open(ctx,name)
        val scope=CoroutineScope(SupervisorJob()+Dispatchers.Main)
        val d=Document(name="原文",kind=Kind.PDF,pages=1001,page=1000)
        runBlocking { db.catalog().create(d) }
        val pose=Pose(144.0,208.0,1.4)
        val s=Session(d,File("src/androidTest/assets/reading.pdf"),db.catalog(),scope,540,720,pose)
        var jumped=false
        fun waitFor(condition:()->Boolean) {
            repeat(300) {
                org.robolectric.Shadows.shadowOf(android.os.Looper.getMainLooper()).idle()
                ui.waitForIdle()
                if(condition()) return
                Thread.sleep(10)
            }
            fail("书签未就绪 ${s.state.value}")
        }
        fun visible(label:String)=ui.onAllNodesWithText(label).fetchSemanticsNodes().isNotEmpty()
        fun tap(label:String)=ui.onNodeWithText(label).performClick()
        try {
            ui.runOnIdle { ui.activity.setContent { PageMarks(s) { jumped=true } } }
            waitFor { visible("添加本页可保存阅读位置与缩放。") }
            tap("添加本页")
            tap("确定")
            waitFor { visible("改名") }
            tap("改名")
            ui.onNode(hasSetTextAction()).performTextReplacement("期末复习")
            tap("确定")
            waitFor { visible("期末复习") }
            tap("归档")
            waitFor { !visible("期末复习") }
            tap("已归档")
            waitFor { visible("期末复习") }
            ui.runOnIdle { s.anchor(0,Pose(10.0,20.0)) }
            tap("期末复习")
            waitFor { jumped && s.page==1000 && !s.state.value.busy }
            assertEquals(pose,s.pose)
            tap("取消归档")
            waitFor { !visible("期末复习") }
            tap("收藏")
            tap("删除")
            ui.onNode(hasText("删除") and hasAnyAncestor(hasText("删除「期末复习」？") or hasAnyDescendant(hasText("删除「期末复习」？")))).performClick()
            waitFor { !visible("期末复习") && !s.state.value.busy }
            runBlocking { assertTrue(s.marks.first().isEmpty()) }
        } finally { scope.cancel();db.close();ctx.deleteDatabase(name) }
    }
}
