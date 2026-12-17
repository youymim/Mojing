package cn.mojing

import android.content.Context
import android.os.Looper
import androidx.test.core.app.ApplicationProvider
import cn.mojing.core.*
import cn.mojing.data.*
import cn.mojing.editor.*
import kotlinx.coroutines.*
import kotlinx.coroutines.flow.first
import org.junit.*
import org.junit.Assert.*
import org.junit.runner.RunWith
import org.robolectric.*
import org.robolectric.annotation.*
import java.io.ByteArrayOutputStream

@RunWith(RobolectricTestRunner::class)
@Config(sdk=[34])
@SQLiteMode(SQLiteMode.Mode.NATIVE)
class LayerTest {
    @Test fun orderVisibilityLockHistoryDuplicationAndRestore() {
        val ctx=ApplicationProvider.getApplicationContext<Context>()
        val name=uid()
        val db=Library.open(ctx,name)
        val scope=CoroutineScope(SupervisorJob()+Dispatchers.Main)
        val page=Document(name="习题",kind=Kind.BOARD)
        val dao=db.catalog()
        val session=Session(page,null,dao,scope,0,0,null)
        val view=Box(-50.0,-50.0,50.0,50.0)
        fun drain() {
            repeat(500) {
                Shadows.shadowOf(Looper.getMainLooper()).idle()
                val s=session.state.value
                assertNull(s.error)
                if(!s.busy) return
                Thread.sleep(10)
            }
            fail("timeout "+session.state.value)
        }
        fun sample(x:Double)=Stroke(uid(),Tip(Pen.FOUNTAIN,0xff1255bb.toInt(),2f),listOf(Dot(x,10.0)))
        try {
            runBlocking { dao.create(page) }
            session.request(view)
            drain()
            val ink=sample(2.0)
            session.draw(ink)
            drain()
            val base=Layer(page.id,active=false)
            val work=Layer(page.id,uid(),"推导",1)
            session.updateLayers(listOf(base,work))
            drain()
            assertEquals(1,session.below.size)
            assertEquals(0,session.space.size)
            assertFalse(session.state.value.undo)
            session.draw(sample(3.0))
            drain()
            session.history(true)
            drain()
            assertEquals(0,session.space.size)
            assertEquals(1,session.below.size)
            session.updateLayers(listOf(work.copy(active=false),base.copy(active=true,locked=true)))
            drain()
            session.draw(sample(11.0))
            session.erase(setOf(ink.id))
            session.history(true)
            drain()
            assertEquals(listOf(ink),session.space.query(view))
            val old=work.copy(rank=0)
            val hidden=base.copy(rank=1,shown=false)
            session.updateLayers(listOf(old,hidden))
            drain()
            assertEquals(0,session.above.size)
            assertTrue(session.state.value.redo)
            session.history(false)
            drain()
            assertEquals(1,session.space.size)
            val copy=Layer(page.id,uid(),"复习",1)
            session.updateLayers(listOf(old.copy(active=false),copy,hidden.copy(shown=true)),old.id)
            drain()
            assertEquals(listOf(ink),session.above.query(view))
            val duplicate=session.space.query(view).single()
            val source=session.below.query(view).single()
            assertNotEquals(source.id,duplicate.id)
            assertEquals(source.points,duplicate.points)
            session.erase(setOf(duplicate.id))
            drain()
            assertEquals(1,session.below.size)
            assertEquals(0,session.space.size)
            runBlocking {
                val archive=Archive(ctx,db)
                val out=ByteArrayOutputStream()
                assertEquals(1,archive.save(out,page.id))
                assertEquals(1,archive.restore(out.toByteArray().inputStream()))
                val restored=dao.documents().first().single { it.id!=page.id }
                assertEquals(session.layers.value.map { it.copy(doc=restored.id) },dao.layers(restored.id))
                val top=dao.undoTop(restored.id,0,copy.id)!!
                dao.step(top,true)
                assertEquals(3,dao.region(restored.id,0,-20.0,-20.0,20.0,20.0).size)
                assertEquals(2,dao.region(page.id,0,-20.0,-20.0,20.0,20.0).size)
            }
        } finally { scope.cancel(); db.close(); ctx.deleteDatabase(name) }
    }
}
