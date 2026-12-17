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
import java.io.ByteArrayOutputStream

@RunWith(RobolectricTestRunner::class)
@Config(sdk=[34])
@SQLiteMode(SQLiteMode.Mode.NATIVE)
class ArchiveTest {
    @Test fun mergeCopiesAndRejectDamagedBackups()=runBlocking {
        val ctx=ApplicationProvider.getApplicationContext<Context>()
        val name=uid()
        val db=Library.open(ctx,name)
        try {
            val dao=db.catalog()
            val folder=Folder(name="数学")
            dao.folder(folder)
            val tag=Tag(name="复习")
            dao.tag(tag)
            val d=Document(name="第一章",kind=Kind.BOARD,folder=folder.id,favorite=true)
            dao.create(d)
            dao.create(Document(name="废纸",kind=Kind.NOTE,trash=true))
            dao.assign(Membership(d.id,tag.id))
            val stroke=Stroke(uid(),Tip(Pen.FOUNTAIN,123,1.7f),listOf(Dot(-30.0,28.5)))
            dao.record(Edit(token=uid(),doc=d.id,page=0,draw=true,ids=stroke.id),
                InkRow(stroke.id,d.id,0,stroke.bounds,InkCodec.encode(stroke)))
            dao.record(Edit(token=uid(),doc=d.id,page=0,draw=false,ids=stroke.id),null)
            dao.step(dao.undoTop(d.id,0)!!,true)
            dao.camera(CameraRow(d.id,0,Pose(76.0,59.0,2.0)))
            val archive=Archive(ctx,db)
            val bytes=ByteArrayOutputStream().also { assertEquals(2,archive.save(it)) }.toByteArray()
            assertEquals(2,archive.restore(bytes.inputStream()))
            val docs=dao.documents().first()
            assertEquals(4,docs.size)
            assertEquals(2,docs.count { it.trash })
            val copy=docs.single { !it.trash && it.id!=d.id }
            assertTrue(copy.favorite)
            assertNotEquals(d.folder,copy.folder)
            assertEquals(2.0,dao.camera(copy.id,0)?.pose?.zoom)
            assertEquals(1,dao.tags().first().size)
            assertTrue(Membership(copy.id,tag.id) in dao.memberships().first())
            val ink=dao.inkBatch(copy.id,0).single()
            assertNotEquals(ink.id,stroke.id)
            assertTrue(ink.visible)
            assertEquals(stroke.points,InkCodec.decode(ink.id,ink.data).points)
            dao.step(dao.redoTop(copy.id,0)!!,false)
            assertFalse(dao.inkBatch(copy.id,0).single().visible)
            assertTrue(dao.inkBatch(d.id,0).single().visible)
            val corrupt=bytes.clone()
            corrupt[corrupt.lastIndex]=(corrupt.last().toInt() xor 1).toByte()
            val folderCount=dao.folders().first().size
            for (bad in listOf(bytes.copyOf(bytes.size-3),corrupt,bytes+1,byteArrayOf(0,1))) {
                assertTrue(runCatching { archive.restore(bad.inputStream()) }.isFailure)
                assertEquals(folderCount,dao.folders().first().size)
                assertEquals(4,dao.documents().first().size)
            }
            val project=ByteArrayOutputStream()
            assertEquals(1,archive.save(project,d.id))
            assertEquals(1,archive.restore(project.toByteArray().inputStream()))
            assertEquals(5,dao.documents().first().size)
        } finally { db.close();ctx.deleteDatabase(name) }
    }
}
