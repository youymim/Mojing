package cn.mojing.data

import android.content.Context
import androidx.room.*
import cn.mojing.core.*
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.currentCoroutineContext
import kotlinx.coroutines.ensureActive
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
    val paper: Paper = if (kind==Kind.NOTE) Paper.LINES else Paper.DOTS,
    val template:Int?=null,val cover:Int?=null
)
@Entity(tableName="folders")
data class Folder(@PrimaryKey val id: String = uid(), val name: String, val parent: String? = null,
                  @ColumnInfo(defaultValue="0") val trash:Boolean=false)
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

@Entity(tableName="strokes",indices=[Index("doc","page","layer","visible","l"),Index("doc","page","visible","t"),Index("doc","bundle")])
data class InkRow(@PrimaryKey val id: String,val doc: String,val page: Int,
                  @Embedded val bounds: Box,val data: ByteArray,val visible: Boolean = true,
                  @ColumnInfo(defaultValue="'base'") val layer:String="base",
                  @ColumnInfo(defaultValue="''") val objectKey:String="",
                  @ColumnInfo(defaultValue="''") val bundle:String="",
                  @ColumnInfo(defaultValue="0") val zIndex:Long=0,
                  @ColumnInfo(defaultValue="0") val frozen:Boolean=false)
@Entity(tableName="edits",indices=[Index("doc","page","undone","seq"),Index(value=["token"],unique=true)])
data class Edit(@PrimaryKey(autoGenerate=true) val seq: Long=0,val token: String,
                val doc: String,val page: Int,val draw: Boolean,val ids: String,
                val undone: Boolean=false,val time: Long=System.currentTimeMillis(),
                @ColumnInfo(defaultValue="''") val priorIds:String="",
                @ColumnInfo(defaultValue="'base'") val layer:String="base",
                @ColumnInfo(defaultValue="0") val cut:Boolean=false,
                @ColumnInfo(defaultValue="''") val batch:String="")

data class RedoPart(val seq:Long,val layer:String,val batch:String)

data class ExportRow(val ordinal:Long, val id:String, val data:ByteArray)

// Read only the codec tag and RGB bytes for the list, never whole documents of sample data.
data class AnnotationRow(val id:String,val page:Int,@Embedded val area:Box,val kind:String,val rgb:String,val layer:String,val frozen:Boolean,val bundle:String) {
    val style get()=when(kind) {
        "0200"->MarkStyle.HIGHLIGHT
        "0201"->MarkStyle.UNDERLINE
        "0202"->MarkStyle.STRIKE
        else->null
    }
    val label get()=style?.label ?: if(kind.startsWith("05")) CardKind.entries[kind.takeLast(2).toInt(16)].label else if(kind.startsWith("04")) "图形"
        else if(kind=="0103" || kind=="0303" || kind=="0603") "荧光笔" else "手写"
    val color get()=rgb.toInt(16) or 0xff000000.toInt()
}

@Dao
abstract class Catalog : Boards, Network, StudyAccess, TextAccess {
    @Transaction
    open suspend fun replaceStudy(remove:List<StudyItem>,add:List<StudyItem>) {
        for(item in remove) check(deleteStudy(item.id,item.doc)==1)
        for(item in add) insertStudy(item)
    }

    @Transaction
    open suspend fun promote(doc:String,layer:String,ids:List<String>) {
        require(ids.size in 1..12000)
        val d=requireNotNull(find(doc))
        val pdf=d.kind==Kind.PDF
        val plan=if(pdf) plan(d) else null
        if(!pdf) require(layers(doc).ifEmpty { listOf(Layer(doc)) }.any { it.id==layer && it.editable })
        val rows=ids.map { key->
            val draft=requireNotNull(studyItem(key))
            require(draft.kind==DRAFT && draft.doc==doc && (plan==null || plan.position(draft.page)>=0))
            val row=InkCodec.decode(uid(),draft.payload).row(doc,draft.page,layer)
            check(deleteStudy(key,doc)==1)
            row
        }
        val edit=Edit(token=uid(),doc=doc,page=rows.first().page,draw=true,ids=rows.joinToString(","){it.id},layer=layer)
        if(pdf) recordPdf(edit,rows) else recordGroup(edit,rows)
    }

    @Query("SELECT doc, count(*) AS total FROM pdf_pages WHERE removed=0 GROUP BY doc")
    abstract fun pageTotals():Flow<List<PageTotal>>
    @Query("SELECT * FROM pdf_pages WHERE doc=:doc ORDER BY rank")
    abstract suspend fun pageRows(doc:String):List<PageRow>
    @Upsert abstract suspend fun savePages(rows:List<PageRow>)
    @Query("SELECT source FROM pdf_pages WHERE doc=:doc AND id=:page")
    abstract suspend fun originalPage(doc:String,page:Int):Int?
    @Query("UPDATE documents SET pages=:count,page=:page WHERE id=:id")
    abstract suspend fun pageCount(id:String,count:Int,page:Int)
    @Transaction
    open suspend fun applyPlan(doc:Document,previous:PagePlan,next:PagePlan,focus:Int) {
        require(next.position(focus)>=0 && next.originals==previous.originals && next.template==previous.template)
        val current=requireNotNull(find(doc.id))
        require(current.kind==Kind.PDF && plan(current)==previous) { "页面已变化，请重新打开" }
        for(n in previous.leaves.size until next.leaves.size) {
            val from=next.byId.getValue(n).copiedFrom ?: continue
            val groups=mutableMapOf<String,String>()
            var cursor=0L
            do {
                val rows=visibleBatch(doc.id,from,cursor)
                for(row in rows) {
                    currentCoroutineContext().ensureActive()
                    val s=InkCodec.decode(row.id,row.data)
                    val bundle=s.item.bundle.let { if(it.isEmpty()) "" else groups.getOrPut(it,::uid) }
                    val figure=s.figure?.copy(id=UUID.randomUUID())
                    val copy=s.copy(id=uid(),figure=figure,meta=s.item.copy(key=figure?.id?.toString() ?: uid(),bundle=bundle))
                    insertStroke(copy.row(doc.id,n))
                    cursor++
                }
            } while(rows.isNotEmpty())
        }
        savePages(next.rows(doc.id))
        pageCount(doc.id,next.leaves.size,focus)
        currentCoroutineContext().ensureActive()
    }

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
    // Sort only keys for a large viewport. Repeating the spatial scan and sorting BLOBs
    // for each small OFFSET batch makes dense boards stall on every pan.
    @Query("""SELECT rowid FROM strokes WHERE doc=:doc AND page=:page AND layer=:layer AND visible=1
        AND r>=:l AND l<=:r AND b>=:t AND t<=:b ORDER BY zIndex,rowid LIMIT 8192 OFFSET :offset""")
    abstract suspend fun objectKeys(doc:String,page:Int,layer:String,l:Double,t:Double,r:Double,b:Double,offset:Int):LongArray
    @Query("""SELECT * FROM strokes NOT INDEXED WHERE rowid IN (:keys)
        AND doc=:doc AND page=:page AND layer=:layer AND visible=1 ORDER BY zIndex,rowid""")
    abstract suspend fun objectRows(doc:String,page:Int,layer:String,keys:LongArray):List<InkRow>
    suspend fun visitObjects(doc:String,page:Int,layer:String,area:Box,visit:suspend (InkRow)->Unit) {
        var offset=0
        while(true) {
            currentCoroutineContext().ensureActive()
            val keys=objectKeys(doc,page,layer,area.l,area.t,area.r,area.b,offset)
            for(i in keys.indices step 128) {
                currentCoroutineContext().ensureActive()
                val batch=keys.copyOfRange(i,minOf(keys.size,i+128))
                for(row in objectRows(doc,page,layer,batch)) {
                    currentCoroutineContext().ensureActive()
                    visit(row)
                }
            }
            if(keys.size<8192) return
            offset+=keys.size
        }
    }
    @Query("""SELECT * FROM strokes WHERE doc=:doc AND page=:page AND bundle IN (:groups) AND visible=1
        ORDER BY zIndex,rowid LIMIT 32 OFFSET :offset""")
    abstract suspend fun members(doc:String,page:Int,groups:List<String>,offset:Int):List<InkRow>
    @Query("SELECT * FROM strokes WHERE doc=:doc AND objectKey=:key AND visible=1")
    abstract suspend fun liveObject(doc:String,key:String):InkRow?
    @Query("SELECT * FROM strokes WHERE doc=:doc AND visible=1 AND hex(substr(data,5,1))='05' LIMIT 32 OFFSET :offset")
    abstract suspend fun cards(doc:String,offset:Int):List<InkRow>
    @Query("SELECT coalesce(max(zIndex),0) FROM strokes WHERE doc=:doc")
    abstract suspend fun highest(doc:String):Long
    @Query("SELECT coalesce(min(zIndex),0) FROM strokes WHERE doc=:doc")
    abstract suspend fun lowest(doc:String):Long
    @Upsert protected abstract suspend fun link(pair:Pairing)
    @Update abstract suspend fun updateStroke(row:InkRow)
    @Transaction
    open suspend fun changeLayers(doc:String,stack:List<Layer>,source:String?) {
        validateLayers(doc,stack)
        val old=layers(doc).ifEmpty { listOf(Layer(doc)) }
        if(old==stack) return
        require(old.all { l-> stack.any { it.id==l.id } })
        if(source!=null) {
            val dest=stack.single { it.active }.id
            require(old.any { it.id==source } && old.none { it.id==dest })
            val groups=hashMapOf<String,String>()
            visitObjects(doc,0,source,Box(-2e12,-2e12,2e12,2e12)) { row->
                val s=row.stroke()
                val f=s.figure?.copy(id=UUID.randomUUID())
                val key=f?.id?.toString() ?: uid()
                val group=if(row.bundle.isEmpty()) "" else groups.getOrPut(row.bundle,::uid)
                insertStroke(row.copy(id=uid(),layer=dest,objectKey=key,bundle=group,
                    data=if(f==null) row.data else InkCodec.encode(s.copy(figure=f))))
            }
        }
        putLayers(stack)
    }
    @Query("SELECT EXISTS(SELECT 1 FROM pending_purge)")
    abstract fun pendingCleanup():Flow<Boolean>
    @Query("SELECT * FROM documents ORDER BY pinned DESC, access DESC") abstract fun documents(): Flow<List<Document>>
    @Query("SELECT * FROM folders ORDER BY name") abstract fun folders(): Flow<List<Folder>>
    @Query("SELECT * FROM tags ORDER BY name") abstract fun tags(): Flow<List<Tag>>
    @Query("SELECT * FROM document_tags") abstract fun memberships(): Flow<List<Membership>>
    @Query("SELECT * FROM documents WHERE id=:doc") abstract suspend fun find(doc: String): Document?
    @Query("UPDATE documents SET cover=:page WHERE id=:doc")
    abstract suspend fun cover(doc:String,page:Int?)
    @Query("SELECT EXISTS(SELECT 1 FROM documents WHERE folder IS :folder AND name=:name COLLATE NOCASE AND id!=:doc AND trash=0)")
    abstract suspend fun conflict(folder:String?,name:String,doc:String):Boolean
    @Query("SELECT * FROM folders WHERE id=:id")
    abstract suspend fun directory(id:String):Folder?
    @Query("SELECT EXISTS(SELECT 1 FROM tags WHERE id=:id)")
    abstract suspend fun hasTag(id:String):Boolean
    @Query("UPDATE documents SET trash=:value WHERE id=:id")
    abstract suspend fun setTrash(id:String,value:Boolean)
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
        AND r>=:left AND l<=:right AND b>=:top AND t<=:bottom ORDER BY zIndex,rowid""")
    abstract suspend fun region(doc:String,p:Int,left:Double,top:Double,right:Double,bottom:Double): List<InkRow>
    @Query("""SELECT * FROM strokes WHERE doc=:doc AND page=:p AND visible=1 AND layer=:layer
        AND r>=:left AND l<=:right AND b>=:top AND t<=:bottom ORDER BY zIndex,rowid""")
    abstract suspend fun layerRegion(doc:String,p:Int,layer:String,left:Double,top:Double,right:Double,bottom:Double):List<InkRow>
    @Query("""SELECT id,page,l,t,r,b,hex(substr(data,5,2)) AS kind,hex(substr(data,8,3)) AS rgb,layer,frozen,bundle
        FROM strokes WHERE doc=:doc AND visible=1 AND layer NOT IN (SELECT id FROM layers WHERE doc=:doc AND shown=0) ORDER BY page,zIndex,rowid""")
    abstract suspend fun annotations(doc:String):List<AnnotationRow>
    @Query("SELECT * FROM strokes WHERE doc=:doc AND id=:id AND visible=1")
    abstract suspend fun annotation(doc:String,id:String):InkRow?
    @Query("SELECT DISTINCT page FROM strokes WHERE doc=:doc AND visible=1 ORDER BY page")
    abstract suspend fun markedPages(doc:String):List<Int>
    @Query("""SELECT rowid AS ordinal, id, data FROM strokes
        WHERE doc=:doc AND page=:page AND visible=1 ORDER BY zIndex,rowid LIMIT 16 OFFSET :after""")
    abstract suspend fun visibleBatch(doc:String,page:Int,after:Long):List<ExportRow>
    @Query("""SELECT rowid AS ordinal, id, data FROM strokes
        WHERE doc=:doc AND page=0 AND layer=:layer AND visible=1
        AND r>=:left AND l<=:right AND b>=:top AND t<=:bottom ORDER BY zIndex,rowid LIMIT 16 OFFSET :after""")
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
    @Query("SELECT seq,layer,batch FROM edits WHERE doc=:doc AND page=:p AND undone=1 AND batch!='' ORDER BY seq")
    protected abstract suspend fun redoParts(doc:String,p:Int):List<RedoPart>
    @Query("DELETE FROM edits WHERE doc=:doc AND page=:p AND layer=:layer AND undone=1 AND seq>=:first")
    protected abstract suspend fun dropRedo(doc:String,p:Int,layer:String,first:Long)
    // A new branch invalidates each linked transaction and the redo steps that depend on it.
    // Edits in a batch are consecutive, so earlier, unrelated redo steps remain available.
    private suspend fun clearRedo(doc:String,p:Int,layer:String) {
        val affected=linkedMapOf(layer to 0L)
        for(parts in redoParts(doc,p).groupBy { it.batch }.values) {
            if(parts.any { it.layer in affected }) {
                for(part in parts) affected.getOrPut(part.layer) { part.seq }
            }
        }
        for((key,first) in affected) dropRedo(doc,p,key,first)
    }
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

    // Within a zIndex, stroke order is rowid order throughout the viewport, backup and export paths.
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
        require(edit.draw && edit.priorIds.isNotEmpty() && prior.size in ids.size..12000)
        for((i,out) in ids.withIndex()) {
            currentCoroutineContext().ensureActive()
            val old=prior[i]
            val a=requireNotNull(ordinal(edit.doc,edit.layer,old))
            val b=requireNotNull(ordinal(edit.doc,edit.layer,out))
            check(a>0 && b>0 && a!=b)
            check(positionInk(edit.doc,edit.layer,old,-a)==1)
            check(positionInk(edit.doc,edit.layer,out,a)==1)
            check(positionInk(edit.doc,edit.layer,old,b)==1)
        }
    }
    /** One durable edit, including its recording pointer. Duplicate recovery is a no-op. */
    @Transaction
    open suspend fun recordInk(e:Edit,rows:List<InkRow>,pdf:Boolean,track:String,ms:Long,elapsed:Long) {
        if(logged(e.token)) return
        val prior=if(e.draw) e.priorIds else e.ids
        if(prior.isNotEmpty()) {
            for(ids in prior.split(',').chunked(400)) {
                require(presentInk(e.doc,e.layer,if(pdf) -1 else e.page,ids)==ids.size) { "待恢复编辑缺少原笔迹" }
            }
        }
        when {
            pdf->recordPdf(e,rows)
            !e.draw->record(e,null)
            rows.size==1 && e.priorIds.isEmpty()->record(e,rows.single())
            else->recordGroup(e,rows)
        }
        if(track.isNotEmpty()) for(row in rows) {
            insertCue(uid(),track,row.doc,row.page,row.objectKey.ifEmpty {row.id},ms,elapsed.toString())
        }
    }
    @Query("SELECT count(*) FROM strokes WHERE doc=:doc AND layer=:layer AND (:page=-1 OR page=:page) AND visible=1 AND id IN (:ids)")
    protected abstract suspend fun presentInk(doc:String,layer:String,page:Int,ids:List<String>):Int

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
        require(e.draw && !e.undone && rows.size in 1..12000)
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
        val batch=if(top.batch.isEmpty()) listOf(top) else related(e.doc,top.batch)
        val stack=layers(e.doc).ifEmpty { listOf(Layer(e.doc)) }
        for(part in batch) {
            require(stack.any { it.id==part.layer && it.editable }) { "请先解锁并显示相关图层" }
            val current=if(undo) undoTop(part.doc,part.page,part.layer) else redoTop(part.doc,part.page,part.layer)
            require(current?.token==part.token) { "请先处理关联图层的后续编辑" }
        }
        for(part in batch) {
            applyVisibility(part,part.draw != undo)
            if(part.priorIds.isNotEmpty()) applyVisibility(part,undo,part.priorIds)
            preserveOrder(part)
            mark(part.seq,undo)
        }
    }
    @Query("SELECT * FROM edits WHERE doc=:doc AND batch=:batch")
    abstract suspend fun related(doc:String,batch:String):List<Edit>

    /** One transaction for all layers. Encode one row at a time and honour cancellation until commit. */
    @Transaction
    open suspend fun mixed(doc:String,page:Int,before:List<Stroke>,after:List<Stroke>,unlock:Boolean=false,
                           progress:((Int)->Unit)?=null) {
        val pdf=requireNotNull(find(doc)).kind==Kind.PDF
        val stack=layers(doc).ifEmpty { listOf(Layer(doc)) }
        require(before.isNotEmpty() || after.isNotEmpty())
        require(before.isEmpty() || after.isEmpty() || before.size==after.size)
        val old=before.groupBy { it.item.layer }
        val next=after.groupBy { it.item.layer }
        val affected=old.keys+next.keys
        val batch=if(affected.size>1) uid() else ""
        val job=currentCoroutineContext()
        var written=0
        for(layer in affected) {
            require(stack.any { it.editable && it.id==layer }) { "图层已锁定或隐藏" }
            val from=old[layer].orEmpty()
            val to=next[layer].orEmpty()
            require(from.size<=12000 && to.size<=12000 && (from.isEmpty() || to.isEmpty() || from.size==to.size))
            require(from.none { it.item.locked && !unlock }) { "对象已锁定" }
            val op=Edit(token=uid(),doc=doc,page=page,layer=layer,batch=batch,draw=to.isNotEmpty(),
                ids=to.ifEmpty { from }.joinToString(",") { it.id },cut=from.isNotEmpty() && to.isNotEmpty(),
                priorIds=if(to.isEmpty()) "" else from.joinToString(",") { it.id })
            if(pdf) clearPdfRedo(doc) else clearRedo(doc,page,layer)
            if(from.isNotEmpty()) {
                val ids=from.joinToString(",") { it.id }
                applyVisibility(op,false,ids)
            }
            for(s in to) {
                job.ensureActive()
                s.card?.source?.let {
                    require(!pdf && find(it.pdf)?.kind==Kind.PDF) { "请将摘录粘贴到画布或笔记" }
                    if(from.isEmpty()) link(Pairing(it.pdf,doc))
                }
                insertStroke(s.row(doc,page))
                if(++written%32==0) progress?.invoke(written)
            }
            preserveOrder(op)
            log(op)
        }
        if(!pdf && stack.none { it.active && it.id in affected })
            putLayers(stack.map { it.copy(active=it.id==affected.first()) })
        job.ensureActive()
    }
}

@Database(entities=[Document::class,Folder::class,Tag::class,Membership::class,CameraRow::class,
    InkRow::class,Edit::class,Pairing::class,Excerpt::class,Layer::class,Bookmark::class,ReaderSettings::class,PdfMark::class,BoardStyle::class,NamedArea::class,
    Reference::class,Topic::class,PageRow::class,StudyItem::class,TextBlock::class,PendingPurge::class],version=16,exportSchema=true,
    autoMigrations=[AutoMigration(from=1,to=2),AutoMigration(from=2,to=3),AutoMigration(from=4,to=5),AutoMigration(from=5,to=6),AutoMigration(from=6,to=7),AutoMigration(from=7,to=8),AutoMigration(from=9,to=10),AutoMigration(from=10,to=11),AutoMigration(from=11,to=12),AutoMigration(from=12,to=13),AutoMigration(from=13,to=14),AutoMigration(from=14,to=15),AutoMigration(from=15,to=16)])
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
                .openHelperFactory(PreserveDatabase)
                .addCallback(InvalidateText)
                .addCallback(TrashGuards)
                .addMigrations(addLayers,mixedMigration)
                .setJournalMode(JournalMode.WRITE_AHEAD_LOGGING).build()
    }
}
