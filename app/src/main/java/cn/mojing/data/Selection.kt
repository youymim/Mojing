package cn.mojing.data

import cn.mojing.core.*
import kotlinx.coroutines.*

/** Query in bounded batches. A group with any hidden/locked member is excluded as a whole. */
internal suspend fun Catalog.selectObjects(doc:String,page:Int,polygon:Lasso):InkGroup? {
    val stack=layers(doc).ifEmpty { listOf(Layer(doc)) }
    val editable=stack.filter { it.editable }.associateBy { it.id }
    val selected=linkedMapOf<String,Stroke>()
    val groups=linkedSetOf<String>()
    val area=polygon.bounds
    var bytes=0L
    var samples=0L
    fun include(row:InkRow,s:Stroke) {
        if(s.id in selected) return
        samples+=s.points.size+s.contours.sumOf { it.size }
        bytes+=row.data.size
        require(selected.size<12000 && samples<=1000000 && bytes<=32L*1024*1024) { "选区过大，请分批处理" }
        selected[s.id]=s.copy(meta=s.item)
    }
    for(layer in editable.keys) {
        var offset=0
        while(true) {
            val batch=objectBatch(doc,page,layer,area.l,area.t,area.r,area.b,offset)
            for(row in batch) {
                currentCoroutineContext().ensureActive()
                if(row.frozen) continue
                val s=row.stroke()
                if(s.tip.mark!=null || !polygon.selects(s)) continue
                if(row.bundle.isNotEmpty()) groups.add(row.bundle)
                include(row,s)
            }
            offset+=batch.size
            if(batch.size<32) break
        }
    }
    val blocked=hashSetOf<String>()
    for(keys in groups.chunked(300)) {
        var offset=0
        while(true) {
            val batch=members(doc,page,keys,offset)
            for(row in batch) {
                currentCoroutineContext().ensureActive()
                if(row.frozen || row.layer !in editable) blocked.add(row.bundle)
                else include(row,row.stroke())
            }
            offset+=batch.size
            if(batch.size<32) break
        }
    }
    return selected.values.filter { it.item.bundle !in blocked }
        .sortedWith(compareBy({editable.getValue(it.item.layer).rank},{it.item.rank}))
        .takeIf { it.isNotEmpty() }?.let(::InkGroup)
}
