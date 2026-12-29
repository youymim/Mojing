package cn.mojing

import android.content.Context
import androidx.test.core.app.ApplicationProvider
import cn.mojing.core.*
import cn.mojing.data.*
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.runBlocking
import org.junit.Assert.*
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.*
import java.io.ByteArrayOutputStream
import java.io.File
import java.security.MessageDigest

@RunWith(RobolectricTestRunner::class)
@Config(sdk=[34])
@SQLiteMode(SQLiteMode.Mode.NATIVE)
@GraphicsMode(GraphicsMode.Mode.NATIVE)
class TrashTest {
    private val ctx get()=ApplicationProvider.getApplicationContext<Context>()
    private fun isolated(test:suspend (Library,Catalog,TrashBin)->Unit)=runBlocking {
        val name=uid()
        val db=Library.open(ctx,name)
        try { test(db,db.catalog(),TrashBin(ctx,db)) }
        finally { db.close();ctx.deleteDatabase(name) }
    }
    private fun image(bytes:ByteArray):String {
        val key=MessageDigest.getInstance("SHA-256").digest(bytes).joinToString("") { "%02x".format(it) }
        Pictures(ctx).file(key).writeBytes(bytes)
        return key
    }
    private fun picture(key:String)=Card(CardKind.IMAGE,Dot(40.0,20.0),30.0,10.0,image=key).stroke(uid(),0)
    private val box=Box(10.0,10.0,90.0,40.0)

    @Test fun selectionIsRevalidatedAndDetachedResourcesSurvive()=isolated { db,dao,bin->
        val live=Document(name="无关笔记",kind=Kind.NOTE)
        val old=Document(name="删除目标",kind=Kind.BOARD,trash=true)
        val later=Document(name="未选中",kind=Kind.NOTE,trash=true)
        listOf(live,old,later).forEach { dao.create(it) }
        assertTrue(runCatching { bin.preview(TrashRequest(setOf(live.id,old.id))) }.isFailure)
        val shared=image(byteArrayOf(8,6,4))
        val exclusive=image(byteArrayOf(1,2,3))
        val awaiting=image(byteArrayOf(2,4,6))
        val unsaved=picture(awaiting)
        val pending=StrokeJournal(ctx).stage(Edit(token=uid(),doc=live.id,page=0,draw=true,ids=unsaved.id),
            listOf(unsaved.row(live.id,0)))
        for(key in listOf(shared,exclusive,awaiting)) {
            val ink=picture(key)
            dao.record(Edit(token=uid(),doc=old.id,page=0,draw=true,ids=ink.id),ink.row(old.id,0))
        }
        val hidden=picture(shared).row(live.id,0).copy(visible=false)
        dao.insertStroke(hidden)
        val question=StudyItem(doc=old.id,kind=QUESTION,page=0,title="例题",area=box)
        val track=StudyItem(doc=old.id,kind=TRACK,page=0,title="试听",area=box)
        val audio=track.child(AUDIO,0,data=ByteArray(3200))
        val formula=question.copy(id=uid(),kind=FORMULA)
        for(row in listOf(question,track,audio,formula)) dao.insertStudy(row)
        val planner=Planner(ctx)
        planner.save(Plan(ids=listOf(question.id,"other")))
        val run=ClockRun("题目",old.id,question.id,100L)
        planner.change(null,run)
        planner.change(run,null)
        planner.change(null,run)
        dao.addBlocks(listOf(TextBlock(doc=old.id,page=0,type=2,stamp="a",value="题",score=68,box=box)))
        dao.putBookmark(Bookmark(old.id,"书签",Pose(0.0,0.0)))
        dao.camera(CameraRow(old.id,0,Pose(1.0,2.0)))
        dao.saveStyle(BoardStyle(old.id))
        dao.putLayers(listOf(Layer(old.id)))
        dao.saveRegion(NamedArea(old.id,"选区",box))
        dao.insertTopics(listOf(Topic(old.id,"知识点",70.0,50.0)))
        val tag=Tag(name="共享标签")
        dao.tag(tag);dao.assign(Membership(old.id,tag.id));dao.assign(Membership(live.id,tag.id))
        val ref=Reference(Ref(old.id,question.id,ObjectType.STUDY),Ref(live.id,"point",ObjectType.POINT))
        dao.insertReference(ref)
        val line=Stroke(uid(),Tip(Pen.BALL,1,1f),listOf(Dot(0.0,0.0)))
        fun journal(d:Document)=StrokeJournal(ctx).stage(Edit(token=uid(),doc=d.id,page=0,draw=true,ids=line.id),
            listOf(line.row(d.id,0)))
        val rescued=journal(old)
        val unrelated=journal(live)
        val versions=File(ctx.filesDir,"versions/"+old.id+"/version-id")
        assertTrue(versions.mkdirs())
        File(versions,"cover").writeBytes(byteArrayOf(7))
        val outside=File(ctx.cacheDir,"external.pdf").apply { writeText("unchanged") }
        val request=TrashRequest(setOf(old.id))
        val plan=bin.preview(request)
        assertEquals(setOf(exclusive),plan.pictures)
        assertTrue(plan.bytes>=3200)
        dao.setTrash(old.id,false)
        assertTrue(runCatching { bin.purge(plan) }.isFailure)
        assertTrue(rescued.exists() && versions.isDirectory)
        dao.setTrash(old.id,true)
        bin.purge(plan)
        assertFalse(dao.pendingCleanup().first())
        assertEquals(setOf(live,later),dao.documents().first().toSet())
        assertTrue(dao.references().first().isEmpty())
        assertEquals(listOf(Membership(live.id,tag.id)),dao.memberships().first())
        for(table in listOf("strokes","edits","TextBlock","StudyItem","bookmarks","cameras","layers",
            "BoardStyle","Topic","NamedArea")) {
            db.openHelper.readableDatabase.query("SELECT count(*) FROM $table WHERE doc=?",arrayOf(old.id)).use {
                assertTrue(it.moveToFirst());assertEquals(table,0,it.getInt(0))
            }
        }
        assertNull(planner.active.first())
        assertEquals(emptyList<ClockRun>(),planner.history.first())
        assertEquals(listOf("other"),planner.plan.first()!!.ids)
        assertFalse(Pictures(ctx).file(exclusive).exists())
        assertTrue(Pictures(ctx).file(shared).exists())
        assertTrue(unrelated.exists() && pending.exists())
        assertTrue(Pictures(ctx).file(awaiting).exists())
        assertFalse(rescued.exists() || versions.exists())
        assertEquals("unchanged",outside.readText())
        assertTrue(runCatching { dao.insertStroke(line.row(old.id,0)) }.isFailure)
        assertTrue(runCatching { dao.insertStudy(audio) }.isFailure)
        assertTrue(runCatching { dao.insertReference(ref) }.isFailure)
        assertTrue(runCatching { bin.purge(plan) }.isFailure)
        assertEquals(live,dao.find(live.id))
    }

    @Test fun folderRoundTripRestoreAndEmptyNeverTouchLiveSibling()=isolated { db,dao,bin->
        val top=Folder(name="课程")
        val sub=Folder(name="第一章",parent=top.id)
        val other=Folder(name="其他")
        listOf(top,sub,other).forEach { dao.folder(it) }
        val book=Document(name="草稿",kind=Kind.NOTE,folder=sub.id)
        val keep=Document(name="草稿",kind=Kind.NOTE,folder=other.id)
        dao.create(book);dao.create(keep)
        assertTrue(runCatching { bin.preview(TrashRequest(folder=top.id)) }.isFailure)
        bin.recycle(top)
        assertTrue(dao.directory(sub.id)!!.trash)
        assertTrue(dao.find(book.id)!!.trash)
        val actions=LibraryBatch(ctx,db)
        assertTrue(runCatching { actions.apply(book.id,BatchAction.RESTORE,null) }.isFailure)
        assertTrue(runCatching { actions.apply(keep.id,BatchAction.MOVE,sub.id) }.isFailure)
        val bytes=ByteArrayOutputStream()
        val archive=Archive(ctx,db)
        assertEquals(2,archive.save(bytes))
        bin.recycle(top.copy(trash=true))
        assertEquals(book,dao.find(book.id))
        bin.recycle(top)
        val plan=bin.preview(TrashRequest(folder=top.id))
        assertEquals(2,plan.folders.size)
        bin.purge(plan)
        assertEquals(listOf(other),dao.folders().first())
        assertEquals(2,archive.restore(bytes.toByteArray().inputStream()))
        assertEquals(2,dao.folders().first().count { it.trash })
        val first=bin.preview(TrashRequest(all=true))
        val extras=List(3) { Document(name="新增"+it,kind=Kind.BOARD,trash=true).also { d->dao.create(d) } }
        assertTrue(runCatching { bin.purge(first) }.isFailure)
        bin.purge(bin.preview(TrashRequest(extras.take(2).mapTo(hashSetOf()) { it.id })))
        assertNotNull(dao.find(extras.last().id))
        bin.purge(bin.preview(TrashRequest(all=true)))
        assertEquals(2,dao.documents().first().size)
        assertEquals(keep,dao.find(keep.id))
        assertFalse(dao.folders().first().any { it.trash })
    }

    @Test fun pdfClipsBecomeIndependentIncludingHiddenRevisions()=isolated { db,dao,bin->
        val pdf=Notebooks(ctx,db).create("原始材料",null,SheetSize.A5,false,Paper.LINES,2)
        val board=Document(name="保留摘录",kind=Kind.BOARD)
        dao.create(board)
        db.relations().connect(Pairing(pdf.id,board.id))
        val clip=Excerpt(pdf=pdf.id,board=board.id,title="来源",page=1,crop=box,x=0.0,y=0.0,width=120.0)
        val edit=clip.copy(id=uid(),original="A",content="B",coordinates="10,10,90,10,90,40,10,40",textHeight=44.0)
        val text=edit.asStroke().row(board.id,0).copy(visible=false,frozen=true)
        dao.insertStroke(text)
        val image=clip.asStroke().row(board.id,0)
        dao.insertStroke(image)
        dao.setTrash(pdf.id,true)
        val plan=bin.preview(TrashRequest(setOf(pdf.id)))
        assertEquals(2,plan.clips.size)
        val original=Originals(ctx,dao).file(pdf.id)
        bin.purge(plan)
        assertFalse(original.exists())
        assertTrue(dao.pageRows(pdf.id).isEmpty())
        assertTrue(db.relations().pairs().first().isEmpty())
        val rows=dao.inkBatch(board.id,0)
        assertEquals(2,rows.size)
        val saved=rows.single { it.id==text.id }
        assertFalse(saved.visible)
        assertTrue(saved.frozen)
        assertEquals("B",saved.stroke().card?.text)
        assertNull(saved.stroke().card?.source)
        val copy=rows.single { it.id==image.id }.stroke()
        assertEquals(CardKind.IMAGE,copy.card?.kind)
        val key=requireNotNull(copy.card).image
        val stored=Pictures(ctx).file(key)
        assertTrue(Pictures.matches(stored,key))
        val bitmap=android.graphics.BitmapFactory.decodeFile(stored.path)
        assertTrue(bitmap.width>bitmap.height && bitmap.width<=1024)
        assertTrue((0 until bitmap.height).any { android.graphics.Color.red(bitmap.getPixel(bitmap.width/2,it))<246 })
        bitmap.recycle()
        assertEquals(1,Archive(ctx,db).save(ByteArrayOutputStream(),board.id))
    }

    @Test fun detachedLongTextPreservesLastLineAndRemainsEditable()=isolated { db,dao,bin->
        val pdf=Notebooks(ctx,db).create("教材",null,SheetSize.A5,false,Paper.LINES,1)
        val board=Document(name="课堂笔记",kind=Kind.BOARD)
        dao.create(board)
        db.relations().connect(Pairing(pdf.id,board.id))
        val value="摘".repeat(MAX_CLIP_TEXT-13)+"\n"+"末".repeat(12)
        val clip=Excerpt(pdf=pdf.id,board=board.id,title="教材",page=0,crop=box,x=0.0,y=0.0,width=400.0,
            original="原文",content="剪辑",coordinates="10,10,90,10,90,40,10,40",textHeight=40.0).withText(value)
        val original=clip.asStroke()
        val row=original.copy(tip=original.tip.copy(argb=0)).row(board.id,0)
        dao.insertStroke(row)
        dao.setTrash(pdf.id,true)
        bin.purge(bin.preview(TrashRequest(setOf(pdf.id))))
        val saved=dao.inkBatch(board.id,0).single().stroke()
        val c=requireNotNull(saved.card)
        assertEquals(value,c.text)
        assertEquals(CardKind.TEXT,c.kind)
        assertEquals(16,c.font)
        assertEquals(0xff213451.toInt(),saved.tip.argb)
        assertEquals(original.bounds,saved.bounds)
        assertNull(c.source)
        assertTrue(c.height>4096)
        val editable=textCard(CardKind.TEXT,value,c.font,c.center,c.width,c.angle)
        assertEquals(value,editable.text)
        assertTrue(runCatching { textCard(CardKind.TEXT,value+"x",16,c.center,c.width) }.isFailure)
        val last=android.graphics.Bitmap.createBitmap(400,40,android.graphics.Bitmap.Config.ARGB_8888)
        val preview=renderCard(ctx,saved,1024)
        drawCard(android.graphics.Canvas(last),c,preview,0.0,c.height-40.0,1.0,true)
        val expected=android.graphics.Bitmap.createBitmap(400,40,android.graphics.Bitmap.Config.ARGB_8888)
        android.graphics.Canvas(expected).apply {
            translate(12f,12f-(c.height-40.0).toFloat())
            clipLayout(value).draw(this)
        }
        assertTrue((0 until last.height).any { y->(0 until last.width).any { x->
            android.graphics.Color.alpha(last.getPixel(x,y))>180
        } })
        assertTrue(expected.sameAs(last))
        expected.recycle();last.recycle();preview.recycle()
        val output=ByteArrayOutputStream()
        val archive=Archive(ctx,db)
        assertEquals(1,archive.save(output,board.id))
        assertEquals(1,archive.restore(output.toByteArray().inputStream()))
        val restored=dao.documents().first().single { it.id!=board.id }
        assertEquals(value,dao.inkBatch(restored.id,0).single().stroke().card?.text)
    }

    @Test fun failedFilePhaseResumesAfterReopenAndRechecksReferences()=runBlocking {
        val name=uid()
        val d=Document(name="清理续作",kind=Kind.NOTE,trash=true)
        val keep=Document(name="共享",kind=Kind.BOARD)
        val key=image(byteArrayOf(6,2,1))
        val db=Library.open(ctx,name)
        try {
            val dao=db.catalog()
            dao.create(d);dao.create(keep);dao.insertStroke(picture(key).row(d.id,0))
            val bin=TrashBin(ctx,db)
            val plan=bin.preview(TrashRequest(all=true))
            // Interrupt after transaction commit, before the first unlink.
            val failure=runCatching { bin.purge(plan,report={if(it.startsWith("正在清理文件")) error("进程退出")}) }
            assertTrue(failure.isFailure)
            assertNull(dao.find(d.id))
            assertTrue(dao.pendingCleanup().first())
            assertTrue(Pictures(ctx).file(key).exists())
            dao.insertStroke(picture(key).row(keep.id,0))
        } finally { db.close() }
        val reopened=Library.open(ctx,name)
        try {
            val bin=TrashBin(ctx,reopened)
            bin.resume();bin.resume()
            assertFalse(bin.pending.first())
            assertTrue(Pictures(ctx).file(key).exists())
            assertEquals(keep,reopened.catalog().find(keep.id))
        } finally { reopened.close();ctx.deleteDatabase(name) }
    }

    @Test fun cleanupErrorIsReportedAndRetryAfterPartialUnlinkIsSafe()=isolated { db,dao,bin->
        val d=Document(name="回收样本",kind=Kind.NOTE,trash=true)
        dao.create(d)
        val key=image(byteArrayOf(7,3,5))
        dao.insertStroke(picture(key).row(d.id,0))
        db.openHelper.writableDatabase.execSQL("""CREATE TRIGGER stop_ack BEFORE DELETE ON pending_purge
            BEGIN SELECT RAISE(ABORT,'simulated failure'); END""")
        val problem=runCatching { bin.purge(bin.preview(TrashRequest(all=true))) }.exceptionOrNull()
        assertTrue(problem?.message?.contains("清理未完成")==true)
        assertFalse(Pictures(ctx).file(key).exists())
        assertTrue(dao.pendingCleanup().first())
        db.openHelper.writableDatabase.execSQL("DROP TRIGGER stop_ack")
        bin.resume()
        assertFalse(dao.pendingCleanup().first())
    }

    @Test fun rollbackOnLateFailureAndPathTraversalRejected()=isolated { db,dao,bin->
        val docs=List(2) { Document(name="测试"+it,kind=Kind.NOTE,trash=true) }
        docs.forEach { dao.create(it) }
        val plan=bin.preview(TrashRequest(all=true))
        db.openHelper.writableDatabase.execSQL("""CREATE TRIGGER interrupt_delete BEFORE DELETE ON documents
            WHEN OLD.id='${plan.documents.last().id}' BEGIN SELECT RAISE(ABORT,'interrupted'); END""")
        assertTrue(runCatching { bin.purge(plan) }.isFailure)
        assertEquals(docs.toSet(),dao.documents().first().toSet())
        assertFalse(bin.pending.first())
        val unsafe=Document(id="../other",name="不安全标识",kind=Kind.NOTE,trash=true)
        dao.create(unsafe)
        assertTrue(runCatching { bin.preview(TrashRequest(all=true)) }.isFailure)
        assertNotNull(dao.find(unsafe.id))
    }
}
