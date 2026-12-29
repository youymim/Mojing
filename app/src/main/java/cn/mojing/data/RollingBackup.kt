package cn.mojing.data

import android.net.Uri
import kotlinx.coroutines.*
import java.io.*
import java.security.MessageDigest

/** Each delta refers to exactly one full backup. No delta depends on an earlier delta. */
internal class RollingBackup(private val dir:File,private val archive:Archive,private val folder:BackupFolder) {
    private val block=65536
    private val pattern=Regex("墨境轮换-([a-f0-9]{32})-([0-9]{13})-(full[.]mojing|([0-9]{13})[.]mjd)")
    private fun base(name:String):String? {
        val m=requireNotNull(pattern.matchEntire(name))
        val at=m.groupValues[4]
        return if(at.isEmpty()) null else "墨境轮换-"+m.groupValues[1]+"-"+at+"-full.mojing"
    }
    private fun scratch()=File.createTempFile("auto-", ".part",dir)
    private fun InputStream.chunk(buf:ByteArray):Int {
        var n=0
        while(n<buf.size) {
            val len=read(buf,n,buf.size-n)
            if(len<0) break
            n+=len
        }
        return n
    }
    private suspend fun verify(file:File):ByteArray {
        val hash=MessageDigest.getInstance("SHA-256")
        var left=file.length()-32
        require(left>0)
        val bytes=ByteArray(block)
        file.inputStream().use { input->
            while(left>0) {
                currentCoroutineContext().ensureActive()
                val n=input.read(bytes,0,minOf(left,block.toLong()).toInt())
                require(n>0)
                hash.update(bytes,0,n);left-=n
            }
            val saved=ByteArray(32)
            DataInputStream(input).readFully(saved)
            check(MessageDigest.isEqual(hash.digest(),saved)) { "备份校验失败" }
            return saved
        }
    }
    private suspend fun delta(source:Uri,next:File,out:OutputStream) {
        val data=DataOutputStream(out.buffered())
        data.writeUTF("MOJING-DIFF-1")
        data.writeLong(next.length())
        val a=ByteArray(block);val b=ByteArray(block)
        folder.read(source).buffered().use { old->
            next.inputStream().use { current->
                while(true) {
                    currentCoroutineContext().ensureActive()
                    val n=current.chunk(b)
                    if(n==0) break
                    val same=old.chunk(a)==n && a.contentEquals(b)
                    data.writeBoolean(same)
                    if(!same) data.write(b,0,n)
                }
            }
        }
        data.flush()
    }
    private suspend fun materialize(name:String,files:Map<String,Uri>,file:File) {
        val parent=base(name)
        folder.read(files.getValue(name)).use { input->
            file.outputStream().buffered().use { output->
                if(parent==null) SealedFiles.transfer(input,output) else {
                    val data=DataInputStream(input.buffered())
                    require(data.readUTF()=="MOJING-DIFF-1")
                    var left=data.readLong()
                    require(left in 1..(dir.usableSpace-8L*1024*1024)) { "空间不足或增量损坏" }
                    val buf=ByteArray(block)
                    folder.read(requireNotNull(files[parent]) { "缺少对应全量备份" }).buffered().use { old->
                        while(left>0) {
                            currentCoroutineContext().ensureActive()
                            val n=minOf(left,block.toLong()).toInt()
                            val got=old.chunk(buf)
                            if(data.readBoolean()) require(got==n) else data.readFully(buf,0,n)
                            output.write(buf,0,n);left-=n
                        }
                        require(data.read()==-1)
                    }
                }
            }
        }
    }
    suspend fun points()=withContext(Dispatchers.IO) { folder.files().keys.filter { pattern.matches(it) }.sortedDescending() }
    // Only a separately confirmed recovery point belonging to this backup directory.
    suspend fun removePoint(name:String,owner:String)=withContext(Dispatchers.IO) {
        require(owner.matches(Regex("[a-f0-9]{32}")) && pattern.matchEntire(name)?.groupValues?.get(1)==owner)
        val files=folder.files()
        val target=requireNotNull(files[name]) { "备份已不存在" }
        require(files.values.count { it==target }==1) { "备份路径不唯一，已停止" }
        require(files.keys.none { pattern.matches(it) && base(it)==name }) { "其他备份仍依赖这一份，请先处理对应的增量备份" }
        // A matching display name alone is insufficient for a destructive SAF operation.
        val checkFile=scratch()
        try {
            materialize(name,files,checkFile)
            verify(checkFile)
            require(DataInputStream(checkFile.inputStream()).use { it.readUTF()=="MOJING-ARCHIVE" }) {
                "不是可识别的墨境备份，已停止"
            }
        } finally { checkFile.delete() }
        ensureActive()
        check(folder.files()==files) { "目录已变化，请重新选择" }
        folder.discard(target)
        check(name !in folder.files()) { "未能删除该备份，请检查目录写入权限" }
    }
    suspend fun restore(name:String)=withContext(Dispatchers.IO) {
        val file=scratch()
        try {
            val files=folder.files()
            base(name)?.let { parent->
                materialize(parent,files,file)
                verify(file)
            }
            materialize(name,files,file)
            verify(file)
            file.inputStream().use { archive.restore(it) }
        } finally { file.delete() }
    }
    suspend fun save(settings:BackupLocation,now:Long=System.currentTimeMillis(),checking:()->Unit={}):Int=withContext(Dispatchers.IO) {
        require(Regex("[a-f0-9]{32}").matches(settings.owner))
        val prefix="墨境轮换-"+settings.owner+"-"
        val files=folder.files().filterKeys { it.startsWith(prefix) && pattern.matches(it) }
        val recent=files.keys.sortedDescending()
        require(recent.none { it.startsWith(prefix+now+"-") }) { "备份时间重复" }
        val parent=recent.firstOrNull { base(it)==null }
        val useDelta=settings.incremental && parent!=null && recent.indexOf(parent)<4 && files.keys.all { it<prefix+now }
        val name=prefix+now+"-"+if(useDelta) parent!!.removePrefix(prefix).take(13)+".mjd" else "full.mojing"
        val next=scratch()
        val copy=scratch()
        try {
            val count=next.outputStream().use { archive.save(it) }
            val hash=verify(next)
            if(useDelta) {
                materialize(parent!!,files,copy)
                verify(copy)
            }
            val tmp=folder.create(name+"."+uid()+".partial")
            var published=false
            try {
                folder.write(tmp).use { out->
                    if(useDelta) delta(files.getValue(parent!!),next,out)
                    else next.inputStream().use { SealedFiles.transfer(it,out) }
                }
                checking()
                materialize(name,files+(name to tmp),copy)
                check(hash.contentEquals(verify(copy)))
                ensureActive()
                folder.publish(tmp,name)
                published=true
                val live=folder.files()
                materialize(name,live,copy)
                check(hash.contentEquals(verify(copy)))
                if(settings.keep>0) {
                    val retain=(listOf(name)+recent.take(settings.keep-1)).toMutableSet()
                    retain.addAll(retain.mapNotNull { base(it) })
                    for(old in recent) if(old !in retain && live[old]==files[old]) {
                        ensureActive()
                        folder.discard(live.getValue(old))
                    }
                }
            } finally { if(!published) runCatching { folder.discard(tmp) } }
            count
        } finally { next.delete();copy.delete() }
    }
}
