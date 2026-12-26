package cn.mojing.data

import androidx.room.*
import cn.mojing.core.*
import kotlinx.coroutines.flow.map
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

fun Excerpt.asStroke(layer:String="base",revision:String=uid()):Stroke {
    val link=Source(pdf,page,crop,title,created,original.orEmpty(),coordinates.orEmpty())
    return Card(CardKind.CLIP,Dot(x+width/2,y+height/2),width,height,text=content.orEmpty(),source=link)
        .stroke(revision,0xff213451.toInt(),Item(id,layer,rank=-1))
}

fun Stroke.excerpt(board:String):Excerpt {
    val c=requireNotNull(card)
    val s=requireNotNull(c.source)
    return Excerpt(item.key,s.pdf,board,s.title,s.page,s.crop,c.center.x-c.width/2,c.center.y-c.height/2,
        c.width,s.created,s.original.ifEmpty { null },c.text.ifEmpty { null },s.coordinates.ifEmpty { null },
        if(s.original.isEmpty()) null else c.height)
}

fun Stroke.row(doc:String,page:Int,layer:String=item.layer)=InkRow(id,doc,page,bounds,InkCodec.encode(this),
    layer=layer,objectKey=item.key,bundle=item.bundle,zIndex=item.rank,frozen=item.locked)

fun InkRow.stroke():Stroke {
    val s=InkCodec.decode(id,data)
    val meta=Item(objectKey.ifEmpty { s.item.key },layer,bundle,zIndex,frozen)
    return if(meta==s.item) s else s.copy(meta=meta)
}

@Dao
abstract class Relations {
    @Query("SELECT * FROM pairs ORDER BY used DESC") abstract fun pairs():Flow<List<Pairing>>
    @Upsert abstract suspend fun connect(row:Pairing)
    @Query("""SELECT s.* FROM strokes s LEFT JOIN layers l ON s.doc=l.doc AND s.layer=l.id
        WHERE s.visible=1 AND coalesce(l.shown,1)=1 AND hex(substr(s.data,5,2))='0503'
        ORDER BY l.rank,s.zIndex,s.rowid""")
    protected abstract fun clips():Flow<List<InkRow>>
    fun excerpts():Flow<List<Excerpt>> = clips().map { rows->rows.map { it.stroke().excerpt(it.doc) } }

    // Legacy import adapter. Interactive edits use the same transactions as all other objects.
    @Insert protected abstract suspend fun put(row:InkRow)
    open suspend fun insert(row:Excerpt) { put(row.asStroke().row(row.board,0)) }
    @Query("SELECT * FROM strokes WHERE objectKey=:id AND visible=1 AND hex(substr(data,5,2))='0503'")
    protected abstract suspend fun lookup(id:String):InkRow?
    @Update protected abstract suspend fun update(row:InkRow)
    @Transaction
    open suspend fun editText(id:String,value:String,height:Double):Int {
        val row=lookup(id) ?: return 0
        val s=row.stroke()
        val clip=s.excerpt(row.doc)
        require(clip.original!=null)
        val next=clip.copy(content=value,textHeight=height).asStroke(row.layer,s.id)
        update(row.copy(bounds=next.bounds,data=InkCodec.encode(next)))
        return 1
    }
}

/** Keep the legacy table readable and project every original clip once, inside Room's upgrade transaction. */
internal val mixedMigration=object:androidx.room.migration.Migration(8,9) {
    override fun migrate(db:androidx.sqlite.db.SupportSQLiteDatabase) {
        db.execSQL("ALTER TABLE strokes ADD COLUMN objectKey TEXT NOT NULL DEFAULT ''")
        db.execSQL("ALTER TABLE strokes ADD COLUMN bundle TEXT NOT NULL DEFAULT ''")
        db.execSQL("ALTER TABLE strokes ADD COLUMN zIndex INTEGER NOT NULL DEFAULT 0")
        db.execSQL("ALTER TABLE strokes ADD COLUMN frozen INTEGER NOT NULL DEFAULT 0")
        db.execSQL("ALTER TABLE edits ADD COLUMN batch TEXT NOT NULL DEFAULT ''")
        db.execSQL("CREATE INDEX index_strokes_doc_bundle ON strokes(doc,bundle)")
        db.query("""SELECT id,pdf,board,title,page,l,t,r,b,x,y,width,created,original,content,coordinates,textHeight
            FROM excerpts ORDER BY created,rowid""").use { c ->
            while(c.moveToNext()) {
                val clip=Excerpt(c.getString(0),c.getString(1),c.getString(2),c.getString(3),c.getInt(4),
                    Box(c.getDouble(5),c.getDouble(6),c.getDouble(7),c.getDouble(8)),c.getDouble(9),
                    c.getDouble(10),c.getDouble(11),c.getLong(12),c.getString(13),c.getString(14),
                    c.getString(15),if(c.isNull(16)) null else c.getDouble(16))
                val s=clip.asStroke()
                val b=s.bounds
                db.execSQL("""INSERT INTO strokes(id,doc,page,l,t,r,b,data,visible,layer,objectKey,zIndex)
                    VALUES(?,?,0,?,?,?,?,?,1,'base',?,-1)""",
                    arrayOf(s.id,clip.board,b.l,b.t,b.r,b.b,InkCodec.encode(s),clip.id))
            }
        }
    }
}
