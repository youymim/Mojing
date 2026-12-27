package cn.mojing.data

import androidx.room.*
import cn.mojing.core.*
import kotlinx.coroutines.*
import java.io.*

data class PageTotal(val doc:String,val total:Int)

@Entity(tableName="pdf_pages",primaryKeys=["doc","id"])
data class PageRow(val doc:String,val id:Int,val rank:Int,val source:Int,val turn:Int,
                   @Embedded val edges:Insets,val removed:Boolean,val copiedFrom:Int?,val spread:Spread) {
    fun leaf()=Leaf(id,source,turn,edges,removed,copiedFrom)
}

fun PagePlan.rows(doc:String)=leaves.mapIndexed { i,p ->
    PageRow(doc,p.id,i,p.source,p.turn,p.edges,p.removed,p.copiedFrom,spread)
}

suspend fun Catalog.plan(d:Document):PagePlan {
    val rows=pageRows(d.id)
    if(rows.isEmpty()) return PagePlan(d.pages).copy(template=d.template)
    require(rows.size==d.pages)
    return PagePlan(rows.maxOf { it.source }+1,rows.map { it.leaf() },rows.first().spread,d.template)
}

internal fun DataOutputStream.writePlan(plan:PagePlan) {
    writeInt(plan.originals)
    writeUTF(plan.spread.name)
    for(p in plan.leaves) {
        writeInt(p.id);writeInt(p.source);writeInt(p.turn)
        with(p.edges) { writeInt(left);writeInt(top);writeInt(right);writeInt(bottom) }
        writeBoolean(p.removed);writeInt(p.copiedFrom ?: -1)
    }
}

internal fun DataInputStream.readPlan(count:Int,template:Int?=null):PagePlan {
    val originals=readInt()
    val spread=Spread.valueOf(readUTF())
    return PagePlan(originals,List(count) {
        Leaf(readInt(),readInt(),readInt(),Insets(readInt(),readInt(),readInt(),readInt()),
            readBoolean(),readInt().takeUnless { it == -1 })
    },spread,template)
}

internal val blankSize=PageSize(595,842)
internal fun android.graphics.pdf.PdfRenderer.measure(leaf:Leaf)=if(leaf.source<0) blankSize
    else openPage(leaf.source).use { PageSize(it.width,it.height) }
