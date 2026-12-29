package cn.mojing

import android.graphics.Bitmap
import android.graphics.Canvas
import android.graphics.Matrix
import android.graphics.Paint
import android.graphics.Rect
import android.graphics.pdf.PdfRenderer
import android.net.Uri
import android.os.ParcelFileDescriptor
import android.view.InputDevice
import android.view.MotionEvent
import android.view.View
import android.view.ViewGroup
import androidx.compose.ui.test.*
import androidx.compose.ui.test.junit4.createAndroidComposeRule
import androidx.lifecycle.ViewModelProvider
import cn.mojing.core.Pen
import cn.mojing.editor.SheetView
import com.tom_roush.pdfbox.android.PDFBoxResourceLoader
import com.tom_roush.pdfbox.pdmodel.*
import com.tom_roush.pdfbox.pdmodel.common.PDRectangle
import com.tom_roush.pdfbox.pdmodel.font.PDType1Font
import com.tom_roush.pdfbox.rendering.PDFRenderer
import org.junit.*
import org.junit.Assert.*
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.*
import org.robolectric.shadow.api.Shadow
import java.io.File
import kotlin.math.*

/** Robolectric has no Android Pdfium backend. Decode and rasterize the actual input
 * with the same PDFBox library as the app's protected reader, only in this test. */
@Implements(PdfRenderer::class)
class HostPdf {
    private lateinit var pdf:PDDocument
    @Implementation fun __constructor__(fd:ParcelFileDescriptor) {
        pdf=ParcelFileDescriptor.AutoCloseInputStream(fd).use { PDDocument.load(it) }
    }
    @Implementation fun getPageCount()=pdf.numberOfPages
    @Implementation fun openPage(index:Int):PdfRenderer.Page {
        val page=Shadow.newInstanceOf(PdfRenderer.Page::class.java)
        val host=Shadow.extract<HostPage>(page)
        host.source=pdf
        host.number=index
        return page
    }
    @Implementation fun close()=pdf.close()
}
@Implements(PdfRenderer.Page::class)
class HostPage {
    lateinit var source:PDDocument
    var number=0
    @Implementation fun getWidth()=source.getPage(number).cropBox.width.toInt()
    @Implementation fun getHeight()=source.getPage(number).cropBox.height.toInt()
    @Implementation fun getIndex()=number
    @Implementation fun render(dst:Bitmap,clip:Rect?,matrix:Matrix?,mode:Int) {
        // PDFBox clears its target to transparent. Composite onto the opaque
        // paper supplied by PdfTiles as PdfRenderer.Page.render does on Android.
        val tile=Bitmap.createBitmap(dst.width,dst.height,Bitmap.Config.ARGB_8888)
        try {
            val canvas=Canvas(tile)
            if(clip!=null) canvas.clipRect(clip)
            if(matrix!=null) canvas.concat(matrix)
            PDFRenderer(source).renderPageToGraphics(number,Paint(Paint.ANTI_ALIAS_FLAG),canvas,1f)
            Canvas(dst).drawBitmap(tile,0f,0f,null)
        } finally { tile.recycle() }
    }
    @Implementation fun close()=Unit
}

@RunWith(RobolectricTestRunner::class)
@Config(sdk=[34],qualifiers="zh-rCN-w1200dp-h800dp-land-mdpi",shadows=[HostPdf::class,HostPage::class])
@GraphicsMode(GraphicsMode.Mode.NATIVE)
class SplitEraserUiTest {
    @get:Rule val ui=createAndroidComposeRule<MainActivity>()

    // A standalone synthetic lesson PDF. No screenshots, Android UI or annotation data in the fixture.
    private fun lesson():File {
        PDFBoxResourceLoader.init(ui.activity)
        val file=File(ui.activity.cacheDir,"三角函数.pdf")
        PDDocument().use { pdf->
            val page=PDPage(PDRectangle(540f,720f))
            pdf.addPage(page)
            PDPageContentStream(pdf,page).use { out->
                fun label(text:String,x:Float,y:Float,size:Float) {
                    out.beginText()
                    out.setFont(PDType1Font.HELVETICA,size)
                    out.newLineAtOffset(x,y)
                    out.showText(text)
                    out.endText()
                }
                out.setNonStrokingColor(1f,1f,1f)
                out.addRect(0f,0f,540f,720f)
                out.fill()
                out.setNonStrokingColor(.14f,.27f,.46f)
                label("TRIGONOMETRY    /    04",48f,656f,12f)
                label("The sine function",48f,600f,30f)
                label("Sketch one period of y = sin(x).",48f,563f,16f)
                out.setLineWidth(1f)
                out.setStrokingColor(.75f,.8f,.86f)
                for(i in 0..8) {
                    out.moveTo(70f+i*50,300f);out.lineTo(70f+i*50,500f)
                }
                for(i in 0..4) {
                    out.moveTo(70f,300f+i*50);out.lineTo(470f,300f+i*50)
                }
                out.stroke()
                out.setStrokingColor(.21f,.36f,.61f)
                out.setLineWidth(3f)
                out.moveTo(70f,400f)
                for(i in 1..200) out.lineTo(70f+2*i,400f+100*sin(i*Math.PI/100).toFloat())
                out.stroke()
                label("0",65f,273f,14f)
                label("pi",262f,273f,14f)
                label("2 pi",456f,273f,14f)
                label("1.  Mark the maximum and minimum.",48f,204f,16f)
                label("2.  Sketch the derivative on the board.",48f,165f,16f)
            }
            pdf.save(file)
        }
        return file
    }

    @Test fun switchFocusThenEraseOnlyInsideEachPane() {
        val vm=ui.runOnIdle { ViewModelProvider(ui.activity)[Workspace::class.java] }
        val root=ui.activity.window.decorView
        fun sheets():List<SheetView> {
            val result=mutableListOf<SheetView>()
            fun collect(v:View) {
                if(v is SheetView) result.add(v)
                else if(v is ViewGroup) for(i in 0 until v.childCount) collect(v.getChildAt(i))
            }
            collect(root)
            return result.sortedBy { v->IntArray(2).also { v.getLocationInWindow(it) }[0] }
        }
        fun settle(done:()->Boolean) {
            repeat(320) {
                org.robolectric.Shadows.shadowOf(android.os.Looper.getMainLooper()).idle()
                ui.waitForIdle()
                if(!vm.busy.value && done()) return
                Thread.sleep(15)
            }
            fail("双栏输入等待超时 ${vm.message.value} ${vm.session.value?.state?.value} ${vm.secondary.value?.state?.value}")
        }
        settle { true }
        val source=lesson()
        ui.runOnIdle { vm.import(Uri.fromFile(source),null) }
        settle { vm.session.value?.state?.value?.busy==false }
        val pdf=requireNotNull(vm.session.value)
        ui.runOnIdle { vm.newBoard(pdf.doc,"导数图像") }
        settle { vm.secondary.value?.state?.value?.busy==false && sheets().size==2 && sheets().all { it.width>0 } }
        val board=requireNotNull(vm.secondary.value)
        ui.onNodeWithContentDescription("拖动调整分栏").assertExists()
        val (left,right)=sheets()
        var time=1000L
        fun draw(sheet:SheetView,points:List<Pair<Int,Int>>) {
            ui.runOnIdle {
                val down=time
                val tool=MotionEvent.PointerProperties().apply { id=1;toolType=MotionEvent.TOOL_TYPE_STYLUS }
                for((i,p) in points.withIndex()) {
                    time+=12
                    val action=when(i) {
                        0 -> MotionEvent.ACTION_DOWN
                        points.lastIndex -> MotionEvent.ACTION_UP
                        else -> MotionEvent.ACTION_MOVE
                    }
                    val pos=MotionEvent.PointerCoords().apply {
                        x=sheet.width/2f+p.first;y=sheet.height/2f+p.second;pressure=.78f
                    }
                    val e=MotionEvent.obtain(down,time,action,1,arrayOf(tool),arrayOf(pos),0,0,
                        1f,1f,0,0,InputDevice.SOURCE_STYLUS,0)
                    try { assertTrue(sheet.dispatchTouchEvent(e)) } finally { e.recycle() }
                }
            }
            settle { !pdf.state.value.busy && !board.state.value.busy }
        }
        ui.runOnIdle { vm.switchTool(Pen.MARKER) }
        settle { left.brush.pen==Pen.MARKER }
        draw(left,listOf(-217 to -204, -120 to -204, 4 to -204))
        assertEquals(pdf.doc.id,vm.activeId.value)
        ui.runOnIdle { vm.switchTool(Pen.BALL) }
        settle { right.brush.pen==Pen.BALL }
        draw(right,listOf(-226 to 0,226 to 0))
        draw(right,listOf(-200 to -150,-200 to 150))
        draw(right,(0..100).map { -200+4*it to (-100*cos(it*Math.PI/50)).roundToInt() })
        assertEquals(board.doc.id,vm.activeId.value)
        assertEquals(3,board.space.size)
        assertEquals(1,pdf.space.size)
        // First draw schedules the real PDF tile worker. Wait for both the upper
        // title and the lower exercises to be visible before saving the frame.
        val bitmap=Bitmap.createBitmap(root.width,root.height,Bitmap.Config.ARGB_8888)
        val pixels=IntArray(bitmap.width*bitmap.height)
        fun hasInk(left:Int,right:Int,top:Int,bottom:Int):Boolean {
            var count=0
            for(y in top until bottom) for(x in left until right) {
                val color=pixels[y*bitmap.width+x]
                if((color and 255) - (color ushr 16 and 255)>30 && ++count>30) return true
            }
            return false
        }
        settle {
            root.draw(Canvas(bitmap))
            bitmap.getPixels(pixels,0,bitmap.width,0,0,bitmap.width,bitmap.height)
            hasInk(58,270,100,195) && hasInk(280,480,155,285) &&
                hasInk(58,270,330,450) && hasInk(320,510,400,510) &&
                hasInk(58,270,594,666) && hasInk(300,510,594,666)
        }
        ui.runOnIdle {
            val out=File("build/verification/split-editor.png")
            out.parentFile!!.mkdirs()
            out.outputStream().use { assertTrue(bitmap.compress(Bitmap.CompressFormat.PNG,100,it)) }
            bitmap.recycle()
        }
        ui.onNodeWithContentDescription("整笔擦除").performScrollTo().performClick()
        settle { left.brush.erase && right.brush.erase }
        draw(left,listOf(-100 to -225,-100 to -140))
        assertEquals(pdf.doc.id,vm.activeId.value)
        assertEquals(0,pdf.space.size)
        assertEquals(3,board.space.size)
        draw(right,listOf(0 to 68,0 to 132))
        assertEquals(board.doc.id,vm.activeId.value)
        assertEquals(2,board.space.size)
        ui.onNodeWithContentDescription("撤销").performScrollTo().performClick()
        settle { !board.state.value.busy && board.space.size==3 }
        assertEquals(0,pdf.space.size)
        ui.runOnIdle { vm.leave() }
        settle { vm.session.value==null }
    }
}
