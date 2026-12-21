package cn.mojing.data

import android.content.Context
import cn.mojing.core.*
import com.tom_roush.pdfbox.android.PDFBoxResourceLoader
import com.tom_roush.pdfbox.cos.*
import com.tom_roush.pdfbox.io.MemoryUsageSetting
import com.tom_roush.pdfbox.pdmodel.PDDocument
import com.tom_roush.pdfbox.pdmodel.interactive.action.PDActionGoTo
import com.tom_roush.pdfbox.pdmodel.interactive.documentnavigation.destination.*
import com.tom_roush.pdfbox.pdmodel.interactive.documentnavigation.outline.PDOutlineItem
import java.io.File
import kotlinx.coroutines.*

data class Target(val page:Int,val point:Dot?,val zoom:Double?)
data class Heading(val title:String,val parent:Int?,val depth:Int,val target:Target?)
data class Outline(val rows:List<Heading>,val damaged:Boolean)

private fun PDDocument.resolve(item:PDOutlineItem):Target? {
    val dest=item.destination ?: (item.action as? PDActionGoTo)?.destination
    val d=when(dest) {
        is PDNamedDestination -> documentCatalog.findNamedDestinationPage(dest)
        is PDPageDestination -> dest
        else -> null
    } ?: return null
    val page=d.page?.let { pages.indexOf(it) } ?: d.pageNumber
    if(page !in 0 until numberOfPages) return null
    val geo=getPage(page).geometry()
    val a=d.cosObject
    fun number(i:Int)=if(i<a.size()) (a.getObject(i) as? COSNumber)?.doubleValue() else null
    val x=when(d) {
        is PDPageXYZDestination,is PDPageFitRectangleDestination,is PDPageFitHeightDestination -> number(2)
        else -> null
    }
    val y=when(d) {
        is PDPageXYZDestination -> number(3)
        is PDPageFitWidthDestination -> number(2)
        is PDPageFitRectangleDestination -> number(5)
        else -> null
    }
    val center=geo.original(Dot(geo.size.width*.5,geo.size.height*.5))
    val point=if(x==null && y==null) null else geo.local(Dot((x ?: center.x).coerceIn(geo.crop.l,geo.crop.r),
        (y ?: center.y).coerceIn(geo.crop.t,geo.crop.b)))
    return Target(page,point,if(d is PDPageXYZDestination) number(4)?.takeIf { it in .08..48.0 } else null)
}

suspend fun readOutline(context:Context,file:File):Outline=withContext(Dispatchers.IO) {
    PDFBoxResourceLoader.init(context)
    val job=currentCoroutineContext().job
    PDDocument.load(file,MemoryUsageSetting.setupMixed(6L*1024*1024).setTempDir(context.cacheDir)).use { pdf ->
        val rows=mutableListOf<Heading>()
        val seen=java.util.IdentityHashMap<COSDictionary,Boolean>()
        var damaged=false
        fun visit(first:PDOutlineItem?,parent:Int?,depth:Int) {
            var current=first
            while(current!=null) {
                job.ensureActive()
                val item=current
                if(depth>=32 || rows.size>=5000 || seen.put(item.cosObject,true)!=null) { damaged=true;return }
                val target=try { pdf.resolve(item) } catch(_:Exception) { damaged=true;null }
                val index=rows.size
                val title=item.title?.take(256)?.takeIf { it.isNotBlank() }
                if(title==null || (target==null && item.firstChild==null)) damaged=true
                rows.add(Heading(title ?: "无标题",parent,depth,target))
                visit(item.firstChild,index,depth+1)
                current=item.nextSibling
            }
        }
        visit(pdf.documentCatalog.documentOutline?.firstChild,null,0)
        Outline(rows,damaged)
    }
}
