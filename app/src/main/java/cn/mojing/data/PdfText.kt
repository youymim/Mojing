package cn.mojing.data

import android.content.Context
import com.tom_roush.pdfbox.android.PDFBoxResourceLoader
import com.tom_roush.pdfbox.io.MemoryUsageSetting
import com.tom_roush.pdfbox.pdmodel.PDDocument
import com.tom_roush.pdfbox.pdmodel.PDPage
import com.tom_roush.pdfbox.text.PDFTextStripper
import kotlinx.coroutines.*
import java.io.File
import java.io.StringWriter

data class TextMatch(val page:Int,val snippet:String)
data class TextResult(val pageText:String="",val matches:List<TextMatch> = emptyList(),val truncated:Boolean=false)

/** Read one text layer or scan pages once. Never retain book-wide text in memory. */
class PdfText(private val context:Context) {
    private val whitespace=Regex("[\\s\\u00a0]+")
    private fun compact(text:String)=text.replace(whitespace," ").trim()

    suspend fun read(file:File,page:Int,query:String="",progress:(Int)->Unit={}):TextResult=
        withContext(Dispatchers.IO) {
            PDFBoxResourceLoader.init(context)
            val temp=MemoryUsageSetting.setupMixed(6L*1024*1024).setTempDir(context.cacheDir)
            val term=compact(query)
            require(term.length<=100)
            val job=currentCoroutineContext().job
            PDDocument.load(file,temp).use { pdf ->
                job.ensureActive()
                require(!pdf.isEncrypted && pdf.currentAccessPermission.canExtractContent()) { "文档不允许提取文字" }
                require(page in 0 until pdf.numberOfPages)
                val output=StringWriter()
                val results=mutableListOf<TextMatch>()
                var pageText=""
                var truncated=false
                val reader=object:PDFTextStripper() {
                    override fun processPage(item:PDPage) {
                        job.ensureActive()
                        if(term.isNotEmpty() && currentPageNo%8==1) progress(currentPageNo)
                        if(!truncated) super.processPage(item)
                    }
                    override fun endPage(item:PDPage) {
                        val value=output.toString().trim()
                        output.buffer.setLength(0)
                        job.ensureActive()
                        if(term.isEmpty()) {
                            require(value.length<=100_000) { "单页文字过多，请改用全文查找" }
                            pageText=value
                        } else {
                            val line=compact(value)
                            val i=line.indexOf(term,ignoreCase=true)
                            if(i>=0) {
                                if(results.size>=200) { truncated=true; return }
                                val a=(i-26).coerceAtLeast(0)
                                val b=(i+term.length+54).coerceAtMost(line.length)
                                val snippet=(if(a>0) "…" else "")+line.substring(a,b)+(if(b<line.length) "…" else "")
                                results.add(TextMatch(currentPageNo-1,snippet))
                            }
                        }
                    }
                }
                if(term.isEmpty()) {
                    reader.startPage=page+1
                    reader.endPage=page+1
                }
                reader.sortByPosition=true
                reader.writeText(pdf,output)
                job.ensureActive()
                TextResult(pageText,results,truncated)
            }
        }
}
