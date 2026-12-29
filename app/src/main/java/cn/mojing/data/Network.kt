package cn.mojing.data

import androidx.room.*
import cn.mojing.core.*
import kotlinx.coroutines.*
import kotlinx.coroutines.flow.*

enum class ObjectType { INK, AREA, TOPIC, POINT, STUDY }
enum class Wire(val label:String) { NONE("仅引用"), LINE("直线"), CURVE("曲线"), ARROW("箭头") }

data class Ref(val doc:String,val key:String,val type:ObjectType=ObjectType.INK,val x:Double=0.0,val y:Double=0.0) {
    init {
        require(key.isNotBlank() && key.length<=80 && ',' !in key)
        if(type==ObjectType.POINT) require(x in -1e10..1e10 && y in -1e10..1e10)
        else require(x==0.0 && y==0.0)
    }
}

@Entity(indices=[Index(value=["a_doc","a_type","a_key","b_doc","b_type","b_key"],unique=true),Index("b_doc")])
data class Reference(@Embedded(prefix="a_") val start:Ref,@Embedded(prefix="b_") val end:Ref,
    val label:String="",val wire:Wire=Wire.NONE,val dx:Double=0.0,val dy:Double=0.0,@PrimaryKey val id:String=uid(),
    @androidx.room.ColumnInfo(defaultValue="0") val lineColor:Int=0) {
    init {
        require(start!=end && label.length<=120 && dx in -1e10..1e10 && dy in -1e10..1e10)
        require(lineColor==0 || lineColor ushr 24==255)
        require(wire==Wire.NONE || start.doc==end.doc)
    }
}

@Entity(indices=[Index("doc")])
data class Topic(val doc:String,val title:String,val x:Double,val y:Double,val parent:String?=null,
    val folded:Boolean=false,@PrimaryKey val id:String=uid()) {
    init { require(title.isNotBlank() && title.length<=120 && x in -1e10..1e10 && y in -1e10..1e10) }
    val box get()=Box(x-80,y-26,x+80,y+26)
    val ref get()=Ref(doc,id,ObjectType.TOPIC)
}

/** One forest per board. Traversal is iterative, including for untrusted imports. */
class Mind(val all:List<Topic>) {
    private val children=all.groupBy { it.parent }
    val roots=children[null].orEmpty()
    val visible:List<Topic>
    init {
        require(all.distinctBy { it.id }.size==all.size && all.all { it.doc==all.first().doc })
        val queue=ArrayDeque(roots)
        var count=0
        while(queue.isNotEmpty()) {
            queue.addAll(children[queue.removeFirst().id].orEmpty())
            count++
        }
        require(count==all.size) { "不能把节点移到自己的分支下" }
        visible=buildList {
            queue.addAll(roots)
            while(queue.isNotEmpty()) {
                val t=queue.removeFirst()
                add(t)
                if(!t.folded) queue.addAll(children[t.id].orEmpty())
            }
        }
    }
    fun remove(t:Topic)=all.filterNot { it.id==t.id }.map { if(it.parent==t.id) it.copy(parent=t.parent) else it }
    fun layout():List<Topic> {
        val origin=roots.firstOrNull() ?: return all
        val queue=ArrayDeque<Pair<Topic,Int>>()
        roots.forEach { queue.add(it to 0) }
        val order=mutableListOf<Pair<Topic,Int>>()
        while(queue.isNotEmpty()) {
            val (t,d)=queue.removeLast()
            order.add(t to d)
            children[t.id].orEmpty().forEach { queue.add(it to d+1) }
        }
        var next=origin.y
        val rows=mutableMapOf<String,Double>()
        for((t,_) in order.asReversed()) {
            val branch=children[t.id].orEmpty()
            rows[t.id]=if(branch.isEmpty()) next.also { next+=84 } else
                (rows.getValue(branch.first().id)+rows.getValue(branch.last().id))/2
        }
        val offset=origin.y-rows.getValue(origin.id)
        val placed=order.associate { (t,d)->t.id to t.copy(x=(origin.x+230.0*d).coerceIn(-1e10,1e10),
            y=(rows.getValue(t.id)+offset).coerceIn(-1e10,1e10)) }
        return all.map { placed.getValue(it.id) }
    }
}

data class LinkTarget(val ref:Ref,val label:String,val page:Int,val box:Box,val shown:Boolean=true)
data class LinkRow(val identity:String,val kind:String,val page:Int,@Embedded val area:Box,val shown:Boolean) {
    fun target(doc:String,plan:cn.mojing.core.PagePlan?=null):LinkTarget {
        val label=when {
            kind.startsWith("05")->CardKind.entries[kind.takeLast(2).toInt(16)].label
            kind.startsWith("04")->"图形"
            kind.startsWith("02")->"文字标注"
            else->"笔迹"
        }
        val pos=plan?.position(page) ?: page
        val location=if(pos<0) "来源页已移除" else "第${pos+1}页"
        return LinkTarget(Ref(doc,identity),"$label · $location · (${area.l.toLong()}, ${area.t.toLong()})",page,area,shown && pos>=0)
    }
}

// Old figures stored the UUID in their fixed codec header before objectKey existed.
private const val IDENTITY="""CASE WHEN objectKey!='' THEN objectKey WHEN hex(substr(data,5,1))='04'
    THEN lower(hex(substr(data,19,4))||'-'||hex(substr(data,23,2))||'-'||hex(substr(data,25,2))||'-'||
        hex(substr(data,27,2))||'-'||hex(substr(data,29,6))) ELSE s.id END"""
private const val OBJECTS="SELECT "+IDENTITY+""" AS identity,hex(substr(data,5,2)) AS kind,page,l,t,r,b,
    coalesce(layers.shown,1) AS shown FROM strokes AS s LEFT JOIN layers ON s.doc=layers.doc AND s.layer=layers.id
    WHERE s.doc=:doc AND s.visible=1 """

private const val graphScope=""" FROM Reference WHERE (:doc='' OR
    (a_doc=:doc AND a_key=:key AND a_type=:type) OR
    (b_doc=:doc AND b_key=:key AND b_type=:type)) """

data class DocumentLinks(val a:String,val b:String,val total:Int)
data class SavedEdge(val ordinal:Long,@Embedded val edge:Reference)

interface Network {
    @Query("SELECT a_doc AS a,b_doc AS b,count(*) AS total FROM Reference GROUP BY a_doc,b_doc")
    suspend fun documentLinks():List<DocumentLinks>
    @Query("SELECT rowid AS ordinal,* FROM Reference WHERE rowid>:after ORDER BY rowid LIMIT 256")
    suspend fun archiveEdges(after:Long):List<SavedEdge>
    @Query("SELECT rowid AS ordinal,*"+graphScope+" AND rowid<=:ceiling ORDER BY rowid DESC LIMIT 192")
    suspend fun searchEdges(doc:String,key:String,type:ObjectType,ceiling:Long):List<SavedEdge>
    @Query("SELECT count(*)"+graphScope)
    fun referenceCount(doc:String,key:String,type:ObjectType):Flow<Int>
    @Query("SELECT *"+graphScope+" ORDER BY rowid DESC LIMIT :limit OFFSET :skip")
    suspend fun referenceBatch(doc:String,key:String,type:ObjectType,skip:Int,limit:Int):List<Reference>
    @Query("""SELECT EXISTS(SELECT 1 FROM Reference WHERE id!=:except AND
        a_doc=:a AND a_key=:ak AND a_type=:at AND b_doc=:b AND b_key=:bk AND b_type=:bt)""")
    fun duplicateReference(a:String,ak:String,at:ObjectType,b:String,bk:String,bt:ObjectType,except:String):Flow<Boolean>
    @Query("SELECT * FROM NamedArea WHERE doc=:doc AND id IN (:ids)")
    suspend fun linkedAreas(doc:String,ids:List<String>):List<NamedArea>

    @Query("SELECT * FROM Reference ORDER BY rowid DESC") fun references():Flow<List<Reference>>
    @Query("SELECT * FROM Reference WHERE a_doc=:doc AND b_doc=:doc AND wire!='NONE'")
    fun wires(doc:String):Flow<List<Reference>>
    @Query("SELECT * FROM Reference WHERE (a_doc=:doc AND a_key=:key) OR (b_doc=:doc AND b_key=:key)")
    suspend fun adjacent(doc:String,key:String):List<Reference>
    @Insert suspend fun insertReference(edge:Reference)
    @Update suspend fun updateReference(edge:Reference)
    @Delete suspend fun unlink(edge:Reference)
    @Query("SELECT * FROM Topic WHERE doc=:doc ORDER BY rowid") fun topics(doc:String):Flow<List<Topic>>
    @Query("DELETE FROM Topic WHERE doc=:doc") suspend fun clearTopics(doc:String)
    @Insert suspend fun insertTopics(items:List<Topic>)
    @Transaction suspend fun replaceTopics(doc:String,items:List<Topic>) {
        require(items.all { it.doc==doc })
        Mind(items)
        clearTopics(doc)
        insertTopics(items)
    }
    @Query(OBJECTS+" ORDER BY s.rowid DESC LIMIT 50 OFFSET :offset")
    suspend fun candidates(doc:String,offset:Int):List<LinkRow>
    @Query(OBJECTS+" AND ("+IDENTITY+") IN (:keys)")
    suspend fun anchors(doc:String,keys:List<String>):List<LinkRow>
}

internal fun List<Reference>.windowFor(source:Ref?,page:Int)=asSequence()
    .filter { source==null || it.start==source || it.end==source }
    .drop(page*48).take(48).toList()

fun Topic.target(visible:Boolean=true)=LinkTarget(ref,title,0,box,visible)
fun StudyItem.target(plan:cn.mojing.core.PagePlan?)=LinkTarget(Ref(doc,id,ObjectType.STUDY),
    (if(kind==FORMULA) "公式 · " else "错题 · ")+title.take(80),page,area,(plan?.position(page) ?: page)>=0)
fun NamedArea.target()=LinkTarget(Ref(doc,id,ObjectType.AREA),name,0,area)

suspend fun Catalog.resolve(refs:Collection<Ref>):Map<Ref,LinkTarget> = withContext(Dispatchers.IO) {
    val result=mutableMapOf<Ref,LinkTarget>()
    for((doc,values) in refs.toSet().groupBy { it.doc }) {
        val entry=find(doc)?.takeUnless { it.trash } ?: continue
        val pages=if(entry.kind==Kind.PDF) plan(entry) else null
        val byType=values.groupBy { it.type }
        fun put(t:LinkTarget) { result[t.ref]=t }
        byType[ObjectType.INK]?.map { it.key }?.chunked(400)?.forEach { keys ->
            anchors(doc,keys).forEach { put(it.target(doc,pages)) }
        }
        byType[ObjectType.STUDY]?.map { it.key }?.chunked(250)?.forEach { keys->
            studyAnchors(doc,keys).forEach { put(it.target(pages)) }
        }
        byType[ObjectType.AREA]?.map { it.key }?.chunked(400)?.forEach { keys->
            linkedAreas(doc,keys).forEach { put(it.target()) }
        }
        if(ObjectType.TOPIC in byType) {
            val tree=Mind(topics(doc).first())
            val visible=tree.visible.toHashSet()
            val selected=byType.getValue(ObjectType.TOPIC).mapTo(hashSetOf()) { it.key }
            tree.all.filter { it.id in selected }.forEach { put(it.target(it in visible)) }
        }
        byType[ObjectType.POINT]?.forEach { put(LinkTarget(it,"自由端点",0,Box(it.x,it.y,it.x,it.y).expand(.5))) }
    }
    result
}

internal data class GraphWindow(val rows:List<Reference>,val targets:Map<Ref,LinkTarget>,val count:Int)

internal fun Map<Ref,LinkTarget>.describe(ref:Ref,names:Map<String,String>):String {
    val target=get(ref)
    return names[ref.doc].orEmpty()+" · "+(target?.label ?: "已删除或在回收站")+
        if(target?.shown==false) "（隐藏或折叠）" else ""
}

/** Search in cancellable batches. Only the displayed page retains resolved objects. */
internal suspend fun Catalog.graphWindow(source:Ref?,page:Int,query:String,names:Map<String,String>,count:Int):GraphWindow=
    withContext(Dispatchers.IO) {
        val limit=48
        val first=page*limit
        val term=query.trim()
        val doc=source?.doc.orEmpty()
        val key=source?.key.orEmpty()
        val type=source?.type ?: ObjectType.INK
        if(term.isEmpty()) {
            val rows=referenceBatch(doc,key,type,first,limit)
            return@withContext GraphWindow(rows,resolve(rows.flatMap { listOf(it.start,it.end) }),count)
        }
        val result=mutableListOf<Reference>()
        // Cache only matches and misses without retaining node payloads or page plans.
        // Search-local lifetime prevents stale hits after edits or moving a document to trash.
        val hits=object:LinkedHashMap<Ref,Boolean>(1024,.75f,true) {
            override fun removeEldestEntry(eldest:MutableMap.MutableEntry<Ref,Boolean>?)=size>1024
        }
        var ceiling=Long.MAX_VALUE
        var matched=0
        while(count>0) {
            ensureActive()
            val batch=searchEdges(doc,key,type,ceiling)
            if(batch.isEmpty()) break
            val todo=linkedSetOf<Ref>()
            val checks=mutableMapOf<Ref,Boolean>()
            fun known(ref:Ref):Boolean {
                val found=hits[ref] ?: return false
                checks[ref]=found
                return found
            }
            val direct=BooleanArray(batch.size)
            for((i,row) in batch.withIndex()) {
                val e=row.edge
                direct[i]=e.label.contains(term,true) ||
                    names[e.start.doc]?.contains(term,true)==true ||
                    names[e.end.doc]?.contains(term,true)==true ||
                    known(e.start) || known(e.end)
                if(!direct[i]) {
                    if(e.start !in checks) todo.add(e.start)
                    if(e.end !in checks) todo.add(e.end)
                }
            }
            if(todo.isNotEmpty()) {
                val nodes=resolve(todo)
                for(ref in todo) {
                    val ok=nodes.describe(ref,names).contains(term,true)
                    hits[ref]=ok
                    checks[ref]=ok
                }
            }
            for((i,row) in batch.withIndex()) {
                val e=row.edge
                if(!direct[i] && checks[e.start]!=true && checks[e.end]!=true) continue
                if(matched++ in first until first+limit) result+=e
            }
            val last=batch.last().ordinal
            if(last==Long.MIN_VALUE) break
            ceiling=last-1
        }
        GraphWindow(result,resolve(result.flatMap { listOf(it.start,it.end) }),matched)
    }
