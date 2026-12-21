package cn.mojing.data

import android.content.Context
import android.graphics.*
import android.graphics.pdf.PdfRenderer
import android.net.Uri
import cn.mojing.core.Box
import cn.mojing.core.InkCodec
import cn.mojing.core.Stroke
import cn.mojing.editor.Ribbon
import com.tom_roush.pdfbox.android.PDFBoxResourceLoader
import com.tom_roush.pdfbox.io.MemoryUsageSetting
import com.tom_roush.pdfbox.pdmodel.*
import com.tom_roush.pdfbox.pdmodel.common.PDRectangle
import com.tom_roush.pdfbox.pdmodel.graphics.image.LosslessFactory
import com.tom_roush.pdfbox.pdmodel.graphics.state.PDExtendedGraphicsState
import com.tom_roush.pdfbox.util.Matrix as PdfMatrix
import kotlinx.coroutines.*
import java.io.File
import java.io.IOException
import java.io.OutputStream
import kotlin.math.*

enum class BoardFormat { PNG, PDF }

data class BoardSize(val width:Int,val height:Int,val scale:Double) {
    companion object {
        fun forArea(area:Box,heap:Long=Runtime.getRuntime().maxMemory()):BoardSize {
            val w=area.r-area.l
            val h=area.b-area.t
            require(w.isFinite() && h.isFinite() && w>0 && h>0)
            // ARGB occupies at most 1/8 of the heap. Reserve room for row batches and PDF tiles.
            val pixels=min(8_000_000L,heap/32).coerceAtLeast(1)
            val edge=max(w,h)
            val k=minOf(max(2.0,1024/edge),4096/edge,sqrt(pixels/(w*h)))
            return BoardSize(max(1,floor(w*k).toInt()),max(1,floor(h*k).toInt()),k)
        }
    }
}

internal class BoardExport(private val context:Context,private val db:Library) {
    private val catalog=db.catalog()
    private val originals=Originals(context,catalog)

    suspend fun export(id:String,area:Box,format:BoardFormat,uri:Uri,progress:(String)->Unit) {
        require(uri.scheme=="content") { "请使用系统文件选择器另存副本" }
        writeVerified(id,area,format,progress) {
            context.contentResolver.openOutputStream(uri,"wt") ?: throw IOException("无法写入目标文件")
        }
    }

    internal suspend fun writeVerified(id:String,area:Box,format:BoardFormat,progress:(String)->Unit,
        destination:()->OutputStream)=withContext(Dispatchers.IO) {
        val doc=requireNotNull(catalog.find(id))
        require(!doc.trash && doc.kind!=Kind.PDF)
        val size=BoardSize.forArea(area)
        check(context.cacheDir.usableSpace>size.width*size.height*4L+8*1024*1024) { "本机临时空间不足" }
        val temp=File.createTempFile("mojing-board-", ".tmp",context.cacheDir)
        try {
            val image=Bitmap.createBitmap(size.width,size.height,Bitmap.Config.ARGB_8888)
            try {
                progress("正在绘制纸张与摘录")
                val canvas=Canvas(image)
                drawPaper(canvas,doc.paper,area,size)
                for(clip in db.relations().boardExcerpts(id,area.l,area.t,area.r,area.b)) {
                    ensureActive()
                    if(clip.content!=null) {
                        drawTextClip(canvas,clipLayout(clip.content),((clip.x-area.l)*size.scale).toFloat(),
                            ((clip.y-area.t)*size.scale).toFloat(),(clip.width*size.scale).toFloat())
                        continue
                    }
                    val source=originals.file(clip.pdf)
                    check(source.isFile) { "找不到摘录原件，请恢复原件或重新框选" }
                    source.openPdf().use { reader ->
                        reader.openPage(clip.page).use { page ->
                            drawExcerptPage(canvas,area,clip,size,page)
                        }
                    }
                }
                progress("正在导出可见图层")
                if(format==BoardFormat.PNG) {
                    val paint=Paint(Paint.ANTI_ALIAS_FLAG)
                    ink(id,area) { stroke ->
                        val ribbon=Ribbon(stroke.tip,area.l,area.t,size.scale)
                        stroke.points.forEach(ribbon::append)
                        ribbon.draw(canvas,paint)
                    }
                    temp.outputStream().use { check(image.compress(Bitmap.CompressFormat.PNG,100,it)) }
                } else writePdf(temp,id,area,size,image)
            } finally { image.recycle() }
            progress("正在检查导出副本")
            if(format==BoardFormat.PNG) {
                val info=BitmapFactory.Options().apply { inJustDecodeBounds=true }
                BitmapFactory.decodeFile(temp.path,info)
                check(info.outMimeType=="image/png" && info.outWidth==size.width && info.outHeight==size.height)
                java.io.RandomAccessFile(temp,"r").use {
                    it.seek(it.length()-8)
                    check(it.readLong()==0x49454e44ae426082L) { "PNG 文件不完整" }
                }
            } else PDDocument.load(temp,memory()).use {
                check(it.numberOfPages==1 && it.getPage(0).hasContents())
                check(it.getPage(0).mediaBox.width==size.width/2f && it.getPage(0).mediaBox.height==size.height/2f)
            }
            ensureActive()
            progress("正在写入副本")
            destination().use { out ->
                temp.inputStream().use { input -> check(input.copyTo(out)==temp.length()) }
                out.flush()
            }
        } finally { temp.delete() }
    }

    private suspend fun ink(id:String,area:Box,draw:(Stroke)->Unit) {
        val layers=catalog.layers(id).ifEmpty { listOf(Layer(id)) }
        validateLayers(id,layers)
        for(layer in layers.filter { it.shown }) {
            var cursor=0L
            while(true) {
                val rows=catalog.boardBatch(id,layer.id,cursor,area.l,area.t,area.r,area.b)
                if(rows.isEmpty()) break
                for(row in rows) {
                    currentCoroutineContext().ensureActive()
                    draw(InkCodec.decode(row.id,row.data))
                    cursor=row.ordinal
                }
            }
        }
    }

    private fun memory()=MemoryUsageSetting.setupMixed(4L*1024*1024).setTempDir(context.cacheDir)

    private suspend fun writePdf(file:File,id:String,area:Box,size:BoardSize,image:Bitmap) {
        PDFBoxResourceLoader.init(context)
        PDDocument(memory()).use { pdf ->
            pdf.version=1.4f
            val page=PDPage(PDRectangle(size.width/2f,size.height/2f))
            pdf.addPage(page)
            PDPageContentStream(pdf,page).use { out ->
                // Embed only locally rendered pixels. No source page, title, link or hidden text.
                for(y in 0 until size.height step 128) {
                    currentCoroutineContext().ensureActive()
                    val h=min(128,size.height-y)
                    val strip=Bitmap.createBitmap(image,0,y,size.width,h)
                    try {
                        strip.setHasAlpha(false)
                        val pixels=LosslessFactory.createFromImage(pdf,strip)
                        out.drawImage(pixels,0f,(size.height-y-h)/2f,size.width/2f,h/2f)
                    } finally { if(strip!==image) strip.recycle() }
                }
                val k=(size.scale/2).toFloat()
                out.transform(PdfMatrix(k,0f,0f,-k,0f,size.height/2f))
                val states=mutableMapOf<Int,PDExtendedGraphicsState>()
                ink(id,area) { stroke ->
                    val alpha=stroke.tip.argb ushr 24
                    out.setGraphicsStateParameters(states.getOrPut(alpha) {
                        PDExtendedGraphicsState().apply {
                            nonStrokingAlphaConstant=alpha/255f
                            strokingAlphaConstant=alpha/255f
                        }
                    })
                    out.drawInk(stroke,area)
                }
            }
            pdf.save(file)
        }
    }
}

private fun drawPaper(canvas:Canvas,paper:Paper,area:Box,size:BoardSize) {
    canvas.drawColor(if(paper==Paper.CREAM) 0xfff9f2dc.toInt() else 0xfffdfdfc.toInt())
    if(paper==Paper.PLAIN || paper==Paper.CREAM) return
    val thickness=min(2.0,size.scale)
    val grid=Paint(Paint.ANTI_ALIAS_FLAG).apply {
        color=if(paper==Paper.DOTS) 0xffcad3df.toInt() else 0xffdce4ed.toInt()
        strokeWidth=max(1f,(.45*thickness).toFloat())
    }
    var spacing=if(paper==Paper.LINES) 32.0 else 24.0
    while(spacing*size.scale<12) spacing*=2
    val step=spacing*size.scale
    val x0=((-area.l%spacing+spacing)%spacing)*size.scale
    var y=((-area.t%spacing+spacing)%spacing)*size.scale
    while(y<size.height) {
        if(paper==Paper.DOTS) {
            var x=x0
            while(x<size.width) {
                canvas.drawCircle(x.toFloat(),y.toFloat(),(.95*thickness).toFloat(),grid)
                x+=step
            }
        } else canvas.drawLine(0f,y.toFloat(),size.width.toFloat(),y.toFloat(),grid)
        y+=step
    }
    if(paper==Paper.GRID) {
        var x=x0
        while(x<size.width) {
            canvas.drawLine(x.toFloat(),0f,x.toFloat(),size.height.toFloat(),grid)
            x+=step
        }
    }
}

internal fun drawExcerptPage(canvas:Canvas,area:Box,clip:Excerpt,size:BoardSize,page:PdfRenderer.Page) {
    require(clip.crop.r<=page.width+.0001 && clip.crop.b<=page.height+.0001) { "摘录超出原件范围" }
    renderExcerpt(canvas,area,clip,size) { tile,matrix ->
        page.render(tile,null,matrix,PdfRenderer.Page.RENDER_MODE_FOR_PRINT)
    }
}

/** Render the intersection directly at output resolution, including when the excerpt is huge. */
internal fun renderExcerpt(canvas:Canvas,area:Box,clip:Excerpt,size:BoardSize,
    render:(Bitmap,Matrix)->Unit) {
    val left=(clip.x-area.l)*size.scale
    val top=(clip.y-area.t)*size.scale
    val right=min(size.width,round(left+clip.width*size.scale).toInt())
    val bottom=min(size.height,round(top+clip.height*size.scale).toInt())
    val k=clip.width*size.scale/(clip.crop.r-clip.crop.l)
    for(y in max(0,round(top).toInt()) until bottom step 512) {
        for(x in max(0,round(left).toInt()) until right step 512) {
            val tile=Bitmap.createBitmap(min(512,right-x),min(512,bottom-y),Bitmap.Config.ARGB_8888)
            try {
                tile.eraseColor(Color.WHITE)
                val matrix=Matrix().apply {
                    setScale(k.toFloat(),k.toFloat())
                    postTranslate((left-x-clip.crop.l*k).toFloat(),(top-y-clip.crop.t*k).toFloat())
                }
                render(tile,matrix)
                canvas.drawBitmap(tile,x.toFloat(),y.toFloat(),null)
            } finally { tile.recycle() }
        }
    }
}
