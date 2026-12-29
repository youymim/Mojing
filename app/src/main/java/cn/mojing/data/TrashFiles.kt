package cn.mojing.data

import android.content.Context
import android.graphics.Bitmap
import android.graphics.Canvas
import android.graphics.Color
import android.graphics.Paint
import com.tom_roush.pdfbox.io.MemoryUsageSetting
import com.tom_roush.pdfbox.pdmodel.PDDocument
import com.tom_roush.pdfbox.rendering.PDFRenderer
import kotlin.math.ceil
import cn.mojing.core.CardKind
import cn.mojing.core.Stroke
import kotlinx.coroutines.currentCoroutineContext
import kotlinx.coroutines.ensureActive
import java.io.*
import java.security.DigestOutputStream
import java.security.MessageDigest

/** Delete by whitelisted ID under the app-private root only. No external URI can enter this code. */
internal class TrashFiles(private val context:Context) {
    private val root get()=context.filesDir.canonicalFile
    private val idPattern=Regex("[a-zA-Z0-9_-]{1,80}")
    private val imagePattern=Regex("[0-9a-f]{64}")
    private fun checked(file:File):File {
        require(file.toPath().startsWith(root.toPath()) && file!=root && file.canonicalFile==file &&
            !java.nio.file.Files.isSymbolicLink(file.toPath())) { "文件路径异常，已停止清理" }
        return file
    }
    private fun child(path:String)=checked(File(root,path))
    private fun id(key:String)=key.also { require(idPattern.matches(it)) { "文档标识异常，已停止清理" } }
    fun pdf(key:String)=child("originals/${id(key)}.pdf")
    fun picture(key:String):File {
        require(imagePattern.matches(key))
        return child("pictures/$key")
    }
    private fun owned(key:String)=listOf(pdf(key),child("originals/${id(key)}.part"),child("versions/${id(key)}"))
    private fun list(dir:File):List<File> {
        if(!dir.exists()) return emptyList()
        return checkNotNull(dir.listFiles()) { "无法读取内部目录" }.map(::checked)
    }
    private fun size(file:File):Long=if(file.isDirectory) list(file).sumOf(::size) else file.length()
    fun ownedSize(key:String)=owned(key).sumOf(::size)
    fun remove(file:File) {
        if(!checked(file).exists()) return
        if(file.isDirectory) list(file).forEach(::remove)
        check(file.delete()) { "部分文件清理未完成" }
    }

    suspend fun clean(keys:Set<String>) {
        clearLongTextPreviews()
        for(key in keys) {
            currentCoroutineContext().ensureActive()
            owned(key).forEach(::remove)
        }
        // A legacy journal is named by edit, not document. Unknown or damaged headers stay in rescue.
        for(file in list(child("pending-ink"))) {
            if(!file.isFile || file.extension !in setOf("part","stroke")) continue
            val doc=try {
                DataInputStream(file.inputStream().buffered()).use { input->
                    if(input.readUTF() in setOf("MJ-STROKE-1","MJ-STROKE-2")) input.readUTF() else null
                }
            } catch(_:EOFException) { null } catch(_:UTFDataFormatException) { null }
            if(doc in keys) remove(file)
        }
    }

    private val stage get()=child("trash-stage")
    fun markers():List<File> {
        val entries=list(stage)
        entries.filter { it.isFile && it.extension=="part" }.forEach(::remove)
        return entries.filter { it.isFile && imagePattern.matches(it.name) }
    }

    // Some platform renderers report zero pages even for an independently validated PDF.
    // Retry only if PDFBox can resolve the actual source page and the complete crop.
    private fun render(stroke:Stroke):Bitmap {
        try { return renderCard(context,stroke,1024) }
        catch(_:IllegalArgumentException) {
            val src=requireNotNull(stroke.card?.source)
            val memory=MemoryUsageSetting.setupMixed(8L*1024*1024).setTempDir(context.cacheDir)
            return PDDocument.load(pdf(src.pdf),memory).use { document->
                require(!document.isEncrypted && src.page in 0 until document.numberOfPages)
                val page=document.getPage(src.page).geometry().size
                val area=src.crop
                require(area.r<=page.width+.0001 && area.b<=page.height+.0001)
                val width=area.r-area.l
                val height=area.b-area.t
                val scale=1024.0/maxOf(width,height)
                val image=Bitmap.createBitmap(ceil(width*scale).toInt().coerceIn(1,1024),
                    ceil(height*scale).toInt().coerceIn(1,1024),Bitmap.Config.ARGB_8888)
                image.eraseColor(Color.WHITE)
                val canvas=Canvas(image)
                canvas.translate((-area.l*scale).toFloat(),(-area.t*scale).toFloat())
                PDFRenderer(document).renderPageToGraphics(src.page,Paint(Paint.ANTI_ALIAS_FLAG),canvas,scale.toFloat())
                image
            }
        }
    }

    /** Decouple current and undo revisions without changing object IDs, bounds, transforms or groups.
     * Stage a durable marker before adding a picture. On rollback or process death, resume() only
     * removes the picture if the committed database has no owner. */
    suspend fun detach(stroke:Stroke):Stroke {
        val card=requireNotNull(stroke.card)
        require(card.kind==CardKind.CLIP && card.source!=null)
        if(card.text.isNotEmpty()) {
            // CLIP has always ignored both the card's stored size and the stroke's tip colour.
            // Keep the complete text, rotated bounds and centre, including invisible undo revisions.
            return stroke.copy(card=card.copy(kind=CardKind.TEXT,source=null,font=16),
                tip=stroke.tip.copy(argb=0xff213451.toInt()))
        }
        check(stage.isDirectory || stage.mkdirs())
        val temp=File.createTempFile("clip-",".part",stage)
        try {
            val bitmap=render(stroke)
            val hash=MessageDigest.getInstance("SHA-256")
            try {
                FileOutputStream(temp).use { stream->
                    check(bitmap.compress(Bitmap.CompressFormat.PNG,100,DigestOutputStream(stream,hash)))
                    stream.fd.sync()
                }
            } finally { bitmap.recycle() }
            require(temp.length() in 1..Pictures.LIMIT)
            val key=hash.digest().joinToString("") { "%02x".format(it) }
            val target=picture(key)
            val dir=requireNotNull(target.parentFile)
            check(dir.isDirectory || dir.mkdirs())
            if(target.exists()) check(Pictures.matches(target,key)) { "摘录副本校验失败，已停止删除" }
            else {
                FileOutputStream(checked(File(stage,key))).use { it.fd.sync() }
                check(temp.renameTo(target)) { "无法保留其他笔记的摘录，请检查可用空间" }
            }
            return stroke.copy(card=card.copy(kind=CardKind.IMAGE,image=key,source=null))
        } finally { if(temp.exists()) remove(temp) }
    }
}
