package cn.mojing

import android.content.Context
import androidx.room.withTransaction
import androidx.test.core.app.ApplicationProvider
import cn.mojing.core.*
import cn.mojing.data.*
import com.tom_roush.pdfbox.android.PDFBoxResourceLoader
import com.tom_roush.pdfbox.pdmodel.*
import com.tom_roush.pdfbox.pdmodel.encryption.*
import com.tom_roush.pdfbox.pdmodel.interactive.digitalsignature.PDSignature
import com.tom_roush.pdfbox.pdmodel.interactive.form.*
import kotlinx.coroutines.*
import kotlinx.coroutines.flow.first
import org.junit.Assert.*
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.*
import java.io.*
import java.security.MessageDigest

@RunWith(RobolectricTestRunner::class)
@Config(sdk=[34])
@SQLiteMode(SQLiteMode.Mode.NATIVE)
@GraphicsMode(GraphicsMode.Mode.NATIVE)
class PagePlanIntegrationTest {
    private val ctx get()=ApplicationProvider.getApplicationContext<Context>()
    private val source=File("src/androidTest/assets/rotations.pdf")
    private fun File.hash()=MessageDigest.getInstance("SHA-256").digest(readBytes()).joinToString("") { "%02x".format(it) }

    @Test fun copySearchUsesStableIdsAndIgnoresDeletedPages()=runBlocking {
        val plan=PagePlan(4).insert(0,true).move(4,0).insert(4,false).change(1) { it.copy(removed=true) }
        val reader=PdfText(ctx,plan=plan)
        val results=reader.read(source,0,"Mojing").matches
        assertEquals(listOf(4,0,2,3),results.map { it.page })
        assertEquals(results[0].hit.bounds,results[1].hit.bounds)
        assertEquals(4,reader.read(source,4).layout!!.page)
        assertTrue(reader.read(source,5).pageText.isEmpty())
    }

    @Test fun backupRestoresStableCopiesMarksAndDeletedPages()=runBlocking {
        val name=uid()
        val db=Library.open(ctx,name)
        val dao=db.catalog()
        val d=Document(name="混排",kind=Kind.PDF,pages=4,sha256=source.hash())
        val file=Originals(ctx,dao).file(d.id)
        file.parentFile!!.mkdirs()
        source.copyTo(file)
        try {
            dao.create(d)
            val p=dao.plan(d)
            val mark=PdfMark(d.id,0,"开头",Pose(60.0,90.0))
            dao.putMark(mark)
            dao.insertStudy(StudyItem(doc=d.id,page=1,kind=QUESTION,title="移动前收题",area=Box(20.0,60.0,120.0,140.0)))
            val s=Stroke(uid(),Tip(Pen.BALL,-1,3f),listOf(Dot(50.0,60.0),Dot(100.0,100.0)))
            dao.recordPdf(Edit(token=uid(),doc=d.id,page=0,draw=true,ids=s.id),listOf(s.row(d.id,0)))
            val next=p.insert(0,true).insert(4,false).move(4,0).change(0) { it.copy(removed=true) }
                .change(4) { it.copy(turn=1,edges=Insets(-25,10,0,0)) }.copy(spread=Spread.COVER)
            val cancelled=runCatching {
                db.withTransaction {
                    dao.applyPlan(d,p,next,4)
                    throw CancellationException("模拟中断")
                }
            }
            assertTrue(cancelled.isFailure)
            assertEquals(p,dao.plan(d))
            assertTrue(dao.visibleBatch(d.id,4,0).isEmpty())
            dao.applyPlan(d,p,next,4)
            assertNotEquals(s.id,dao.visibleBatch(d.id,4,0).single().id)
            val board=Document(name="摘录",kind=Kind.BOARD)
            dao.create(board)
            db.relations().connect(Pairing(d.id,board.id))
            db.relations().insert(Excerpt(pdf=d.id,board=board.id,title="副本",page=4,
                crop=Box(20.0,20.0,90.0,60.0),x=0.0,y=0.0,width=100.0))
            val data=ByteArrayOutputStream()
            val archive=Archive(ctx,db) { 4 }
            assertEquals(2,archive.save(data,d.id))
            assertEquals(2,archive.restore(data.toByteArray().inputStream()))
            val restored=dao.documents().first().single { it.kind==Kind.PDF && it.id!=d.id }
            assertEquals(next,dao.plan(restored))
            val question=dao.questions().first().single { it.doc==restored.id }
            assertEquals(1,question.page)
            assertEquals(next.position(1),dao.plan(restored).position(question.page))
            assertEquals(Box(20.0,60.0,120.0,140.0),question.area)
            assertEquals(0,dao.pdfMarks(restored.id).first().single().page)
            assertEquals(4,db.relations().excerpts().first().single { it.pdf==restored.id }.page)
            assertEquals(0,dao.originalPage(restored.id,4))
            assertEquals(1,dao.visibleBatch(restored.id,4,0).size)
            val again=next.change(0) { it.copy(removed=false) }
            dao.applyPlan(restored,next,again,0)
            assertEquals(1,dao.visibleBatch(restored.id,0,0).size)
            assertEquals(source.hash(),file.hash())
            Originals(ctx,dao).file(restored.id).delete()
        } finally { file.delete();db.close();ctx.deleteDatabase(name) }
        Unit
    }

    @Test fun editableObjectsRotateWithCopiesAndBlankPages()=runBlocking {
        val name=uid()
        val db=Library.open(ctx,name)
        val dao=db.catalog()
        val d=Document(name="导出",kind=Kind.PDF,pages=4)
        val original=source.hash()
        val out=File("build/verification/editable.pdf")
        out.parentFile!!.mkdirs()
        try {
            dao.create(d)
            val mark=Passage(0,"示例",listOf(Quad(Dot(60.0,80.0),Dot(160.0,80.0),Dot(160.0,98.0),Dot(60.0,98.0))))
            val rows=listOf(
                Stroke(uid(),Tip(Pen.BALL,0xff217294.toInt(),4f),listOf(Dot(52.0,110.0),Dot(130.0,130.0))),
                mark.stroke(uid(),MarkStyle.HIGHLIGHT,0xffff00),
                mark.stroke(uid(),MarkStyle.UNDERLINE,0x3300dd),
                mark.stroke(uid(),MarkStyle.STRIKE,0xdd0055),
                Card(CardKind.TEXT,Dot(140.0,180.0),140.0,44.0,text="Editable").stroke(uid(),-16777216),
                Card(CardKind.NOTE,Dot(140.0,260.0),140.0,62.0,text="Note").stroke(uid(),-16777216)
            )
            for(s in rows) dao.insertStroke(s.row(d.id,0))
            val p=dao.plan(d)
            val plan=p.insert(0,true).insert(4,false).move(4,0).change(4) { it.copy(turn=1,edges=Insets(8,9,-40,12)) }
                .change(3) { it.copy(removed=true) }
            dao.applyPlan(d,p,plan,4)
            dao.insertStroke(rows.first().copy(id=uid()).row(d.id,5))
            val edited=requireNotNull(dao.find(d.id))
            suspend fun export()=PdfExport(ctx,dao,true).compose(source,out,edited,dao.markedPages(d.id),{}) {
                if(it%2==0) 540 to 720 else 720 to 540
            }
            export()
            PDDocument.load(out).use { pdf ->
                assertEquals(5,pdf.numberOfPages)
                assertEquals(90,pdf.getPage(0).rotation)
                assertEquals(0,pdf.getPage(1).rotation)
                assertEquals(1,pdf.getPage(2).annotations.size)
                for(i in listOf(0,1)) {
                    val annotations=pdf.getPage(i).annotations
                    assertEquals(listOf("Ink","Highlight","Underline","StrikeOut","FreeText","Text"),annotations.map { it.subtype })
                    assertTrue(annotations.all { it.appearance?.normalAppearance!=null && !it.isReadOnly })
                }
            }
            val shape=Figure(ShapeKind.RECT,Dot(20.0,30.0),6.0,7.0,0.0).stroke(uid(),Tip(Pen.BALL,-1,3f))
            dao.insertStroke(shape.row(d.id,1))
            assertTrue(runCatching { export() }.exceptionOrNull()?.message.orEmpty().contains("保真"))
            assertEquals(original,source.hash())
        } finally { db.close();ctx.deleteDatabase(name) }
        Unit
    }

    @Test fun passwordIsSessionOnlyAndSignedSourceIsProtected()=runBlocking {
        PDFBoxResourceLoader.init(ctx)
        val encrypted=File(ctx.cacheDir,"locked.pdf")
        val signed=File(ctx.cacheDir,"signature-field.pdf")
        val corrupt=File(ctx.cacheDir,"damaged.pdf")
        val name=uid()
        val db=Library.open(ctx,name)
        try {
            PDDocument.load(source).use {
                val permission=AccessPermission().apply { setCanExtractContent(false);setCanModify(false) }
                it.protect(StandardProtectionPolicy("fixture-owner","fixture-reader",permission))
                it.save(encrypted)
            }
            val digest=encrypted.hash()
            var requests=0
            val info=inspectPdf(ctx,encrypted) { retry ->
                requests++
                if(retry) "fixture-reader" else "wrong"
            }
            assertEquals(2,requests)
            assertEquals(4,info.count)
            requireNotNull(info.access).open(encrypted).use {
                assertFalse(it.currentAccessPermission.canExtractContent())
                assertFalse(it.currentAccessPermission.canModify())
                it.protectedTile(0,256,0,0,1f).recycle()
            }
            assertEquals(digest,encrypted.hash())
            assertTrue(runCatching { inspectPdf(ctx,encrypted) { throw CancellationException() } }.isFailure)
            PDDocument.load(source).use {
                val form=PDAcroForm(it)
                it.documentCatalog.acroForm=form
                val field=PDSignatureField(form)
                field.value=PDSignature()
                form.fields=listOf(field)
                it.save(signed)
            }
            val original=signed.hash()
            assertTrue(inspectPdf(ctx,signed) { error("意外密码提示") }.signed)
            val d=Document(name="签名",kind=Kind.PDF,pages=4)
            db.catalog().create(d)
            assertTrue(runCatching { PdfExport(ctx,db.catalog()).compose(signed,corrupt,d,listOf(0),{}) { 540 to 720 } }.isFailure)
            assertEquals(original,signed.hash())
            corrupt.writeText("%PDF-1.7 damaged")
            assertTrue(runCatching { inspectPdf(ctx,corrupt) { error("不应询问密码") } }.isFailure)
        } finally { encrypted.delete();signed.delete();corrupt.delete();db.close();ctx.deleteDatabase(name) }
        Unit
    }
}
