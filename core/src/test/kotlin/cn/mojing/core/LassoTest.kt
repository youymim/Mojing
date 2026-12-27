package cn.mojing.core

import org.junit.Assert.*
import org.junit.Test

class LassoTest {
    private val tip=Tip(Pen.FOUNTAIN,0x98765432.toInt(),2f)
    private fun line(vararg p:Dot)=Stroke("initial",tip,p.toList())
    @Test fun concaveAndCrossingWithoutInternalSamples() {
        val ring=Lasso(listOf(Dot(0.0,0.0),Dot(10.0,0.0),Dot(10.0,2.0),Dot(3.0,2.0),Dot(3.0,10.0),Dot(0.0,10.0)))
        assertTrue(ring.selects(line(Dot(1.0,1.0))))
        assertTrue(ring.selects(line(Dot(3.0,5.0))))
        assertTrue(ring.selects(line(Dot(-5.0,6.0),Dot(15.0,6.0))))
        assertFalse(ring.selects(line(Dot(8.0,7.0),Dot(5.0,7.0))))
        assertFalse(ring.selects(line(Dot(2.0,10.1))))
    }
    @Test fun rotationPreservesSamplesAndOriginalAtLargeCoordinates() {
        val x=9e9
        val source=InkGroup(listOf(line(Dot(x-7,7.0,.2f,13),Dot(x+7,7.0,.9f,120))))
        val moved=source.transform(5.0,20.0,2.0,90.0) { "new" }.strokes.single()
        assertEquals("new",moved.id)
        assertEquals(source.strokes.single().item.key,moved.item.key)
        assertEquals(tip.copy(width=4f),moved.tip)
        assertEquals(Dot(x+5,13.0,.2f,13),moved.points.first())
        assertEquals(Dot(x+5,41.0,.9f,120),moved.points.last())
        assertEquals(x-7,source.strokes.single().points.first().x,0.0)
        assertTrue(runCatching { source.transform(0.0,0.0,0.0,90.0) { "invalid" } }.isFailure)
    }
}
