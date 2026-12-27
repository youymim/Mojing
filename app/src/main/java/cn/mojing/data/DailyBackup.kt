package cn.mojing.data

import android.content.Context
import android.content.Intent
import android.net.Uri
import android.provider.DocumentsContract
import kotlinx.coroutines.*
import java.io.*
import java.security.DigestOutputStream
import java.security.MessageDigest
import java.time.*
import java.time.format.DateTimeFormatter

data class BackupLocation(val tree:String="",val verifiedAt:Long=0,val hours:Int=24,
                          val keep:Int=0,val incremental:Boolean=false,val owner:String="") {
    init { require(hours in listOf(1,6,24,168) && keep in 0..30) }
    fun due(now:Long=System.currentTimeMillis(),zone:ZoneId=ZoneId.systemDefault()):Boolean {
        fun date(t:Long)=Instant.ofEpochMilli(t).atZone(zone).toLocalDate()
        return tree.isNotEmpty() && (verifiedAt==0L || if(hours==24) date(now)!=date(verifiedAt) else now-verifiedAt>=hours*3600000L || now<verifiedAt)
    }
}

/** A partial file is never published with the extension used by the restore picker. */
internal interface BackupFolder {
    fun create(name:String):Uri
    fun write(file:Uri):OutputStream
    fun read(file:Uri):InputStream
    fun publish(file:Uri,name:String)
    fun files():Map<String,Uri> = emptyMap()
    fun discard(file:Uri)
}

internal class LocalTree(ctx:Context,private val tree:Uri):BackupFolder {
    private val resolver=ctx.contentResolver
    private val flags=Intent.FLAG_GRANT_READ_URI_PERMISSION or Intent.FLAG_GRANT_WRITE_URI_PERMISSION
    fun grant() {
        require(tree.scheme=="content" && DocumentsContract.isTreeUri(tree))
        resolver.takePersistableUriPermission(tree,flags)
    }
    fun release() {
        try { resolver.releasePersistableUriPermission(tree,flags) }
        catch(_:SecurityException) { /* The system may already have revoked this folder. */ }
    }
    override fun create(name:String):Uri {
        val parent=DocumentsContract.buildDocumentUriUsingTree(tree,DocumentsContract.getTreeDocumentId(tree))
        return DocumentsContract.createDocument(resolver,parent,"application/octet-stream",name)
            ?: error("无法创建备份文件")
    }
    override fun write(file:Uri)=resolver.openOutputStream(file,"wt") ?: error("无法写入备份")
    override fun read(file:Uri)=resolver.openInputStream(file) ?: error("无法回读备份")
    override fun publish(file:Uri,name:String) {
        checkNotNull(DocumentsContract.renameDocument(resolver,file,name)) { "目录不支持重命名" }
    }
    override fun files():Map<String,Uri> {
        val children=DocumentsContract.buildChildDocumentsUriUsingTree(tree,DocumentsContract.getTreeDocumentId(tree))
        val columns=arrayOf(DocumentsContract.Document.COLUMN_DISPLAY_NAME,DocumentsContract.Document.COLUMN_DOCUMENT_ID)
        return requireNotNull(resolver.query(children,columns,android.os.Bundle.EMPTY,null)).use { cursor->
            val result=linkedMapOf<String,Uri>()
            val label=cursor.getColumnIndexOrThrow(DocumentsContract.Document.COLUMN_DISPLAY_NAME)
            val id=cursor.getColumnIndexOrThrow(DocumentsContract.Document.COLUMN_DOCUMENT_ID)
            while(cursor.moveToNext()) {
                val name=cursor.getString(label) ?: continue
                if(name.startsWith("墨境轮换-")) {
                    check(name !in result) { "备份文件重名，未轮换" }
                    result[name]=DocumentsContract.buildDocumentUriUsingTree(tree,cursor.getString(id))
                }
            }
            result
        }
    }
    override fun discard(file:Uri) { DocumentsContract.deleteDocument(resolver,file) }
}

internal class DailyBackup(private val archive:Archive) {
    suspend fun save(folder:BackupFolder,onVerify:()->Unit={}):Int=withContext(Dispatchers.IO) {
        val stamp=LocalDateTime.now().format(DateTimeFormatter.ofPattern("yyyyMMdd-HHmmss"))
        val name="墨境备份-$stamp-"+uid().take(8)
        val temp=folder.create("$name.partial")
        var published=false
        try {
            val original=MessageDigest.getInstance("SHA-256")
            val count=DigestOutputStream(folder.write(temp),original).use { archive.save(it) }
            onVerify()
            val actual=MessageDigest.getInstance("SHA-256")
            folder.read(temp).use { input ->
                val bytes=ByteArray(128*1024)
                while(true) {
                    ensureActive()
                    val n=input.read(bytes)
                    if(n<0) break
                    actual.update(bytes,0,n)
                }
            }
            check(MessageDigest.isEqual(original.digest(),actual.digest())) { "文件回读校验失败" }
            ensureActive()
            folder.publish(temp,"$name.mojing")
            published=true
            count
        } finally {
            if(!published) runCatching { folder.discard(temp) }
        }
    }
}
