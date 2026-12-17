package cn.mojing

import android.content.Context
import androidx.test.core.app.ApplicationProvider
import cn.mojing.data.PdfText
import kotlinx.coroutines.runBlocking
import org.junit.Assert.*
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.*
import java.io.File

@RunWith(RobolectricTestRunner::class)
@Config(sdk=[34])
@GraphicsMode(GraphicsMode.Mode.NATIVE)
class PdfTextTest {
    @Test fun pageTextSearchAndBoundedBookScan()=runBlocking {
        val reader=PdfText(ApplicationProvider.getApplicationContext<Context>())
        val file=File("src/androidTest/assets/rotations.pdf")
        for(i in 0..3) {
            val text=reader.read(file,i).pageText
            assertTrue(text,text.contains("Mojing"))
            assertTrue(text,text.contains("${i+1} / 4"))
        }
        val found=reader.read(file,0," mOjInG  2 ")
        assertEquals(1,found.matches.size)
        assertEquals(1,found.matches.single().page)
        assertTrue(reader.read(file,0,"not-present").matches.isEmpty())
        val book=File("src/androidTest/assets/geometry.pdf")
        val last=reader.read(book,0,"Mojing 1001")
        assertEquals(1000,last.matches.single().page)
        assertFalse(last.truncated)
        val limited=reader.read(book,0,"mojing")
        assertEquals(200,limited.matches.size)
        assertTrue(limited.truncated)
    }
}
