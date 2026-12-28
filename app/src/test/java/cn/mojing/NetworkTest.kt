package cn.mojing

import android.content.Context
import androidx.room.withTransaction
import android.graphics.BitmapFactory
import androidx.test.core.app.ApplicationProvider
import cn.mojing.core.*
import cn.mojing.data.*
import kotlinx.coroutines.*
import kotlinx.coroutines.flow.first
import org.junit.*
import org.junit.Assert.*
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.*
import java.io.*

@RunWith(RobolectricTestRunner::class)
@Config(sdk=[34])
@GraphicsMode(GraphicsMode.Mode.NATIVE)
@SQLiteMode(SQLiteMode.Mode.NATIVE)
class NetworkTest {
    private val ctx=ApplicationProvider.getApplicationContext<Context>()
    private val db=Library.open(ctx,uid())
    private val d=db.catalog()
    private val board=Document("a","导图",Kind.BOARD,paper=Paper.PLAIN)
    private val note=Document("b","笔记",Kind.NOTE)
    private val root=Topic("a","中心",100.0,100.0,id="same")
    private val leaf=Topic("a","推导",400.0,100.0,root.id)
    private val area=NamedArea("a","范围",Box(400.0,300.0,500.0,350.0),"same")
    private fun pen(id:String)=Stroke(id,Tip(Pen.BALL,-1,3f),listOf(Dot(20.0,40.0),Dot(30.0,60.0)))

    @Before fun start()=runBlocking {
        d.create(board);d.create(note)
        d.replaceTopics("a",listOf(root,leaf))
        d.saveRegion(area)
    }
    @Test fun graphReadsOnlyVisibleBatchAndSearchesLaterPages()=runBlocking {
        val names=mapOf(board.id to board.name,note.id to note.name)
        val first=area.target().ref
        db.withTransaction {
            repeat(420) { i->
                val q=StudyItem(doc=note.id,page=0,kind=QUESTION,title="练习"+i,
                    area=Box(1.0,1.0,3.0,3.0),payload=ByteArray(9000))
                d.insertStudy(q)
                val end=q.target(null).ref
                d.insertReference(if(i%2==0) Reference(first,end) else Reference(end,first))
            }
        }
        val count=d.referenceCount(first.doc,first.key,first.type).first()
        assertEquals(420,count)
        val page=d.graphWindow(first,5,"",names,count)
        assertEquals(48,page.rows.size)
        assertEquals(49,page.targets.size)
        assertTrue(d.studyTargets(note.id,0).all {it.payload.isEmpty()})
        val found=d.graphWindow(first,0,"练习0",names,count)
        assertEquals(1,found.count)
        val hit=found.rows.single()
        assertTrue(d.duplicateReference(first.doc,first.key,first.type,hit.end.doc,hit.end.key,hit.end.type,"").first())
        assertFalse(d.duplicateReference(first.doc,first.key,first.type,hit.end.doc,hit.end.key,hit.end.type,hit.id).first())
        d.setTrash(note.id,true)
        assertEquals(0,d.graphWindow(first,0,"练习",mapOf(board.id to board.name),count).count)
    }
    @Test fun streamingArchiveRetainsOrderAndExcludesUnconnectedDocuments()=runBlocking {
        val other=Document("c","独立",Kind.BOARD)
        d.create(other)
        fun point(doc:String,key:String)=Ref(doc,key,ObjectType.POINT,3.0,4.0)
        db.withTransaction {
            repeat(530) { i->
                if(i%3==0) d.insertReference(Reference(point("c","only$i"),point("c","isolated")))
                d.insertReference(Reference(point("a","a$i"),point("b","b$i"),"关系$i"))
            }
        }
        val target=Library.open(ctx,uid())
        try {
            assertEquals(256,d.archiveEdges(0).size)
            val bytes=java.io.ByteArrayOutputStream()
            assertEquals(2,Archive(ctx,db).save(bytes,"a"))
            assertEquals(2,Archive(ctx,target).restore(bytes.toByteArray().inputStream()))
            assertEquals((529 downTo 0).map { "关系$it" },target.catalog().references().first().map { it.label })
        } finally { target.close() }
    }

    @Test fun databaseGraphSearchBeyondThousandthPage()=runBlocking {
        val names=mapOf(board.id to board.name,note.id to note.name)
        val first=area.target().ref
        val other=root.target().ref
        val size=50000
        db.withTransaction {
            // Use the real table, indexes and converters, without 50k coroutine dispatches.
            val sql=db.openHelper.writableDatabase.compileStatement("""
                INSERT INTO Reference(id,a_doc,a_key,a_type,a_x,a_y,b_doc,b_key,b_type,b_x,b_y,label,wire,dx,dy)
                VALUES (?,'a','same',?,0,0,'b',?,'POINT',0,0,?,'NONE',0,0)
            """.trimIndent())
            sql.use {
                repeat(size) { i->
                    it.bindString(1,i.toString())
                    it.bindString(2,if(i%2==0) "AREA" else "TOPIC")
                    it.bindString(3,"p$i")
                    it.bindString(4,if(i%100==0) "Test" else "关系")
                    it.executeInsert()
                }
            }
        }
        val page=d.graphWindow(null,1041,"笔记",names,size)
        assertEquals(size,page.count)
        assertEquals((31 downTo 0).map { it.toString() },page.rows.map { it.id })
        assertEquals(34,page.targets.size)
        val last=d.graphWindow(first,10,"tEsT",names,size/2)
        assertEquals(500,last.count)
        assertEquals((1900 downTo 0 step 100).map { it.toString() },last.rows.map { it.id })
        assertTrue(last.rows.all { it.start==first })
        assertEquals(21,last.targets.size)
        val byTopic=d.graphWindow(other,520,"中心",names,size/2)
        assertEquals(size/2,byTopic.count)
        assertEquals((79 downTo 1 step 2).map { it.toString() },byTopic.rows.map { it.id })
        assertEquals(41,byTopic.targets.size)
        assertTrue(byTopic.rows.all { it.start==other })
    }
    @Test fun largeCyclicWindows() {
        val size=50000
        val edges=List(size) { i-> Reference(Ref("a",i.toString()),Ref("b",(i%50).toString()),id=i.toString()) }
        val started=System.nanoTime()
        assertEquals(48,edges.windowFor(null,0).size)
        assertEquals(32,edges.windowFor(null,1041).size)
        val target=Ref("b","9")
        val result=edges.windowFor(target,20)
        assertEquals(40,result.size)
        assertTrue(result.all { it.end==target })
        println("50000 links, three windows us="+(System.nanoTime()-started)/1000)
    }
    @After fun close()=db.close()

    @Test fun affectedAnchorsAndUndo()=runBlocking {
        val s=pen("abc")
        d.mixed("a",0,emptyList(),listOf(s))
        val ref=Ref("a",s.item.key)
        val edge=Reference(ref,area.target().ref,"说明",Wire.ARROW,55.0,30.0)
        d.insertReference(edge)
        val path=d.diagram("a").paths.last()
        assertTrue(path.line.size>32)
        val group=InkGroup(listOf(s)).transform(89.0,70.0,1.7,30.0,::uid)
        val moved=group.strokes.single()
        d.mixed("a",0,listOf(s),group.strokes)
        assertEquals(ref.key,moved.item.key)
        assertEquals(2,d.diagram("a").paths.size)
        assertNotEquals(path,d.diagram("a").paths.last())
        d.mixed("a",0,group.strokes,emptyList())
        assertNull(d.resolve(listOf(ref))[ref])
        d.step(d.undoTop("a",0)!!,true)
        assertEquals(moved.bounds,d.resolve(listOf(ref))[ref]?.box)
        d.putLayers(listOf(Layer("a",shown=false)))
        assertEquals(false,d.resolve(listOf(ref))[ref]?.shown)
        assertEquals(1,d.diagram("a").paths.size)
        d.putLayers(listOf(Layer("a")))
        d.trash("a")
        assertNull(d.resolve(listOf(ref))[ref])
        d.trash("a")
        assertEquals(moved.bounds,d.resolve(listOf(ref))[ref]?.box)
        d.changeLayers("a",listOf(Layer("a",active=false),Layer("a","copy","副本",1)),"base")
        val copy=d.candidates("a",0).first()
        assertNotEquals(ref.key,copy.identity)
        assertTrue(d.adjacent("a",copy.identity).isEmpty())
        d.unlink(edge)
        assertNotNull(d.resolve(listOf(ref))[ref])
    }

    @Test fun cycleProjectAndMissingIds()=runBlocking {
        val a=root.ref
        val b=area.target().ref
        val c=Ref("b","same")
        d.create(Document("alone","孤立",Kind.BOARD))
        d.mixed("b",0,emptyList(),listOf(pen("same")))
        val edge=Reference(a,b,"指向",Wire.CURVE,0.0,50.0)
        d.insertReference(edge)
        assertTrue(runCatching { d.insertReference(edge.copy(id=uid())) }.isFailure)
        d.insertReference(Reference(b,c))
        d.insertReference(Reference(c,a))
        d.insertReference(Reference(a,c))
        d.insertReference(Reference(c,Ref("a","missing")))
        val data=ByteArrayOutputStream()
        assertEquals(2,Archive(ctx,db).save(data,"a"))
        val other=Library.open(ctx,uid())
        try {
            val dao=other.catalog()
            dao.create(board)
            dao.mixed("a",0,emptyList(),listOf(pen("missing")))
            val archive=Archive(ctx,other)
            val raw=data.toByteArray()
            val bad=raw.clone().apply { this[lastIndex]=0x55.toByte();this[lastIndex-1]=(raw[lastIndex-1].toInt() xor 1).toByte() }
            assertTrue(runCatching { archive.restore(bad.inputStream()) }.isFailure)
            assertTrue(dao.references().first().isEmpty())
            assertEquals(1,dao.documents().first().size)
            assertEquals(2,archive.restore(raw.inputStream()))
            val edges=dao.references().first()
            assertEquals(5,edges.size)
            val refs=edges.flatMap { listOf(it.start,it.end) }.distinct()
            assertEquals(4,refs.map { it.key }.distinct().size)
            assertTrue(refs.all { it.doc !in setOf("a","b") && it.key !in setOf("same","missing") })
            val resolved=dao.resolve(refs)
            assertEquals(3,refs.count { resolved[it]!=null })
            val named=edges.single { it.label=="指向" }
            assertEquals(root.title,resolved[named.start]?.label)
            assertEquals(area.area,resolved[named.end]?.box)
            assertEquals(50.0,named.dy,0.0)
        } finally { other.close() }
    }

    @Test fun treeRollbackLayoutAndExport()=runBlocking {
        val peer=Topic("a","同级",400.0,100.0,root.id)
        val layout=Mind(listOf(root,leaf,peer)).layout()
        assertNotEquals(layout[1].y,layout[2].y,0.0)
        assertNull(Mind(layout).remove(layout[0]).first().parent)
        assertTrue(runCatching { d.replaceTopics("a",listOf(root.copy(parent=leaf.id),leaf)) }.isFailure)
        assertEquals(listOf(root,leaf),d.topics("a").first())
        val h=GraphHistory(d,this)
        h.tree("a",listOf(root,leaf),listOf(root.copy(folded=true),leaf))
        h.busy.first { !it }
        assertFalse(d.resolve(listOf(leaf.ref)).getValue(leaf.ref).shown)
        h.step(true);h.busy.first { !it }
        assertTrue(d.resolve(listOf(leaf.ref)).getValue(leaf.ref).shown)
        val file=File("build/verification").apply { mkdirs() }
        for(format in BoardFormat.entries) {
            val out=File(file,"diagram."+format.name.lowercase())
            BoardExport(ctx,db).writeVerified("a",Box(0.0,0.0,500.0,200.0),format,{}) { out.outputStream() }
            assertTrue(out.length()>0)
        }
        val image=BitmapFactory.decodeFile(File(file,"diagram.png").path)
        assertNotEquals(image.getPixel(0,0),image.getPixel(image.width/2,image.height/2))
        image.recycle()
    }

    @Test fun legacyFigureAndPdfTargets()=runBlocking {
        val figure=Figure(ShapeKind.ELLIPSE,Dot(100.0,20.0),20.0,10.0,.4)
        val stroke=figure.stroke(uid(),pen("tip").tip)
        d.insertStroke(stroke.row("a",0).copy(objectKey=""))
        val f=Ref("a",figure.id.toString())
        assertEquals(f,d.candidates("a",0).single().target("a").ref)
        val pdf=Document(name="教材",kind=Kind.PDF,pages=9)
        d.create(pdf)
        val mark=pen("pdf")
        d.insertStroke(mark.row(pdf.id,8))
        val p=Ref(pdf.id,mark.item.key)
        d.insertReference(Reference(f,p))
        assertEquals(8,d.resolve(listOf(f,p))[p]?.page)
        assertEquals(stroke.bounds,d.resolve(listOf(f,p))[f]?.box)
        assertEquals(f,d.adjacent(pdf.id,p.key).single().start)
    }
}
