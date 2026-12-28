package cn.mojing.data

import android.graphics.BitmapFactory
import androidx.room.*
import cn.mojing.core.*
import kotlinx.coroutines.flow.Flow
import java.io.*

const val DRAFT=0
const val MASK=1
const val QUESTION=2
const val ATTEMPT=3

/** Raw PDF page coordinates or board coordinates. No study row is a formal annotation. */
@Entity(indices=[Index("doc","kind"),Index("parent")])
data class StudyItem(@PrimaryKey val id:String=uid(),val doc:String,val page:Int,val kind:Int,
    @Embedded val area:Box,val parent:String="",val title:String="",val answer:String="",
    val category:String="",val tags:String="",val at:Long=System.currentTimeMillis(),
    val payload:ByteArray=byteArrayOf())

interface StudyAccess {
    @Insert suspend fun insertStudy(item:StudyItem)
    @Update suspend fun updateStudy(item:StudyItem):Int
    @Query("DELETE FROM StudyItem WHERE id=:id AND doc=:doc")
    suspend fun deleteStudy(id:String,doc:String):Int
    @Query("SELECT * FROM StudyItem WHERE id=:id") suspend fun studyItem(id:String):StudyItem?
    @Query("SELECT * FROM StudyItem WHERE doc=:doc ORDER BY rowid LIMIT 16 OFFSET :offset")
    suspend fun studyBatch(doc:String,offset:Int):List<StudyItem>
    @Query("SELECT * FROM StudyItem WHERE doc=:doc AND kind IN (0,1) ORDER BY rowid")
    fun overlays(doc:String):Flow<List<StudyItem>>
    @Query("SELECT EXISTS(SELECT 1 FROM StudyItem WHERE doc=:doc AND kind=0)")
    fun hasDraft(doc:String):Flow<Boolean>
    @Query("SELECT id,doc,page,kind,l,t,r,b,parent,title,answer,category,tags,at,X'' AS payload FROM StudyItem WHERE kind=2 ORDER BY at DESC")
    fun questions():Flow<List<StudyItem>>
    @Query("SELECT DISTINCT parent FROM StudyItem WHERE kind=3")
    fun practiced():Flow<List<String>>
    @Query("SELECT * FROM StudyItem WHERE parent=:question ORDER BY at DESC")
    fun attempts(question:String):Flow<List<StudyItem>>
}

internal fun answerBytes(lines:List<Stroke>):ByteArray {
    val raw=ByteArrayOutputStream()
    DataOutputStream(raw).use { out->
        out.writeInt(lines.size)
        for(line in lines) {
            val bytes=InkCodec.encode(line)
            require(raw.size()+4+bytes.size<=768000) { "本次手写过长，请分次保存" }
            out.writeInt(bytes.size);out.write(bytes)
        }
    }
    return raw.toByteArray()
}

internal fun answerLines(bytes:ByteArray):List<Stroke> {
    val data=DataInputStream(bytes.inputStream())
    val lines=List(data.readInt().also { require(it in 0..4096) }) {
        val size=data.readInt().also { require(it in 1..data.available()) }
        val stroke=InkCodec.decode(uid(),ByteArray(size).also { data.readFully(it) })
        require(stroke.card==null)
        stroke
    }
    require(data.read()==-1)
    return lines
}

internal fun StudyItem.validate() {
    require(title.length<=500 && answer.length<=5000 && category.length<=100 && tags.length<=250)
    require(payload.size<=768000 && (kind==ATTEMPT)==parent.isNotEmpty())
    require(listOf(area.l,area.r,area.t,area.b).all { it.isFinite() && kotlin.math.abs(it)<=2e10 })
    require(area.r>=area.l && area.b>=area.t)
    when(kind) {
        QUESTION->{
            require(title.isNotBlank())
            if(payload.isNotEmpty()) {
                val opts=BitmapFactory.Options().apply { inJustDecodeBounds=true }
                BitmapFactory.decodeByteArray(payload,0,payload.size,opts)
                require(opts.outWidth in 1..1280 && opts.outHeight in 1..1280)
            }
        }
        ATTEMPT->answerLines(payload)
        DRAFT,MASK->{
            val s=InkCodec.decode(id,payload)
            require(s.card==null && s.tip.mark==null && s.figure==null && s.contours.isEmpty())
            if(kind==MASK) require(s.points.size>=3)
        }
        else->error("学习记录格式错误")
    }
}

internal suspend fun DataOutputStream.writeStudy(db:Catalog,doc:String) {
    var offset=0
    while(true) {
        val rows=db.studyBatch(doc,offset)
        writeInt(rows.size)
        if(rows.isEmpty()) return
        for(row in rows) with(row) {
            writeUTF(id);writeInt(page);writeInt(kind)
            writeDouble(area.l);writeDouble(area.t);writeDouble(area.r);writeDouble(area.b)
            writeUTF(parent);writeUTF(title);writeUTF(answer);writeUTF(category);writeUTF(tags)
            writeLong(at);writeInt(payload.size);write(payload)
        }
        offset+=rows.size
    }
}
internal suspend fun DataInputStream.readStudy(db:Catalog,d:Document) {
    val seen=hashSetOf<String>()
    val questions=hashMapOf<String,String>()
    while(true) {
        val n=readInt().also { require(it in 0..16) }
        if(n==0) return
        repeat(n) {
            val old=readUTF().also { require(it.length in 1..80 && seen.add(it) && seen.size<=200000) }
            val page=readInt().also { require(it in 0 until d.pages) }
            val type=readInt()
            val box=Box(readDouble(),readDouble(),readDouble(),readDouble())
            val parent=readUTF().let { if(it.isEmpty()) "" else questions.getValue(it) }
            val row=StudyItem(uid(),d.id,page,type,box,parent,readUTF(),readUTF(),readUTF(),readUTF(),
                readLong(),ByteArray(readInt().also { require(it in 0..768000) }).also { readFully(it) })
            row.validate()
            if(type==QUESTION) questions[old]=row.id
            db.insertStudy(row)
        }
    }
}
