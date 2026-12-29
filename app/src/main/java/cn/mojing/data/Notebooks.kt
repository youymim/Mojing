package cn.mojing.data

import android.content.Context
import androidx.room.withTransaction
import cn.mojing.core.*
import com.tom_roush.pdfbox.android.PDFBoxResourceLoader
import com.tom_roush.pdfbox.pdmodel.*
import com.tom_roush.pdfbox.pdmodel.common.PDRectangle
import com.tom_roush.pdfbox.io.MemoryUsageSetting
import kotlinx.coroutines.*
import java.io.File
import java.security.MessageDigest

enum class SheetSize(val label:String,val w:Int,val h:Int) {
    A4("A4",595,842), A5("A5",420,595), LETTER("Letter",612,792), SQUARE("方形",640,640)
}

internal suspend fun Catalog.contentArea(id:String):Box {
    val boxes=diagram(id).boxes+listOfNotNull(extent(id))
    return boxes.reduceOrNull(Box::union)?.expand(18.0) ?: Box(-300.0,-400.0,300.0,400.0)
}

internal class Notebooks(private val context:Context,private val lib:Library) {
    private val dao=lib.catalog()
    private fun paper(pdf:PDDocument,width:Int,height:Int,paper:Paper) {
        val page=PDPage(PDRectangle(width.toFloat(),height.toFloat()))
        pdf.addPage(page)
        PDPageContentStream(pdf,page).use { out->
            if(paper==Paper.CREAM) out.setNonStrokingColor(249,242,220)
            else out.setNonStrokingColor(255,255,255)
            out.addRect(0f,0f,width.toFloat(),height.toFloat());out.fill()
            if(paper==Paper.CREAM || paper==Paper.PLAIN) return@use
            out.setNonStrokingColor(185,201,219)
            out.setStrokingColor(211,222,234)
            out.setLineWidth(.5f)
            for(y in 24 until height step if(paper==Paper.LINES) 28 else 24) {
                if(paper==Paper.DOTS) {
                    for(x in 24 until width step 24) out.addRect(x.toFloat(),y.toFloat(),1.3f,1.3f)
                    out.fill()
                } else {
                    out.moveTo(0f,y.toFloat());out.lineTo(width.toFloat(),y.toFloat());out.stroke()
                }
            }
            if(paper==Paper.GRID) for(x in 24 until width step 24) {
                out.moveTo(x.toFloat(),0f);out.lineTo(x.toFloat(),height.toFloat());out.stroke()
            }
        }
    }

    suspend fun create(name:String,parent:String?,size:SheetSize,landscape:Boolean,background:Paper,
                       count:Int,board:Document?=null):Document=withContext(Dispatchers.IO) {
        require(name.isNotBlank() && name.length<=160 && count in 1..200)
        require(board==null || (!board.trash && board.kind!=Kind.PDF))
        PDFBoxResourceLoader.init(context)
        val id=uid()
        val dest=Originals(context,dao).file(id)
        val dir=requireNotNull(dest.parentFile)
        check(dir.isDirectory || dir.mkdirs())
        val temp=File.createTempFile("paper-", ".part",dir)
        val snapshot=if(board!=null) File.createTempFile("canvas-", ".part",context.cacheDir) else null
        try {
            if(board!=null && snapshot!=null) {
                BoardExport(context,lib).writeVerified(board.id,dao.contentArea(board.id),BoardFormat.PDF,{}) {
                    snapshot.outputStream()
                }
            }
            val memory=MemoryUsageSetting.setupMixed(4L*1024*1024).setTempDir(context.cacheDir)
            val template=if(snapshot==null) 0 else 1
            (if(snapshot==null) PDDocument(memory) else PDDocument.load(snapshot,memory)).use { pdf->
                paper(pdf,if(landscape) size.h else size.w,if(landscape) size.w else size.h,background)
                pdf.save(temp)
            }
            val hash=MessageDigest.getInstance("SHA-256")
            temp.inputStream().use { input->
                val bytes=ByteArray(65536)
                while(true) {
                    ensureActive()
                    val n=input.read(bytes)
                    if(n<0) break
                    hash.update(bytes,0,n)
                }
            }
            val plan=PagePlan(template+1,List(count+template) { Leaf(it,minOf(it,template)) },template=template)
            val d=Document(id,name.trim(),Kind.PDF,parent,plan.leaves.size,
                sha256=hash.digest().joinToString("") { "%02x".format(it) },paper=background,template=template)
            ensureActive()
            withContext(NonCancellable) {
                check(!dest.exists() && temp.renameTo(dest)) { "保存纸本失败" }
                try {
                    lib.withTransaction {
                        require(!dao.conflict(parent,d.name,id)) { "目录中已有同名文档，请换一个名称" }
                        dao.create(d)
                        dao.putReader(ReaderSettings(id,Reading.DOWN))
                        dao.savePages(plan.rows(id))
                    }
                } catch(e:Exception) { dest.delete();throw e }
            }
            d
        } finally { temp.delete();snapshot?.delete() }
    }
}
