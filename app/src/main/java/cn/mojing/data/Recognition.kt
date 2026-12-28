package cn.mojing.data

import androidx.room.*
import androidx.sqlite.db.SupportSQLiteDatabase
import cn.mojing.core.*
import kotlinx.coroutines.flow.Flow
import java.io.*

/** Search data is local. An edited line is retained separately until its source matches again. */
@Entity(indices=[Index("doc","page","type"),Index("stamp")])
data class TextBlock(@PrimaryKey val id:String=uid(),val doc:String,val page:Int,val type:Int,
    val stamp:String,val value:String,val score:Int,@Embedded val box:Box,
    val geometry:ByteArray=byteArrayOf(),val trace:ByteArray=byteArrayOf(),
    val proof:Boolean=false,val active:Boolean=true) {
    companion object {
        const val COMPLETE=0
        const val PDF=1
        const val SCAN=2
        const val IMAGE=3
        const val HAND=4
        const val CARD=5
    }
    val label get()=listOf("进度","PDF 原文","扫描页","图片","手写","文本框")[type]
}

interface TextAccess {
    @Query("SELECT EXISTS(SELECT 1 FROM TextBlock WHERE id=:token)")
    suspend fun currentIndex(token:String):Boolean
    @Query("DELETE FROM TextBlock WHERE type=0 AND active=0 AND doc=:doc AND page=:page")
    suspend fun clearPending(doc:String,page:Int)
    @Query("SELECT * FROM TextBlock WHERE doc=:doc AND active=1 AND type=2 AND instr(lower(replace(value,' ','')),lower(replace(:term,' ','')))>0 LIMIT 200")
    suspend fun scannedHits(doc:String,term:String):List<TextBlock>
    @Insert suspend fun addBlocks(rows:List<TextBlock>)
    @Query("SELECT * FROM TextBlock WHERE doc=:doc AND page=:page AND proof=1")
    suspend fun proofs(doc:String,page:Int):List<TextBlock>
    @Query("SELECT * FROM TextBlock WHERE doc=:doc AND proof=1 ORDER BY rowid LIMIT 64 OFFSET :offset")
    suspend fun savedProofs(doc:String,offset:Int):List<TextBlock>
    @Query("SELECT * FROM TextBlock WHERE doc=:doc AND page=:page AND active=1 AND type=2 ORDER BY rowid")
    suspend fun scan(doc:String,page:Int):List<TextBlock>
    @Query("SELECT * FROM TextBlock WHERE type=4 AND proof=1 AND active=1 AND doc=:doc ORDER BY rowid DESC LIMIT 200")
    suspend fun samples(doc:String):List<TextBlock>
    @Query("SELECT EXISTS(SELECT 1 FROM TextBlock WHERE doc=:doc AND page=:page AND active=1 AND type=0 AND stamp=:stamp)")
    suspend fun indexed(doc:String,page:Int,stamp:String):Boolean
    @Query("DELETE FROM TextBlock WHERE doc=:doc AND page=:page")
    suspend fun dropPage(doc:String,page:Int)
    @Query("DELETE FROM TextBlock WHERE doc=:doc")
    suspend fun dropText(doc:String)
    @Query("UPDATE TextBlock SET proof=1,value=:text,geometry=X'' WHERE id=:id AND active=1")
    suspend fun correct(id:String,text:String):Int
    @Query("""SELECT t.* FROM TextBlock t JOIN documents d ON d.id=t.doc
        LEFT JOIN pdf_pages p ON p.doc=t.doc AND p.id=t.page
        WHERE d.trash=0 AND t.active=1 AND t.type!=0 AND COALESCE(p.removed,0)=0
        AND (:doc='' OR t.doc=:doc) AND (:query='' OR instr(lower(replace(t.value,' ','')),lower(replace(:query,' ','')))>0)
        ORDER BY d.access DESC,COALESCE(p.rank,t.page),t.rowid LIMIT 250""")
    fun lookup(doc:String,query:String):Flow<List<TextBlock>>
    @Query("""SELECT * FROM strokes WHERE doc=:doc AND page=:page AND visible=1
        AND layer NOT IN (SELECT id FROM layers WHERE doc=:doc AND shown=0)
        AND rowid>:after ORDER BY rowid LIMIT 64""")
    suspend fun sourceRows(doc:String,page:Int,after:Long):List<InkRow>
    @Query("SELECT rowid FROM strokes WHERE id=:id")
    suspend fun ordinal(id:String):Long
}

internal object InvalidateText:RoomDatabase.Callback() {
    override fun onOpen(db:SupportSQLiteDatabase) {
        for(table in listOf("strokes","layers")) for(action in listOf("INSERT","UPDATE","DELETE")) {
            val row=if(action=="DELETE") "OLD" else "NEW"
            val page=if(table=="strokes") " AND page="+row+".page" else ""
            val filter="doc="+row+".doc"+page+" AND (type=0 OR type>=3)"
            db.execSQL("CREATE TRIGGER IF NOT EXISTS ix_"+table+"_"+action+" AFTER "+action+
                " ON "+table+" BEGIN DELETE FROM TextBlock WHERE "+filter+" AND proof=0; "+
                "UPDATE TextBlock SET active=0 WHERE "+filter+" AND proof=1 AND active=1; END")
        }
    }
}

internal fun DataOutputStream.writeBox(b:Box) { writeDouble(b.l);writeDouble(b.t);writeDouble(b.r);writeDouble(b.b) }
internal fun DataInputStream.readBox():Box {
    val b=Box(readDouble(),readDouble(),readDouble(),readDouble())
    require(listOf(b.l,b.t,b.r,b.b).all { it.isFinite() && kotlin.math.abs(it)<=2e10 } && b.l<=b.r && b.t<=b.b)
    return b
}
internal suspend fun DataOutputStream.writeProofs(db:Catalog,doc:String) {
    var offset=0
    while(true) {
        val batch=db.savedProofs(doc,offset)
        writeInt(batch.size)
        if(batch.isEmpty()) return
        for(row in batch) with(row) {
            writeInt(page);writeInt(type);writeUTF(stamp);writeUTF(value)
            writeInt(score);writeBox(box);writeInt(trace.size);write(trace)
        }
        offset+=batch.size
    }
}
internal suspend fun DataInputStream.readProofs(db:Catalog,d:Document) {
    while(true) {
        val n=readInt().also { require(it in 0..64) }
        if(n==0) return
        db.addBlocks(List(n) {
            val p=readInt().also { require(it in 0 until d.pages) }
            val type=readInt().also { require(it in 1..5) }
            val key=readUTF().also { require(it.length<=180) }
            val text=readUTF().also { require(it.length<=16000) }
            val score=readInt().also { require(it in -1..100) }
            val b=readBox()
            val trace=ByteArray(readInt().also { require(it in 0..128) }).also { readFully(it) }
            TextBlock(doc=d.id,page=p,type=type,stamp=key,value=text,score=score,box=b,trace=trace,proof=true,active=false)
        })
    }
}
