package cn.mojing

import android.content.Context
import androidx.test.core.app.ApplicationProvider
import cn.mojing.core.*
import cn.mojing.data.*
import kotlinx.coroutines.runBlocking
import org.junit.*
import org.junit.Assert.*
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config
import org.robolectric.annotation.SQLiteMode

@RunWith(RobolectricTestRunner::class)
@Config(sdk=[34])
@SQLiteMode(SQLiteMode.Mode.NATIVE)
class StorageTest {
    private val context get() = ApplicationProvider.getApplicationContext<Context>()
    private val name = uid()
    private fun sample(id:String):InkRow {
        val stroke = Stroke(id,Tip(Pen.FOUNTAIN,123,2f),listOf(Dot(-4.0,6.0)))
        return InkRow(id,"d",1,stroke.bounds,InkCodec.encode(stroke))
    }
    @Test fun reopenHistoryAndRollback() = runBlocking {
        var lib = Library.open(context,name)
        var dao = lib.catalog()
        dao.create(Document("d","数学",Kind.PDF,pages=2))
        val op = Edit(token=uid(),doc="d",page=1,draw=true,ids="a")
        dao.record(op,sample("a"))
        dao.record(op,sample("a"))
        dao.camera(CameraRow("d",1,Pose(90.0,80.0,2.0)))
        lib.close()
        lib = Library.open(context,name)
        dao = lib.catalog()
        suspend fun visible(page:Int=1) = dao.region("d",page,-5.0,1.0,9.0,10.0)
        assertEquals(2.0,dao.camera("d",1)?.pose?.zoom)
        assertEquals("a",visible().single().id)
        assertTrue(visible(0).isEmpty())
        assertTrue(runCatching { dao.record(op.copy(token=uid(),draw=false,ids="a,missing"),null) }.isFailure)
        assertEquals(1,visible().size)
        dao.record(op.copy(token=uid(),draw=false),null)
        assertTrue(visible().isEmpty())
        dao.step(dao.undoTop("d",1)!!,true)
        assertEquals(1,visible().size)
        dao.step(dao.redoTop("d",1)!!,false)
        assertEquals(0,visible().size)
        dao.step(dao.undoTop("d",1)!!,true)
        dao.record(op.copy(token=uid(),ids="b"),sample("b"))
        assertNull(dao.redoTop("d",1))
        assertEquals(listOf("a","b"),visible().map{it.id})
        lib.close()
    }
}
