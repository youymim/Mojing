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
    @Test fun restoreLegacyNoteAndRejectInvalidBookmark()=runBlocking {
        val ctx=ApplicationProvider.getApplicationContext<Context>()
        val name=uid()
        val db=Library.open(ctx,name)
        // A one-note snapshot in the old binary layout, independent of the current writer.
        fun snapshot(format:Int,invalid:Boolean=false):ByteArray {
            val bytes=ByteArrayOutputStream()
            java.io.DataOutputStream(bytes).use {
                with(it) {
                    writeUTF("MOJING-ARCHIVE");writeInt(format)
                    writeInt(0);writeInt(0);writeInt(1)
                    writeUTF("doc");writeUTF("代数");writeUTF("NOTE");writeUTF("")
                    writeInt(1);writeInt(0);writeLong(1)
                    repeat(3) { writeBoolean(false) }
                    writeUTF("LINES")
                    if(format>=3) {
                        writeInt(1);writeUTF("base");writeUTF("底稿")
                        writeBoolean(true);writeBoolean(false);writeBoolean(true)
                    }
                    writeInt(1);writeInt(0);writeDouble(-3.5);writeDouble(45.0);writeDouble(2.0)
                    if(format>=4) {
                        writeInt(1);writeUTF("旧位置");writeDouble(0.0);writeDouble(0.0);writeDouble(if(invalid) 49.0 else 1.0)
                    }
                    repeat(5) { writeInt(0) }
                }
            }
            val body=bytes.toByteArray()
            return body+java.security.MessageDigest.getInstance("SHA-256").digest(body)
        }
        try {
            val archive=Archive(ctx,db)
            val dao=db.catalog()
            for(format in 1..3) assertEquals(1,archive.restore(snapshot(format).inputStream()))
            assertTrue(runCatching { archive.restore(snapshot(4,true).inputStream()) }.exceptionOrNull() is IllegalArgumentException)
            val docs=dao.documents().first()
            assertEquals(3,docs.size)
            for(doc in docs) {
                assertTrue(dao.bookmarks(doc.id).first().isEmpty())
                assertEquals(Pose(-3.5,45.0,2.0),dao.camera(doc.id,0)?.pose)
            }
            assertEquals(1,archive.restore(snapshot(4).inputStream()))
            val added=dao.documents().first().single { it !in docs }
            assertEquals("旧位置",dao.bookmarks(added.id).first().single().name)
            assertEquals(1,archive.restore(snapshot(5).inputStream()))
            assertEquals(1,archive.restore(snapshot(6).inputStream()))
        } finally { db.close();ctx.deleteDatabase(name) }
    }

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
            val first=Bookmark(d.id,"第一题",Pose(-9.8e9,8.1e9,.08))
            val second=Bookmark(d.id,"结论",Pose(97.25,-66.5,48.0))
            dao.putBookmark(first)
            dao.putBookmark(second)
            fun assertCopy(marks:List<Bookmark>,id:String) {
                assertEquals(listOf(second,first).map { it.name to it.pose },marks.map { it.name to it.pose })
                assertTrue(marks.all { it.doc==id && it.id!=first.id && it.id!=second.id })
            }
            val archive=Archive(ctx,db)
            val bytes=ByteArrayOutputStream().also { assertEquals(2,archive.save(it)) }.toByteArray()
            assertEquals(2,archive.restore(bytes.inputStream()))
            val docs=dao.documents().first()
            assertEquals(4,docs.size)
            assertEquals(2,docs.count { it.trash })
            val copy=docs.single { !it.trash && it.id!=d.id }
            val restored=dao.bookmarks(copy.id).first()
            assertCopy(restored,copy.id)
            dao.deleteBookmark(restored.first())
            assertEquals(listOf(second,first),dao.bookmarks(d.id).first())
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
            val projectId=dao.documents().first().single { it.name==d.name && it.id!=d.id && it.id!=copy.id }.id
            assertCopy(dao.bookmarks(projectId).first(),projectId)
        } finally { db.close();ctx.deleteDatabase(name) }
    }
}
