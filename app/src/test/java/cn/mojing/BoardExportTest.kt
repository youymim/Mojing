package cn.mojing

import android.content.Context
import android.graphics.Bitmap
import android.graphics.BitmapFactory
import android.graphics.Canvas
import android.graphics.Color
import androidx.test.core.app.ApplicationProvider
import cn.mojing.core.*
import cn.mojing.data.*
import com.tom_roush.pdfbox.pdmodel.PDDocument
import kotlinx.coroutines.runBlocking
import org.junit.Assert.*
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.*
import java.io.File
import java.io.IOException

@RunWith(RobolectricTestRunner::class)
@Config(sdk=[34])
@GraphicsMode(GraphicsMode.Mode.NATIVE)
@SQLiteMode(SQLiteMode.Mode.NATIVE)
class BoardExportTest {
    @Test fun layersClippingTransparencyAndHistory()=runBlocking {
        val ctx=ApplicationProvider.getApplicationContext<Context>()
        val db=Library.open(ctx,uid())
        val dao=db.catalog()
        val board=Document(name="区域样本",kind=Kind.BOARD,paper=Paper.CREAM)
        val id=board.id
        val x=-9_800_000_000.25
        val y=8_000_000_000.75
        val area=Box(x,y,x+600,y+400)
        fun dot(u:Int,v:Int)=Dot(x+u,y+v)
        suspend fun mark(layer:String,color:Int,vararg points:Dot):String {
            val stroke=Stroke(uid(),Tip(Pen.MARKER,color,14f),points.toList())
            dao.record(Edit(token=uid(),doc=id,page=0,layer=layer,draw=true,ids=stroke.id),
                InkRow(stroke.id,id,0,stroke.bounds,InkCodec.encode(stroke),layer=layer))
            return stroke.id
        }
        try {
            dao.create(board)
            dao.changeLayers(id,listOf(Layer(id,locked=true,active=false),
                Layer(id,"top","可见",1),Layer(id,"hidden","隐藏",2,shown=false,active=false)),null)
            val shape=Figure(ShapeKind.ELLIPSE,dot(400,300),45.0,25.0,Math.PI/2)
                .stroke(uid(),Tip(Pen.BALL,Color.GREEN,8f))
            dao.record(Edit(token=uid(),doc=id,page=0,layer="top",draw=true,ids=shape.id),
                InkRow(shape.id,id,0,shape.bounds,InkCodec.encode(shape),layer="top"))
            mark("top",Color.RED,dot(150,100))
            mark("base",Color.BLUE,dot(100,100),dot(200,100))
            mark("hidden",Color.BLACK,dot(150,100))
            repeat(18) { mark("base",Color.BLUE,dot(80+it*20,180)) }
            mark("base",0x80ffcc00.toInt(),dot(-12345,210),dot(200,210),dot(12345,210))
            mark("base",Color.RED,dot(600,250))
            val erased=mark("top",Color.BLUE,dot(100,320))
            dao.record(Edit(token=uid(),doc=id,page=0,layer="top",draw=false,ids=erased),null)
            mark("top",Color.BLACK,dot(150,320))
            dao.step(dao.undoTop(id,0,"top")!!,true)
            dao.insertStroke(InkRow(uid(),id,0,Box(0.0,0.0,10.0,10.0),byteArrayOf(0)))
            val history=dao.historyBatch(id,0)
            val folder=File("build/verification").apply { mkdirs() }
            val exporter=BoardExport(ctx,db)
            for(format in BoardFormat.entries) {
                val output=File(folder,"board."+format.name.lowercase())
                exporter.writeVerified(id,area,format,{}) { output.outputStream() }
            }
            val png=BitmapFactory.decodeFile(File(folder,"board.png").path)
            assertEquals(1200,png.width)
            assertEquals(800,png.height)
            assertEquals(Color.GREEN,png.getPixel(800,690))
            assertEquals(Color.BLUE,png.getPixel(200,200))
            assertEquals(Color.RED,png.getPixel(300,200))
            assertEquals(Color.RED,png.getPixel(1199,500))
            assertEquals(png.getPixel(1,420),png.getPixel(400,420))
            assertEquals(0xfff9f2dc.toInt(),png.getPixel(200,640))
            assertEquals(0xfff9f2dc.toInt(),png.getPixel(300,640))
            png.recycle()
            PDDocument.load(File(folder,"board.pdf")).use { pdf ->
                val stream=pdf.getPage(0).contents.bufferedReader().use { it.readText() }
                assertFalse(stream.contains("12345"))
                assertTrue(stream.contains("210"))
                assertTrue(stream.contains("100 l"))
                assertEquals(1,pdf.numberOfPages)
            }
            assertEquals(history,dao.historyBatch(id,0))
            assertEquals(board,dao.find(id))
            assertNotNull(dao.redoTop(id,0,"top"))
        } finally { db.close() }
    }

    @Test fun missingSourceAndWriteFailureLeaveNoteIntact()=runBlocking {
        val ctx=ApplicationProvider.getApplicationContext<Context>()
        val db=Library.open(ctx,uid())
        val doc=Document(name="摘录",kind=Kind.NOTE)
        try {
            db.catalog().create(doc)
            val clip=Excerpt(pdf=uid(),board=doc.id,title="不应输出",page=0,
                crop=Box(1.0,2.0,100.0,101.0),x=-10.0,y=-10.0,width=100.0)
            db.relations().insert(clip)
            val export=BoardExport(ctx,db)
            var opened=false
            val missing=runCatching {
                export.writeVerified(doc.id,Box(0.0,0.0,512.0,512.0),BoardFormat.PNG,{}) {
                    opened=true
                    error("目标不应打开")
                }
            }
            assertTrue(missing.exceptionOrNull()?.message?.contains("原件")==true)
            assertFalse(opened)
            val full=runCatching {
                export.writeVerified(doc.id,Box(0.0,100.0,512.0,300.0),BoardFormat.PNG,{}) {
                    opened=true
                    throw IOException("空间不足")
                }
            }
            assertTrue(opened)
            assertTrue(full.exceptionOrNull() is IOException)
            assertEquals(doc,db.catalog().find(doc.id))
            assertTrue(ctx.cacheDir.listFiles().orEmpty().none { it.name.startsWith("mojing-board-") })
        } finally { db.close() }
    }

    @Test fun excerptUsesOnlyVisibleSourceTiles()=runBlocking {
        val clip=Excerpt(pdf="p",board="b",title="教材",page=0,
            crop=Box(50.0,20.0,450.0,420.0),x=-100.0,y=-50.0,width=800.0)
        val area=Box(0.0,0.0,600.0,400.0)
        val size=BoardSize.forArea(area)
        val bitmap=Bitmap.createBitmap(size.width,size.height,Bitmap.Config.ARGB_8888)
        var count=0
        renderExcerpt(Canvas(bitmap),area,clip,size) { tile,matrix ->
            assertTrue(tile.width<=512 && tile.height<=512)
            val point=floatArrayOf(100f,45f)
            matrix.mapPoints(point)
            assertEquals(-512f*(count%3),point[0],.01f)
            assertEquals(-512f*(count/3),point[1],.01f)
            tile.eraseColor(Color.BLUE)
            count++
        }
        assertEquals(6,count)
        assertEquals(Color.BLUE,bitmap.getPixel(1199,799))
        bitmap.recycle()
    }

    @Test fun boundedOutput() {
        for(box in listOf(Box(-1e10,-1e10,1e10,1e10),Box(0.0,0.0,1e10,1.0),Box(0.0,0.0,6.0,2.0))) {
            val size=BoardSize.forArea(box,64L*1024*1024)
            assertTrue(size.width in 1..4096 && size.height in 1..4096)
            assertTrue(size.width*size.height<=2*1024*1024)
        }
    }
}
