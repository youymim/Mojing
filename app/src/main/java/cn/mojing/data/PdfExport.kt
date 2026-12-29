package cn.mojing.data

import kotlinx.coroutines.flow.first

import android.content.Context
import android.net.Uri
import cn.mojing.core.*
import cn.mojing.core.InkCodec
import cn.mojing.core.Pen
import cn.mojing.core.Stroke
import com.tom_roush.pdfbox.android.PDFBoxResourceLoader
import com.tom_roush.pdfbox.cos.COSArray
import com.tom_roush.pdfbox.cos.COSDictionary
import com.tom_roush.pdfbox.cos.COSName
import com.tom_roush.pdfbox.io.MemoryUsageSetting
import com.tom_roush.pdfbox.pdmodel.*
import com.tom_roush.pdfbox.pdmodel.graphics.state.PDExtendedGraphicsState
import com.tom_roush.pdfbox.util.Matrix
import kotlinx.coroutines.*
import java.io.File
import java.io.IOException
import java.io.OutputStream
import java.security.MessageDigest
import kotlin.math.hypot

/** Read only the library copy. A destination is opened for writing only after preflight. */
class PdfExport(private val context:Context,private val catalog:Catalog,private val editable:Boolean=false) {
    suspend fun export(id:String,destination:Uri,progress:(String)->Unit):Int {
        require(destination.scheme=="content") { "请使用系统文件选择器另存副本" }
        return writeVerified(id,progress) {
            context.contentResolver.openOutputStream(destination,"wt") ?: throw IOException("无法写入目标文件")
        }
    }

    internal suspend fun writeVerified(id:String,progress:(String)->Unit,
        destination:()->OutputStream):Int=withContext(Dispatchers.IO) {
        val doc=requireNotNull(catalog.find(id))
        require(doc.kind==Kind.PDF && !doc.trash)
        val source=Originals(context,catalog).file(doc.id)
        progress("正在校验原件")
        val sha=MessageDigest.getInstance("SHA-256")
        val buffer=ByteArray(128*1024)
        source.inputStream().use { input ->
            while(true) {
                ensureActive()
                val n=input.read(buffer)
                if(n<0) break
                sha.update(buffer,0,n)
            }
        }
        check(sha.digest().joinToString("") { "%02x".format(it) }==doc.sha256) { "原始 PDF 校验失败" }
        val plan=catalog.plan(doc)
        val pages=catalog.markedPages(id).filter { plan.position(it)>=0 }
        val changed=(doc.template!=null && catalog.style(doc.id).first()!=null) || plan.leaves.withIndex().any { (i,p) -> p!=Leaf(i) }
        val temp=File.createTempFile("mojing-export-", ".pdf",context.cacheDir)
        try {
            val result=if (pages.isEmpty() && !changed) source else {
                check(context.cacheDir.usableSpace > source.length()+16L*1024*1024) { "本机临时空间不足" }
                // PdfRenderer defines the exact dimensions used by the editor, even for fractional boxes.
                source.openPdf().use { reader ->
                    check(reader.pageCount==plan.originals)
                    compose(source,temp,doc,pages,progress) { page ->
                        reader.openPage(page).use { it.width to it.height }
                    }
                }
                progress("正在检查导出副本")
                temp.openPdf().use { reader ->
                    check(reader.pageCount==plan.order.size) { "导出页数异常" }
                    for(index in plan.order.indices) {
                        ensureActive()
                        reader.openPage(index).use { check(it.width>0 && it.height>0) }
                    }
                }
                temp
            }
            progress("正在写入副本")
            ensureActive()
            destination().use { out ->
                result.inputStream().use { input ->
                    while(true) {
                        ensureActive()
                        val n=input.read(buffer)
                        if(n<0) break
                        out.write(buffer,0,n)
                    }
                }
                out.flush()
            }
            plan.order.size
        } finally { temp.delete() }
    }

    /** Kept separate for rotation regression tests with exact page sizes supplied by the fixture. */
    internal suspend fun compose(source:File,temp:File,doc:Document,pages:List<Int>,
        progress:(String)->Unit,dimensions:(Int)->Pair<Int,Int>) {
        require(temp.canonicalFile!=source.canonicalFile)
        PDFBoxResourceLoader.init(context)
        val memory=MemoryUsageSetting.setupMixed(8L*1024*1024).setTempDir(context.cacheDir)
        PDDocument.load(source,memory).use { pdf ->
            require(!pdf.isEncrypted) { "受保护的 PDF 暂不支持导出批注" }
            require(pdf.signatureDictionaries.isEmpty()) { "为保留数字签名，请改用导出工程" }
            val plan=catalog.plan(doc)
            require(pdf.numberOfPages==plan.originals) { "PDF 页数与资料库记录不一致" }
            if(pdf.version<1.4f) pdf.version=1.4f
            val opacity=mutableMapOf<Int,PDExtendedGraphicsState>()
            val diagram=catalog.diagram(doc.id)
            require(!editable || diagram.paths.isEmpty()) { "连线需要合并保真副本，请切换导出方式" }
            val arranged=pdf.arrange(plan)
            val marked=pages.toSet()
            val style=doc.template?.let { catalog.style(doc.id).first() }
            for((n,index) in plan.order.withIndex()) {
                currentCoroutineContext().ensureActive()
                require(index in 0 until doc.pages)
                val leaf=plan.byId.getValue(index)
                val page=arranged.getValue(index)
                val draw=index in marked || diagram.paths.any { it.page==index }
                val background=style?.takeIf { doc.template==leaf.source }
                if(background==null && !draw && leaf.turn==0 && leaf.edges==Insets()) continue
                progress("正在生成页面  ${n+1} / ${plan.order.size}")
                val (width,height)=if(leaf.source<0) blankSize.width to blankSize.height else dimensions(leaf.source)
                val matrix=toPdf(page,width,height)
                val b=page.cropBox
                val geo=PageGeometry(PageSize(width,height),Box(b.lowerLeftX.toDouble(),b.lowerLeftY.toDouble(),
                    b.upperRightX.toDouble(),b.upperRightY.toDouble()),page.rotation)
                leaf.transform(geo.size)
                // Resources and contents arrays can be shared across several source pages.
                val entries=page.cosObject.getDictionaryObject(COSName.CONTENTS)
                if(entries is COSArray) {
                    page.cosObject.setItem(COSName.CONTENTS,COSArray().apply { addAll(entries) })
                }
                page.resources?.let {
                    val local=COSDictionary(it.cosObject)
                    val states=local.getDictionaryObject(COSName.EXT_G_STATE)
                    if(states is COSDictionary) local.setItem(COSName.EXT_G_STATE,COSDictionary(states))
                    val images=local.getDictionaryObject(COSName.XOBJECT)
                    if(images is COSDictionary) local.setItem(COSName.XOBJECT,COSDictionary(images))
                    page.resources=PDResources(local)
                }
                // Keep content outside the original crop invisible when the paper is extended.
                if(leaf.edges.run { minOf(left,top,right,bottom)<0 } && page.hasContents()) {
                    PDPageContentStream(pdf,page,PDPageContentStream.AppendMode.PREPEND,true,false).use { out ->
                        out.saveGraphicsState()
                        out.addRect(b.lowerLeftX,b.lowerLeftY,b.width,b.height)
                        out.clip()
                    }
                    PDPageContentStream(pdf,page,PDPageContentStream.AppendMode.APPEND,true,false).use { it.restoreGraphicsState() }
                }
                if(background!=null) {
                    PDPageContentStream(pdf,page,PDPageContentStream.AppendMode.APPEND,true,true).use { out ->
                        out.saveGraphicsState()
                        out.transform(matrix)
                        out.templatePaper(doc.paper,background,width,height)
                        out.restoreGraphicsState()
                    }
                }
                page.adjust(leaf,geo)
                if(!draw) continue
                if(editable) {
                    var cursor=0L
                    do {
                        val rows=catalog.visibleBatch(doc.id,index,cursor)
                        for(row in rows) {
                            currentCoroutineContext().ensureActive()
                            page.addStandard(context,pdf,InkCodec.decode(row.id,row.data),geo,matrix)
                            cursor++
                        }
                    } while(rows.isNotEmpty())
                    continue
                }
                PDPageContentStream(pdf,page,PDPageContentStream.AppendMode.APPEND,true,true).use { out ->
                    out.saveGraphicsState()
                    out.transform(matrix)
                    diagram.pdf(out,index)
                    var cursor=0L
                    var alpha=-1
                    do {
                        val rows=catalog.visibleBatch(doc.id,index,cursor)
                        for(row in rows) {
                            currentCoroutineContext().ensureActive()
                            val stroke=InkCodec.decode(row.id,row.data)
                            val argb=stroke.tip.argb
                            val a=if(stroke.card==null) argb ushr 24 else 255
                            if(alpha!=a) {
                                out.setGraphicsStateParameters(opacity.getOrPut(a) {
                                    PDExtendedGraphicsState().apply {
                                        nonStrokingAlphaConstant=a/255f
                                        strokingAlphaConstant=a/255f
                                    }
                                })
                                alpha=a
                            }
                            if(stroke.card!=null) out.cardPixels(context,pdf,stroke,stroke.bounds,true)
                            else out.drawInk(stroke)
                            cursor++
                        }
                    } while(rows.isNotEmpty())
                    out.restoreGraphicsState()
                }
            }
            currentCoroutineContext().ensureActive()
            progress("正在生成 PDF")
            pdf.save(temp)
        }
    }

    // PDF uses a bottom-left origin. Editor points are relative to the displayed, rotated CropBox.
    private fun toPdf(page:PDPage,width:Int,height:Int):Matrix {
        val box=page.cropBox
        val geometry=PageGeometry(PageSize(width,height),Box(box.lowerLeftX.toDouble(),
            box.lowerLeftY.toDouble(),box.upperRightX.toDouble(),box.upperRightY.toDouble()),page.rotation)
        val origin=geometry.original(Dot(0.0,0.0))
        val u=geometry.original(Dot(1.0,0.0))
        val v=geometry.original(Dot(0.0,1.0))
        return Matrix((u.x-origin.x).toFloat(),(u.y-origin.y).toFloat(),(v.x-origin.x).toFloat(),
            (v.y-origin.y).toFloat(),origin.x.toFloat(),origin.y.toFloat())
    }
}

internal fun PDPageContentStream.drawInk(stroke:Stroke,area:Box?=null) {
    drawBaseInk(stroke,area)
    if(stroke.tip.textured) drawGraphite(stroke,area)
}

private fun PDPageContentStream.drawBaseInk(stroke:Stroke,area:Box?) {
    val ox=area?.l ?: 0.0
    val oy=area?.t ?: 0.0
    val argb=stroke.tip.argb
    val red=((argb ushr 16) and 255)/255f
    val green=((argb ushr 8) and 255)/255f
    val blue=(argb and 255)/255f
    if(stroke.tip.mark!=null) {
        setNonStrokingColor(red,green,blue)
        for(q in stroke.polygons()) {
            moveTo(q.a.x.toFloat(),q.a.y.toFloat())
            for(p in listOf(q.b,q.c,q.d)) lineTo(p.x.toFloat(),p.y.toFloat())
            closePath()
        }
        fill()
        return
    }
    if(area!=null && !area.contains(stroke.bounds)) {
        setNonStrokingColor(red,green,blue)
        drawClippedInk(stroke,area)
        return
    }
    if(stroke.contours.isNotEmpty()) {
        setNonStrokingColor(red,green,blue)
        for(ring in stroke.contours) {
            ring.forEachIndexed { i,p ->
                val x=(p.x-ox).toFloat()
                val y=(p.y-oy).toFloat()
                if(i==0) moveTo(x,y) else lineTo(x,y)
            }
            closePath()
        }
        fillEvenOdd()
        return
    }
    if(!stroke.tip.dynamic && stroke.tip.pen==Pen.MARKER && stroke.points.size>1 &&
        stroke.points.any { it.x!=stroke.points.first().x || it.y!=stroke.points.first().y }) {
        setStrokingColor(red,green,blue)
        setLineWidth(stroke.tip.width)
        setLineCapStyle(1)
        setLineJoinStyle(1)
        stroke.points.forEachIndexed { i,p ->
            if(i==0) moveTo((p.x-ox).toFloat(),(p.y-oy).toFloat()) else lineTo((p.x-ox).toFloat(),(p.y-oy).toFloat())
        }
        stroke()
        return
    }
    setNonStrokingColor(red,green,blue)
    // Same winding as Ribbon. One non-zero fill avoids dark seams across translucent pressure samples.
    var x=0f; var y=0f; var radius=0f
    for((i,p) in stroke.points.withIndex()) {
        val u=(p.x-ox).toFloat(); val v=(p.y-oy).toFloat()
        val s=stroke.tip.sizeAt(stroke.points,i)*.5f
        val dx=u-x; val dy=v-y; val len=hypot(dx,dy)
        if(radius>0f && len>.0001f) {
            val nx=dy/len; val ny=-dx/len
            moveTo(x+nx*radius,y+ny*radius)
            lineTo(u+nx*s,v+ny*s)
            lineTo(u-nx*s,v-ny*s)
            lineTo(x-nx*radius,y-ny*radius)
            closePath()
        }
        val k=.55228475f*s
        moveTo(u+s,v)
        curveTo(u+s,v+k,u+k,v+s,u,v+s)
        curveTo(u-k,v+s,u-s,v+k,u-s,v)
        curveTo(u-s,v-k,u-k,v-s,u,v-s)
        curveTo(u+k,v-s,u+s,v-k,u+s,v)
        closePath()
        x=u; y=v; radius=s
    }
    fill()
}
