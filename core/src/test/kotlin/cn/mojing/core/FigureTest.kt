package cn.mojing.core

import kotlin.math.*
import org.junit.Assert.*
import org.junit.Test

class FigureTest {
    private val tip=Tip(Pen.BALL,0xff224455.toInt(),3f)
    private fun path(vararg xy:Int)=xy.toList().chunked(2).map { Dot(it[0].toDouble(),it[1].toDouble()) }
    private fun sample(kind:ShapeKind)=Figure(kind,Dot(60.0,90.0),72.0,
        when { kind.open->0.0;kind==ShapeKind.CIRCLE->72.0;else->41.0 },.48).stroke("before",tip)
    @Test fun rotatedPositivesAndNearMisses() {
        val rejects=mapOf(
            ShapeKind.LINE to path(0,0,60,10,120,0),
            ShapeKind.CIRCLE to sample(ShapeKind.CIRCLE).points.dropLast(12),
            ShapeKind.ELLIPSE to sample(ShapeKind.ELLIPSE).points.mapIndexed { i,p->if(i in 26..42) p.copy(y=p.y+29) else p },
            ShapeKind.RECT to path(0,0,130,0,95,90,0,90,0,0),
            ShapeKind.ARROW to path(0,0,120,0,98,10,120,0,98,23),
            ShapeKind.TRIANGLE to path(0,0,100,0,50,80,0,25))
        for(kind in ShapeKind.entries) {
            val samples=sample(kind).points.mapIndexed { i,p->p.copy(y=p.y+sin(i*1.2)*1.1) }
            assertEquals(kind.label,kind,ShapeFit.detect(samples,1.0)?.kind)
            assertNull(kind.label,ShapeFit.detect(rejects.getValue(kind),1.0))
            assertNull(ShapeFit.detect(samples,.17))
        }
        assertNull(ShapeFit.detect(path(0,45,22,0,47,63,70,0,110,0),1.0))
        assertNull(ShapeFit.detect(path(0,0,85,0,15,100),1.0))
        assertNull(ShapeFit.detect(path(0,0,90,90,90,0,0,90,0,0),1.0))
    }
    @Test fun codecAndSelectionKeepControls() {
        for(kind in ShapeKind.entries) {
            val stroke=sample(kind)
            val result=InkGroup(listOf(stroke)).transform(123.0,4.0,1.5,33.0) { "after" }.strokes.single()
            assertEquals(stroke.figure!!.id,result.figure!!.id)
            val bytes=InkCodec.encode(result)
            assertEquals(86,bytes.size)
            assertEquals(result,InkCodec.decode(result.id,bytes))
            bytes[22]++
            assertTrue(runCatching { InkCodec.decode("bad",bytes) }.isFailure)
            val p=result.points.first()
            assertTrue(result.hit(p,p,.1))
            assertTrue(Lasso(listOf(p.copy(x=p.x-1),p.copy(x=p.x+1),p.copy(y=p.y+1))).selects(result))
            assertTrue(result.points.all { result.bounds.contains(Box.between(it,it)) })
        }
    }
    @Test fun angleThresholdAndRulerProjection() {
        assertEquals(PI/2,Guides.angle(PI/2-.04),1e-9)
        assertEquals(.11,Guides.angle(.11),1e-9)
        assertEquals(5.0,Guides.project(Dot(1.0,1.0),PI/4,Dot(7.0,3.0)).x,1e-9)
    }
}
