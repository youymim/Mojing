package cn.mojing.data

import androidx.room.*
import cn.mojing.core.Box
import kotlinx.coroutines.flow.Flow
import kotlin.math.max

@Entity
data class BoardStyle(@PrimaryKey val doc:String,val tint:Int=0,val spacing:Int=0,val opacity:Int=100,
    @ColumnInfo(defaultValue="0") val gridColor:Int=0) {
    init { require(gridColor==0 || gridColor ushr 24==255); require((tint==0 || tint ushr 24==255) && (spacing==0 || spacing in 8..128) && opacity in 0..100) }
}

@Entity(indices=[Index("doc")])
data class NamedArea(val doc:String,val name:String,@Embedded val area:Box,@PrimaryKey val id:String=uid()) {
    init {
        require(name.isNotBlank() && name.length<=120)
        require(area.l<area.r && area.t<area.b && listOf(area.l,area.r,area.t,area.b).all { it in -1e10..1e10 })
    }
}

private const val EXTENT="SELECT min(l) AS l,min(t) AS t,max(r) AS r,max(b) AS b FROM strokes "+
    "WHERE doc=:doc AND visible=1 AND layer NOT IN (SELECT id FROM layers WHERE doc=:doc AND shown=0)"

interface Boards {
    @Upsert suspend fun saveStyle(style:BoardStyle)
    @Query("SELECT * FROM BoardStyle WHERE doc=:doc") fun style(doc:String):Flow<BoardStyle?>
    @Query("SELECT * FROM NamedArea WHERE doc=:doc ORDER BY name,id") fun regions(doc:String):Flow<List<NamedArea>>
    @Upsert suspend fun saveRegion(value:NamedArea)
    @Delete suspend fun removeRegion(value:NamedArea)

    @Query("SELECT EXISTS(SELECT 1 FROM strokes WHERE doc=:doc) OR EXISTS(SELECT 1 FROM layers WHERE doc=:doc)")
    fun boardChanges(doc:String):Flow<Boolean>
    @Query(EXTENT+" GROUP BY doc") suspend fun extent(doc:String):Box?
    @Query(EXTENT+" GROUP BY CAST(((l+r)*0.5-:x)/:unit AS INTEGER),CAST(((t+b)*0.5-:y)/:unit AS INTEGER)")
    suspend fun bins(doc:String,x:Double,y:Double,unit:Double):List<Box>
    @Transaction suspend fun overview(doc:String):List<Box> {
        val a=extent(doc) ?: return emptyList()
        return bins(doc,a.l,a.t,max(1.0,max(a.r-a.l,a.b-a.t)/63))
    }
}
