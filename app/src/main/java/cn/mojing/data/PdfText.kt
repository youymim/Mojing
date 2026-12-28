package cn.mojing.data

import android.content.Context
import cn.mojing.core.*
import com.tom_roush.pdfbox.android.PDFBoxResourceLoader
import com.tom_roush.pdfbox.io.MemoryUsageSetting
import com.tom_roush.pdfbox.pdmodel.*
import com.tom_roush.pdfbox.pdmodel.font.PDFont
import com.tom_roush.pdfbox.text.*
import com.tom_roush.pdfbox.util.Matrix
import com.tom_roush.pdfbox.util.Vector
import kotlinx.coroutines.*
import java.io.File
import java.io.StringWriter
import kotlin.math.*

data class TextMatch(val hit:Passage,val snippet:String) { val page get()=hit.page }
data class TextResult(val layout:TextPage?,val matches:List<TextMatch>,val truncated:Boolean,val warning:String?,val hasImages:Boolean=false) {
    val pageText get()=layout?.text.orEmpty()
}
fun interface OcrSource { fun recognize(file:File,page:Int):TextPage? }

internal fun PDPage.geometry():PageGeometry {
    val b=cropBox
    val w=b.width.toInt()
    val h=b.height.toInt()
    return PageGeometry(if(rotation%180==0) PageSize(w,h) else PageSize(h,w),
        Box(b.lowerLeftX.toDouble(),b.lowerLeftY.toDouble(),b.upperRightX.toDouble(),b.upperRightY.toDouble()),rotation)
}

// PDFBox translates the text matrix to the CropBox origin but leaves it unrotated.
// Use its baseline vector for the quad, and direction-adjusted coordinates only for ordering.
private fun TextPosition.glyph(geo:PageGeometry):Glyph {
    val m=textMatrix
    val x=m.translateX.toDouble()
    val y=m.translateY.toDouble()
    val vertical=font.isVertical
    val dx=if(vertical) -m.shearX.toDouble() else m.scaleX.toDouble()
    val dy=if(vertical) -m.scaleY.toDouble() else m.shearY.toDouble()
    val length=hypot(dx,dy).coerceAtLeast(.01)
    val u=dx/length
    val v=dy/length
    val em=yScale.toDouble().coerceIn(.1,10000.0)
    val advance=if(vertical) em else hypot(endX-x,endY-y).takeIf { it>.01 } ?: em*.35
    fun corner(t:Double,h:Double):Dot {
        val p=geo.local(Dot(x+geo.crop.l+u*t-v*h,y+geo.crop.t+v*t+u*h))
        return Dot(p.x.coerceIn(0.0,geo.size.width.toDouble()),p.y.coerceIn(0.0,geo.size.height.toDouble()))
    }
    val top=em*(if(vertical) .5 else .84)
    val q=Quad(corner(0.0,top),corner(advance,top),corner(advance,top-em),corner(0.0,top-em))
    return Glyph(unicode,q,if(vertical) -y else xDirAdj.toDouble(),if(vertical) -x else yDirAdj.toDouble(),
        advance,em,if(vertical) -1 else dir.toInt())
}

class PdfText(private val context:Context,private val ocr:OcrSource?=null,private val plan:PagePlan?=null) {
    suspend fun read(file:File,page:Int,query:String="",progress:(Int)->Unit={}):TextResult=
        withContext(Dispatchers.IO) {
            PDFBoxResourceLoader.init(context)
            val temp=MemoryUsageSetting.setupMixed(6L*1024*1024).setTempDir(context.cacheDir)
            val term=query.trim()
            require(term.length<=100)
            val job=currentCoroutineContext().job
            PDDocument.load(file,temp).use { pdf ->
                require(!pdf.isEncrypted && pdf.currentAccessPermission.canExtractContent()) { "文档不允许提取文字" }
                val source=plan?.byId?.getValue(page)?.source ?: page
                if(term.isEmpty() && source<0) return@withContext TextResult(null,emptyList(),false,"空白笔记页没有原文")
                require(source< pdf.numberOfPages)
                val copies=plan?.order?.groupBy { plan.byId.getValue(it).source }
                val results=mutableListOf<TextMatch>()
                var layout:TextPage?=null
                var truncated=false
                var hasImages=false
                var missing=false
                var empty=false
                val reader=object:PDFTextStripper() {
                    private val glyphs=ArrayList<Glyph>()
                    private lateinit var geo:PageGeometry
                    private var chars=0
                    override fun processPage(item:PDPage) {
                        job.ensureActive()
                        if(truncated || currentPageNo !in startPage..endPage) return
                        if(term.isNotEmpty() && currentPageNo%8==1) progress(currentPageNo)
                        geo=item.geometry()
                        if(term.isEmpty()) {
                            // Inspect the resource dictionaries, never decode a source image at full size.
                            val seen=hashSetOf<com.tom_roush.pdfbox.cos.COSDictionary>()
                            fun images(resources:PDResources?,depth:Int):Boolean {
                                if(resources==null || !seen.add(resources.cosObject)) return false
                                if(depth>8 || seen.size>128) return true
                                for(name in resources.xObjectNames) {
                                    if(resources.isImageXObject(name)) return true
                                    val form=resources.getXObject(name) as? com.tom_roush.pdfbox.pdmodel.graphics.form.PDFormXObject
                                    if(images(form?.resources,depth+1)) return true
                                }
                                return false
                            }
                            hasImages=try { images(item.resources,0) } catch(_:java.io.IOException) { true }
                        }
                        glyphs.clear()
                        chars=0
                        super.processPage(item)
                    }
                    override fun showGlyph(m:Matrix,font:PDFont,code:Int,unicode:String?,d:Vector) {
                        if(unicode==null || '\uFFFD' in unicode) missing=true
                        super.showGlyph(m,font,code,unicode,d)
                    }
                    override fun processTextPosition(text:TextPosition) {
                        job.ensureActive()
                        chars+=text.unicode.length
                        require(chars<=100000 && glyphs.size<100000) { "单页文字过多，无法安全定位" }
                        val g=text.glyph(geo)
                        if(g.quad.bounds.run { l<r && t<b }) glyphs.add(g)
                    }
                    override fun writePage() {
                        val n=currentPageNo-1
                        val ids=if(term.isEmpty()) listOf(page) else if(copies==null) listOf(n) else copies[n].orEmpty()
                        for(id in ids) {
                            var value=layoutText(id,glyphs)
                            if(value.text.isBlank()) value=ocr?.recognize(file,n) ?: value
                            if(value.text.isBlank()) empty=true
                            if(term.isEmpty()) layout=value
                            else for((hit,snippet) in value.matches(term)) {
                                job.ensureActive()
                                if(results.size>=200) { truncated=true;break }
                                results.add(TextMatch(hit,snippet))
                            }
                        }
                    }
                }
                if(term.isEmpty()) {
                    reader.startPage=source+1
                    reader.endPage=source+1
                }
                reader.setShouldSeparateByBeads(false)
                reader.writeText(pdf,StringWriter())
                job.ensureActive()
                val warning=when {
                    missing -> "部分字形缺少文字映射，复制或检索可能不完整"
                    term.isEmpty() && layout?.text.isNullOrBlank() -> "本页无可提取文字，扫描件请在「离线识别」中建立索引"
                    empty -> "部分页面无文字层，请在「离线识别」中建立索引"
                    else -> null
                }
                TextResult(layout,results.sortedBy { plan?.position(it.page) ?: it.page },truncated,warning,hasImages)
            }
        }
}
