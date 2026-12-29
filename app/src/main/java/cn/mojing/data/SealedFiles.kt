package cn.mojing.data

import android.content.Context
import android.security.keystore.KeyGenParameterSpec
import android.security.keystore.KeyProperties
import kotlinx.coroutines.*
import java.io.*
import java.nio.ByteBuffer
import java.security.KeyStore
import java.security.SecureRandom
import javax.crypto.*
import javax.crypto.spec.*

/** Bounded authenticated records. A final empty record is mandatory, including for empty input. */
internal object SealedFiles {
    private const val CHUNK=64*1024
    private const val MAGIC=0x4d4a4501
    private val rng=SecureRandom()
    fun random(size:Int)=ByteArray(size).also { rng.nextBytes(it) }
    fun password(chars:CharArray,salt:ByteArray):SecretKey {
        require(chars.size in 10..256) { "口令请使用 10 至 256 个字符" }
        val spec=PBEKeySpec(chars,salt,600000,256)
        return try {
            val bytes=SecretKeyFactory.getInstance("PBKDF2WithHmacSHA256").generateSecret(spec).encoded
            try { SecretKeySpec(bytes,"AES") } finally { bytes.fill(0) }
        } finally { spec.clearPassword() }
    }
    private fun aad(stream:ByteArray,index:Long,size:Int)=ByteBuffer.allocate(32)
        .putInt(MAGIC).put(stream).putLong(index).putInt(size).array()

    suspend fun write(output:OutputStream,key:(ByteArray)->SecretKey,block:suspend (OutputStream)->Unit) {
        val stream=random(16)
        val secret=key(stream)
        val out=DataOutputStream(output.buffered())
        out.writeInt(MAGIC);out.write(stream)
        val records=object:OutputStream() {
            val buf=ByteArray(CHUNK)
            var used=0
            var index=0L
            fun record() {
                val c=Cipher.getInstance("AES/GCM/NoPadding")
                c.init(Cipher.ENCRYPT_MODE,secret)
                check(c.iv.size==12)
                c.updateAAD(aad(stream,index++,used))
                val bytes=c.doFinal(buf,0,used)
                out.writeInt(used);out.write(c.iv);out.write(bytes)
                used=0
            }
            override fun write(value:Int) {
                buf[used++]=value.toByte()
                if(used==CHUNK) record()
            }
            override fun write(bytes:ByteArray,off:Int,len:Int) {
                var cursor=off
                while(cursor<off+len) {
                    val n=minOf(CHUNK-used,off+len-cursor)
                    bytes.copyInto(buf,used,cursor,cursor+n)
                    cursor+=n;used+=n
                    if(used==CHUNK) record()
                }
            }
        }
        try {
            block(records)
            currentCoroutineContext().ensureActive()
            if(records.used>0) records.record()
            records.record()
            out.flush()
        } finally { records.buf.fill(0) }
    }

    fun read(source:InputStream,key:(ByteArray)->SecretKey):InputStream {
        val input=DataInputStream(source.buffered())
        check(input.readInt()==MAGIC) { "无法识别加密文件" }
        val stream=ByteArray(16).also { input.readFully(it) }
        val secret=key(stream)
        return object:InputStream() {
            var buffer=ByteArray(0)
            var cursor=0
            var index=0L
            var end=false
            fun ready():Boolean {
                if(cursor<buffer.size) return true
                if(end) return false
                buffer.fill(0)
                val length=input.readInt().also { require(it in 0..CHUNK) }
                val iv=ByteArray(12).also { input.readFully(it) }
                val c=Cipher.getInstance("AES/GCM/NoPadding")
                c.init(Cipher.DECRYPT_MODE,secret,GCMParameterSpec(128,iv))
                c.updateAAD(aad(stream,index++,length))
                val payload=ByteArray(length+16).also { input.readFully(it) }
                buffer=c.doFinal(payload)
                cursor=0
                if(length==0) { require(input.read()==-1);end=true }
                return !end
            }
            override fun read()=if(ready()) buffer[cursor++].toInt() and 255 else -1
            override fun read(b:ByteArray,off:Int,len:Int):Int {
                if(len==0) return 0
                if(!ready()) return -1
                val n=minOf(len,buffer.size-cursor)
                buffer.copyInto(b,off,cursor,cursor+n)
                cursor+=n
                return n
            }
            override fun close() { buffer.fill(0);input.close() }
        }
    }
    suspend fun transfer(input:InputStream,out:OutputStream) {
        val bytes=ByteArray(CHUNK)
        try {
            while(true) {
                currentCoroutineContext().ensureActive()
                val n=input.read(bytes)
                if(n<0) break
                out.write(bytes,0,n)
            }
        } finally { bytes.fill(0) }
    }
}

internal fun deviceKey(create:Boolean):SecretKey {
    val alias="cn.mojing.private.folder.v1"
    val store=KeyStore.getInstance("AndroidKeyStore").apply { load(null) }
    (store.getKey(alias,null) as? SecretKey)?.let { return it }
    require(create) { "本机密钥不可用" }
    return KeyGenerator.getInstance(KeyProperties.KEY_ALGORITHM_AES,"AndroidKeyStore").run {
        init(KeyGenParameterSpec.Builder(alias,KeyProperties.PURPOSE_ENCRYPT or KeyProperties.PURPOSE_DECRYPT)
            .setKeySize(256).setBlockModes(KeyProperties.BLOCK_MODE_GCM)
            .setEncryptionPaddings(KeyProperties.ENCRYPTION_PADDING_NONE).build())
        generateKey()
    }
}

internal data class PrivateEntry(val file:File,val label:String,val note:Boolean,val size:Long=0) {
    val recycled get()=file.extension=="recycled"
}
internal class PrivateFolder(ctx:Context,private val device:(Boolean)->SecretKey=::deviceKey) {
    private val dir=File(ctx.noBackupFilesDir,"private-v1")
    private val envelope=File(dir,"key")
    private fun isEntry(file:File)=file.extension in setOf("sealed","recycled")
    fun exists()=envelope.isFile

    suspend fun unlock(chars:CharArray,create:Boolean):SecretKey=withContext(Dispatchers.IO) {
        try {
            if(!exists()) {
                require(create && dir.listFiles().orEmpty().none(::isEntry))
                check(dir.isDirectory || dir.mkdirs())
                val deviceSecret=device(true)
                val bytes=SealedFiles.random(32)
                val tmp=File.createTempFile("key", ".part",dir)
                try {
                    tmp.outputStream().use { output->
                        SealedFiles.write(output,{deviceSecret}) { wrapped->
                            SealedFiles.write(wrapped,{SealedFiles.password(chars,it)}) { it.write(bytes) }
                        }
                    }
                    ensureActive()
                    check(!exists() && tmp.renameTo(envelope))
                    SecretKeySpec(bytes,"AES")
                } finally { bytes.fill(0);tmp.delete() }
            } else {
                val secret=device(false)
                envelope.inputStream().use { source->
                    SealedFiles.read(source) { secret }.use { outer->
                        SealedFiles.read(outer) { SealedFiles.password(chars,it) }.use { data->
                            val bytes=ByteArray(32)
                            try {
                                DataInputStream(data).readFully(bytes)
                                require(data.read()==-1)
                                SecretKeySpec(bytes,"AES")
                            } finally { bytes.fill(0) }
                        }
                    }
                }
            }
        } finally { chars.fill('\u0000') }
    }
    suspend fun add(secret:SecretKey,title:String,note:Boolean,write:suspend (OutputStream)->Unit)=withContext(Dispatchers.IO) {
        require(title.isNotBlank() && title.length<=180)
        val temp=File.createTempFile("entry",".part",dir)
        try {
            FileOutputStream(temp).use { out->
                SealedFiles.write(out,{secret}) {
                    val data=DataOutputStream(it)
                    data.writeUTF(title);data.writeBoolean(note)
                    write(data)
                }
                out.fd.sync()
            }
            ensureActive()
            check(temp.renameTo(File(dir,uid()+".sealed")))
        } finally { temp.delete() }
    }
    suspend fun list(secret:SecretKey)=withContext(Dispatchers.IO) {
        dir.listFiles().orEmpty().filter(::isEntry).sortedByDescending { it.lastModified() }.map { file->
            ensureActive()
            file.inputStream().use { input->
                val data=DataInputStream(SealedFiles.read(input) { secret })
                data.use { PrivateEntry(file,it.readUTF(),it.readBoolean(),file.length()) }
            }
        }
    }
    /** Independent copies never appear in the public bin. Authenticate all chunks before unlink. */
    suspend fun recycle(secret:SecretKey,entry:PrivateEntry,purge:Boolean=false)=withContext(Dispatchers.IO) {
        val file=entry.file
        require(file.parentFile==dir && isEntry(file) && file.isFile && file.length()==entry.size &&
            file.canonicalFile==File(dir.canonicalFile,file.name) && file.nameWithoutExtension.matches(Regex("[0-9a-f-]{36}")))
        require(!purge || entry.recycled)
        open(secret,entry) { input->
            val buf=ByteArray(65536)
            try { while(input.read(buf)>=0) ensureActive() } finally { buf.fill(0) }
        }
        ensureActive()
        if(purge) check(file.delete())
        else {
            val next=File(dir,file.nameWithoutExtension+if(entry.recycled) ".sealed" else ".recycled")
            check(!next.exists() && file.renameTo(next))
        }
    }
    suspend fun <T> open(secret:SecretKey,entry:PrivateEntry,block:suspend (InputStream)->T):T=withContext(Dispatchers.IO) {
        require(entry.file.parentFile==dir)
        entry.file.inputStream().use { input->
            DataInputStream(SealedFiles.read(input) { secret }).use { data->
                require(data.readUTF()==entry.label && data.readBoolean()==entry.note)
                block(data).also { require(data.read()==-1) }
            }
        }
    }
}
