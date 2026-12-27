package cn.mojing.data

import android.content.Context
import android.graphics.*
import cn.mojing.core.PageSize
import com.tom_roush.pdfbox.android.PDFBoxResourceLoader
import com.tom_roush.pdfbox.io.MemoryUsageSetting
import com.tom_roush.pdfbox.pdmodel.PDDocument
import com.tom_roush.pdfbox.pdmodel.encryption.InvalidPasswordException
import com.tom_roush.pdfbox.rendering.PDFRenderer
import kotlinx.coroutines.*
import java.io.File

/** Scoped to one editor. Never materialize a decrypted PDF or put a password in saved state. */
class PdfAccess(private val password:String) {
    fun open(file:File)=PDDocument.load(file,password,MemoryUsageSetting.setupMainMemoryOnly())
    fun measure(file:File,ids:List<Int>)=open(file).use { pdf ->
        ids.associateWith { pdf.getPage(it).geometry().size }
    }
}

internal class PdfInfo(val count:Int,val access:PdfAccess?,val signed:Boolean)
internal suspend fun inspectPdf(context:Context,file:File,ask:suspend (Boolean)->String):PdfInfo=withContext(Dispatchers.IO) {
    PDFBoxResourceLoader.init(context)
    var attempt=""
    while(true) {
        ensureActive()
        try {
            val access=PdfAccess(attempt)
            return@withContext access.open(file).use { pdf ->
                require(pdf.numberOfPages>0) { "文档没有可读页面" }
                pdf.getPage(0).geometry()
                PdfInfo(pdf.numberOfPages,if(pdf.isEncrypted) access else null,pdf.signatureDictionaries.isNotEmpty())
            }
        } catch(_:InvalidPasswordException) {
            attempt=ask(attempt.isNotEmpty())
        } catch(_:LinkageError) { error("不支持该 PDF 的保护方式") }
    }
    @Suppress("UNREACHABLE_CODE") error("无法读取文档")
}

internal fun PDDocument.protectedTile(page:Int,side:Int,x:Int,y:Int,k:Float):Bitmap {
    val image=Bitmap.createBitmap(side,side,Bitmap.Config.ARGB_8888)
    image.eraseColor(Color.WHITE)
    val canvas=Canvas(image)
    canvas.translate(-x*side.toFloat(),-y*side.toFloat())
    PDFRenderer(this).renderPageToGraphics(page,Paint(Paint.ANTI_ALIAS_FLAG),canvas,k)
    return image
}
