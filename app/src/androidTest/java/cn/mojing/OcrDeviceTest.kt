package cn.mojing

import android.graphics.*
import androidx.test.platform.app.InstrumentationRegistry
import androidx.test.ext.junit.runners.AndroidJUnit4
import cn.mojing.data.LocalOcr
import org.junit.Assert.*
import org.junit.Test
import org.junit.runner.RunWith

@RunWith(AndroidJUnit4::class)
class OcrDeviceTest {
    @Test fun recognizeWithoutNetwork() {
        val context=InstrumentationRegistry.getInstrumentation().targetContext
        val b=Bitmap.createBitmap(960,136,Bitmap.Config.ARGB_8888)
        val canvas=Canvas(b)
        val paint=Paint(Paint.ANTI_ALIAS_FLAG).apply { textSize=64f;color=Color.BLACK }
        LocalOcr(context).use { ocr->
            for(sample in listOf("Study Notes","中文学习笔记")) {
                canvas.drawColor(Color.WHITE)
                canvas.drawText(sample,32f,93f,paint)
                val words=ocr.read(b,true)
                assertEquals(sample.replace(" ",""),words.joinToString("") { it.text }.replace(" ",""))
                assertTrue(words.all { it.score in 0..100 && it.area.r<=960 && it.area.b<=136 })
            }
        }
        b.recycle()
    }
}
