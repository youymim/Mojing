package cn.mojing

import android.graphics.Bitmap
import android.graphics.Canvas
import android.graphics.Color
import cn.mojing.editor.WhiteTileCheck
import org.junit.Assert.*
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config
import org.robolectric.annotation.GraphicsMode

@RunWith(RobolectricTestRunner::class)
@Config(sdk=[34])
@GraphicsMode(GraphicsMode.Mode.NATIVE)
class SparseTileTest {
    @Test fun reassembleEveryRowOnUnevenEdges() {
        val check=WhiteTileCheck()
        var compacted=0
        var total=0
        for((w,h) in listOf(256 to 256,201 to 87,127 to 253,37 to 109,13 to 33)) {
            val original=Bitmap.createBitmap(w,h,Bitmap.Config.ARGB_8888)
            val result=Bitmap.createBitmap(w,h,Bitmap.Config.ARGB_8888)
            try {
                original.setHasAlpha(false)
                result.setHasAlpha(false)
                val output=Canvas(result)
                for(y in 0 until h) {
                    original.eraseColor(Color.WHITE)
                    original.setPixel(if(y%2==0) 0 else w-1,y,Color.rgb(254,255,255))
                    val rows=requireNotNull(check.contentRows(original))
                    assertTrue(rows.first<=maxOf(0,y-1) && rows.last>=minOf(h-1,y+1))
                    assertEquals(w*h*4>=32768,rows.count()<=h/2)
                    if(rows.count()<h) compacted++
                    val band=Bitmap.createBitmap(original,0,rows.first,w,rows.count())
                    try {
                        result.eraseColor(Color.WHITE)
                        output.drawBitmap(band,0f,rows.first.toFloat(),null)
                        assertTrue("changed $w x $h at $y",original.sameAs(result))
                    } finally { if(band!==original) band.recycle() }
                    total++
                }
                original.eraseColor(Color.WHITE)
                if(w*h*4>4096) assertNull(check.contentRows(original))
                else assertEquals(0 until h,check.contentRows(original))
                original.setPixel(w-1,h-1,Color.BLACK)
                original.setPixel(0,0,Color.BLACK)
                assertEquals(0 until h,check.contentRows(original))
            } finally { original.recycle();result.recycle() }
        }
        assertEquals(596,compacted)
        assertEquals(738,total)
    }
}
