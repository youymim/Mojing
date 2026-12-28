package cn.mojing.data

import android.content.Context
import android.graphics.Bitmap
import cn.mojing.core.*
import com.googlecode.tesseract.android.TessBaseAPI
import java.io.*
import java.security.MessageDigest
import kotlin.math.*

internal data class OcrWord(val text:String,val score:Int,val area:Box,val line:Int)
internal fun interface Recognizer {
    fun read(bitmap:Bitmap,line:Boolean):List<OcrWord>
}

/** Per worker. Never share a native instance across threads, never feed a private file. */
internal class LocalOcr(private val app:Context):Recognizer,Closeable {
    private var engine:TessBaseAPI?=null
    private fun acquire():TessBaseAPI {
        engine?.let { return it }
        val base=install(app)
        val api=TessBaseAPI()
        try {
            check(api.init(base.absolutePath+File.separator,"chi_sim+eng")) { "无法加载随附识别模型" }
            engine=api
            return api
        } finally { if(engine==null) api.recycle() }
    }
    override fun close() { engine?.recycle();engine=null }
    override fun read(bitmap:Bitmap,line:Boolean)=extract(bitmap,line,3)
    fun symbols(bitmap:Bitmap)=extract(bitmap,true,4)
    private fun extract(bitmap:Bitmap,line:Boolean,level:Int):List<OcrWord> {
        val api=acquire()
        api.setPageSegMode(if(line) 7 else 3)
        try {
            api.setImage(bitmap)
            if(api.getUTF8Text().isNullOrBlank()) return emptyList()
            val iterator=api.resultIterator ?: return emptyList()
            val result=mutableListOf<OcrWord>()
            try {
                iterator.begin()
                var n=0
                do {
                    if(iterator.isAtBeginningOf(2)) n++
                    val word=iterator.getUTF8Text(level)?.trim().orEmpty()
                    val b=iterator.getBoundingRect(level) ?: continue
                    if(word.isNotEmpty() && b.width()>0 && b.height()>0) {
                        result.add(OcrWord(word.take(512),iterator.confidence(level).toInt().coerceIn(0,100),
                            Box(b.left.toDouble(),b.top.toDouble(),b.right.toDouble(),b.bottom.toDouble()),n))
                    }
                } while(result.size<5000 && iterator.next(level))
            } finally { iterator.delete() }
            return result
        } finally { api.clear() }
    }

    companion object {
        private val hashes=mapOf(
            "chi_sim" to "a5fcb6f0db1e1d6d8522f39db4e848f05984669172e584e8d76b6b3141e1f730",
            "eng" to "7d4322bd2a7749724879683fc3912cb542f19906c83bcc1a52132556427170b2")
        private fun hash(file:File):String {
            val digest=MessageDigest.getInstance("SHA-256")
            val buf=ByteArray(65536)
            file.inputStream().use { input->
                while(true) {
                    val n=input.read(buf)
                    if(n<0) break
                    digest.update(buf,0,n)
                }
            }
            return digest.digest().joinToString("") { "%02x".format(it) }
        }
        @Synchronized internal fun install(ctx:Context):File {
            val base=File(ctx.noBackupFilesDir,"ocr-fast-v1")
            val dir=File(base,"tessdata")
            check(dir.isDirectory || dir.mkdirs())
            for((lang,expected) in hashes) {
                val dest=File(dir,lang+".traineddata")
                if(dest.isFile && hash(dest)==expected) continue
                val tmp=File.createTempFile("model",".part",dir)
                try {
                    ctx.assets.open("tessdata/"+dest.name).use { input->tmp.outputStream().use { input.copyTo(it) } }
                    check(hash(tmp)==expected && tmp.renameTo(dest)) { "模型完整性校验失败" }
                } finally { tmp.delete() }
            }
            return base
        }
    }
}
