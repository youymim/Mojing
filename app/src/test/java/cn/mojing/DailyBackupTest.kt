package cn.mojing

import android.content.Context
import android.net.Uri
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
import java.time.*

@RunWith(RobolectricTestRunner::class)
@Config(sdk=[34])
@SQLiteMode(SQLiteMode.Mode.NATIVE)
class DailyBackupTest {
    @Test fun calendarGateUsesLocalMidnight() {
        val zone=ZoneId.of("Asia/Shanghai")
        val before=Instant.parse("2026-04-03T15:59:58Z").toEpochMilli()
        val enabled=BackupLocation("content://local/tree/notes",before)
        assertFalse(BackupLocation().due(before,zone))
        assertTrue(enabled.copy(verifiedAt=0).due(before,zone))
        assertFalse(enabled.due(before+1700,zone))
        assertTrue(enabled.due(before+2000,zone))
    }

    @Test fun persistFolderAndLastVerification()=runBlocking {
        val ctx=ApplicationProvider.getApplicationContext<Context>()
        val store=PreferencesStore(ctx)
        val location=BackupLocation("content://local/tree/notes",54321L)
        assertEquals(BackupLocation(),store.options.first().backup)
        store.backup(location)
        store.last("sheet","second")
        assertEquals(location,PreferencesStore(ctx).options.first().backup)
        store.backup(BackupLocation())
        assertEquals(BackupLocation(),store.options.first().backup)
        assertEquals("sheet",store.options.first().last)
    }

    private class Folder(private val dir:File):BackupFolder {
        var failure=""
        private fun path(file:Uri)=File(requireNotNull(file.path))
        override fun create(name:String):Uri {
            assertTrue(name.endsWith(".partial"))
            val temp=File(dir,name)
            check(temp.createNewFile())
            return Uri.fromFile(temp)
        }
        override fun write(file:Uri):OutputStream {
            if(failure=="write") throw IOException("存储已满")
            return path(file).outputStream()
        }
        override fun read(file:Uri):InputStream {
            if(failure=="read") throw SecurityException()
            if(failure=="corrupt") RandomAccessFile(path(file),"rw").use { it.setLength(it.length()-1) }
            return path(file).inputStream()
        }
        override fun publish(file:Uri,name:String) {
            if(failure=="rename") throw IOException()
            check(name.endsWith(".mojing"))
            check(path(file).renameTo(File(dir,name)))
        }
        override fun discard(file:Uri) { check(path(file).delete()) }
    }

    @Test fun verifyBytesBeforePublicationAndRestore()=runBlocking {
        val ctx=ApplicationProvider.getApplicationContext<Context>()
        val dir=File(ctx.cacheDir,uid()).apply { check(mkdir()) }
        val folder=Folder(dir)
        val dbName=uid()
        val db=Library.open(ctx,dbName)
        try {
            val source=Document(name="课堂推导",kind=Kind.BOARD)
            val dao=db.catalog()
            dao.create(source)
            val s=Stroke(uid(),Tip(Pen.BALL,123,1.2f),listOf(Dot(-3.0,20.0)))
            dao.record(Edit(token=uid(),doc=source.id,page=0,draw=true,ids=s.id),
                InkRow(s.id,source.id,0,s.bounds,InkCodec.encode(s)))
            val archive=Archive(ctx,db)
            val job=DailyBackup(archive)
            var verified=false
            assertEquals(1,job.save(folder) { verified=true })
            assertTrue(verified)
            val first=dir.listFiles()!!.single()
            val original=first.readBytes()
            for (failure in listOf("write","corrupt","read","rename")) {
                folder.failure=failure
                assertTrue(runCatching { job.save(folder) }.isFailure)
                assertEquals(first,dir.listFiles()!!.single())
                assertArrayEquals(original,first.readBytes())
            }
            folder.failure=""
            assertEquals(1,job.save(folder))
            assertEquals(2,dir.listFiles()!!.size)
            first.inputStream().use { assertEquals(1,archive.restore(it)) }
            val restored=dao.documents().first().single { it.id!=source.id }
            assertArrayEquals(InkCodec.encode(s),dao.inkBatch(restored.id,0).single().data)
        } finally {
            db.close()
            ctx.deleteDatabase(dbName)
            dir.deleteRecursively()
        }
    }
}
