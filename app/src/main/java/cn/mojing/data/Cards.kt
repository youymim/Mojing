package cn.mojing.data

import android.content.Context
import android.graphics.*
import android.net.Uri
import android.text.StaticLayout
import android.text.TextPaint
import cn.mojing.core.*
import cn.mojing.editor.ExcerptLayer
import com.tom_roush.pdfbox.pdmodel.PDDocument
import com.tom_roush.pdfbox.pdmodel.PDPageContentStream
import com.tom_roush.pdfbox.pdmodel.graphics.image.LosslessFactory
import com.tom_roush.pdfbox.util.Matrix as PdfMatrix
import java.io.*
import java.security.MessageDigest
import kotlinx.coroutines.*
import kotlin.math.*

internal class Pictures(private val ctx:Context) {
    val folder get()=File(ctx.filesDir,"pictures").apply { check(isDirectory || mkdirs()) }
    fun file(key:String):File {
        require(key.matches(Regex("[0-9a-f]{64}")))
        return File(folder,key)
    }
    fun decode(file:File,edge:Int):Bitmap {
        require(file.length() in 1..LIMIT) { "图片缺失或超过 48 MiB" }
        return ImageDecoder.decodeBitmap(ImageDecoder.createSource(file)) { decoder,info,_ ->
            val w=info.size.width;val h=info.size.height
            require(w>0 && h>0 && w.toLong()*h<=160000000 && max(w,h)<=40000 && !info.isAnimated) {
                "请选择不超过 1.6 亿像素的静态图片"
            }
            decoder.allocator=ImageDecoder.ALLOCATOR_SOFTWARE
            decoder.setTargetSampleSize(max(1,ceil(max(w,h).toDouble()/edge).toInt()))
            decoder.setOnPartialImageListener { false }
        }
    }
    suspend fun import(uri:Uri):Pair<String,Double> = withContext(Dispatchers.IO) {
        requireNotNull(ctx.contentResolver.openInputStream(uri)).use { store(it) }
    }
    internal suspend fun store(input:InputStream):Pair<String,Double> {
        val temp=File.createTempFile("photo-",".part",folder)
        try {
            val sha=MessageDigest.getInstance("SHA-256")
            temp.outputStream().use { out ->
                val bytes=ByteArray(65536)
                var total=0L
                while(true) {
                    currentCoroutineContext().ensureActive()
                    val n=input.read(bytes)
                    if(n<0) break
                    total+=n
                    require(total<=LIMIT && folder.usableSpace>8388608) { "图片过大或空间不足" }
                    out.write(bytes,0,n)
                    sha.update(bytes,0,n)
                }
            }
            val key=sha.digest().joinToString("") { "%02x".format(it) }
            val bitmap=decode(temp,1280)
            val ratio=bitmap.height.toDouble()/bitmap.width
            bitmap.recycle()
            currentCoroutineContext().ensureActive()
            val target=file(key)
            if(target.exists()) check(matches(target,key)) { "已有图片已损坏" }
            else check(temp.renameTo(target)) { "图片保存失败" }
            return key to ratio
        } finally { temp.delete() }
    }
    companion object {
        const val LIMIT=48L*1024*1024
        fun matches(file:File,key:String):Boolean {
            if(file.length() !in 1..LIMIT) return false
            val sha=MessageDigest.getInstance("SHA-256")
            file.inputStream().use { input ->
                val buf=ByteArray(65536)
                while(true) {
                    val n=input.read(buf)
                    if(n<0) break
                    sha.update(buf,0,n)
                }
            }
            return sha.digest().joinToString("") { "%02x".format(it) }==key
        }
    }
}

private fun layout(text:String,size:Int,color:Int,spacing:Float=3f):StaticLayout {
    val paint=TextPaint(Paint.ANTI_ALIAS_FLAG).apply { textSize=size.toFloat();this.color=color }
    return StaticLayout.Builder.obtain(text,0,text.length,paint,376).setLineSpacing(spacing,1f).build()
}

internal fun textCard(kind:CardKind,text:String,font:Int,center:Dot,width:Double,angle:Double=0.0):Card {
    val limit=if(kind==CardKind.TEXT) MAX_CLIP_TEXT else 4000
    require(text.isNotBlank() && text.length<=limit && font in 8..96)
    val height=max(if(kind==CardKind.NOTE) 192 else 48,layout(text,font,Color.BLACK).height+24)
    require((kind==CardKind.TEXT || height<=4096) && width*height/400<=1e6) { "文字过长，请分成多个文本框" }
    return Card(kind,center,width,width*height/400,angle,text,font)
}

/** Only the thumbnail reads the original slot. The stored link targets the logical copy. */
internal suspend fun Catalog.previewSource(s:Stroke):Stroke {
    val card=s.card ?: return s
    val link=card.source ?: return s
    if(card.text.isNotEmpty()) return s
    val slot=originalPage(link.pdf,link.page) ?: return s
    return s.copy(card=card.copy(source=link.copy(page=slot)))
}

// The card cache owns the bitmaps. Keep only a bounded set of their precomputed long-text
// layouts so a zoomed-in viewport can draw the visible lines at device resolution.
private val longTextPreviews=java.util.WeakHashMap<Bitmap,StaticLayout>()
internal fun clearLongTextPreviews()=synchronized(longTextPreviews) { longTextPreviews.clear() }

private fun StaticLayout.drawTextBox(canvas:Canvas,w:Float,h:Float) {
    canvas.save()
    canvas.scale(w/400f,min(w/400f,h/(height+24)))
    canvas.translate(12f,12f)
    draw(canvas)
    canvas.restore()
}

internal fun renderCard(context:Context,s:Stroke,edge:Int):Bitmap {
    val card=requireNotNull(s.card)
    if(card.kind==CardKind.IMAGE) {
        val pictures=Pictures(context)
        val file=pictures.file(card.image)
        check(Pictures.matches(file,card.image)) { "图片原件缺失或校验失败" }
        return pictures.decode(file,edge)
    }
    if(card.kind==CardKind.CLIP && card.text.isEmpty()) {
        val link=requireNotNull(card.source)
        val source=File(context.filesDir,"originals/${link.pdf}.pdf")
        check(source.isFile) { "找不到摘录原件，请恢复原件" }
        return source.openPdf().use { pdf ->
            pdf.openPage(link.page).use { page -> ExcerptLayer.preview(page,link.crop,edge*edge) }
        }
    }
    val h=400*card.height/card.width
    val k=min(edge/400.0,edge/h)
    val bitmap=Bitmap.createBitmap(ceil(k*400).toInt().coerceIn(1,edge),ceil(k*h).toInt().coerceIn(1,edge),Bitmap.Config.ARGB_8888)
    val canvas=Canvas(bitmap)
    canvas.scale(k.toFloat(),k.toFloat())
    if(card.kind==CardKind.CLIP) drawTextClip(canvas,clipLayout(card.text),0f,0f,400f)
    else {
        if(card.kind==CardKind.NOTE) {
            canvas.drawColor(0xffffedab.toInt())
            canvas.drawRect(0f,0f,400f,6f,Paint().apply { color=0xffe9b944.toInt() })
        }
        // Original text excerpts used 2 px line spacing. A detached card keeps its exact
        // geometry, so fit the layout even on devices with different font metrics.
        val normal=layout(card.text,card.font,s.tip.argb)
        val body=if(card.kind==CardKind.TEXT && card.font==16 && normal.height+24>h+.01)
            layout(card.text,16,s.tip.argb,2f) else normal
        body.drawTextBox(canvas,400f,h.toFloat())
        if(card.kind==CardKind.TEXT && body.height>4096) synchronized(longTextPreviews) {
            if(longTextPreviews.size>=32) longTextPreviews.keys.iterator().run { if(hasNext()) { next();remove() } }
            longTextPreviews[bitmap]=body
        }
    }
    return bitmap
}

internal fun drawCard(canvas:Canvas,card:Card,bitmap:Bitmap?,left:Double,top:Double,scale:Double,screen:Boolean=false) {
    val w=(card.width*scale).toFloat();val h=(card.height*scale).toFloat()
    canvas.save()
    canvas.translate(((card.center.x-left)*scale).toFloat(),((card.center.y-top)*scale).toFloat())
    canvas.rotate(Math.toDegrees(card.angle).toFloat())
    val paint=Paint(Paint.ANTI_ALIAS_FLAG or Paint.FILTER_BITMAP_FLAG)
    val dest=RectF(-w/2,-h/2,w/2,h/2)
    val body=if(bitmap!=null && card.kind==CardKind.TEXT && h>0 && w>0)
        synchronized(longTextPreviews) { longTextPreviews[bitmap] } else null
    if(body!=null) {
        canvas.save()
        canvas.clipRect(dest)
        canvas.translate(dest.left,dest.top)
        body.drawTextBox(canvas,w,h)
        canvas.restore()
    } else if(bitmap!=null) canvas.drawBitmap(bitmap,null,dest,paint)
    else {
        paint.color=0xffe2eaf2.toInt()
        canvas.drawRect(dest,paint)
    }
    val link=card.source
    if(screen && link!=null) {
        val strip=min(h*.22f,(26*scale).toFloat())
        paint.color=0xcfe6effa.toInt()
        canvas.drawRect(-w/2,h/2-strip,w/2,h/2,paint)
        canvas.clipRect(dest)
        paint.color=0xff365b87.toInt()
        paint.textSize=strip*.56f
        canvas.drawText("↗ 第 ${link.page+1} 页 · ${link.title}",-w/2+4,h/2-strip*.28f,paint)
    }
    canvas.restore()
}

/** Only embed pixels inside the exported region. Surrounding pen strokes remain vector paths. */
internal fun PDPageContentStream.cardPixels(ctx:Context,pdf:PDDocument,s:Stroke,area:Box,absolute:Boolean=false) {
    val b=s.bounds
    val l=max(area.l,b.l);val t=max(area.t,b.t)
    val w=min(b.r,area.r)-l;val h=min(b.b,area.b)-t
    if(w<=0 || h<=0) return
    val k=min(2.0,2048/max(w,h))
    val pixels=Bitmap.createBitmap(ceil(w*k).toInt().coerceIn(1,2048),ceil(h*k).toInt().coerceIn(1,2048),Bitmap.Config.ARGB_8888)
    try {
        val image=renderCard(ctx,s,2048)
        try { drawCard(Canvas(pixels),requireNotNull(s.card),image,l,t,k) }
        finally { image.recycle() }
        val obj=LosslessFactory.createFromImage(pdf,pixels)
        val x=if(absolute) l else l-area.l
        val y=if(absolute) t else t-area.t
        drawImage(obj,PdfMatrix(w.toFloat(),0f,0f,-h.toFloat(),x.toFloat(),(y+h).toFloat()))
    } finally { pixels.recycle() }
}
