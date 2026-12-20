package cn.mojing

import cn.mojing.editor.PdfTiles
import cn.mojing.editor.deferNeighborWork
import cn.mojing.core.*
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

    @Test fun keepPrefetchWhenOnlyOnePageFits() {
        val page=PageSize(540,720)
        val c=Camera(1080,540,.72,page.center)
        assertEquals(true,deferNeighborWork(Reading.RIGHT,c,page))
        assertEquals(false,deferNeighborWork(Reading.DOWN,c,page))
        assertEquals(false,deferNeighborWork(Reading.HORIZONTAL,c,page))
        c.pose=c.pose.copy(zoom=2.0)
        assertEquals(false,deferNeighborWork(Reading.RIGHT,c,page))
        val split=Camera(540,540,.72,page.center)
        assertEquals(false,deferNeighborWork(Reading.RIGHT,split,page))
        val rotated=Camera(540,1080,.75,page.center)
        assertEquals(true,deferNeighborWork(Reading.DOWN,rotated,page))
        assertEquals(false,deferNeighborWork(Reading.VERTICAL,rotated,page))
        assertEquals(false,deferNeighborWork(Reading.DOWN,rotated,PageSize(515,782)))
    }
}
