package cn.mojing

import android.content.Context
import androidx.test.core.app.ApplicationProvider
import cn.mojing.core.*
import cn.mojing.data.*
import java.io.*
import java.security.MessageDigest
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.runBlocking
import org.junit.Assert.*
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.*

@RunWith(RobolectricTestRunner::class)
@Config(sdk=[34])
@SQLiteMode(SQLiteMode.Mode.NATIVE)
class GroupStorageTest {
    private val ctx get()=ApplicationProvider.getApplicationContext<Context>()
    private fun sample(id:String,x:Double)=Stroke(id,Tip(Pen.BALL,123,2f),listOf(Dot(x,4.0)))
    private fun Stroke.row()=InkRow(id,"d",0,bounds,InkCodec.encode(this))

    @Test fun atomicMoveRollbackReopenAndArchive()=runBlocking {
        val name=uid()
        var db=Library.open(ctx,name)
        try {
            val dao=db.catalog()
            dao.create(Document("d","几何",Kind.BOARD))
            val before=listOf(sample("a",20.0),sample("b",40.0))
            before.forEach { dao.record(Edit(token=uid(),doc="d",page=0,draw=true,ids=it.id),it.row()) }
            val moved=listOf(sample("c",45.0),sample("e",65.0))
            val edit=Edit(token=uid(),doc="d",page=0,draw=true,ids="c,e",priorIds="a,b")
            suspend fun visible(doc:String="d")=db.catalog().region(doc,0,-10.0,-10.0,100.0,100.0)
                .map { InkCodec.decode(it.id,it.data).points.single().x }
            assertTrue(runCatching {
                dao.recordGroup(edit.copy(ids="c,a"),listOf(moved[0].row(),before[0].row()))
            }.isFailure)
            assertEquals(listOf(20.0,40.0),visible())
            dao.recordGroup(edit,moved.map { it.row() })
            dao.recordGroup(edit,moved.map { it.row() })
            assertEquals(listOf(45.0,65.0),visible())
            db.close()
            db=Library.open(ctx,name)
            val reopened=db.catalog()
            reopened.step(reopened.undoTop("d",0)!!,true)
            assertEquals(listOf(20.0,40.0),visible())
            val archive=Archive(ctx,db)
            val out=ByteArrayOutputStream()
            archive.save(out)
            assertEquals(1,archive.restore(out.toByteArray().inputStream()))
            val restored=reopened.documents().first().single { it.id!="d" }.id
            assertEquals(listOf(20.0,40.0),visible(restored))
            reopened.step(reopened.redoTop(restored,0)!!,false)
            assertEquals(listOf(45.0,65.0),visible(restored))
            assertEquals(listOf(20.0,40.0),visible())
            val paste=listOf(sample("y",3.0),sample("z",4.0))
            reopened.recordGroup(edit.copy(token=uid(),ids="y,z",priorIds=""),paste.map { it.row() })
            assertNull(reopened.redoTop("d",0))
            assertEquals(4,visible().size)
            reopened.step(reopened.undoTop("d",0)!!,true)
            assertEquals(2,visible().size)
        } finally { db.close();ctx.deleteDatabase(name) }
    }

    @Test fun oldArchiveRetainsOriginalHistory()=runBlocking {
        val name=uid()
        val db=Library.open(ctx,name)
        try {
            val bytes=ByteArrayOutputStream()
            val ink=InkCodec.encode(sample("x",11.0))
            with(DataOutputStream(bytes)) {
                writeUTF("MOJING-ARCHIVE"); writeInt(1)
                writeInt(0); writeInt(0); writeInt(1)
                writeUTF("d"); writeUTF("老笔记"); writeUTF("BOARD"); writeUTF("")
                writeInt(1); writeInt(0); writeLong(1); repeat(3) { writeBoolean(false) }; writeUTF("DOTS")
                writeInt(0)
                writeInt(1); writeUTF("x"); writeInt(0); writeBoolean(true); writeInt(ink.size); write(ink); writeInt(0)
                writeInt(1); writeInt(0); writeBoolean(true); writeBoolean(false); writeLong(1)
                writeInt(1); writeByte('x'.code); writeInt(0)
                repeat(3) { writeInt(0) }
            }
            bytes.write(MessageDigest.getInstance("SHA-256").digest(bytes.toByteArray()))
            assertEquals(1,Archive(ctx,db).restore(bytes.toByteArray().inputStream()))
            val dao=db.catalog()
            val doc=dao.documents().first().single()
            assertEquals("老笔记",doc.name)
            val top=dao.undoTop(doc.id,0)!!
            assertTrue(top.priorIds.isEmpty())
            dao.step(top,true)
            assertTrue(dao.markedPages(doc.id).isEmpty())
        } finally { db.close();ctx.deleteDatabase(name) }
    }
}
