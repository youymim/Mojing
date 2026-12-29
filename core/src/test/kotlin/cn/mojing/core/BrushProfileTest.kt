package cn.mojing.core

import org.junit.Assert.*
import org.junit.Test
import java.util.zip.CRC32
import java.nio.ByteBuffer

class BrushProfileTest {
    private val route=List(12) { Dot(it*3.0,0.0,if(it<5) .1f else .95f, 10*it) }
    private val tip=Tip(Pen.FOUNTAIN,-1,4f,dynamic=true,taper=86)

    @Test fun sameSamplesDifferentTools() {
        val ball=tip.copy(pen=Pen.BALL)
        val marker=tip.copy(pen=Pen.MARKER)
        route.indices.forEach { i->
            assertEquals(tip.width,ball.sizeAt(route,i))
            assertEquals(tip.width,marker.sizeAt(route,i))
        }
        assertTrue(tip.sizeAt(route,7)>3*tip.sizeAt(route,3))
        assertTrue(tip.sizeAt(route,0)<tip.sizeAt(route,3))
        assertTrue(tip.sizeAt(route,11)<tip.sizeAt(route,7))
        assertTrue(tip.sizeAt(route,11)<tip.copy(taper=0).sizeAt(route,11))
        val fast=route.mapIndexed { i,p-> p.copy(ms=2*i) }
        assertTrue(tip.sizeAt(fast,7)<tip.sizeAt(route,7))
        assertTrue(tip.sizeAt(route.take(1),0)>0)
    }

    @Test fun versionedInkAndCutContours() {
        for(pen in Pen.entries) for(taper in listOf(null,0,86,100)) {
            val nib=tip.copy(pen=pen,taper=taper)
            val original=Stroke("ink",nib,route)
            val ring=listOf(Dot(0.0,0.0),Dot(3.0,1.0),Dot(6.0,0.0))
            for(s in listOf(original,original.copy(contours=listOf(ring)))) {
                val bytes=InkCodec.encode(s)
                assertEquals(if(taper==null) 3 else 6,bytes[4].toInt())
                assertEquals(s,InkCodec.decode(s.id,bytes))
                val replay=InkCodec.decode(s.id,bytes).tip
                assertEquals(nib.sizeAt(route,4),replay.sizeAt(route,4))
            }
        }
        val invalid=InkCodec.encode(Stroke("ink",tip,route))
        invalid[invalid.size-9]=101
        ByteBuffer.wrap(invalid).putInt(invalid.size-4,CRC32().apply { update(invalid,0,invalid.size-4) }.value.toInt())
        assertThrows(IllegalArgumentException::class.java) { InkCodec.decode("",invalid) }
        val old=tip.copy(pen=Pen.BALL,taper=null)
        assertTrue(old.sizeAt(route,0)<old.sizeAt(route,7))
    }

    @Test fun pencilIsDeterministicAndPressureControlsTone() {
        fun grains(p:Float)=buildList {
            pencilGrains(2,Dot(0.0,0.0,p),Dot(4.0,0.0,p),1.0,1.0) { x,y,r-> add(Triple(x,y,r)) }
        }
        assertEquals(grains(.5f),grains(.5f))
        assertTrue(grains(.9f).sumOf { it.third*it.third }>grains(.1f).sumOf { it.third*it.third }*4)
    }
}
