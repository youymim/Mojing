package cn.mojing

import android.content.Context
import androidx.test.core.app.ApplicationProvider
import cn.mojing.core.*
import cn.mojing.data.*
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.runBlocking
import org.junit.Assert.*
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.*
import java.io.*

@RunWith(RobolectricTestRunner::class)
@Config(sdk=[34])
@SQLiteMode(SQLiteMode.Mode.NATIVE)
@GraphicsMode(GraphicsMode.Mode.NATIVE)
class RecognitionTest {
    private val app get()=ApplicationProvider.getApplicationContext<Context>()
    private val tip=Tip(Pen.BALL,-1,2f)
    private fun sample(offset:Double)=Stroke(uid(),tip,List(16) { Dot(it*2+offset,it*2.0) })
    @Test fun correctionResumeInvalidationAndBackup()=runBlocking {
        val lib=Library.open(app,uid())
        val fresh=Library.open(app,uid())
        try {
            val dao=lib.catalog()
            val d=Document(name="离线样本",kind=Kind.BOARD)
            dao.create(d)
            val s=sample(-100.0)
            dao.record(Edit(token=uid(),doc=d.id,page=0,draw=true,ids=s.id),s.row(d.id,0))
            var calls=0
            val worker=IndexWorker(app,lib,Recognizer { _,_->calls++;emptyList() })
            assertTrue(worker.index(d,0,null))
            assertFalse(worker.index(d,0,null))
            assertEquals(1,calls)
            val hit=dao.lookup("","").first().single()
            assertEquals(TextBlock.HAND,hit.type)
            assertEquals(1,dao.correct(hit.id,"斜线"))
            val saved=dao.lookup(d.id,"斜线").first().single()
            val trace=penTrace(listOf(sample(355.0)),sample(355.0).bounds)
            assertEquals("斜线",nearestLabel(trace,listOf(saved)))
            assertNull(nearestLabel(trace,listOf(saved,saved.copy(value="另一个"))))
            val out=ByteArrayOutputStream()
            Archive(app,lib).save(out)
            Archive(app,fresh).restore(out.toByteArray().inputStream())
            val other=fresh.catalog().documents().first().single()
            assertTrue(fresh.catalog().lookup("","").first().isEmpty())
            IndexWorker(app,fresh,Recognizer { _,_->emptyList() }).index(other,0,null)
            assertEquals("斜线",fresh.catalog().lookup(other.id,"").first().single().value)
            dao.step(requireNotNull(dao.undoTop(d.id,0)),true)
            assertTrue(dao.lookup(d.id,"").first().isEmpty())
            assertTrue(worker.index(d,0,null))
            assertFalse(dao.inkBatch(d.id,0).single().visible)
            dao.dropText(d.id)
            assertTrue(dao.proofs(d.id,0).isEmpty())
        } finally { lib.close();fresh.close() }
    }
    @Test fun wordBoxesSelectionAndReadingOrder() {
        val rows=words("doc",4,TextBlock.SCAN,"scan",listOf(
            OcrWord("本地",91,Box(4.0,8.0,40.0,28.0),1),
            OcrWord("识别",90,Box(42.0,8.0,82.0,28.0),1),
            OcrWord("Word",80,Box(4.0,40.0,82.0,60.0),2)
        )) { x,y->Dot(x/2,y/2) }
        val layout=scanLayout(4,rows)
        assertEquals("本地识别\nWord",layout.text)
        assertEquals(Box(21.0,4.0,41.0,14.0),layout.matches("识别").first().first.bounds)
        assertEquals(4,layout.matches("word").first().first.page)
        assertEquals(90,rows.first().score)
        assertEquals(4,layout.passage(0..1).stroke(uid(),MarkStyle.HIGHLIGHT,-1).points.size)
    }
    @Test fun reliableNativePageBypassesRecognizer()=runBlocking {
        val lib=Library.open(app,uid())
        val d=Document(name="教材",kind=Kind.PDF,pages=4)
        val dao=lib.catalog()
        val target=Originals(app,dao).file(d.id)
        target.parentFile!!.mkdirs()
        File("src/androidTest/assets/rotations.pdf").copyTo(target)
        try {
            dao.create(d)
            val worker=IndexWorker(app,lib,Recognizer { _,_->error("原生文字页不应栅格识别") })
            worker.index(d,0,dao.plan(d))
            assertTrue(dao.lookup("","Mojing").first().isNotEmpty())
            dao.setTrash(d.id,true)
            assertTrue(dao.lookup("","Mojing").first().isEmpty())
        } finally { target.delete();lib.close() }
        Unit
    }
}
