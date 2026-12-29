package cn.mojing

import android.graphics.Bitmap
import android.graphics.Canvas
import android.graphics.Paint
import cn.mojing.core.*
import cn.mojing.data.*
import cn.mojing.editor.*
import org.junit.*
import org.junit.Assert.*
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config
import org.robolectric.annotation.GraphicsMode

@RunWith(RobolectricTestRunner::class)
@Config(sdk=[34])
@GraphicsMode(GraphicsMode.Mode.NATIVE)
class PenRenderingTest {
    private fun render(s:Stroke,repeats:Int=1):Bitmap {
        val dst=Bitmap.createBitmap(280,50,Bitmap.Config.ARGB_8888)
        val ribbon=Ribbon(s.tip,0.0,0.0,2.0).load(s)
        repeat(repeats) { ribbon.draw(Canvas(dst),Paint(Paint.ANTI_ALIAS_FLAG)) }
        return dst
    }

    @Test fun markerTakesOnePassAndPencilKeepsPressureTexture() {
        val points=List(61) { Dot(it*2.0+10,12.0,if(it<30) .1f else .95f,it*4) }
        val marker=Brush.default(Pen.MARKER).tip()
        val twice=render(Stroke("marker",marker,points+points.reversed()))
        assertEquals(marker.argb ushr 24,twice.getPixel(100,24) ushr 24)
        val lead=Brush.default(Pen.PENCIL).copy(width=8f).tip()
        val s=Stroke("lead",lead,points)
        val once=render(s)
        assertTrue(once.sameAs(render(InkCodec.decode("new",InkCodec.encode(s)))))
        val layered=render(s,2)
        assertTrue((layered.getPixel(160,24) ushr 24)>(once.getPixel(160,24) ushr 24))
        fun density(from:Int)=(from until from+96).sumOf { once.getPixel(it,24) ushr 24 }
        assertTrue(density(145)>density(24))
        val cut=s.copy(contours=listOf(listOf(Dot(8.0,4.0),Dot(60.0,4.0),Dot(60.0,20.0),Dot(8.0,20.0))))
        assertEquals(0,render(cut).getPixel(160,24))
    }

    @Test fun legacyFavoriteSurvivesAndNewPensRestoreIndependently() {
        val old=ToolKit.decode("""{"pens":[["标题","FOUNTAIN",-1,4,0.8,1,0.2,true]]}""")
        assertTrue(old.palm)
        assertEquals(82,old.pens.single().taper)
        val marker=FavoritePen.capture("批注",Brush.default(Pen.MARKER).copy(straight=true),.3f)
        val fountain=old.pens.single().copy(taper=13)
        val kit=old.rememberPen(fountain).rememberPen(marker).copy(palm=false)
        val saved=ToolKit.decode(kit.encode())
        assertEquals(kit,saved)
        assertTrue(saved.restore(Brush()).straight)
        val writing=saved.select(saved.restore(Brush()),Pen.FOUNTAIN)
        assertFalse(writing.straight)
        assertEquals(13,writing.taper)
        assertEquals(4f,writing.width)
        assertEquals(Brush.default(Pen.PENCIL),saved.select(writing,Pen.PENCIL))
    }
}
