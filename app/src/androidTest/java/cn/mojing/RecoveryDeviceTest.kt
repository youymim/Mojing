package cn.mojing

import android.app.Application
import android.net.Uri
import androidx.test.ext.junit.runners.AndroidJUnit4
import androidx.test.platform.app.InstrumentationRegistry
import cn.mojing.core.*
import cn.mojing.data.*
import cn.mojing.editor.Session
import java.io.File
import kotlinx.coroutines.*
import kotlinx.coroutines.flow.first
import org.junit.*
import org.junit.Assert.*
import org.junit.runner.RunWith

/**
 * For disposable test devices only. The seed run is deliberately force-stopped by the host
 * after observing COMMITTED. No user documents are edited. A new process checks the commits.
 */
@RunWith(AndroidJUnit4::class)
class RecoveryDeviceTest {
    @Test fun linkedDocumentRecovery() {
        val mode=InstrumentationRegistry.getArguments().getString("mojingRecovery")
        Assume.assumeTrue("Requires a disposable test device and the recovery driver", mode=="seed" || mode=="verify")
        val runner=InstrumentationRegistry.getInstrumentation()
        val app=runner.targetContext.applicationContext as Application
        runBlocking {
            val vm=withContext(Dispatchers.Main) { Workspace(app) }
            suspend fun settled() {
                withTimeout(180000) { vm.busy.first { !it } }
                assertNull(vm.message.value)
            }
            suspend fun action(block:()->Unit) {
                withContext(Dispatchers.Main) { block() }
                settled()
            }
            suspend fun read(s:Session,area:Box) {
                withContext(Dispatchers.Main) { s.request(area, true) }
                val state=withTimeout(180000) {s.state.first { !it.busy || it.error!=null }}
                assertNull(state.error)
            }
            val pdfArea=Box(0.0,0.0,600.0,800.0)
            val boardArea=Box(-500.0,-400.0,500.0,400.0)
            val pdfPose=Pose(300.0,400.0,1.0)
            val boardPose=Pose(0.0,0.0,1.0)
            settled()
            if(mode=="seed") {
                assertNull("Run only on a fresh, disposable installation",vm.session.value)
                val input=File(app.cacheDir,"几何习题.pdf")
                try {
                    runner.context.assets.open("geometry.pdf").use { stream ->
                        input.outputStream().use { out -> stream.copyTo(out) }
                    }
                    action { vm.import(Uri.fromFile(input),null) }
                } finally { input.delete() }
                assertEquals(1001,vm.session.value!!.doc.pages)
                for(page in listOf(499,1,1000)) {
                    action { vm.page(page) }
                    withTimeout(180000) { vm.session.value!!.currentPage.first { it==page } }
                }
                val source=vm.session.value!!.doc
                action { vm.newBoard(source,"几何推导") }
                val pdf=vm.session.value!!
                val board=vm.secondary.value!!
                val clip=Excerpt(pdf=pdf.doc.id,board=board.doc.id,title=pdf.doc.name,page=1000,
                    crop=Box(180.0,320.0,420.0,480.0),x=-140.0,y=-150.0,width=280.0)
                val pen=Tip(Pen.FOUNTAIN,0xff365f96.toInt(),3.5f)
                withContext(Dispatchers.Main) {
                    pdf.draw(Stroke(uid(),pen,listOf(Dot(268.0,404.0),Dot(294.0,425.0),Dot(340.0,370.0))))
                    board.draw(Stroke(uid(),pen,listOf(Dot(-90.0,110.0),Dot(-20.0,145.0),Dot(85.0,87.0))))
                    vm.insert(clip)
                    pdf.moved(pdfPose)
                    board.moved(boardPose)
                    vm.flush()
                }
                read(pdf,pdfArea)
                read(board,boardArea)
                action { vm.jumpTo(clip,true) }
                assertEquals(clip.crop,vm.locate.value?.area)
                action { vm.jumpTo(clip,false) }
                assertEquals(clip.bounds,vm.locate.value?.area)
            }
            val pdf=requireNotNull(vm.session.value)
            val board=requireNotNull(vm.secondary.value)
            read(pdf,pdfArea)
            read(board,boardArea)
            assertEquals(1000,pdf.page)
            assertEquals(1001,pdf.doc.pages)
            assertEquals(pdfPose,pdf.pose)
            assertEquals(boardPose,board.pose)
            assertEquals(268.0,pdf.space.query(pdfArea).single().points.first().x,0.0)
            val items=board.space.query(boardArea)
            assertEquals(2,items.size)
            assertEquals(-90.0,items.single { it.card==null }.points.first().x,0.0)
            val card=items.single { it.card?.kind==CardKind.CLIP }
            val clip=withTimeout(180000) { vm.excerpts.first { all -> all.any { it.pdf==pdf.doc.id } } }
                .single { it.pdf==pdf.doc.id }
            assertEquals(clip.id,card.item.key)
            assertEquals(board.doc.id,clip.board)
            assertEquals(1000,clip.page)
            assertEquals(Box(180.0,320.0,420.0,480.0),clip.crop)
            if(mode=="seed") {
                runner.sendStatus(2,android.os.Bundle().apply { putString("stream","MOJING_COMMITTED\n") })
                delay(180000)
                fail("The test driver did not terminate the app")
            }
        }
    }
}
