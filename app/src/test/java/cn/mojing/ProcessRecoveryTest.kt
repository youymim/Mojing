package cn.mojing

import android.app.Application
import androidx.room.withTransaction
import androidx.test.core.app.ApplicationProvider
import cn.mojing.core.*
import cn.mojing.data.*
import java.io.File
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.runBlocking
import org.junit.Assert.*
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.*

/** Ordinary unit runs use explicit rollback. tools/check-process.py interrupts a separate JVM. */
@RunWith(RobolectricTestRunner::class)
@Config(sdk=[34])
@SQLiteMode(SQLiteMode.Mode.NATIVE)
class ProcessRecoveryTest {
    private val stack=listOf(Layer("b",locked=true,active=false),Layer("b","work","推导",1))
    private val pose=Pose(-7300.25,404.75,2.5)
    private val paper=BoardStyle("b",-256,44,37)
    private val region=NamedArea("b","范围",Box(-9999.0,1.0,9999.0,10.0),"named")
    private val topic=Topic("b","中心",-7600.0,0.0,id="topic")
    private val edge=Reference(topic.ref,region.target().ref,"注解",Wire.ARROW,id="edge")
    private val mark=Bookmark("b","步骤",Pose(931.0,202.5,.75),"step")
    private val clip=Excerpt("clip","p","b","教材",1000,Box(50.0,20.0,100.0,80.0),-7500.0,300.0,200.0,123L,"原文","改写","50,20,100,20,100,80,50,80",60.0)
    private fun ink(id:String,x:Double)=Stroke(id,Tip(Pen.BALL,0xff174580.toInt(),2f),
        listOf(Dot(x,410.0,.2f),Dot(x+17,431.0,.85f,18)))
    private val first=Figure(ShapeKind.ELLIPSE,Dot(-7300.0,410.0),20.0,10.0,.7,java.util.UUID(0,12))
        .stroke("first",Tip(Pen.BALL,0xff174580.toInt(),2f))
    private val current=ink("moved",-7300.0).copy(contours=listOf(
        listOf(Dot(-7300.0,410.0),Dot(-7298.0,410.0),Dot(-7299.0,413.0))))
    private fun row(s:Stroke)=InkRow(s.id,"b",0,s.bounds,InkCodec.encode(s),layer="work")
    private fun edit(id:String,prior:String="")=Edit(token=uid(),doc="b",page=0,
        draw=true,ids=id,priorIds=prior,layer="work")
    private class Rollback:Exception()

    @Test fun recoverCommittedGroupAndDiscardPartialUndo()=runBlocking {
        val context=ApplicationProvider.getApplicationContext<Application>()
        val mode=System.getProperty("mojing.recovery.mode") ?: "unit"
        require(mode in setOf("unit","seed","verify"))
        val dir=if(mode=="unit") null else File(requireNotNull(System.getProperty("mojing.recovery.path")))
        val name=if(dir==null) uid()+".db" else File(dir,"ledger.db").absolutePath
        val journal=StrokeJournal(if(dir==null) context else object:android.content.ContextWrapper(context) {
            override fun getFilesDir():File=dir
        })
        val pending=ink("pending",120.0)
        if(mode!="verify") {
            val db=Library.open(context,name)
            try {
                val dao=db.catalog()
                dao.create(Document("b","题解",Kind.BOARD))
                dao.create(Document("journal","落笔中断",Kind.NOTE))
                journal.stage(Edit(token="pending-op",doc="journal",page=0,draw=true,ids=pending.id),
                    listOf(pending.row("journal",0)))
                dao.create(Document("p","教材",Kind.PDF,pages=1001,page=1000))
                db.relations().connect(Pairing("p","b",123L))
                db.relations().insert(clip)
                dao.changeLayers("b",stack,null)
                dao.record(edit("first"),row(first))
                dao.recordGroup(edit(current.id,"first").copy(cut=true),listOf(row(current)))
                dao.camera(CameraRow("b",0,pose))
                dao.putBookmark(mark)
                dao.saveStyle(paper);dao.saveRegion(region)
                dao.replaceTopics("b",listOf(topic));dao.insertReference(edge)
                try {
                    db.withTransaction {
                        dao.step(dao.undoTop("b",0,"work")!!,true)
                        dao.rename("b","未提交")
                        dao.deleteBookmark(mark)
                        dao.saveStyle(BoardStyle("b"));dao.removeRegion(region)
                        dao.clearTopics("b");dao.unlink(edge)
                        db.relations().editText(clip.id,"未提交",80.0)
                        assertEquals("first",dao.undoTop("b",0,"work")!!.ids)
                        assertEquals("未提交",dao.find("b")!!.name)
                        if(dir!=null) {
                            check(File(name+"-wal").length()>32) { "Missing WAL at $name" }
                            File(dir,"ready").writeText("transaction-open")
                            delay(120_000)
                            error("Driver did not terminate the seed JVM")
                        }
                        throw Rollback()
                    }
                } catch (_:Rollback) { check(mode=="unit") }
            } finally { db.close() }
        }
        val db=Library.open(context,name)
        try {
            val dao=db.catalog()
            assertEquals(1,journal.replay(dao))
            assertEquals(0,journal.replay(dao))
            assertArrayEquals(InkCodec.encode(pending),dao.inkBatch("journal",0).single().data)
            assertEquals("题解",dao.find("b")!!.name)
            assertEquals(1000,dao.find("p")!!.page)
            assertEquals(clip,db.relations().excerpts().first().single())
            assertEquals(Pairing("p","b",123L),db.relations().pairs().first().single())
            assertEquals(stack,dao.layers("b"))
            assertEquals(pose,dao.camera("b",0)!!.pose)
            assertEquals(listOf(topic),dao.topics("b").first())
            assertEquals(listOf(edge),dao.references().first())
            assertEquals(paper,dao.style("b").first())
            assertEquals(region,dao.regions("b").first().single())
            assertEquals(listOf(mark),dao.bookmarks("b").first())
            assertEquals(2,dao.historyBatch("b",0).size)
            suspend fun visible()=dao.region("b",0,-8000.0,380.0,-6800.0,500.0).single()
                .let { InkCodec.decode(it.id,it.data) }
            assertEquals(current,visible())
            assertNull(dao.redoTop("b",0,"work"))
            dao.step(dao.undoTop("b",0,"work")!!,true)
            assertEquals(first,visible())
            dao.step(dao.redoTop("b",0,"work")!!,false)
            assertEquals(current,visible())
        } finally { db.close() }
        if(mode=="unit") context.deleteDatabase(name)
        Unit
    }
}
