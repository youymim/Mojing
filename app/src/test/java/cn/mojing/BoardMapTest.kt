package cn.mojing

import android.content.Context
import android.graphics.Bitmap
import android.graphics.Canvas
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

@RunWith(RobolectricTestRunner::class)
@Config(sdk=[34])
@GraphicsMode(GraphicsMode.Mode.NATIVE)
@SQLiteMode(SQLiteMode.Mode.NATIVE)
class BoardMapTest {
    @Test fun boundedSummaryExcludesHiddenAndErased()=runBlocking {
        val ctx=ApplicationProvider.getApplicationContext<Context>()
        val db=Library.open(ctx,uid())
        val d=db.catalog()
        try {
            d.create(Document("b","地图",Kind.BOARD))
            assertNull(d.extent("b"))
            d.putLayers(listOf(Layer("b"),Layer("b","hide",rank=1,shown=false,active=false)))
            db.openHelper.writableDatabase.execSQL("""WITH RECURSIVE n(i) AS
                (SELECT 0 UNION ALL SELECT i+1 FROM n WHERE i<99999)
                INSERT INTO strokes(id,doc,page,l,t,r,b,data,visible)
                SELECT i,'b',0,i-50000,i%200,i-49998,i%200+2,X'00',1 FROM n""")
            val far=Box(-9e9,-9e9,9e9,9e9)
            d.insertStroke(InkRow("hidden","b",0,far,byteArrayOf(),layer="hide"))
            d.insertStroke(InkRow("erased","b",0,far,byteArrayOf(),visible=false))
            val boxes=d.overview("b")
            assertTrue(boxes.size in 1..4096)
            assertEquals(Box(-50000.0,0.0,50001.0,201.0),boxes.reduce(Box::union))
            d.insertStroke(InkRow("far","b",0,far,byteArrayOf()))
            assertEquals(far,d.extent("b"))
        } finally { db.close() }
    }

    @Test fun restoreCustomGridAndNamedBounds()=runBlocking {
        val ctx=ApplicationProvider.getApplicationContext<Context>()
        val db=Library.open(ctx,uid())
        val d=db.catalog()
        try {
            d.create(Document("b","地图",Kind.BOARD))
            val style=BoardStyle("b",0xfff5efc2.toInt(),35,65)
            val a=NamedArea("b","第一章",Box(-9e9,7e9,-9e9+200,7e9+100))
            d.saveStyle(style)
            d.saveRegion(a.copy(name="旧名"))
            d.saveRegion(a)
            val archive=Archive(ctx,db)
            val bytes=ByteArrayOutputStream().also { archive.save(it) }
            archive.restore(bytes.toByteArray().inputStream())
            val id=d.documents().first().single { it.id!="b" }.id
            assertEquals(style.copy(doc=id),d.style(id).first())
            val copy=d.regions(id).first().single()
            assertNotEquals(a.id,copy.id)
            assertEquals(a.copy(id=copy.id,doc=id),copy)
            d.removeRegion(copy)
            assertEquals(a,d.regions("b").first().single())
            fun render(x:Double,alpha:Int=65)=Bitmap.createBitmap(100,100,Bitmap.Config.ARGB_8888).also {
                drawPaper(Canvas(it),Paper.GRID,a.area.copy(l=x),BoardSize(100,100,1.0),style.copy(opacity=alpha))
            }
            val first=render(a.area.l)
            val shifted=render(a.area.l+15)
            assertTrue((0..80).any { first.getPixel(it,12)!=style.tint })
            repeat(80) { assertEquals(first.getPixel(it+15,12),shifted.getPixel(it,12)) }
            assertEquals(style.tint,render(a.area.l,0).getPixel(35,35))
        } finally { db.close() }
    }
}
