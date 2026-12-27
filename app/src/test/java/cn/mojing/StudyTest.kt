package cn.mojing

import android.content.Context
import androidx.test.core.app.ApplicationProvider
import cn.mojing.core.*
import cn.mojing.data.*
import cn.mojing.editor.insideMask
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.runBlocking
import org.junit.Assert.*
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.*
import java.io.ByteArrayOutputStream

@RunWith(RobolectricTestRunner::class)
@Config(sdk=[34])
@SQLiteMode(SQLiteMode.Mode.NATIVE)
class StudyTest {
    private val context get()=ApplicationProvider.getApplicationContext<Context>()
    private val d=Document(name="物理",kind=Kind.BOARD)
    private val ink=Stroke(uid(),Tip(Pen.FOUNTAIN,-1,2f),listOf(Dot(1.0,2.0),Dot(4.0,5.0),Dot(-1.0,6.0)))
    private fun row(kind:Int)=StudyItem(doc=d.id,page=0,kind=kind,area=ink.bounds,payload=InkCodec.encode(ink))
    @Test fun clearRestoreAndPromote()=runBlocking {
        val db=Library.open(context,uid())
        try {
            val dao=db.catalog()
            dao.create(d)
            dao.record(Edit(token=uid(),doc=d.id,page=0,draw=true,ids=ink.id),ink.row(d.id,0))
            val drafts=listOf(row(DRAFT),row(DRAFT))
            val mask=row(MASK)
            dao.replaceStudy(emptyList(),drafts+mask)
            dao.replaceStudy(drafts,emptyList())
            assertEquals(mask.id,dao.overlays(d.id).first().single().id)
            assertEquals(ink.id,dao.inkBatch(d.id,0).single().id)
            dao.replaceStudy(emptyList(),drafts)
            assertTrue(runCatching { dao.promote(d.id,"base",listOf(drafts.first().id,mask.id)) }.isFailure)
            assertEquals(3,dao.overlays(d.id).first().size)
            dao.promote(d.id,"base",drafts.map { it.id })
            assertEquals(mask.id,dao.overlays(d.id).first().single().id)
            assertEquals(3,dao.inkBatch(d.id,0).count { it.visible })
            dao.step(requireNotNull(dao.undoTop(d.id,0,"base")),true)
            assertEquals(ink.id,dao.inkBatch(d.id,0).single { it.visible }.id)
        } finally { db.close() }
    }
    @Test fun attemptsAndOverlaysFollowNewIds()=runBlocking {
        val a=Library.open(context,uid())
        val b=Library.open(context,uid())
        try {
            val dao=a.catalog()
            dao.create(d)
            val q=StudyItem(doc=d.id,page=0,kind=QUESTION,area=ink.bounds,title="动能",category="力学",answer="参考值")
            dao.insertStudy(q)
            for(i in 1..2) dao.insertStudy(StudyItem(doc=d.id,page=0,kind=ATTEMPT,parent=q.id,
                area=q.area,answer="作答"+i,at=i.toLong(),payload=answerBytes(List(i){ink})))
            dao.insertStudy(row(MASK));dao.insertStudy(row(DRAFT))
            val bytes=ByteArrayOutputStream().also { Archive(context,a).save(it) }.toByteArray()
            val other=b.catalog()
            assertTrue(runCatching { Archive(context,b).restore(bytes.copyOf(bytes.size-1).inputStream()) }.isFailure)
            assertTrue(other.questions().first().isEmpty())
            assertEquals(1,Archive(context,b).restore(bytes.inputStream()))
            val copy=other.questions().first().single()
            assertNotEquals(q.id,copy.id);assertNotEquals(d.id,copy.doc)
            assertEquals("参考值",copy.answer)
            val attempts=other.attempts(copy.id).first()
            assertEquals(listOf("作答2","作答1"),attempts.map { it.answer })
            assertEquals(listOf(2,1),attempts.map { answerLines(it.payload).size })
            assertEquals(2,other.overlays(copy.doc).first().size)
            assertTrue(other.inkBatch(copy.doc,0).isEmpty())
            other.setTrash(copy.doc,true)
            assertEquals(copy.id,other.questions().first().single().id)
        } finally { a.close();b.close() }
    }
    @Test fun maskHitUsesPaperSpace() {
        val polygon=listOf(Dot(-4.0,-2.0),Dot(5.0,-2.0),Dot(5.0,4.0),Dot(-4.0,4.0))
        val page=PageSize(500,600)
        repeat(4) { turn->
            val paper=PaperTransform(page,turn,cn.mojing.core.Insets())
            val camera=Camera(640,480,1.0,Pose(140.0,-54.0,2.5))
            fun hit(p:Dot):Boolean {
                val v=paper.display(p)
                return insideMask(polygon,paper.original(camera.world(camera.sx(v.x),camera.sy(v.y))))
            }
            assertTrue(hit(Dot(1.0,1.0)))
            assertFalse(hit(Dot(8.0,1.0)))
        }
    }
}
