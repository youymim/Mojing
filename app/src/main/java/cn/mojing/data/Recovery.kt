package cn.mojing.data

import android.content.Context
import android.database.sqlite.SQLiteDatabaseCorruptException
import androidx.sqlite.db.SupportSQLiteDatabase
import androidx.sqlite.db.SupportSQLiteOpenHelper
import androidx.sqlite.db.framework.FrameworkSQLiteOpenHelperFactory
import cn.mojing.core.InkCodec
import kotlinx.coroutines.*
import java.io.*
import java.security.*
import java.util.zip.*

/** Keep a damaged database and its sidecars for rescue, even on the first open. */
internal object PreserveDatabase:SupportSQLiteOpenHelper.Factory {
    override fun create(configuration:SupportSQLiteOpenHelper.Configuration):SupportSQLiteOpenHelper {
        val delegate=configuration.callback
        val safe=object:SupportSQLiteOpenHelper.Callback(delegate.version) {
            override fun onConfigure(db:SupportSQLiteDatabase)=delegate.onConfigure(db)
            override fun onOpen(db:SupportSQLiteDatabase)=delegate.onOpen(db)
            override fun onCreate(db:SupportSQLiteDatabase)=delegate.onCreate(db)
            override fun onUpgrade(db:SupportSQLiteDatabase,oldVersion:Int,newVersion:Int)=delegate.onUpgrade(db,oldVersion,newVersion)
            override fun onDowngrade(db:SupportSQLiteDatabase,oldVersion:Int,newVersion:Int)=delegate.onDowngrade(db,oldVersion,newVersion)
            override fun onCorruption(db:SupportSQLiteDatabase) {
                throw SQLiteDatabaseCorruptException("数据库损坏，已停止写入")
            }
        }
        return FrameworkSQLiteOpenHelperFactory().create(SupportSQLiteOpenHelper.Configuration
            .builder(configuration.context).name(configuration.name).callback(safe)
            .noBackupDirectory(configuration.useNoBackupDirectory).allowDataLossOnRecovery(false).build())
    }
}

/** Store finished pen contacts before committing them to Room. Retry by Edit.token. */
internal class StrokeJournal(context:Context) {
    @OptIn(ExperimentalCoroutinesApi::class)
    val writer=Dispatchers.IO.limitedParallelism(1)
    private val dir=File(context.filesDir,"pending-ink")
    @Synchronized fun stage(e:Edit,rows:List<InkRow>):File {
        require(e.draw && e.priorIds.isEmpty() && rows.isNotEmpty() && e.token.matches(Regex("[a-zA-Z0-9-]{1,80}")))
        check(dir.isDirectory || dir.mkdirs())
        val stem=System.currentTimeMillis().toString()+"-"+System.nanoTime()+"-"+e.token
        val temp=File(dir,stem+".part")
        val ready=File(dir,stem+".stroke")
        val digest=MessageDigest.getInstance("SHA-256")
        try {
            FileOutputStream(temp).use { raw->
                val out=DataOutputStream(DigestOutputStream(BufferedOutputStream(raw),digest))
                out.writeUTF("MJ-STROKE-1");out.writeUTF(e.doc);out.writeUTF(e.token);out.writeUTF(e.layer)
                out.writeLong(e.time);out.writeInt(rows.size)
                for(row in rows) {
                    out.writeUTF(row.id);out.writeInt(row.page)
                    out.writeInt(row.data.size);out.write(row.data)
                }
                out.write(digest.digest());out.flush();raw.fd.sync()
            }
            check(temp.renameTo(ready))
            return ready
        } finally { temp.delete() }
    }
    suspend fun replay(db:Catalog,rejected:(()->Unit)?=null):Int=withContext(Dispatchers.IO) {
        var count=0
        for(file in dir.listFiles().orEmpty().filter { it.extension=="stroke" }.sortedBy { it.name }) {
            ensureActive()
            try {
                restoreStroke(db,file)
            } catch(e:Exception) {
                // Skip malformed records only. Storage and Room errors must stop replay.
                if(rejected==null || e is CancellationException ||
                    (e !is EOFException && e !is UTFDataFormatException && e !is IllegalArgumentException &&
                        e !is InvalidStroke)) throw e
                rejected()
                continue
            }
            file.delete()
            count++
        }
        count
    }
    private class InvalidStroke:IOException("待保存笔迹校验失败，已保留文件")
    private suspend fun restoreStroke(db:Catalog,file:File) {
        val digest=MessageDigest.getInstance("SHA-256")
        DataInputStream(DigestInputStream(file.inputStream().buffered(),digest)).use { input->
            require(input.readUTF()=="MJ-STROKE-1")
            val doc=input.readUTF();val token=input.readUTF();val layer=input.readUTF()
            val at=input.readLong()
            val rows=List(input.readInt().also { require(it in 1..56000) }) {
                val id=input.readUTF()
                val n=input.readInt()
                val size=input.readInt().also { require(it in 1..InkCodec.MAX_BYTES) }
                val bytes=ByteArray(size).also { input.readFully(it) }
                InkCodec.decode(id,bytes).row(doc,n,layer)
            }
            val expected=digest.digest()
            val actual=ByteArray(32).also { input.readFully(it) }
            if(input.read()!=-1 || !MessageDigest.isEqual(expected,actual)) throw InvalidStroke()
            val d=requireNotNull(db.find(doc)) { "待保存笔迹的文档不存在" }
            val op=Edit(token=token,doc=doc,page=rows.first().page,draw=true,ids=rows.joinToString(","){it.id},layer=layer,time=at)
            if(d.kind==Kind.PDF) db.recordPdf(op,rows)
            else {
                val layers=db.layers(doc)
                require(layer=="base" || layers.any { it.id==layer }) { "待恢复图层尚未提交" }
                db.record(op,rows.single())
            }
        }
    }
}

internal fun lowStorage(bytes:Long)=bytes<64L*1024*1024

/** A rescue bundle is for offline repair, never interpreted as a normal backup. */
internal suspend fun rescue(context:Context,output:OutputStream)=withContext(Dispatchers.IO) {
    ZipOutputStream(output.buffered()).use { zip->
        suspend fun add(file:File,path:String) {
            if(!file.isFile) return
            zip.putNextEntry(ZipEntry(path))
            file.inputStream().use { input->
                val buffer=ByteArray(131072)
                while(true) {
                    currentCoroutineContext().ensureActive()
                    val n=input.read(buffer)
                    if(n<0) break
                    zip.write(buffer,0,n)
                }
            }
            zip.closeEntry()
        }
        for(suffix in listOf("","-wal","-shm","-journal"))
            add(context.getDatabasePath("mojing.db"+suffix),"database/mojing.db"+suffix)
        for(name in listOf("pending-ink","originals","pictures","versions")) {
            val base=File(context.filesDir,name)
            for(file in base.walkTopDown().filter { it.isFile && it.extension!="part" }) {
                if(file.canonicalFile.toPath().startsWith(base.canonicalFile.toPath()))
                    add(file,name+"/"+file.relativeTo(base).invariantSeparatorsPath)
            }
        }
    }
}
