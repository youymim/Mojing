package cn.mojing.data

import android.content.Context
import androidx.room.*
import cn.mojing.core.*
import kotlinx.coroutines.flow.Flow
import java.util.UUID

fun uid(): String = UUID.randomUUID().toString()
enum class Kind { NOTE, BOARD, PDF }
enum class Paper { PLAIN, DOTS, GRID, LINES, CREAM }

@Entity(tableName="documents", indices=[Index("folder"), Index("access")])
data class Document(
    @PrimaryKey val id: String = uid(), val name: String, val kind: Kind,
    val folder: String? = null, val pages: Int = 1, val page: Int = 0,
    val sha256: String? = null, val access: Long = System.currentTimeMillis(),
    val favorite: Boolean = false, val pinned: Boolean = false, val trash: Boolean = false,
    val paper: Paper = if (kind==Kind.NOTE) Paper.LINES else Paper.DOTS
)
@Entity(tableName="folders")
data class Folder(@PrimaryKey val id: String = uid(), val name: String, val parent: String? = null)
@Entity(tableName="tags", indices=[Index(value=["name"], unique=true)])
data class Tag(@PrimaryKey val id: String = uid(), val name: String)
@Entity(tableName="document_tags", primaryKeys=["doc","tag"])
data class Membership(val doc: String,val tag: String)
@Entity(tableName="cameras", primaryKeys=["doc","page"])
data class CameraRow(val doc: String,val page: Int, @Embedded val pose: Pose)
@Entity(tableName="bookmarks",primaryKeys=["doc","id"])
data class Bookmark(val doc:String,val name:String,@Embedded val pose:Pose,val id:String=uid()) {
    init {
        require(name.isNotBlank() && name.length<=120)
        require(pose.zoom in .08..48.0 && kotlin.math.abs(pose.x)<=1e10 && kotlin.math.abs(pose.y)<=1e10)
    }
}
@Entity(tableName="reading")
data class ReaderSettings(@PrimaryKey val doc:String,val mode:Reading)

@Entity(tableName="pdf_marks",primaryKeys=["doc","id"])
data class PdfMark(val doc:String,val page:Int,val name:String,@Embedded val pose:Pose,
                   val archived:Boolean=false,val id:String=uid()) {
    init {
        require(page>=0 && name.isNotBlank() && name.length<=120)
        require(pose.zoom in .08..48.0 && kotlin.math.abs(pose.x)<=1e10 && kotlin.math.abs(pose.y)<=1e10)
    }
}

@Entity(tableName="strokes",indices=[Index("doc","page","layer","visible","l"),Index("doc","page","visible","t")])
data class InkRow(@PrimaryKey val id: String,val doc: String,val page: Int,
                  @Embedded val bounds: Box,val data: ByteArray,val visible: Boolean = true,
                  @ColumnInfo(defaultValue="'base'") val layer:String="base")
@Entity(tableName="edits",indices=[Index("doc","page","undone","seq"),Index(value=["token"],unique=true)])
data class Edit(@PrimaryKey(autoGenerate=true) val seq: Long=0,val token: String,
                val doc: String,val page: Int,val draw: Boolean,val ids: String,
                val undone: Boolean=false,val time: Long=System.currentTimeMillis(),
                @ColumnInfo(defaultValue="''") val priorIds:String="",
                @ColumnInfo(defaultValue="'base'") val layer:String="base",
                @ColumnInfo(defaultValue="0") val cut:Boolean=false)

data class ExportRow(val ordinal:Long, val id:String, val data:ByteArray)

// Read only the codec tag and RGB bytes for the list, never whole documents of sample data.
data class AnnotationRow(val id:String,val page:Int,@Embedded val area:Box,val kind:String,val rgb:String) {
    val style get()=when(kind) {
        "0200"->MarkStyle.HIGHLIGHT
        "0201"->MarkStyle.UNDERLINE
        "0202"->MarkStyle.STRIKE
        else->null
    }
    val label get()=style?.label ?: if(kind.startsWith("04")) "图形"
        else if(kind=="0103" || kind=="0303") "荧光笔" else "手写"
    val color get()=rgb.toInt(16) or 0xff000000.toInt()
}

@Dao
abstract class Catalog {
    @Query("SELECT * FROM reading WHERE doc=:doc")
    abstract suspend fun reader(doc:String):ReaderSettings?
    @Upsert abstract suspend fun putReader(settings:ReaderSettings)
    @Transaction
    open suspend fun position(row:CameraRow,mode:Reading) {
        camera(row)
        putReader(ReaderSettings(row.doc,mode))
        opened(row.doc,row.page,System.currentTimeMillis())
    }
    @Query("SELECT * FROM pdf_marks WHERE doc=:doc ORDER BY rowid DESC")
    abstract fun pdfMarks(doc:String):Flow<List<PdfMark>>
    @Upsert abstract suspend fun putMark(item:PdfMark)
    @Delete abstract suspend fun deleteMark(item:PdfMark)

    @Query("SELECT * FROM layers WHERE doc=:doc ORDER BY rank")
    abstract suspend fun layers(doc:String):List<Layer>
    @Upsert abstract suspend fun putLayers(stack:List<Layer>)
    @Query("""INSERT INTO strokes(id,doc,page,l,t,r,b,data,visible,layer)
        SELECT lower(hex(randomblob(16))),doc,page,l,t,r,b,data,1,:target FROM strokes
        WHERE doc=:doc AND layer=:source AND visible=1 ORDER BY rowid""")
    protected abstract suspend fun copyInk(doc:String,source:String,target:String)
    @Query("""SELECT * FROM strokes WHERE doc=:doc AND layer=:target AND hex(substr(data,5,1))='04'
        AND id>:after ORDER BY id LIMIT 128""")
    protected abstract suspend fun copiedFigures(doc:String,target:String,after:String):List<InkRow>
    @Query("UPDATE strokes SET data=:data WHERE id=:id")
    protected abstract suspend fun setData(id:String,data:ByteArray)
    @Transaction
    open suspend fun changeLayers(doc:String,stack:List<Layer>,source:String?) {
        validateLayers(doc,stack)
        val old=layers(doc).ifEmpty { listOf(Layer(doc)) }
        if(old==stack) return
        require(old.all { l-> stack.any { it.id==l.id } })
        if(source!=null) {
            val dest=stack.single { it.active }.id
            require(old.any { it.id==source } && old.none { it.id==dest })
            copyInk(doc,source,dest)
            var after=""
            while(true) {
                val batch=copiedFigures(doc,dest,after)
                if(batch.isEmpty()) break
                for(row in batch) {
                    val s=InkCodec.decode(row.id,row.data)
                    setData(row.id,InkCodec.encode(s.copy(figure=requireNotNull(s.figure).copy(id=UUID.randomUUID()))))
                }
                after=batch.last().id
            }
        }
        putLayers(stack)
    }
    @Query("SELECT * FROM documents ORDER BY pinned DESC, access DESC") abstract fun documents(): Flow<List<Document>>
    @Query("SELECT * FROM folders ORDER BY name") abstract fun folders(): Flow<List<Folder>>
    @Query("SELECT * FROM tags ORDER BY name") abstract fun tags(): Flow<List<Tag>>
    @Query("SELECT * FROM document_tags") abstract fun memberships(): Flow<List<Membership>>
    @Query("SELECT * FROM documents WHERE id=:doc") abstract suspend fun find(doc: String): Document?
    @Insert abstract suspend fun create(d: Document)
    @Insert abstract suspend fun folder(f: Folder)
    @Insert(onConflict=OnConflictStrategy.IGNORE) abstract suspend fun tag(t: Tag)
    @Insert(onConflict=OnConflictStrategy.IGNORE) abstract suspend fun assign(m: Membership)
    @Delete abstract suspend fun unassign(m: Membership)
    @Query("UPDATE documents SET folder=:parent WHERE id=:doc") abstract suspend fun move(doc:String,parent:String?)
    @Query("UPDATE documents SET trash=NOT trash WHERE id=:doc") abstract suspend fun trash(doc:String)
    @Query("UPDATE documents SET favorite=NOT favorite WHERE id=:doc") abstract suspend fun star(doc:String)
    @Query("UPDATE documents SET pinned=NOT pinned WHERE id=:doc") abstract suspend fun pin(doc:String)
    @Query("UPDATE documents SET name=:name WHERE id=:doc") abstract suspend fun rename(doc:String,name:String)
    @Query("UPDATE documents SET paper=:paper WHERE id=:doc") abstract suspend fun paper(doc:String,paper: Paper)
    @Query("UPDATE documents SET access=:at, page=:p WHERE id=:doc") abstract suspend fun opened(doc:String,p:Int,at:Long)
    @Query("SELECT * FROM cameras WHERE doc=:doc AND page=:p") abstract suspend fun camera(doc:String,p:Int): CameraRow?
    @Upsert abstract suspend fun camera(row:CameraRow)
    @Query("SELECT * FROM bookmarks WHERE doc=:doc ORDER BY rowid DESC")
    abstract fun bookmarks(doc:String):Flow<List<Bookmark>>
    @Upsert abstract suspend fun putBookmark(item:Bookmark)
    @Delete abstract suspend fun deleteBookmark(item:Bookmark)
    @Query("""SELECT * FROM strokes WHERE doc=:doc AND page=:p AND visible=1
        AND r>=:left AND l<=:right AND b>=:top AND t<=:bottom ORDER BY rowid""")
    abstract suspend fun region(doc:String,p:Int,left:Double,top:Double,right:Double,bottom:Double): List<InkRow>
    @Query("""SELECT * FROM strokes WHERE doc=:doc AND page=:p AND visible=1 AND layer=:layer
        AND r>=:left AND l<=:right AND b>=:top AND t<=:bottom ORDER BY rowid""")
    abstract suspend fun layerRegion(doc:String,p:Int,layer:String,left:Double,top:Double,right:Double,bottom:Double):List<InkRow>
    @Query("""SELECT id,page,l,t,r,b,hex(substr(data,5,2)) AS kind,hex(substr(data,8,3)) AS rgb
        FROM strokes WHERE doc=:doc AND visible=1 ORDER BY page,rowid""")
    abstract suspend fun annotations(doc:String):List<AnnotationRow>
    @Query("SELECT * FROM strokes WHERE doc=:doc AND id=:id AND visible=1")
    abstract suspend fun annotation(doc:String,id:String):InkRow?
    @Query("SELECT DISTINCT page FROM strokes WHERE doc=:doc AND visible=1 ORDER BY page")
    abstract suspend fun markedPages(doc:String):List<Int>
    @Query("""SELECT rowid AS ordinal, id, data FROM strokes
        WHERE doc=:doc AND page=:page AND visible=1 AND rowid>:after ORDER BY rowid LIMIT 16""")
    abstract suspend fun visibleBatch(doc:String,page:Int,after:Long):List<ExportRow>
    @Query("""SELECT rowid AS ordinal, id, data FROM strokes
        WHERE doc=:doc AND page=0 AND layer=:layer AND visible=1 AND rowid>:after
        AND r>=:left AND l<=:right AND b>=:top AND t<=:bottom ORDER BY rowid LIMIT 16""")
    abstract suspend fun boardBatch(doc:String,layer:String,after:Long,
        left:Double,top:Double,right:Double,bottom:Double):List<ExportRow>
    @Insert abstract suspend fun insertStroke(row:InkRow)
    @Insert abstract suspend fun restoreEdit(edit:Edit)
    @Query("SELECT * FROM cameras WHERE doc=:doc ORDER BY page")
    abstract suspend fun cameras(doc:String):List<CameraRow>
    @Query("SELECT * FROM strokes WHERE doc=:doc ORDER BY rowid LIMIT 128 OFFSET :offset")
    abstract suspend fun inkBatch(doc:String,offset:Int):List<InkRow>
    @Query("SELECT * FROM edits WHERE doc=:doc AND seq>:after ORDER BY seq LIMIT 256")
    abstract suspend fun historyBatch(doc:String,after:Long):List<Edit>
    @Query("SELECT id FROM tags WHERE name=:name")
    abstract suspend fun tagId(name:String):String?
    @Insert protected abstract suspend fun log(edit:Edit)
    @Query("SELECT EXISTS (SELECT 1 FROM edits WHERE token=:token)") protected abstract suspend fun logged(token:String): Boolean
    @Query("UPDATE strokes SET visible=:show WHERE id IN (:ids) AND doc=:doc AND page=:p AND layer=:layer AND visible!=:show")
    protected abstract suspend fun visibility(doc:String,p:Int,ids:List<String>,show:Boolean,layer:String): Int
    @Query("DELETE FROM edits WHERE doc=:doc AND page=:p AND layer=:layer AND undone=1")
    protected abstract suspend fun clearRedo(doc:String,p:Int,layer:String)
    @Query("SELECT * FROM edits WHERE doc=:doc AND page=:p AND layer=:layer AND undone=0 ORDER BY seq DESC LIMIT 1")
    abstract suspend fun undoTop(doc:String,p:Int,layer:String="base"): Edit?
    @Query("SELECT * FROM edits WHERE doc=:doc AND page=:p AND layer=:layer AND undone=1 ORDER BY seq LIMIT 1")
    abstract suspend fun redoTop(doc:String,p:Int,layer:String="base"): Edit?
    @Query("UPDATE edits SET undone=:undone WHERE seq=:seq")
    protected abstract suspend fun mark(seq:Long,undone:Boolean)

    // PDF history spans the document. The first fragment identifies the source page.
    @Query("SELECT * FROM edits WHERE doc=:doc AND undone=0 ORDER BY seq DESC LIMIT 1")
    abstract suspend fun pdfUndo(doc:String):Edit?
    @Query("SELECT * FROM edits WHERE doc=:doc AND undone=1 ORDER BY seq LIMIT 1")
    abstract suspend fun pdfRedo(doc:String):Edit?
    @Query("DELETE FROM edits WHERE doc=:doc AND undone=1")
    protected abstract suspend fun clearPdfRedo(doc:String)
    @Query("UPDATE strokes SET visible=:show WHERE doc=:doc AND layer='base' AND id IN (:ids) AND visible!=:show")
    protected abstract suspend fun pdfVisibility(doc:String,ids:List<String>,show:Boolean):Int

    // Stroke order is rowid order throughout the viewport, backup and export paths.
    // Exchange positions inside the same transaction as visibility. Never raise a
    // partially erased translucent stroke above its neighbours, even on repeated undo.
    @Query("SELECT rowid FROM strokes WHERE doc=:doc AND layer=:layer AND id=:id")
    protected abstract suspend fun ordinal(doc:String,layer:String,id:String):Long?
    @Query("UPDATE strokes SET rowid=:position WHERE doc=:doc AND layer=:layer AND id=:id")
    protected abstract suspend fun positionInk(doc:String,layer:String,id:String,position:Long):Int
    private suspend fun preserveOrder(edit:Edit) {
        if(!edit.cut) return
        val ids=edit.ids.split(',')
        val prior=edit.priorIds.split(',')
        require(edit.draw && edit.priorIds.isNotEmpty() && prior.size in ids.size..2000)
        for((i,out) in ids.withIndex()) {
            val old=prior[i]
            val a=requireNotNull(ordinal(edit.doc,edit.layer,old))
            val b=requireNotNull(ordinal(edit.doc,edit.layer,out))
            check(a>0 && b>0 && a!=b)
            check(positionInk(edit.doc,edit.layer,old,-a)==1)
            check(positionInk(edit.doc,edit.layer,out,a)==1)
            check(positionInk(edit.doc,edit.layer,old,b)==1)
        }
    }
    private suspend fun setPdf(doc:String,ids:String,show:Boolean) {
        ids.split(',').chunked(400).forEach { check(pdfVisibility(doc,it,show)==it.size) { "批注记录不完整" } }
    }
    /** Store both steps atomically. The first undo reveals the original hand-drawn stroke. */
    @Transaction
    open suspend fun recordFigure(pdf:Boolean,op:Edit,row:InkRow,raw:InkRow?) {
        if(logged(op.token)) return
        if(raw!=null) {
            val draw=op.copy(token=uid(),ids=raw.id,priorIds="",cut=false)
            if(pdf) recordPdf(draw,listOf(raw)) else record(draw,raw)
        }
        if(pdf) recordPdf(op,listOf(row)) else recordGroup(op,listOf(row))
    }
    @Transaction
    open suspend fun recordPdf(e:Edit,rows:List<InkRow>) {
        if(logged(e.token)) return
        val d=requireNotNull(find(e.doc))
        require(d.kind==Kind.PDF && e.page in 0 until d.pages && !e.undone && e.layer=="base")
        require(e.ids.isNotEmpty() && rows.size<=56000)
        clearPdfRedo(e.doc)
        if(e.draw) {
            require(e.ids==rows.joinToString(",") { it.id } && rows.first().page==e.page)
            require(rows.all { it.doc==e.doc && it.page in 0 until d.pages && it.visible && it.layer=="base" })
            if(e.priorIds.isNotEmpty()) setPdf(e.doc,e.priorIds,false)
            rows.forEach { insertStroke(it) }
            preserveOrder(e)
        } else {
            require(rows.isEmpty() && e.priorIds.isEmpty())
            setPdf(e.doc,e.ids,false)
        }
        log(e)
    }
    @Transaction
    open suspend fun stepPdf(doc:String,undo:Boolean) {
        require(find(doc)?.kind==Kind.PDF)
        val top=(if(undo) pdfUndo(doc) else pdfRedo(doc)) ?: return
        setPdf(doc,top.ids,top.draw!=undo)
        if(top.priorIds.isNotEmpty()) setPdf(doc,top.priorIds,undo)
        preserveOrder(top)
        mark(top.seq,undo)
    }

    private suspend fun applyVisibility(e:Edit,show:Boolean,ids:String=e.ids) {
        ids.split(',').chunked(400).forEach {
            check(visibility(e.doc,e.page,it,show,e.layer)==it.size) { "编辑记录缺少关联笔迹" }
        }
    }
    @Transaction
    open suspend fun record(e:Edit,ink:InkRow?) {
        if (logged(e.token)) return
        require(e.ids.isNotEmpty() && !e.undone && e.priorIds.isEmpty())
        clearRedo(e.doc,e.page,e.layer)
        if (e.draw) {
            require(ink!=null && ink.doc==e.doc && ink.page==e.page && ink.id==e.ids && ink.layer==e.layer)
            insertStroke(ink)
        } else applyVisibility(e,false)
        log(e)
    }
    /** Originals remain available for a one-step undo. The transaction never exposes a half-moved group. */
    @Transaction
    open suspend fun recordGroup(e:Edit,rows:List<InkRow>) {
        if(logged(e.token)) return
        require(e.draw && !e.undone && rows.size in 1..2000)
        require(rows.all { it.doc==e.doc && it.page==e.page && it.layer==e.layer && it.visible && it.id.isNotEmpty() && ',' !in it.id })
        require(e.ids==rows.joinToString(",") { it.id })
        require(e.priorIds.isEmpty() || e.cut || e.priorIds.split(',').size==rows.size)
        clearRedo(e.doc,e.page,e.layer)
        if(e.priorIds.isNotEmpty()) applyVisibility(e,false,e.priorIds)
        for (row in rows) insertStroke(row)
        preserveOrder(e)
        log(e)
    }
    @Transaction
    open suspend fun step(e:Edit,undo:Boolean) {
        val top = if (undo) undoTop(e.doc,e.page,e.layer) else redoTop(e.doc,e.page,e.layer)
        require(top?.token==e.token) { "历史记录已经变化，请重新打开" }
        requireNotNull(top)
        applyVisibility(top,top.draw != undo)
        if(top.priorIds.isNotEmpty()) applyVisibility(top,undo,top.priorIds)
        preserveOrder(top)
        mark(top.seq,undo)
    }
}

@Database(entities=[Document::class,Folder::class,Tag::class,Membership::class,CameraRow::class,
    InkRow::class,Edit::class,Pairing::class,Excerpt::class,Layer::class,Bookmark::class,ReaderSettings::class,PdfMark::class],version=8,exportSchema=true,
    autoMigrations=[AutoMigration(from=1,to=2),AutoMigration(from=2,to=3),AutoMigration(from=4,to=5),AutoMigration(from=5,to=6),AutoMigration(from=6,to=7),AutoMigration(from=7,to=8)])
abstract class Library: RoomDatabase() {
    abstract fun catalog(): Catalog
    abstract fun relations():Relations
    companion object {
        // Room would rebuild the complete BLOB table for an index change. Keep all existing rowids.
        private val addLayers=object:androidx.room.migration.Migration(3,4) {
            override fun migrate(db:androidx.sqlite.db.SupportSQLiteDatabase) {
                db.execSQL("ALTER TABLE edits ADD COLUMN layer TEXT NOT NULL DEFAULT 'base'")
                db.execSQL("ALTER TABLE strokes ADD COLUMN layer TEXT NOT NULL DEFAULT 'base'")
                db.execSQL("""CREATE TABLE layers (doc TEXT NOT NULL,id TEXT NOT NULL,name TEXT NOT NULL,
                    rank INTEGER NOT NULL,shown INTEGER NOT NULL,locked INTEGER NOT NULL,active INTEGER NOT NULL,
                    PRIMARY KEY(doc,id))""")
                db.execSQL("CREATE INDEX index_strokes_doc_page_layer_visible_l ON strokes(doc,page,layer,visible,l)")
                db.execSQL("DROP INDEX IF EXISTS index_strokes_doc_page_visible_l")
            }
        }
        fun open(context: Context, name: String="mojing.db") =
            Room.databaseBuilder(context.applicationContext,Library::class.java,name)
                .addMigrations(addLayers)
                .setJournalMode(JournalMode.WRITE_AHEAD_LOGGING).build()
    }
}
