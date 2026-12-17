package cn.mojing.data

import androidx.room.Entity

/** Rank 0 is the bottom. Document-local ids let v1/v2 notes implicitly own a base layer. */
@Entity(tableName="layers",primaryKeys=["doc","id"])
data class Layer(
    val doc:String,val id:String="base",val name:String="底稿",val rank:Int=0,
    val shown:Boolean=true,val locked:Boolean=false,val active:Boolean=true
) {
    val editable:Boolean get()=shown && !locked
}

fun validateLayers(doc:String,items:List<Layer>) {
    require(items.size in 1..32 && items.count { it.active }==1)
    require(items.any { it.id=="base" } && items.distinctBy { it.id }.size==items.size)
    items.forEachIndexed { i,l ->
        require(l.doc==doc && l.rank==i && l.id.length in 1..80 && ',' !in l.id)
        require(l.name.isNotBlank() && l.name.length<=120)
    }
}
