package cn.mojing

import android.app.Application
import android.content.pm.ProviderInfo
import android.database.MatrixCursor
import android.os.*
import android.provider.DocumentsContract
import android.provider.DocumentsProvider
import androidx.lifecycle.ViewModelProvider
import androidx.lifecycle.ViewModelStore
import androidx.test.core.app.ApplicationProvider
import cn.mojing.core.*
import cn.mojing.data.*
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.runBlocking
import org.junit.Assert.*
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.*
import org.robolectric.annotation.*
import java.io.File

/** Filesystem-backed provider for exercising the Android tree URI path without external storage. */
@RunWith(RobolectricTestRunner::class)
@Config(sdk=[34])
@SQLiteMode(SQLiteMode.Mode.NATIVE)
class BackupFlowTest {
    class TestDocuments:DocumentsProvider() {
        val dir by lazy { File(requireNotNull(context).cacheDir,uid()).apply { check(mkdir()) } }
        var writesAllowed=true
        override fun onCreate()=true
        private fun file(id:String):File {
            require(id.startsWith("notes/") && id.substringAfter('/').matches(Regex("[^/]+[.](partial|mojing|mjd|mje)")))
            return File(dir,id.substringAfter('/'))
        }
        override fun isChildDocument(parentDocumentId:String,documentId:String)=
            parentDocumentId=="notes" && documentId.startsWith("notes/")
        override fun createDocument(parentDocumentId:String,mimeType:String,displayName:String):String {
            if(!writesAllowed) throw SecurityException()
            val id="$parentDocumentId/$displayName"
            check(file(id).createNewFile())
            return id
        }
        override fun openDocument(documentId:String,mode:String,signal:CancellationSignal?)=
            ParcelFileDescriptor.open(file(documentId),ParcelFileDescriptor.parseMode(mode))
        override fun renameDocument(documentId:String,displayName:String):String {
            val next="notes/$displayName"
            check(file(documentId).renameTo(file(next)))
            return next
        }
        override fun deleteDocument(documentId:String) { check(file(documentId).delete()) }
        override fun queryRoots(projection:Array<out String>?)=MatrixCursor(arrayOf("root_id"))
        override fun queryDocument(documentId:String,projection:Array<out String>?)=
            MatrixCursor(arrayOf("document_id","mime_type","_display_name")).apply {
                addRow(arrayOf(documentId,"application/octet-stream",file(documentId).name))
            }
        override fun queryChildDocuments(parentDocumentId:String,projection:Array<out String>?,sortOrder:String?)=
            MatrixCursor(arrayOf("document_id","_display_name")).apply {
                require(parentDocumentId=="notes")
                for(f in dir.listFiles().orEmpty()) addRow(arrayOf("notes/"+f.name,f.name))
            }
    }

    @Test fun returningToLibraryPublishesOneVerifiedSnapshot() {
        val app=ApplicationProvider.getApplicationContext<Application>()
        val info=ProviderInfo().apply {
            authority="cn.mojing.test.local"
            exported=true
            grantUriPermissions=true
            readPermission="android.permission.MANAGE_DOCUMENTS"
            writePermission=readPermission
        }
        val control=Robolectric.buildContentProvider(TestDocuments::class.java).create(info)
        val folder=control.get().dir
        val tree=DocumentsContract.buildTreeDocumentUri(info.authority,"notes")
        val models=ViewModelStore()
        val vm=ViewModelProvider(models,ViewModelProvider.AndroidViewModelFactory(app))[Workspace::class.java]
        fun await(done:()->Boolean={ !vm.busy.value }) {
            repeat(2000) {
                Shadows.shadowOf(Looper.getMainLooper()).idle()
                if(done()) return
                Thread.sleep(7)
            }
            fail("等待资料库超时 "+vm.message.value)
        }
        try {
            await()
            vm.setBackupFolder(tree)
            await()
            assertEquals(vm.message.value,tree.toString(),runBlocking { PreferencesStore(app).options.first().backup.tree })
            vm.message.value=null
            vm.create("返回时自动备份",Kind.BOARD,null)
            await()
            val note=vm.session.value!!.doc
            val s=Stroke(uid(),Tip(Pen.FOUNTAIN,123,1.1f),listOf(Dot(-32.0,0.0)))
            vm.session.value!!.draw(s)
            vm.leave()
            await()
            assertNull(vm.message.value,vm.message.value)
            val saved=folder.listFiles()!!.single()
            assertTrue(saved.extension=="mojing")
            val stamp=runBlocking { PreferencesStore(app).options.first().backup.verifiedAt }
            assertTrue(stamp>0)
            vm.open(note)
            await()
            vm.leave()
            await()
            assertEquals(saved,folder.listFiles()!!.single())
            control.get().writesAllowed=false
            vm.backupNow()
            await()
            assertTrue(vm.message.value.orEmpty().startsWith("自动备份未完成"))
            assertEquals(stamp,runBlocking { PreferencesStore(app).options.first().backup.verifiedAt })
            assertEquals(saved,folder.listFiles()!!.single())
            control.get().writesAllowed=true
            vm.retention(6,3,true)
            await { vm.options.value.backup.run { hours==6 && keep==3 && incremental } }
            vm.backupNow()
            await()
            assertTrue(vm.message.value,vm.message.value.orEmpty().startsWith("已备份并校验"))
            val points=runBlocking { vm.recoveryPoints() }
            assertEquals(2,points.size)
            assertTrue(points.first().endsWith(".mjd"))
            assertEquals(saved.name,points.last())
            vm.retention(24,0,false)
            await { vm.options.value.backup.run { hours==24 && keep==0 && !incremental } }
            vm.setBackupFolder(null)
            await()
            assertEquals(BackupLocation(),runBlocking { PreferencesStore(app).options.first().backup })
            val restored=Library.open(app,uid())
            try {
                runBlocking {
                    saved.inputStream().use { assertEquals(1,Archive(app,restored).restore(it)) }
                    val copy=restored.catalog().documents().first().single()
                    assertArrayEquals(InkCodec.encode(s),restored.catalog().inkBatch(copy.id,0).single().data)
                }
            } finally { restored.close() }
            val portable=DocumentsContract.createDocument(app.contentResolver,
                DocumentsContract.buildDocumentUriUsingTree(tree,"notes"),
                "application/octet-stream","portable.mje")!!
            val file=File(folder,"portable.mje")
            fun transfer(restore:Boolean,secret:String="test-portable-pass") {
                val chars=secret.toCharArray()
                vm.message.value=null
                vm.portable(portable,chars,restore)
                await()
                assertTrue(chars.all { it.code==0 })
            }
            transfer(false)
            assertTrue(vm.message.value,vm.message.value.orEmpty().startsWith("已加密导出普通库 1"))
            val encrypted=file.readBytes()
            assertFalse(encrypted.decodeToString().contains("返回时自动备份"))
            transfer(true,"wrong-password")
            assertTrue(vm.message.value.orEmpty().startsWith("操作失败"))
            file.writeBytes(encrypted.copyOf(encrypted.size-1))
            transfer(true)
            assertTrue(vm.message.value.orEmpty().startsWith("操作失败"))
            assertEquals(note.id,vm.documents.value.single().id)
            file.writeBytes(encrypted)
            transfer(true)
            assertTrue(vm.message.value,vm.message.value.orEmpty().startsWith("已恢复到普通库，共 1"))
            await { vm.documents.value.size==2 }
            assertEquals(2,vm.documents.value.map { it.id }.distinct().size)
        } finally {
            models.clear()
            await { vm.released.isCompleted }
            control.shutdown()
            folder.deleteRecursively()
        }
    }
}
