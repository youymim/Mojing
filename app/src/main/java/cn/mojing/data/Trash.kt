package cn.mojing.data

import android.content.Context
import androidx.room.Entity
import androidx.room.RoomDatabase
import androidx.room.withTransaction
import androidx.sqlite.db.SupportSQLiteDatabase
import cn.mojing.core.CardKind
import cn.mojing.core.InkCodec
import cn.mojing.core.Stroke
import kotlinx.coroutines.*
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.first

/** The durable outbox stores IDs, never arbitrary file names or a copy of note contents. */
@Entity(tableName="pending_purge",primaryKeys=["kind","value"])
internal data class PendingPurge(val kind:String,val value:String)

private val ownedTables=listOf("TextBlock","StudyItem","Topic","NamedArea","BoardStyle","pdf_pages",
    "pdf_marks","reading","bookmarks","cameras","document_tags","edits","strokes","layers")
private val links=mapOf("pairs" to listOf("pdf","board"),"excerpts" to listOf("pdf","board"),
    "Reference" to listOf("a_doc","b_doc"))

/** A late writer (including a previous Activity's queue) must never resurrect orphaned rows. */
internal object TrashGuards:RoomDatabase.Callback() {
    override fun onOpen(db:SupportSQLiteDatabase) {
        for((table,fields) in ownedTables.associateWith { listOf("doc") }+links) {
            val absent=fields.joinToString(" OR ") { "NOT EXISTS(SELECT 1 FROM documents WHERE id=NEW.$it)" }
            db.execSQL("""CREATE TRIGGER IF NOT EXISTS owner_$table BEFORE INSERT ON $table
                WHEN $absent BEGIN SELECT RAISE(ABORT,'文档已移除'); END""")
        }
        for(action in listOf("INSERT","UPDATE")) {
            db.execSQL("""CREATE TRIGGER IF NOT EXISTS destination_$action BEFORE $action ON documents
                WHEN NEW.trash=0 AND NEW.folder IS NOT NULL AND NOT EXISTS
                (SELECT 1 FROM folders WHERE id=NEW.folder AND trash=0)
                BEGIN SELECT RAISE(ABORT,'请先恢复所在文件夹'); END""")
        }
        db.execSQL("""CREATE TRIGGER IF NOT EXISTS parent_folder BEFORE INSERT ON folders
            WHEN NEW.trash=0 AND EXISTS (SELECT 1 FROM folders WHERE id=NEW.parent AND trash=1)
            BEGIN SELECT RAISE(ABORT,'请先恢复上级文件夹'); END""")
    }
}

internal data class TrashRequest(val selected:Set<String> = emptySet(),val folder:String?=null,val all:Boolean=false) {
    init { require(listOf(selected.isNotEmpty(),folder!=null,all).count { it }==1) }
}

internal data class TrashPlan(val request:TrashRequest,val documents:Set<Document>,val folders:Set<Folder>,
    val pictures:Set<String>,val clips:Set<String>,val bytes:Long) {
    val title get()=when {
        request.all -> "清空整个回收站？"
        request.folder!=null -> "彻底删除文件夹《"+folders.single { it.id==request.folder }.name+"》？"
        documents.size==1 -> "彻底删除《"+documents.single().name+"》？"
        else -> "彻底删除选中的 "+documents.size+" 份文件？"
    }
}

private fun descendants(all:List<Folder>,root:String):Set<Folder> {
    val children=all.groupBy { it.parent }
    val queue=ArrayDeque<Folder>()
    queue.add(requireNotNull(all.find { it.id==root }) { "文件夹已移除" })
    return buildSet {
        while(queue.isNotEmpty()) {
            val f=queue.removeFirst()
            require(add(f)) { "文件夹层级异常" }
            queue.addAll(children[f.id].orEmpty())
        }
    }
}

/** Include hidden layers, removed pages, invisible undo revisions and other items in the bin.
 * Read one batch at a time. The first two codec bytes after the magic are the type and card kind. */
internal suspend fun SupportSQLiteDatabase.resourceCards(visit:suspend (String,Stroke)->Unit) {
    var cursor=0L
    while(true) {
        val batch=query("""SELECT rowid,id,doc,data FROM strokes WHERE rowid>?
            AND hex(substr(data,5,2)) IN ('0500','0503') ORDER BY rowid LIMIT 32""",arrayOf(cursor)).use { c->
            buildList {
                while(c.moveToNext()) {
                    cursor=c.getLong(0)
                    add(c.getString(2) to InkCodec.decode(c.getString(1),c.getBlob(3)))
                }
            }
        }
        for((doc,stroke) in batch) {
            currentCoroutineContext().ensureActive()
            visit(doc,stroke)
        }
        if(batch.size<32) break
    }
}

/** All target resolution and deletion happen in Room transactions. The preflight has no side effects. */
internal class TrashBin(private val context:Context,private val lib:Library) {
    private val dao=lib.catalog()
    private val files=TrashFiles(context)
    private val sql get()=lib.openHelper.writableDatabase
    val request=MutableStateFlow<TrashRequest?>(null)
    val pending=dao.pendingCleanup()

    suspend fun recycle(folder:Folder)=withContext(Dispatchers.IO) {
        lib.withTransaction {
            val all=dao.folders().first()
            val group=descendants(all,folder.id)
            require(folder in group) { "文件夹已变化，请重新选择" }
            require(folder.parent==null || all.any { it.id==folder.parent && !it.trash }) { "请先恢复上级文件夹" }
            require(group.none { it.id==folder.parent })
            // Unhide all parents before unhiding their documents.
            val flag=if(folder.trash) 0 else 1
            for(f in group) sql.execSQL("UPDATE folders SET trash=? WHERE id=?",arrayOf(flag,f.id))
            for(f in group) sql.execSQL("UPDATE documents SET trash=? WHERE folder=?",arrayOf(flag,f.id))
        }
    }

    private suspend fun inspect(r:TrashRequest):TrashPlan {
        val allFolders=dao.folders().first()
        val dirs=when {
            r.all->allFolders.filter { it.trash }.toSet()
            r.folder!=null->descendants(allFolders,r.folder)
            else->emptySet()
        }
        val keys=dirs.mapTo(hashSetOf()) { it.id }
        val docs=dao.documents().first().filter {
            when {
                r.all->it.trash || it.folder in keys
                r.folder!=null->it.folder in keys
                else->it.id in r.selected
            }
        }.toSet()
        val ids=docs.mapTo(hashSetOf()) { it.id }
        require((docs.isNotEmpty() || dirs.isNotEmpty()) && ids.containsAll(r.selected)) { "所选内容已移除，请刷新回收站" }
        require(docs.all { it.trash } && dirs.all { it.trash } &&
            allFolders.none { it.parent in keys && it.id !in keys }) { "含有不在回收站的内容，已停止" }
        val candidates=hashSetOf<String>()
        val shared=hashSetOf<String>()
        val clips=hashSetOf<String>()
        sql.resourceCards { doc,stroke->
            val c=requireNotNull(stroke.card)
            if(c.kind==CardKind.IMAGE) (if(doc in ids) candidates else shared).add(c.image)
            if(doc !in ids && c.source?.pdf in ids) clips.add(stroke.id)
        }
        StrokeJournal(context).pendingCards { doc,c->
            if(c.kind==CardKind.IMAGE) (if(doc in ids) candidates else shared).add(c.image)
            require(doc in ids || c.source?.pdf !in ids) { "其他笔记还有未恢复的摘录，请先恢复笔记" }
        }
        candidates.removeAll(shared)
        val total=docs.sumOf { d->
            currentCoroutineContext().ensureActive()
            val size=sql.query("""SELECT IFNULL((SELECT SUM(length(data)) FROM strokes WHERE doc=?),0)
                + IFNULL((SELECT SUM(length(payload)) FROM StudyItem WHERE doc=?),0)
                + IFNULL((SELECT SUM(length(geometry)+length(trace)+length(value)) FROM TextBlock WHERE doc=?),0)""",
                arrayOf(d.id,d.id,d.id)).use { it.moveToFirst();it.getLong(0) }
            // Count identifiable payloads, not SQLite page slack or shared table/index overhead.
            size+files.ownedSize(d.id)+d.name.encodeToByteArray().size+d.id.length
        }+candidates.sumOf { files.picture(it).length() }+dirs.sumOf { it.id.length.toLong()+it.name.encodeToByteArray().size }
        return TrashPlan(r,docs,dirs,candidates,clips,total)
    }

    suspend fun preview(r:TrashRequest)=withContext(Dispatchers.IO) { lib.withTransaction { inspect(r) } }

    private fun enqueue(kind:String,id:String) {
        sql.execSQL("INSERT OR IGNORE INTO pending_purge(kind,value) VALUES(?,?)",arrayOf(kind,id))
    }

    private fun eraseDocument(id:String) {
        enqueue("document",id)
        sql.execSQL("""INSERT OR IGNORE INTO pending_purge(kind,value)
            SELECT 'question',id FROM StudyItem WHERE doc=? AND kind=?""",arrayOf(id,QUESTION))
        for(table in ownedTables) sql.execSQL("DELETE FROM $table WHERE doc=?",arrayOf(id))
        for((table,cols) in links)
            sql.execSQL("DELETE FROM $table WHERE ${cols[0]}=? OR ${cols[1]}=?",arrayOf(id,id))
        check(sql.delete("documents","id=? AND trash=1",arrayOf(id))==1)
    }

    suspend fun purge(plan:TrashPlan,ask:suspend (Boolean)->String={throw SecurityException()},
                      committed:suspend ()->Unit={},report:(String)->Unit={})=withContext(Dispatchers.IO) {
        resume()
        for(d in plan.documents.filter { it.kind==Kind.PDF }) {
            val file=files.pdf(d.id)
            report("正在验证《"+d.name+"》的访问权限")
            if(file.exists()) inspectPdf(context,file,ask)
        }
        try {
            lib.withTransaction {
                report("正在复核回收站与共享资源")
                val checked=inspect(plan.request)
                require(checked==plan) { "文件或引用已变化，请重新确认" }
                if(checked.clips.isNotEmpty()) {
                    var n=0
                    sql.resourceCards { _,s->
                        if(s.id in checked.clips) {
                            report("保留其他笔记里的摘录 · "+(++n)+" / "+checked.clips.size)
                            val detached=files.detach(dao.previewSource(s))
                            sql.execSQL("UPDATE strokes SET data=? WHERE id=?",arrayOf(InkCodec.encode(detached),s.id))
                        }
                    }
                    check(n==checked.clips.size)
                }
                checked.pictures.forEach { enqueue("picture",it) }
                for((i,d) in checked.documents.withIndex()) {
                    ensureActive()
                    report("正在删除 · "+(i+1)+" / "+checked.documents.size)
                    eraseDocument(d.id)
                }
                checked.folders.forEach { check(sql.delete("folders","id=? AND trash=1",arrayOf(it.id))==1) }
            }
        } catch(e:Exception) {
            // Any newly materialized clip images unclaimed after a rollback are safe to collect.
            withContext(NonCancellable) { runCatching { resume() } }
            throw e
        }
        // Only committed deletes may invalidate UI undo state. File cleanup can still be retried.
        withContext(NonCancellable) { committed() }
        report("正在清理文件和历史记录")
        try { resume() }
        catch(e:CancellationException) { throw e }
        catch(e:Exception) { throw IllegalStateException("资料库已移除所选内容，但部分文件清理未完成。请在回收站重试，或重启应用续作。",e) }
    }

    /** Cleanup may be interrupted after any file. Retry from the durable queue, rechecking references. */
    suspend fun resume()=withContext(Dispatchers.IO) {
        lib.withTransaction {
            val todo=sql.query("SELECT kind,value FROM pending_purge").use { c->
                buildList { while(c.moveToNext()) add(PendingPurge(c.getString(0),c.getString(1))) }
            }.groupBy({it.kind},{it.value})
            val docs=todo["document"].orEmpty().toSet()
            val photos=todo["picture"].orEmpty().toMutableSet()
            val markers=files.markers()
            if(todo.isEmpty() && markers.isEmpty()) return@withTransaction
            require(todo.keys.all { it in setOf("document","picture","question") })
            for(id in docs) require(dao.find(id)==null) { "文档仍存在，已停止清理" }
            photos.addAll(markers.map { it.name })
            if(photos.isNotEmpty()) sql.resourceCards { _,stroke->
                photos.remove(requireNotNull(stroke.card).image)
            }
            if(photos.isNotEmpty()) StrokeJournal(context).pendingCards { doc,c->
                if(doc !in docs) photos.remove(c.image)
            }
            for(key in photos) { ensureActive();files.remove(files.picture(key)) }
            if(docs.isNotEmpty()) {
                files.clean(docs)
                Planner(context).forget(docs,todo["question"].orEmpty().toSet())
                val settings=PreferencesStore(context)
                val last=settings.options.first()
                if(last.last in docs) settings.last("")
                else if(last.companionId in docs) settings.last(last.last)
            }
            markers.forEach { files.remove(it) }
            sql.execSQL("DELETE FROM pending_purge")
        }
    }
}
