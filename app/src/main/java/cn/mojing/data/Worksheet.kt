package cn.mojing.data

import android.content.Context
import android.graphics.*
import android.text.*
import com.tom_roush.pdfbox.android.PDFBoxResourceLoader
import com.tom_roush.pdfbox.io.MemoryUsageSetting
import com.tom_roush.pdfbox.pdmodel.*
import com.tom_roush.pdfbox.pdmodel.common.PDRectangle
import com.tom_roush.pdfbox.pdmodel.graphics.image.LosslessFactory
import kotlinx.coroutines.*
import java.io.OutputStream

internal data class Crop(val left:Int=0,val top:Int=0,val right:Int=100,val bottom:Int=50) {
    fun pixels(b:Bitmap):Rect {
        require(left in 0 until right && top in 0 until bottom && right<=100 && bottom<=100 &&
            (right-left)*(bottom-top)<10000) { "请重新框选纯题干，不能使用完整原图" }
        return Rect((left*b.width+99)/100,(top*b.height+99)/100,right*b.width/100,bottom*b.height/100)
            .also { require(it.width()>=8 && it.height()>=8) { "选区太小，请重新选区" } }
    }
}
internal fun StudyItem.cut(crop:Crop):Bitmap {
    validate()
    val b=requireNotNull(BitmapFactory.decodeByteArray(payload,0,payload.size)) { "快照损坏，请重新选区" }
    try {
        val r=crop.pixels(b)
        // Materialize only the reviewed pixels and flatten transparency on white.
        val output=Bitmap.createBitmap(r.width(),r.height(),Bitmap.Config.ARGB_8888)
        Canvas(output).apply {
            drawColor(Color.WHITE)
            drawBitmap(b,r,Rect(0,0,r.width(),r.height()),null)
        }
        return output
    } finally { b.recycle() }
}

// Freeze reviewed pixels, not a reference to mutable source content.
internal data class Approved(val title:String,val image:ByteArray,val reviewedAnswer:String="")

private fun reviewText(text:String)=java.text.Normalizer.normalize(text,java.text.Normalizer.Form.NFKC)
    .filterNot { it.isWhitespace() || it.category==CharCategory.FORMAT }.lowercase()
internal fun StudyItem.approve(crop:Crop?):Approved {
    val stem=reviewText(title)
    val solution=reviewText(answer)
    require(kind==QUESTION && stem.isNotBlank() && !Regex("答案|解析|参考解|answer|solution").containsMatchIn(stem) &&
        (solution.isBlank() || !stem.contains(solution))) { "题目可能含答案，请先编辑题干" }
    if(crop==null) return Approved(title,byteArrayOf(),answer)
    val image=cut(crop)
    try {
        val bytes=java.io.ByteArrayOutputStream()
        check(image.compress(Bitmap.CompressFormat.PNG,100,bytes))
        return Approved(title,bytes.toByteArray(),answer)
    } finally { image.recycle() }
}

private const val W=1190
private const val H=1684
private const val L=72
private const val B=1572
private const val TW=W-L*2
private fun textPaint()=TextPaint(Paint.ANTI_ALIAS_FLAG).apply { textSize=32f;color=Color.BLACK }
private fun layout(s:String)=StaticLayout.Builder.obtain(s,0,s.length,textPaint(),TW)
    .setIncludePad(false).setLineSpacing(5f,1f).build()
private data class Part(val y:Int,val text:String="",val image:ByteArray?=null,val height:Int=0,val lines:Int=0)
internal class Worksheet private constructor(val answers:Boolean) {
    private val pages=mutableListOf<MutableList<Part>>()
    val size get()=pages.size
    private var y=B
    private fun space(height:Int) {
        if(y+height>B) {
            require(size<80) { "请分卷导出，每卷最多 80 页" }
            pages.add(mutableListOf());y=124
        }
    }
    private fun append(text:String) {
        val full=layout(text)
        for(i in 0 until full.lineCount) {
            val h=full.getLineBottom(i)-full.getLineTop(i)
            space(h)
            pages.last().add(Part(y,text.substring(full.getLineStart(i),full.getLineEnd(i)).trimEnd(),height=h))
            y+=h
        }
    }
    private fun question(n:Int,q:Approved,blank:Int) {
        val bytes=q.image
        val opts=BitmapFactory.Options().apply { inJustDecodeBounds=true }
        val imageHeight=if(bytes.isEmpty()) 0 else {
            BitmapFactory.decodeByteArray(bytes,0,bytes.size,opts)
            require(opts.outWidth>0 && opts.outHeight>0)
            (opts.outHeight.toDouble()*TW/opts.outWidth).toInt().coerceIn(1,1080)
        }
        val title="$n. "+q.title
        space(minOf(1400,layout(title).height+imageHeight+blank*54+20))
        append(title)
        if(imageHeight>0) {
            space(imageHeight+8)
            pages.last().add(Part(y+8,image=bytes,height=imageHeight));y+=imageHeight+8
        }
        if(blank>0) {
            space(blank*54)
            pages.last().add(Part(y,lines=blank));y+=blank*54
        }
        y+=36
    }
    fun render(index:Int):Bitmap {
        val bitmap=Bitmap.createBitmap(W,H,Bitmap.Config.ARGB_8888)
        bitmap.setHasAlpha(false)
        val canvas=Canvas(bitmap)
        canvas.drawColor(Color.WHITE)
        val ink=textPaint()
        ink.isFakeBoldText=true
        canvas.drawText(if(answers) "参考答案与解析" else "练习卷",L.toFloat(),76f,ink)
        ink.isFakeBoldText=false
        canvas.drawText((index+1).toString()+" / "+size,W-230f,H-52f,ink)
        val rule=Paint().apply { color=0xffafb9c2.toInt();strokeWidth=2f }
        for(p in pages[index]) {
            if(p.image!=null) {
                val b=checkNotNull(BitmapFactory.decodeByteArray(p.image,0,p.image.size))
                val w=minOf(TW,p.height*b.width/b.height)
                canvas.drawBitmap(b,null,Rect(L,p.y,L+w,p.y+p.height),Paint(Paint.FILTER_BITMAP_FLAG))
                b.recycle()
            } else if(p.lines>0) {
                for(k in 1..p.lines) {
                    val line=p.y+54f*k
                    canvas.drawLine(L.toFloat(),line,W-L.toFloat(),line,rule)
                }
            } else canvas.drawText(p.text,L.toFloat(),p.y+layout(p.text).getLineBaseline(0).toFloat(),ink)
        }
        return bitmap
    }
    suspend fun export(context:Context,open:()->OutputStream)=withContext(Dispatchers.IO) {
        PDFBoxResourceLoader.init(context.applicationContext)
        PDDocument(MemoryUsageSetting.setupMixed(4L*1024*1024).setTempDir(context.cacheDir)).use { pdf->
            for(i in pages.indices) {
                ensureActive()
                val page=PDPage(PDRectangle(595f,842f))
                pdf.addPage(page)
                val pixels=render(i)
                try {
                    PDPageContentStream(pdf,page).use {
                        it.drawImage(LosslessFactory.createFromImage(pdf,pixels),0f,0f,595f,842f)
                    }
                } finally { pixels.recycle() }
            }
            ensureActive()
            open().use { pdf.save(it) }
        }
    }
    companion object {
        fun create(plan:Plan,bank:List<StudyItem>,approved:Map<String,Approved>,answers:Boolean):Worksheet {
            val ids=plan.ids.distinct()
            require(ids.size in 1..50 && plan.blank in 0..12) { "请选 1 至 50 题" }
            val paper=Worksheet(answers)
            val byId=bank.associateBy { it.id }
            for((i,id) in ids.withIndex()) {
                val q=requireNotNull(byId[id]) { "有题目已移除，请重新选题" }
                if(answers) paper.question(i+1,Approved(q.answer.ifBlank { "未填写" },byteArrayOf()),0)
                else {
                    val item=requireNotNull(approved[id]) { "请逐题确认纯题干和安全选区" }
                    require(q.title==item.title && q.answer==item.reviewedAnswer) { "题干或答案已修改，请重新检查" }
                    paper.question(i+1,item,plan.blank)
                }
            }
            return paper
        }
    }
}
