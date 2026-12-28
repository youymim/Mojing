package cn.mojing

import android.content.Context
import androidx.room.withTransaction
import android.graphics.*
import androidx.test.core.app.ApplicationProvider
import cn.mojing.core.*
import cn.mojing.data.*
import com.tom_roush.pdfbox.pdmodel.PDDocument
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
class MixedTest {
    private val ctx=ApplicationProvider.getApplicationContext<Context>()
    private val db=Library.open(ctx,uid())
    private val dao=db.catalog()
    private val doc=Document(name="混排",kind=Kind.BOARD,paper=Paper.PLAIN)
    private val id=doc.id
    private val stack=listOf(Layer(id),Layer(id,"work","过程",1,active=false))
    private fun rect(x:Double,y:Double,w:Double,h:Double)=Lasso(listOf(Dot(x,y),Dot(x+w,y),Dot(x+w,y+h),Dot(x,y+h)))
    private val all=rect(-100.0,-100.0,1400.0,1400.0)
    @Before fun start()=runBlocking { dao.create(doc);dao.putLayers(stack) }
    @After fun close()=db.close()

    @Test fun denseViewportPreservesOrderAndScopeAcrossKeyPages()=runBlocking {
        val area=Box(0.0,0.0,100.0,100.0)
        val tip=Tip(Pen.BALL,Color.BLACK,2f)
        val seed=Stroke(uid(),tip,listOf(Dot(25.0,25.0),Dot(32.0,50.0))).row(id,0)
        val range=0 until 8257
        db.withTransaction {
            for(i in range) dao.insertStroke(seed.copy(id="pen-$i",zIndex=(i%7).toLong()))
            dao.insertStroke(seed.copy(id="hidden",visible=false))
            dao.insertStroke(seed.copy(id="other",layer="work"))
            dao.insertStroke(seed.copy(id="outside",bounds=Box(200.0,200.0,240.0,260.0)))
            dao.insertStroke(seed.copy(id="page",page=1))
        }
        val seen=mutableListOf<String>()
        dao.visitObjects(id,0,"base",area) { seen+=it.id }
        assertEquals(range.sortedBy { it%7 }.map { "pen-$it" },seen)
        assertTrue(dao.objectRows(id,0,"work",dao.objectKeys(id,0,"base",0.0,0.0,100.0,100.0,0).take(100).toLongArray()).isEmpty())
    }

    @Test fun multiLayerGroupRestoreAndProtection()=runBlocking {
        val note=textCard(CardKind.NOTE,"第一步\n推导",24,Dot(100.0,100.0),140.0).stroke(uid(),Color.BLUE)
        val shape=Figure(ShapeKind.ELLIPSE,Dot(320.0,240.0),70.0,30.0,.2).stroke(uid(),Tip(Pen.BALL,Color.BLACK,2f))
        val pen=Stroke(uid(),shape.tip,listOf(Dot(220.0,200.0),Dot(222.0,240.0)))
        val group=uid()
        val items=listOf(note,shape,pen).mapIndexed { i,s->s.copy(meta=s.item.copy(layer=if(i==0) "base" else "work",bundle=group)) }
        dao.mixed(id,0,emptyList(),items)
        val small=rect(99.0,99.0,2.0,2.0)
        val selected=dao.selectObjects(id,0,small)!!
        assertEquals(3,selected.strokes.size)
        val next=selected.transform(40.0,20.0,1.5,30.0,::uid)
        dao.mixed(id,0,selected.strokes,next.strokes)
        assertEquals(3,dao.selectObjects(id,0,all)!!.strokes.size)
        dao.putLayers(stack.map { if(it.id=="work") it.copy(locked=true) else it })
        assertNull(dao.selectObjects(id,0,all))
        assertTrue(runCatching { dao.step(dao.undoTop(id,0)!!,true) }.isFailure)
        assertTrue(dao.inkBatch(id,0).filter { it.visible }.all { it.id in next.strokes.map { s->s.id } })
        dao.putLayers(stack)
        dao.step(dao.undoTop(id,0,"work")!!,true)
        assertEquals(items.map { it.id }.toSet(),dao.selectObjects(id,0,small)!!.strokes.map { it.id }.toSet())
        dao.step(dao.redoTop(id,0)!!,false)
        val backup=ByteArrayOutputStream()
        val archive=Archive(ctx,db)
        archive.save(backup,id)
        archive.restore(backup.toByteArray().inputStream())
        val copy=dao.documents().first().single { it.id!=id }.id
        val restored=dao.selectObjects(copy,0,all)!!.strokes
        assertEquals(3,restored.size)
        assertNotEquals(group,restored.map { it.item.bundle }.distinct().single())
        assertTrue(restored.none { r->items.any { it.item.key==r.item.key } })
        dao.step(dao.undoTop(copy,0)!!,true)
        val previous=dao.selectObjects(copy,0,small)!!.strokes
        assertEquals(restored.map { it.item.key }.toSet(),previous.map { it.item.key }.toSet())
        assertEquals(note.card,previous.single { it.card!=null }.card)
        dao.putLayers(stack.map { if(it.id=="work") it.copy(shown=false) else it })
        assertEquals(1,dao.annotations(id).size)
        assertNull(dao.selectObjects(id,0,all))
    }

    @Test fun newBranchDropsDependentRedoAndCopiesLayerWithFreshKeys()=runBlocking {
        val a=textCard(CardKind.NOTE,"底稿",24,Dot(0.0,0.0),120.0).stroke(uid(),Color.RED)
        val b=textCard(CardKind.TEXT,"过程",22,Dot(160.0,80.0),140.0)
            .stroke(uid(),Color.BLUE,Item(uid(),"work"))
        dao.mixed(id,0,emptyList(),listOf(b))
        val bundle=uid()
        val group=listOf(a,b).map { it.copy(id=uid(),meta=it.item.copy(key=uid(),bundle=bundle)) }
        dao.mixed(id,0,emptyList(),group)
        val child=group.last()
        dao.mixed(id,0,listOf(child),listOf(child.copy(id=uid())))
        dao.step(dao.undoTop(id,0,"work")!!,true)
        dao.step(dao.undoTop(id,0)!!,true)
        dao.step(dao.undoTop(id,0,"work")!!,true)
        dao.mixed(id,0,emptyList(),listOf(a))
        assertNull(dao.redoTop(id,0))
        dao.step(dao.redoTop(id,0,"work")!!,false)
        assertNull(dao.redoTop(id,0,"work"))
        val locked=b.copy(id=uid(),meta=b.item.copy(locked=true))
        dao.mixed(id,0,listOf(b),listOf(locked))
        assertEquals(1,dao.selectObjects(id,0,all)!!.strokes.size)
        dao.changeLayers(id,stack.map { it.copy(active=false) }+Layer(id,"copy","副本",2),"work")
        val copies=mutableListOf<InkRow>()
        dao.visitObjects(id,0,"copy",Box(-100.0,-100.0,800.0,800.0)) { copies+=it }
        val copy=copies.single().stroke()
        assertTrue(copy.item.locked)
        assertEquals(b.card,copy.card)
        assertNotEquals(b.item.key,copy.item.key)
    }

    @Test fun largeSelectionCancelDuringWrite()=runBlocking {
        val tip=Tip(Pen.BALL,Color.BLACK,2f)
        val strokes=List(2010) { n ->
            Stroke(uid(),tip,List(101) { Dot(it.toDouble(),n*.1) })
        }
        dao.mixed(id,0,emptyList(),strokes)
        val initial=dao.undoTop(id,0)
        val selected=dao.selectObjects(id,0,all)!!
        assertEquals(203010,selected.strokes.sumOf { it.points.size })
        val moved=selected.transform(12.0,55.0,1.0,0.0,::uid)
        var written=0
        val result=runCatching {
            dao.mixed(id,0,selected.strokes,moved.strokes) {
                written=it
                if(it==64) throw CancellationException("stop")
            }
        }
        assertTrue(result.exceptionOrNull() is CancellationException)
        assertEquals(64,written)
        assertEquals(initial,dao.undoTop(id,0))
        assertEquals(strokes.map { it.id },dao.selectObjects(id,0,all)!!.strokes.map { it.id })
        dao.mixed(id,0,selected.strokes,moved.strokes)
        assertEquals(moved.strokes.map { it.id },dao.selectObjects(id,0,all)!!.strokes.map { it.id })
        dao.step(dao.undoTop(id,0)!!,true)
        assertEquals(strokes.map { it.id },dao.selectObjects(id,0,all)!!.strokes.map { it.id })
    }

    @Test fun jpegOrientationAndSizeGuard()=runBlocking {
        val photos=Pictures(ctx)
        val jpeg=ByteArrayOutputStream()
        val b=Bitmap.createBitmap(60,30,Bitmap.Config.ARGB_8888)
        b.compress(Bitmap.CompressFormat.JPEG,95,jpeg)
        b.recycle()
        // Insert an EXIF orientation tag (6 = 90 degrees clockwise) after the JPEG SOI.
        val app1="ffe1002245786966000049492a0008000000010012010300010000000600000000000000"
            .chunked(2).map { it.toInt(16).toByte() }.toByteArray()
        val bytes=jpeg.toByteArray()
        val rotated=bytes.copyOfRange(0,2)+app1+bytes.copyOfRange(2,bytes.size)
        val (key,ratio)=photos.store(rotated.inputStream())
        assertEquals(2.0,ratio,.01)
        assertArrayEquals(rotated,photos.file(key).readBytes())
        val huge=File(photos.folder,"too-large")
        try {
            RandomAccessFile(huge,"rw").use { it.setLength(Pictures.LIMIT+1) }
            assertTrue(runCatching { photos.decode(huge,1024) }.exceptionOrNull() is IllegalArgumentException)
        } finally { huge.delete() }
        Unit
    }

    @Test fun picturesAndTextRoundTripWithVisibleExports()=runBlocking {
        val pictures=Pictures(ctx)
        val bytes=ByteArrayOutputStream()
        val bitmap=Bitmap.createBitmap(5000,600,Bitmap.Config.ARGB_8888)
        Canvas(bitmap).drawRect(0f,0f,2500f,600f,Paint().apply { color=Color.RED })
        bitmap.compress(Bitmap.CompressFormat.PNG,100,bytes)
        bitmap.recycle()
        val raw=bytes.toByteArray()
        val (key,ratio)=pictures.store(raw.inputStream())
        val file=pictures.file(key)
        assertEquals(.12,ratio,.002)
        assertEquals(key,pictures.store(raw.inputStream()).first)
        assertArrayEquals(raw,file.readBytes())
        val preview=pictures.decode(file,1024)
        assertTrue(preview.width<=1024 && preview.hasAlpha())
        preview.recycle()
        assertTrue(runCatching { pictures.store(byteArrayOf(1,2,3).inputStream()) }.isFailure)
        val image=Card(CardKind.IMAGE,Dot(150.0,130.0),200.0,24.0,image=key).stroke(uid(),Color.BLACK)
        val note=textCard(CardKind.NOTE,"多行中文\n透明图片",24,Dot(150.0,55.0),160.0).stroke(uid(),Color.BLUE)
        val text=textCard(CardKind.TEXT,"α + β = 1",26,Dot(150.0,174.0),160.0).stroke(uid(),Color.BLACK)
        val objects=listOf(image,note,text)
        dao.mixed(id,0,emptyList(),objects)
        assertEquals(setOf("文本框","图片","便签"),dao.annotations(id).map { it.label }.toSet())
        val out=File("build/verification").apply { mkdirs() }
        for(format in BoardFormat.entries) BoardExport(ctx,db).writeVerified(id,Box(0.0,0.0,300.0,200.0),format,{}) {
            File(out,"mixed."+format.name.lowercase()).outputStream()
        }
        val png=BitmapFactory.decodeFile(File(out,"mixed.png").path)
        val k=BoardSize.forArea(Box(0.0,0.0,300.0,200.0)).scale
        assertEquals(Color.RED,png.getPixel((100*k).toInt(),(130*k).toInt()))
        assertEquals(0xfffdfdfc.toInt(),png.getPixel((200*k).toInt(),(130*k).toInt()))
        png.recycle()
        val pdf=Document(name="合成 PDF",kind=Kind.PDF,pages=4)
        dao.create(pdf)
        dao.mixed(pdf.id,1,emptyList(),objects.map { it.copy(id=uid()) })
        val source=File("src/androidTest/assets/rotations.pdf")
        val copy=File(out,"mixed-page.pdf")
        PdfExport(ctx,dao).compose(source,copy,pdf,listOf(1),{}) { 720 to 540 }
        PDDocument.load(copy).use { assertEquals(3,it.getPage(1).resources.xObjectNames.count()) }
        val archive=Archive(ctx,db)
        val stream=ByteArrayOutputStream()
        archive.save(stream,id)
        val saved=stream.toByteArray()
        file.writeBytes(byteArrayOf(0))
        assertTrue(runCatching { archive.save(ByteArrayOutputStream(),id) }.isFailure)
        assertTrue(file.delete())
        val bad=saved.clone().also { it[it.lastIndex-35]++ }
        assertTrue(runCatching { archive.restore(bad.inputStream()) }.isFailure)
        assertFalse(file.exists())
        assertEquals(2,dao.documents().first().size)
        assertEquals(1,archive.restore(saved.inputStream()))
        assertArrayEquals(raw,file.readBytes())
        val restored=dao.documents().first().single { it.id!=id && it.kind==Kind.BOARD }
        assertEquals(objects.map { it.card },dao.inkBatch(restored.id,0).map { it.stroke().card })
        dao.mixed(id,0,listOf(image),emptyList())
        assertEquals(2,dao.annotations(id).size)
        dao.step(dao.undoTop(id,0)!!,true)
        assertTrue(Pictures.matches(file,key))
    }
}
