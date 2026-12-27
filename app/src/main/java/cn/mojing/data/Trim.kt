package cn.mojing.data

import android.graphics.Bitmap
import android.graphics.Color
import android.graphics.Matrix
import android.graphics.pdf.PdfRenderer
import cn.mojing.core.*
import kotlinx.coroutines.*
import java.io.File
import kotlin.math.*

internal fun PaperTransform.renderMatrix(k:Float):Matrix {
    val origin=display(Dot(0.0,0.0))
    return Matrix().apply {
        setRotate(turn*90f)
        postTranslate(origin.x.toFloat(),origin.y.toFloat())
        postScale(k,k)
    }
}

internal fun PdfRenderer.Page.trim():Insets {
    val k=min(1f,768f/max(width,height))
    val w=ceil(width*k).toInt()
    val h=ceil(height*k).toInt()
    val image=Bitmap.createBitmap(w,h,Bitmap.Config.ARGB_8888)
    try {
        image.eraseColor(Color.WHITE)
        render(image,null,Matrix().apply { setScale(k,k) },PdfRenderer.Page.RENDER_MODE_FOR_DISPLAY)
        val pixels=IntArray(w)
        var left=w
        var top=h
        var right=0
        var bottom=0
        for(y in 0 until h) {
            image.getPixels(pixels,0,w,0,y,w,1)
            for(x in pixels.indices) {
                val c=pixels[x]
                if(minOf(Color.red(c),Color.green(c),Color.blue(c))<242) {
                    left=min(left,x);top=min(top,y)
                    right=max(right,x+1);bottom=y+1
                }
            }
        }
        if(bottom==0) return Insets()
        fun inset(n:Int)=max(0,((n-2)/k).toInt()-6)
        return Insets(inset(left),inset(top),inset(w-right),inset(h-bottom))
    } finally { image.recycle() }
}

internal suspend fun PagePlan.trim(file:File,id:Int?,manual:Insets?):PagePlan=withContext(Dispatchers.IO) {
    val known=mutableMapOf<Int,Insets>()
    file.openPdf().use { pdf ->
        copy(leaves=leaves.map { p ->
            ensureActive()
            if(p.removed || (id!=null && id!=p.id)) p else {
                val edges=manual ?: known.getOrPut(p.source) {
                    if(p.source<0) Insets() else pdf.openPage(p.source).use { it.trim() }
                }
                p.copy(edges=edges).also { it.transform(pdf.measure(it)) }
            }
        })
    }
}
