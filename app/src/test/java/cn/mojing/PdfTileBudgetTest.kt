package cn.mojing

import cn.mojing.editor.PdfTiles
import org.junit.Assert.assertEquals
import org.junit.Test

class PdfTileBudgetTest {
    private val mib=1024*1024

    @Test fun splitScreenAndRotation() {
        assertEquals(8*mib,PdfTiles.viewportBudget(320,240,48*mib))
        val expected=1080*540*4*4
        assertEquals(expected,PdfTiles.viewportBudget(1080,540,48*mib))
        assertEquals(expected,PdfTiles.viewportBudget(540,1080,48*mib))
    }

    @Test fun heapLimitWinsEvenBelowMinimum() {
        assertEquals(6*mib,PdfTiles.viewportBudget(320,240,6*mib))
        assertEquals(48*mib,PdfTiles.viewportBudget(3200,2136,48*mib))
    }
}
