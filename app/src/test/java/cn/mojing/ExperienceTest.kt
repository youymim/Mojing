package cn.mojing

import android.graphics.Bitmap
import android.graphics.Canvas
import android.graphics.Color
import android.view.View
import androidx.compose.ui.test.*
import androidx.compose.ui.test.junit4.createAndroidComposeRule
import androidx.lifecycle.ViewModelProvider
import cn.mojing.core.Box
import cn.mojing.core.Reading
import cn.mojing.data.*
import cn.mojing.ui.displayKind
import kotlinx.coroutines.runBlocking
import org.junit.*
import org.junit.Assert.*
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.Shadows.shadowOf
import org.robolectric.annotation.*
import org.robolectric.shadows.ShadowDialog
import java.io.File

@RunWith(RobolectricTestRunner::class)
@Config(sdk=[34],qualifiers="zh-rCN-w1200dp-h800dp-land-mdpi",shadows=[HostPdf::class,HostPage::class])
@GraphicsMode(GraphicsMode.Mode.NATIVE)
class ExperienceTest {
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
    private fun capture(name:String,dialog:Boolean=false) {
        ui.runOnIdle {
            val view:View=if(dialog) requireNotNull(ShadowDialog.getLatestDialog()?.window?.decorView) else ui.activity.window.decorView
            val image=Bitmap.createBitmap(view.width,view.height,Bitmap.Config.ARGB_8888)
            view.draw(Canvas(image))
            val target=File("build/verification/$name.png")
            target.parentFile!!.mkdirs()
            target.outputStream().use { assertTrue(image.compress(Bitmap.CompressFormat.PNG,100,it)) }
            image.recycle()
        }
    }
    @Test fun paperDefaultsAndPageActions() {
        settle { !vm.busy.value }
        ui.onNodeWithText("新建纸本").assertDoesNotExist()
        ui.onNodeWithText("无限画布").assertIsDisplayed()
        ui.onNodeWithText("新建笔记").performClick()
        ui.onNodeWithText("笔记名称").performTextInput("高等数学")
        capture("create-notebook",true)
        ui.onNodeWithText("创建笔记").performClick()
        settle { !vm.busy.value }
        assertNull(vm.message.value,vm.message.value)
        val book=requireNotNull(vm.session.value)
        assertEquals("多页笔记",book.doc.displayKind)
        assertEquals(Reading.DOWN,book.mode.value)
        assertEquals(Paper.LINES,book.doc.paper)
        assertEquals(3,book.plan.order.size)
        settle { !book.state.value.busy }
        ui.onNodeWithText("1 / 3 页").assertIsDisplayed()
        // Wait for the actual lined paper, not the white placeholder before tile delivery.
        val root=ui.activity.window.decorView
        val shot=Bitmap.createBitmap(root.width,root.height,Bitmap.Config.ARGB_8888)
        settle {
            root.draw(Canvas(shot))
            listOf(400,640,805).all { x->
                listOf(85..275,300..480,520..705,730..780).all { ys->
                    ys.any { y->
                        val c=shot.getPixel(x,y)
                        Color.blue(c)>Color.red(c)+2
                    }
                }
            }
        }
        shot.recycle()
        capture("notebook")
        ui.onNodeWithContentDescription("新增页面").performClick()
        settle { !vm.busy.value && vm.session.value!==book }
        assertEquals(4,vm.session.value!!.plan.order.size)
        ui.onNodeWithContentDescription("页面").performClick()
        ui.onNodeWithText("纸张与背景").performClick()
        ui.onNodeWithText("方格").performClick()
        ui.onNodeWithContentDescription("护眼绿").performScrollTo().performClick()
        capture("paper",true)
        ui.onNodeWithText("取消").performClick()
        assertEquals(Paper.LINES,vm.documents.value.single().paper)
        ui.onNodeWithContentDescription("页面").performClick()
        ui.onNodeWithText("纸张与背景").performClick()
        ui.onNodeWithText("方格").performClick()
        ui.onNodeWithText("应用").performClick()
        settle { vm.documents.value.single().paper==Paper.GRID }
    }

    @Test fun typesetSymbolsAndEditMatrix() {
        settle { !vm.busy.value }
        val expression="√(x²+1)/y_1=π"
        val formula=requireNotNull(FormulaLayout.bitmap(expression))
        val matrix=requireNotNull(FormulaLayout.bitmap("[1,2;3,4]"))
        assertNull(FormulaLayout.bitmap("1/"))
        assertTrue(matrix.height>90)
        assertTrue(formula.height>90)
        assertTrue((0 until formula.width).any { x->(0 until formula.height).any { y->formula.getPixel(x,y)==Color.BLACK } })
        ui.runOnIdle { vm.create("微积分练习",Kind.BOARD,null) }
        settle { !vm.busy.value && vm.session.value?.state?.value?.busy==false }
        val session=requireNotNull(vm.session.value)
        val row=StudyItem(doc=session.doc.id,page=0,kind=FORMULA,area=Box(0.0,0.0,120.0,180.0),
            title=expression,answer=MathText.latex(expression)!!,tags="OCR 最低置信度 56",payload=FormulaLayout.png(formula))
        runBlocking { vm.studyStore.insertStudy(row) }
        ui.onNodeWithContentDescription("更多操作").performClick()
        ui.onNodeWithText("学习工具").performClick()
        ui.onNodeWithText("我的公式").performClick()
        settle { ui.onAllNodesWithText("校对与复制").fetchSemanticsNodes().isNotEmpty() }
        ui.onNodeWithText("校对与复制").performClick()
        settle { ui.onAllNodesWithText("公式校对").fetchSemanticsNodes().isNotEmpty() }
        settle { ui.onAllNodesWithContentDescription("公式预览 $expression").fetchSemanticsNodes().isNotEmpty() }
        ui.onNodeWithText("OCR",substring=true).assertDoesNotExist()
        ui.onNodeWithText("复制公式代码").assertDoesNotExist()
        ui.onNodeWithText("部分符号可能有误",substring=true).assertExists()
        capture("formula",true)
        ui.onNodeWithText("矩阵").performScrollTo().performClick()
        ui.onNodeWithText("应用矩阵").assertIsNotEnabled()
        repeat(4) { i-> ui.onNodeWithText("${i/2+1}行${i%2+1}列").performTextInput((i+1).toString()) }
        capture("matrix",true)
        ui.onNodeWithText("应用矩阵").performClick()
        settle { ui.onAllNodesWithContentDescription("公式预览 [1,2;3,4]").fetchSemanticsNodes().isNotEmpty() }
        ui.onNodeWithText("高级选项").performScrollTo().performClick()
        ui.onNodeWithText("复制公式代码").assertExists()
        ui.onNodeWithText("保存").performClick()
        settle { ui.onAllNodesWithText("校对与复制").fetchSemanticsNodes().isNotEmpty() }
        assertEquals("[1,2;3,4]",runBlocking { vm.studyStore.studyItem(row.id) }!!.title)
        ui.onNodeWithText("校对与复制").performClick()
        settle { ui.onAllNodesWithText("插入当前笔记").fetchSemanticsNodes().isNotEmpty() }
        ui.onNodeWithText("插入当前笔记").performScrollTo().performClick()
        settle { session.space.size==1 && !session.state.value.busy }
        assertEquals(cn.mojing.core.CardKind.IMAGE,session.space.query(Box(-5000.0,-5000.0,5000.0,5000.0)).single().card!!.kind)
    }
}
