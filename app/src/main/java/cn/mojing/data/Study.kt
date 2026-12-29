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
const val FORMULA=4
const val TRACK=5
const val AUDIO=6
const val CUE=7

/** Raw PDF page coordinates or board coordinates. No study row is a formal annotation. */
@Entity(indices=[Index("doc","kind"),Index("parent")])
data class StudyItem(@PrimaryKey val id:String=uid(),val doc:String,val page:Int,val kind:Int,
    @Embedded val area:Box,val parent:String="",val title:String="",val answer:String="",
    val category:String="",val tags:String="",val at:Long=System.currentTimeMillis(),
    val payload:ByteArray=byteArrayOf())

// A single contact can create several fragments at exactly the same timestamp.
// Preserve a manually requested page for that instant. Otherwise follow the last cue.
internal fun LongArray.cueBatch(ms:Long,requested:Int?=null):Int {
    if(requested!=null && requested in 0..lastIndex/300 && getOrNull(requested*300)==ms) return requested
    var low=0
    var high=size
    while(low<high) {
        val mid=low+(high-low)/2
        if(this[mid]<=ms) low=mid+1 else high=mid
    }
    return (low-1).coerceAtLeast(0)/300
}

interface StudyAccess {
    @Query("SELECT * FROM StudyItem WHERE doc=:doc AND kind=5 ORDER BY at DESC")
    fun tracks(doc:String):Flow<List<StudyItem>>
    @Query("""INSERT INTO StudyItem (id,doc,page,kind,l,t,r,b,parent,title,answer,category,tags,at,payload)
        SELECT :id,:doc,:page,7,0,0,0,0,:track,:identity,'',:elapsed,'',:time,X'' FROM StudyItem
        WHERE id=:track AND doc=:doc AND kind=5""")
    suspend fun insertCue(id:String,track:String,doc:String,page:Int,identity:String,time:Long,elapsed:String)
    @Query("SELECT * FROM StudyItem WHERE parent=:track AND kind=7 ORDER BY at,rowid LIMIT 301 OFFSET :offset")
    suspend fun cues(track:String,offset:Int):List<StudyItem>
    @Query("SELECT at FROM StudyItem WHERE parent=:track AND kind=7 ORDER BY at,rowid")
    suspend fun cueTimes(track:String):LongArray
    @Query("DELETE FROM StudyItem WHERE parent=:track AND kind=7 AND at>=:duration")
    suspend fun trimStaleCues(track:String,duration:Long)
    @Query("""SELECT * FROM StudyItem WHERE rowid=(
        SELECT rowid FROM StudyItem WHERE parent=:track AND kind=6 AND at<=:ms AND at+length(payload)/32>:ms
        ORDER BY rowid DESC LIMIT 1)""")
    suspend fun segment(track:String,ms:Long):StudyItem?
    @Query("SELECT * FROM StudyItem WHERE parent=:track AND kind=6 AND rowid>:after ORDER BY rowid LIMIT 1")
    suspend fun nextAudio(track:String,after:Long):StudyItem?
    @Query("SELECT rowid FROM StudyItem WHERE id=:id")
    suspend fun studyOrdinal(id:String):Long
    @Query("SELECT COALESCE(MAX(at+length(payload)/32),0) FROM StudyItem WHERE parent=:track AND kind=6")
    suspend fun duration(track:String):Long
    @Query("DELETE FROM StudyItem WHERE (id=:track AND kind=5) OR (parent=:track AND kind IN (6,7))")
    suspend fun deleteTrack(track:String)
    @Query("SELECT id,doc,page,kind,l,t,r,b,parent,title,answer,category,tags,at,X'' AS payload FROM StudyItem WHERE doc=:doc AND kind IN (2,4) ORDER BY at DESC LIMIT 50 OFFSET :offset")
    suspend fun studyTargets(doc:String,offset:Int):List<StudyItem>
    @Query("SELECT id,doc,page,kind,l,t,r,b,parent,title,answer,category,tags,at,X'' AS payload FROM StudyItem WHERE doc=:doc AND kind IN (2,4) AND id IN (:keys)")
    suspend fun studyAnchors(doc:String,keys:List<String>):List<StudyItem>
    @Query("SELECT id,doc,page,kind,l,t,r,b,parent,title,answer,category,tags,at,X'' AS payload FROM StudyItem WHERE kind=4 AND doc IN (SELECT id FROM documents WHERE trash=0) AND (instr(lower(title),lower(:term))>0 OR instr(lower(answer),lower(:term))>0) ORDER BY at DESC LIMIT 100")
    fun formulas(term:String):Flow<List<StudyItem>>
    @Query("SELECT * FROM strokes WHERE doc=:doc AND visible=1 AND objectKey IN (:keys) AND layer NOT IN (SELECT id FROM layers WHERE doc=:doc AND shown=0)")
    suspend fun timedRows(doc:String,keys:List<String>):List<InkRow>
    @Insert suspend fun insertStudy(item:StudyItem)
    @Update suspend fun updateStudy(item:StudyItem):Int
    @Query("DELETE FROM StudyItem WHERE id=:id AND doc=:doc")
    suspend fun deleteStudy(id:String,doc:String):Int
    @Query("SELECT * FROM StudyItem WHERE id=:id") suspend fun studyItem(id:String):StudyItem?
    @Query("SELECT * FROM StudyItem WHERE doc=:doc ORDER BY rowid LIMIT 16 OFFSET :offset")
    suspend fun studyBatch(doc:String,offset:Int):List<StudyItem>
    @Query("SELECT * FROM StudyItem WHERE doc=:doc AND kind IN (0,1) ORDER BY rowid")
    fun overlays(doc:String):Flow<List<StudyItem>>
    @Query("""SELECT * FROM StudyItem WHERE doc=:doc AND page=:page AND kind=0
        AND r>=:left AND b>=:top AND l<=:right AND t<=:bottom ORDER BY rowid""")
    suspend fun draftRegion(doc:String,page:Int,left:Double,top:Double,right:Double,bottom:Double):List<StudyItem>
    @Query("SELECT EXISTS(SELECT 1 FROM StudyItem WHERE doc=:doc AND kind=0)")
    fun hasDraft(doc:String):Flow<Boolean>
    @Query("SELECT id,doc,page,kind,l,t,r,b,parent,title,answer,category,tags,at,X'' AS payload FROM StudyItem WHERE kind=2 ORDER BY at DESC")
    fun questions():Flow<List<StudyItem>>
    @Query("SELECT DISTINCT parent FROM StudyItem WHERE kind=3")
    fun practiced():Flow<List<String>>
    // Answer drawings can be much larger than the list. Decode only visible rows.
    @Query("SELECT id FROM StudyItem WHERE kind=3 AND parent=:question ORDER BY at DESC,rowid DESC")
    fun attemptIds(question:String):Flow<List<String>>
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
    require(payload.size<=768000 && (kind==ATTEMPT || kind==AUDIO || kind==CUE)==parent.isNotEmpty())
    require(listOf(area.l,area.r,area.t,area.b).all { it.isFinite() && kotlin.math.abs(it)<=2e10 })
    require(area.r>=area.l && area.b>=area.t)
    when(kind) {
        TRACK->require(title.isNotBlank() && payload.isEmpty())
        AUDIO->require(payload.size in 32..160000 && payload.size%32==0 && at in 0..86400000)
        CUE->require(title.length in 1..80 && payload.isEmpty() && at in 0..86400000)
        FORMULA,QUESTION->{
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
            require(s.card==null && s.tip.mark==null && s.figure==null)
            if(kind==MASK) require(s.points.size>=3 && s.contours.isEmpty())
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
internal suspend fun DataInputStream.readStudy(db:Catalog,d:Document,format:Int,objects:MutableMap<String,String>,targets:MutableMap<String,String>) {
    val seen=hashSetOf<String>()
    val questions=hashMapOf<String,String>()
    val tracks=hashMapOf<String,String>()
    val offsets=hashMapOf<String,Long>()
    while(true) {
        val n=readInt().also { require(it in 0..16) }
        if(n==0) return
        repeat(n) {
            val old=readUTF().also { require(it.length in 1..80 && seen.add(it) && seen.size<=200000) }
            val page=readInt().also { require(it in 0 until d.pages) }
            val type=readInt().also { require(it<=ATTEMPT || format>=16) }
            val box=Box(readDouble(),readDouble(),readDouble(),readDouble())
            val parent=readUTF().let { if(it.isEmpty()) "" else if(type==ATTEMPT) questions.getValue(it) else tracks.getValue(it) }
            val title=readUTF().let { if(type==CUE) objects.getOrPut(it.also { key->require(key.length in 1..80) },::uid) else it }
            val row=StudyItem(uid(),d.id,page,type,box,parent,title,readUTF(),readUTF(),readUTF(),
                readLong(),ByteArray(readInt().also { require(it in 0..768000) }).also { readFully(it) })
            row.validate()
            if(type==QUESTION) questions[old]=row.id
            if(type==TRACK) tracks[old]=row.id
            if(type==AUDIO) {
                require(row.at==(offsets[parent] ?: 0L)) { "音频分段顺序错误" }
                offsets[parent]=row.at+row.payload.size/32
            }
            if(type==QUESTION || type==FORMULA) targets[old]=row.id
            db.insertStudy(row)
        }
    }
}
