package cn.mojing.data

import android.content.Context
import android.graphics.Bitmap
import kotlinx.coroutines.*
import java.io.*

data class Snapshot(val id:String,val label:String,val at:Long,val size:Long,val preview:File)
internal class Versions(private val context:Context,private val db:Library,private val covers:Covers) {
    private val archive=Archive(context,db)
    private fun folder(doc:String):File {
        require(doc.matches(Regex("[a-zA-Z0-9_-]{1,80}")))
        return File(context.filesDir,"versions/"+doc)
    }
    suspend fun list(doc:String):List<Snapshot> = withContext(Dispatchers.IO) {
        folder(doc).listFiles().orEmpty().filter { it.isDirectory && !it.name.startsWith(".") }.mapNotNull { item->
            runCatching {
                DataInputStream(File(item,"label").inputStream()).use { input->
                    Snapshot(item.name,input.readUTF(),input.readLong(),File(item,"content").length(),File(item,"cover"))
                }
            }.getOrNull()
        }.sortedByDescending { it.at }
    }
    suspend fun capture(d:Document,name:String)=withContext(Dispatchers.IO) {
        require(name.isNotBlank() && name.length<=100)
        val root=folder(d.id)
        val id=uid()
        val stage=File(root,"."+id)
        check(stage.mkdirs())
        try {
            FileOutputStream(File(stage,"content")).use { out->
                archive.save(out,d.id)
                out.fd.sync()
            }
            DataOutputStream(File(stage,"label").outputStream()).use {
                it.writeUTF(name.trim());it.writeLong(System.currentTimeMillis())
            }
            try {
                val bitmap=covers.load(d)
                File(stage,"cover").outputStream().use { bitmap.compress(Bitmap.CompressFormat.PNG,100,it) }
            } catch(e:CancellationException) { throw e }
            catch(_:Exception) { File(stage,"cover").delete() }
            ensureActive()
            check(stage.renameTo(File(root,id))) { "快照写入失败" }
        } finally {
            if(stage.exists()) {
                listOf("content","label","cover").forEach { File(stage,it).delete() }
                stage.delete()
            }
        }
    }
    suspend fun restore(d:Document,id:String,rollback:Boolean)=withContext(Dispatchers.IO) {
        require(list(d.id).any { it.id==id })
        if(rollback) capture(d,"回滚前保护")
        File(folder(d.id),id+"/content").inputStream().use { archive.restore(it,if(rollback) d.id else null) }
    }
}
