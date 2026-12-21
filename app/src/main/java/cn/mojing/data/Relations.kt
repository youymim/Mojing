package cn.mojing.data

import androidx.room.*
import cn.mojing.core.Box
import kotlinx.coroutines.flow.Flow

@Entity(tableName="pairs", primaryKeys=["pdf","board"],indices=[Index("board")])
data class Pairing(val pdf:String,val board:String,val used:Long=System.currentTimeMillis())

/** A board object references immutable page coordinates. Previews can always be regenerated. */
@Entity(tableName="excerpts",indices=[Index("pdf","page"),Index("board")])
data class Excerpt(
    @PrimaryKey val id:String=uid(), val pdf:String, val board:String, val title:String, val page:Int,
    @Embedded val crop:Box, val x:Double, val y:Double, val width:Double,
    val created:Long=System.currentTimeMillis(),
    val original:String?=null,val content:String?=null,val coordinates:String?=null,val textHeight:Double?=null
) {
    val height:Double get()=textHeight ?: width*(crop.b-crop.t)/(crop.r-crop.l)
    val bounds:Box get()=Box(x,y,x+width,y+height+28)
    init {
        if(original==null) require(content==null && coordinates==null && textHeight==null)
        else {
            require(original.isNotBlank() && original.length<=MAX_CLIP_TEXT && coordinates!=null)
            require(!content.isNullOrBlank() && content.length<=MAX_CLIP_TEXT && textHeight!=null)
        }
        require(page>=0 && crop.l>=0 && crop.t>=0 && crop.r<=1e6 && crop.b<=1e6)
        require(crop.r>crop.l && crop.b>crop.t && width in 1.0..100000.0 && height in 0.01..100000.0)
        require(kotlin.math.abs(x)<=1e11 && kotlin.math.abs(y)<=1e11)
    }
}

@Dao
interface Relations {
    @Query("SELECT * FROM pairs ORDER BY used DESC") fun pairs():Flow<List<Pairing>>
    @Query("SELECT * FROM excerpts ORDER BY created ASC") fun excerpts():Flow<List<Excerpt>>
    @Query("""SELECT * FROM excerpts WHERE board=:board AND x<:right AND x+width>:left
        AND y<:bottom AND y+coalesce(textHeight,width*(b-t)/(r-l))>:top ORDER BY created ASC, rowid ASC""")
    suspend fun boardExcerpts(board:String,left:Double,top:Double,right:Double,bottom:Double):List<Excerpt>
    @Upsert suspend fun connect(row:Pairing)
    @Insert suspend fun insert(row:Excerpt)
    @Query("UPDATE excerpts SET x=:x, y=:y WHERE id=:id") suspend fun move(id:String,x:Double,y:Double)
    @Query("UPDATE excerpts SET content=:value, textHeight=:height WHERE id=:id AND original IS NOT NULL")
    suspend fun editText(id:String,value:String,height:Double):Int
    @Delete suspend fun delete(row:Excerpt)
}
