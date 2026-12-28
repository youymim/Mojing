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
            val attempts=other.attemptIds(copy.id).first().map { requireNotNull(other.studyItem(it)) }
            assertEquals(listOf("作答2","作答1"),attempts.map { it.answer })
            assertEquals(listOf(2,1),attempts.map { answerLines(it.payload).size })
            assertEquals(2,other.overlays(copy.doc).first().size)
            assertTrue(other.inkBatch(copy.doc,0).isEmpty())
            other.setTrash(copy.doc,true)
            assertEquals(copy.id,other.questions().first().single().id)
        } finally { a.close();b.close() }
    }
    @Test fun printedSymbolsRetainCaseAndExponents() {
        val text=checkNotNull(javaClass.getResourceAsStream("/math.tsv")).bufferedReader().use { it.readLines() }
        val matches=text.map { line->
            val cols=line.split('\t')
            val symbols=cols.drop(1).map {
                val v=it.split(',').map(String::toInt)
                OcrWord(v[0].toChar().toString(),-1,Box(v[1].toDouble(),v[2].toDouble(),v[3].toDouble(),v[4].toDouble()),0)
            }
            val expected=MathText.latex(cols.first())
            val candidate=MathText.suggest(symbols)
            if(expected==null || expected!=MathText.latex(candidate)) println("needs manual correction "+cols.first()+" -> "+candidate)
            expected!=null && expected==MathText.latex(candidate)
        }
        println("formula geometry "+matches.count { it }+"/"+matches.size)
        assertTrue(matches.count { it }>=13)
        assertTrue(matches[2] && matches[4] && matches.last())
    }
    @Test fun algebraAndCorrectionFallback() {
        assertEquals("x^{2}+\\frac{1}{2}=3",MathText.latex("x² + 1/2 = 3"))
        assertEquals("\\sqrt{\\left(9\\right)}",MathText.latex("sqrt(9)"))
        assertEquals("\\frac{a}{b}",MathText.latex("a÷b"))
        assertNull(MathText.latex("x+"))
        assertNull(MathText.latex("x?y"))
        assertNull(MathText.latex("1/(2"))
    }

    @Test fun simultaneousStrokesAcrossPlaybackBatches() {
        val times=LongArray(604) { if(it<299) 100L else if(it<603) 200L else 300L }
        assertEquals(0,longArrayOf().cueBatch(0))
        assertEquals(0,times.cueBatch(99))
        assertEquals(0,times.cueBatch(199))
        assertEquals(2,times.cueBatch(200))
        assertEquals(1,times.cueBatch(200,1))
        assertEquals(2,times.cueBatch(200,2))
        assertEquals(2,times.cueBatch(201,1))
        assertEquals(2,times.cueBatch(300,Int.MAX_VALUE))
    }

    @Test fun audioAndFormulaArchive()=runBlocking {
        val a=Library.open(context,uid())
        val b=Library.open(context,uid())
        try {
            val dao=a.catalog()
            dao.create(d)
            dao.record(Edit(token=uid(),doc=d.id,page=0,draw=true,ids=ink.id),ink.row(d.id,0))
            val track=StudyItem(doc=d.id,page=0,kind=TRACK,area=ink.bounds,title="复习")
            dao.insertStudy(track)
            dao.insertStudy(track.child(AUDIO,0,position=1000,data=ByteArray(64000)))
            dao.insertStudy(track.child(AUDIO,2000,position=11000,data=ByteArray(16000)))
            dao.insertCue(uid(),track.id,d.id,0,ink.item.key,2090,"11090")
            val q=StudyItem(doc=d.id,page=0,kind=QUESTION,area=ink.bounds,title="动能")
            val formula=q.copy(id=uid(),kind=FORMULA,title="x²",answer="x^{2}")
            dao.insertStudy(q);dao.insertStudy(formula)
            val first=q.target(null).ref
            val last=formula.target(null).ref
            dao.insertReference(Reference(first,last,"解题"))
            dao.insertReference(Reference(last,first,"互引"))
            val bytes=ByteArrayOutputStream().also {Archive(context,a).save(it)}.toByteArray()
            val other=b.catalog()
            assertTrue(runCatching {Archive(context,b).restore(bytes.dropLast(3).toByteArray().inputStream())}.isFailure)
            assertTrue(other.formulas("").first().isEmpty())
            assertEquals(1,Archive(context,b).restore(bytes.inputStream()))
            val math=other.formulas("x^").first().single()
            val clip=other.tracks(math.doc).first().single()
            assertNotEquals(track.id,clip.id)
            assertEquals(2500L,other.duration(clip.id))
            val head=other.segment(clip.id,1999)!!
            assertEquals(0L,head.at)
            assertEquals(2000L,other.nextAudio(clip.id,other.studyOrdinal(head.id))!!.at)
            assertNull(other.segment(clip.id,2500))
            other.insertCue(uid(),clip.id,math.doc,0,uid(),2500,"end")
            other.trimStaleCues(clip.id,2500)
            assertArrayEquals(longArrayOf(2090L),other.cueTimes(clip.id))
            assertEquals("11000",other.segment(clip.id,2000)!!.category)
            val cue=other.cues(clip.id,0).single()
            assertNotEquals(ink.item.key,cue.title)
            assertEquals(2090L,cue.at)
            assertEquals(cue.title,other.timedRows(math.doc,listOf(cue.title)).single().objectKey)
            val links=other.references().first()
            assertEquals(2,links.size)
            assertEquals(2,other.resolve(links.map { it.start }).size)
            assertTrue(links.any { it.end.key==math.id })
            other.setTrash(math.doc,true)
            assertTrue(other.resolve(links.map { it.start }).isEmpty())
            assertTrue(other.formulas("").first().isEmpty())
            other.deleteTrack(clip.id)
            assertEquals(0L,other.duration(clip.id))
            assertTrue(other.cues(clip.id,0).isEmpty())
            assertTrue(runCatching { track.child(AUDIO,0,data=ByteArray(33)).validate() }.isFailure)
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
