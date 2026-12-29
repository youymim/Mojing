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
    @Synchronized fun stage(e:Edit,rows:List<InkRow>,cue:CueTime?=null):File {
        require(e.draw==rows.isNotEmpty() && e.ids.isNotEmpty() && e.batch.isEmpty() &&
            !e.undone && e.token.matches(Regex("[a-zA-Z0-9-]{1,80}")))
        require(rows.all { it.layer==e.layer && it.doc==e.doc })
        if(e.draw) require(rows.joinToString(",") { it.id }==e.ids)
        check(dir.isDirectory || dir.mkdirs())
        val stem=System.currentTimeMillis().toString()+"-"+System.nanoTime()+"-"+e.token
        val temp=File(dir,stem+".part")
        val ready=File(dir,stem+".stroke")
        val digest=MessageDigest.getInstance("SHA-256")
        try {
            FileOutputStream(temp).use { raw->
                val out=DataOutputStream(DigestOutputStream(BufferedOutputStream(raw),digest))
                out.writeUTF("MJ-STROKE-2");out.writeUTF(e.doc);out.writeUTF(e.token);out.writeUTF(e.layer)
                out.writeLong(e.time)
                out.writeInt(e.page);out.writeBoolean(e.draw);out.writeBoolean(e.cut)
                val original=if(e.draw) e.priorIds else e.ids
                val ids=if(original.isEmpty()) emptyList() else original.split(',')
                out.writeInt(ids.size);ids.forEach(out::writeUTF)
                out.writeUTF(cue?.id.orEmpty());out.writeLong(cue?.time ?: 0);out.writeLong(cue?.elapsed ?: 0)
                out.writeInt(rows.size)
                for(row in rows) {
                    out.writeUTF(row.id);out.writeInt(row.page)
                    out.writeUTF(row.objectKey);out.writeUTF(row.bundle);out.writeLong(row.zIndex);out.writeBoolean(row.frozen)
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
    private class Pending(val op:Edit,val rows:List<InkRow>,val track:String,val ms:Long,val elapsed:Long)

    /** A failed save may be the last owner of an image even when no layer is currently visible. */
    fun pendingCards(visit:(String,cn.mojing.core.Card)->Unit) {
        if(!dir.exists()) return
        for(file in checkNotNull(dir.listFiles()).filter { it.extension=="stroke" }) {
            val data=try { read(file) }
            catch(_:InvalidStroke) { continue }
            catch(_:EOFException) { continue }
            catch(_:UTFDataFormatException) { continue }
            catch(_:IllegalArgumentException) { continue }
            data.rows.forEach { row-> row.stroke().card?.let { visit(data.op.doc,it) } }
        }
    }
    private suspend fun restoreStroke(db:Catalog,file:File) {
        val saved=read(file)
        val op=saved.op
        val d=requireNotNull(db.find(op.doc)) { "待保存笔迹的文档不存在" }
        if(d.kind!=Kind.PDF) {
            val layers=db.layers(op.doc)
            require(op.layer=="base" || layers.any { it.id==op.layer }) { "待恢复图层尚未提交" }
        }
        db.recordInk(op,saved.rows,d.kind==Kind.PDF,saved.track,saved.ms,saved.elapsed)
    }
    private fun read(file:File):Pending {
        val digest=MessageDigest.getInstance("SHA-256")
        DataInputStream(DigestInputStream(file.inputStream().buffered(),digest)).use { input->
            val format=input.readUTF()
            require(format=="MJ-STROKE-1" || format=="MJ-STROKE-2")
            val modern=format=="MJ-STROKE-2"
            val doc=input.readUTF();val token=input.readUTF();val layer=input.readUTF()
            val at=input.readLong()
            val page=if(modern) input.readInt() else null
            val draw=!modern || input.readBoolean()
            val cut=modern && input.readBoolean()
            val originals=if(!modern) "" else List(input.readInt().also { require(it in 0..56000) }) {
                input.readUTF().also { key->require(key.length in 1..80 && ',' !in key) }
            }.joinToString(",")
            val track=if(modern) input.readUTF() else ""
            val ms=if(modern) input.readLong() else 0
            val elapsed=if(modern) input.readLong() else 0
            require(ms in 0..86400000 && track.length<=80 && (draw || originals.isNotEmpty()))
            val rows=List(input.readInt().also { require(it in 0..56000 && draw==(it!=0)) }) {
                val id=input.readUTF()
                val n=input.readInt()
                val identity=if(modern) input.readUTF() else ""
                val group=if(modern) input.readUTF() else ""
                val z=if(modern) input.readLong() else 0L
                val frozen=modern && input.readBoolean()
                val size=input.readInt().also { require(it in 1..InkCodec.MAX_BYTES) }
                val bytes=ByteArray(size).also { input.readFully(it) }
                val row=InkCodec.decode(id,bytes).row(doc,n,layer)
                if(modern) row.copy(objectKey=identity,bundle=group,zIndex=z,frozen=frozen) else row
            }
            val expected=digest.digest()
            val actual=ByteArray(32).also { input.readFully(it) }
            if(input.read()!=-1 || !MessageDigest.isEqual(expected,actual)) throw InvalidStroke()
            val op=Edit(token=token,doc=doc,page=page ?: rows.first().page,draw=draw,cut=cut,
                ids=if(draw) rows.joinToString(",") { it.id } else originals,
                priorIds=if(draw) originals else "",layer=layer,time=at)
            return Pending(op,rows,track,ms,elapsed)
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
