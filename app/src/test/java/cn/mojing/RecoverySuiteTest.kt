package cn.mojing

import android.content.Context
import android.net.Uri
import androidx.test.core.app.ApplicationProvider
import cn.mojing.core.*
import cn.mojing.data.*
import kotlinx.coroutines.*
import kotlinx.coroutines.flow.first
import org.junit.*
import org.junit.Assert.*
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.*
import java.io.*
import javax.crypto.spec.SecretKeySpec

@RunWith(RobolectricTestRunner::class)
@Config(sdk=[34])
@SQLiteMode(SQLiteMode.Mode.NATIVE)
@GraphicsMode(GraphicsMode.Mode.NATIVE)
class RecoverySuiteTest {
    private val ctx get()=ApplicationProvider.getApplicationContext<Context>()
    private fun checkDb(block:suspend (Library,Catalog)->Unit)=runBlocking {
        val name=uid()
        val db=Library.open(ctx,name)
        try { block(db,db.catalog()) } finally { db.close();ctx.deleteDatabase(name) }
    }
    private fun line()=Stroke(uid(),Tip(Pen.BALL,-123,3f),listOf(Dot(1.0,1.0),Dot(48.0,36.0)))

    @Test fun damagedFileIsNotRecreated()=runBlocking {
        val name=uid()
        val file=ctx.getDatabasePath(name)
        file.parentFile!!.mkdirs()
        val payload=ByteArray(8192) { 27 }
        file.writeBytes(payload)
        val db=Library.open(ctx,name)
        try {
            assertTrue(runCatching { db.catalog().find("x") }.isFailure)
            assertArrayEquals(payload,file.readBytes())
        } finally { db.close();ctx.deleteDatabase(name) }
        Unit
    }

    @Test fun cueAndPartialEraseRecoverTogether()=checkDb { _,dao->
        val d=Document(name="恢复样本",kind=Kind.BOARD)
        dao.create(d)
        val journal=StrokeJournal(ctx)
        val s=line()
        val track=StudyItem(doc=d.id,page=0,area=s.bounds,kind=TRACK,title="时间轴")
        dao.insertStudy(track)
        val op=Edit(token=uid(),doc=d.id,page=0,draw=true,ids=s.id)
        val row=s.row(d.id,0).copy(zIndex=23,bundle="group")
        val saved=journal.stage(op,listOf(row),CueTime(track.id,317,912))
        val bytes=saved.readBytes()
        val id=uid()
        val replace=op.copy(ids=id,token=uid(),priorIds=s.id,cut=true)
        journal.stage(replace,listOf(row.copy(id=id)))
        assertEquals(2,journal.replay(dao))
        assertNull(dao.annotation(d.id,s.id))
        val cue=dao.cues(track.id,0).single()
        assertEquals(317L,cue.at)
        val current=dao.timedRows(d.id,listOf(cue.title)).single()
        assertEquals(id,current.id)
        assertEquals(23L,current.zIndex)
        assertEquals("group",current.bundle)
        saved.writeBytes(bytes)
        journal.replay(dao)
        assertEquals(1,dao.cues(track.id,0).size)
        journal.stage(op.copy(ids=id,token=uid(),draw=false),emptyList())
        journal.replay(dao)
        assertTrue(dao.timedRows(d.id,listOf(cue.title)).isEmpty())
        dao.step(dao.undoTop(d.id,0)!!,true)
        assertEquals(id,dao.timedRows(d.id,listOf(cue.title)).single().id)
        dao.step(dao.undoTop(d.id,0)!!,true)
        assertEquals(s.id,dao.timedRows(d.id,listOf(cue.title)).single().id)
    }
    @Test fun legacyPendingStrokeAndMissingBase()=checkDb { _,dao->
        val journal=StrokeJournal(ctx)
        val d=Document(name="旧版日志",kind=Kind.BOARD)
        dao.create(d)
        val s=line()
        val e=Edit(token=uid(),doc=d.id,page=0,draw=true,ids=s.id)
        val file=journal.stage(e,listOf(s.row(d.id,0)))
        val data=java.io.ByteArrayOutputStream()
        java.io.DataOutputStream(data).use {
            it.writeUTF("MJ-STROKE-1");it.writeUTF(d.id);it.writeUTF(e.token);it.writeUTF("base")
            it.writeLong(e.time);it.writeInt(1);it.writeUTF(s.id);it.writeInt(0)
            val payload=InkCodec.encode(s)
            it.writeInt(payload.size);it.write(payload)
        }
        val bytes=data.toByteArray()
        file.writeBytes(bytes+java.security.MessageDigest.getInstance("SHA-256").digest(bytes))
        assertEquals(1,journal.replay(dao))
        journal.stage(e.copy(token=uid(),draw=false,ids=uid()),emptyList())
        var rejected=0
        assertEquals(0,journal.replay(dao) { rejected++ })
        assertEquals(1,rejected)
        assertNotNull(dao.annotation(d.id,s.id))
    }
    @Test fun journalSurvivesBeforeAndAfterCommit()=checkDb { _,dao->
        assertTrue(lowStorage(20000))
        assertFalse(lowStorage(1024L*1024*1024))
        val d=Document(name="待保存",kind=Kind.BOARD)
        dao.create(d)
        val journal=StrokeJournal(ctx)
        val s=line()
        val edit=Edit(token=uid(),doc=d.id,page=0,draw=true,ids=s.id)
        val saved=journal.stage(edit,listOf(s.row(d.id,0)))
        val previous=saved.readBytes()
        assertTrue(dao.inkBatch(d.id,0).isEmpty())
        assertEquals(1,journal.replay(dao))
        saved.writeBytes(previous)
        assertEquals(1,journal.replay(dao))
        assertEquals(1,dao.historyBatch(d.id,0).size)
        assertArrayEquals(InkCodec.encode(s),dao.inkBatch(d.id,0).single().data)
        saved.writeBytes(previous.dropLast(2).toByteArray())
        assertTrue(runCatching { journal.replay(dao) }.isFailure)
        assertTrue(saved.exists())
        val next=line()
        journal.stage(edit.copy(token=uid(),ids=next.id),listOf(next.row(d.id,0)))
        var rejected=0
        assertEquals(1,journal.replay(dao) { rejected++ })
        assertEquals(1,rejected)
        assertTrue(saved.exists())
        assertEquals(2,dao.historyBatch(d.id,0).size)
        assertEquals(0,journal.replay(dao) { rejected++ })
        assertEquals(2,rejected)
        saved.delete()
    }

    @Test fun snapshotRollbackKeepsProtectionAndIndependentCopies()=checkDb { db,dao->
        val d=Document(name="物理",kind=Kind.NOTE)
        dao.create(d)
        val s=line()
        dao.record(Edit(token=uid(),doc=d.id,page=0,draw=true,ids=s.id),s.row(d.id,0))
        dao.putBookmark(Bookmark(d.id,"图一",Pose(5.0,6.0)))
        val history=Versions(ctx,db,Covers(ctx,db))
        history.capture(d,"第一稿")
        val old=history.list(d.id).single()
        assertTrue(old.preview.length()>0)
        val newer=line()
        dao.record(Edit(token=uid(),doc=d.id,page=0,draw=true,ids=newer.id),newer.row(d.id,0))
        assertEquals(1,history.restore(d,old.id,true))
        assertEquals(2,history.list(d.id).size)
        val rollback=dao.documents().first().single { !it.trash }
        assertEquals(1,dao.inkBatch(rollback.id,0).size)
        assertEquals(2,dao.inkBatch(d.id,0).size)
        assertEquals("图一",dao.bookmarks(rollback.id).first().single().name)
        assertEquals(1,history.restore(d,old.id,false))
        assertEquals(3,dao.documents().first().size)
    }

    @Test fun encryptedRecordsRequireTagAndFinalFrame()=runBlocking {
        val bytes=ByteArray(160000) { (it%119).toByte() }
        val out=ByteArrayOutputStream()
        val password="synthetic-test-only".toCharArray()
        SealedFiles.write(out,{SealedFiles.password(password,it)}) { it.write(bytes) }
        val blob=out.toByteArray()
        fun decode(data:ByteArray,secret:CharArray=password)=SealedFiles.read(data.inputStream()) {
            SealedFiles.password(secret,it)
        }.use { it.readBytes() }
        assertArrayEquals(bytes,decode(blob))
        assertTrue(runCatching { decode(blob,"wrong-test-only".toCharArray()) }.isFailure)
        assertTrue(runCatching { decode(blob.copyOf(blob.size-32)) }.isFailure)
        assertTrue(runCatching { decode(blob.clone().apply { this[80000]=this[80000].inc() }) }.isFailure)
    }

    @Test fun vaultNamesAndBodyStayEncryptedWhenKeyLost()=runBlocking {
        val device=SecretKeySpec(SealedFiles.random(32),"AES")
        val store=PrivateFolder(ctx) { device }
        val pass="isolated-test-pass"
        val secret=store.unlock(pass.toCharArray(),true)
        val name="合成保密标签"
        val message="synthetic-note-private-data"
        store.add(secret,name,true) { DataOutputStream(it).writeUTF(message) }
        val entry=store.list(store.unlock(pass.toCharArray(),false)).single()
        assertEquals(name,entry.label)
        assertEquals(message,store.open(secret,entry){DataInputStream(it).readUTF()})
        for(f in File(ctx.noBackupFilesDir,"private-v1").listFiles()!!) {
            assertFalse(f.name.contains(name))
            assertFalse(f.readBytes().decodeToString().contains(name))
            assertFalse(f.readBytes().decodeToString().contains(message))
        }
        assertTrue(runCatching { store.unlock("not-the-right-key".toCharArray(),false) }.isFailure)
        val lost=PrivateFolder(ctx) { error("unavailable") }
        assertTrue(runCatching { lost.unlock(pass.toCharArray(),false) }.isFailure)
        assertTrue(entry.file.exists())
        assertTrue(runCatching { store.recycle(secret,entry,purge=true) }.isFailure)
        store.recycle(secret,entry)
        val trashed=store.list(secret).single()
        assertTrue(trashed.recycled)
        assertTrue(runCatching { store.recycle(device,trashed,purge=true) }.isFailure)
        assertTrue(trashed.file.exists())
        store.recycle(secret,trashed)
        assertEquals(message,store.open(secret,entry){DataInputStream(it).readUTF()})
        store.recycle(secret,entry)
        store.recycle(secret,trashed,purge=true)
        assertTrue(store.list(secret).isEmpty())
        assertTrue(store.exists())
    }

    private class TestFolder:BackupFolder {
        val map=mutableMapOf<String,ByteArray>()
        var fail=false
        override fun create(name:String)=Uri.parse("content://test/"+Uri.encode(name))
        override fun files()=map.keys.associateWith { create(it) }
        override fun read(file:Uri):InputStream {
            if(fail) throw SecurityException()
            return map.getValue(file.lastPathSegment!!).inputStream()
        }
        override fun write(file:Uri)=object:ByteArrayOutputStream() {
            override fun close() { map[file.lastPathSegment!!]=toByteArray() }
        }
        override fun publish(file:Uri,name:String) { map[name]=map.remove(file.lastPathSegment!!)!! }
        override fun discard(file:Uri) { map.remove(file.lastPathSegment!!) }
    }
    @Test fun fullAndDeltaRestoreInFreshDatabase()=checkDb { db,dao->
        val d=Document(name="实验",kind=Kind.BOARD)
        dao.create(d)
        val folder=TestFolder()
        val cfg=BackupLocation("test",keep=3,incremental=true,owner=uid().replace("-",""))
        val auto=RollingBackup(ctx.cacheDir,Archive(ctx,db),folder)
        val at=1780000000000L
        assertEquals(1,auto.save(cfg,at))
        val base=auto.points().single()
        val s=line()
        dao.record(Edit(token=uid(),doc=d.id,page=0,draw=true,ids=s.id),s.row(d.id,0))
        dao.putBookmark(Bookmark(d.id,"复习",Pose(1.0,2.0)))
        assertEquals(1,auto.save(cfg,at+1))
        val delta=auto.points().first()
        assertTrue(delta.endsWith(".mjd"))
        val second=Library.open(ctx,uid())
        try {
            val target=RollingBackup(ctx.cacheDir,Archive(ctx,second),folder)
            val original=folder.map.remove(base)!!
            assertTrue(runCatching { target.restore(delta) }.isFailure)
            folder.map[base]=original.clone().apply { this[40]=this[40].inc() }
            assertTrue(runCatching { target.restore(delta) }.isFailure)
            folder.map[base]=original
            val change=folder.map.getValue(delta)
            folder.map[delta]=change.copyOf(change.size-5)
            assertTrue(runCatching { target.restore(delta) }.isFailure)
            assertTrue(second.catalog().documents().first().isEmpty())
            folder.map[delta]=change
            assertEquals(1,target.restore(delta))
            val copy=second.catalog().documents().first().single()
            assertArrayEquals(InkCodec.encode(s),second.catalog().inkBatch(copy.id,0).single().data)
            assertEquals("复习",second.catalog().bookmarks(copy.id).first().single().name)
            assertEquals(1,target.restore(delta))
            assertEquals(2,second.catalog().documents().first().size)
            assertTrue(runCatching { auto.removePoint(base,cfg.owner) }.isFailure)
            assertTrue(runCatching { auto.removePoint(delta,"wrong-owner") }.isFailure)
            assertEquals(2,folder.map.size)
            folder.fail=true
            assertTrue(runCatching { auto.save(cfg,at+2) }.isFailure)
            assertEquals(2,folder.map.size)
            folder.fail=false
            for(i in 3L..10L) auto.save(cfg,at+i)
            assertTrue(folder.map.size in 3..4)
            for(point in target.points()) assertEquals(1,target.restore(point))
            val selected=target.points().first()
            val old=folder.map.keys.toSet()
            target.removePoint(selected,cfg.owner)
            assertEquals(old-selected,folder.map.keys)
        } finally { second.close() }
    }
}
