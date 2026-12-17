package cn.mojing.core

import org.junit.Assert.*
import org.junit.Test
import kotlin.random.Random

class CoreTest {
    private val tip = Tip(Pen.FOUNTAIN,0xff113566.toInt(),1.4f)
    private fun stroke(id: Int, x: Double, y: Double) = Stroke("$id",tip,listOf(Dot(x,y),Dot(x+20,y+30,.4f,26)))
    @Test fun codecRoundTrip() {
        for (p in Pen.entries) {
            val s = stroke(2,1e9,-3.2).copy(tip=tip.copy(pen=p))
            assertEquals(s,InkCodec.decode(s.id,InkCodec.encode(s)))
        }
    }
    @Test fun rejectDamagedData() {
        val bytes = InkCodec.encode(stroke(1,3.0,4.0))
        for (i in bytes.indices) {
            val bad = bytes.clone()
            bad[i] = (bad[i].toInt() xor 1).toByte()
            assertThrows(IllegalArgumentException::class.java) { InkCodec.decode("",bad) }
            assertThrows(IllegalArgumentException::class.java) { InkCodec.decode("",bytes.copyOf(i)) }
        }
    }
    @Test fun anchorAndRotation() {
        val c = Camera(3000,2000,2.3,Pose(298.0,421.0))
        val rand = Random(66)
        repeat(10000) {
            val x = rand.nextFloat()*3000
            val y = rand.nextFloat()*2000
            val before = c.world(x,y)
            c.move(x,y,x+9,y-3,rand.nextDouble(.5,1.8))
            assertEquals(x+9,c.sx(before.x),.001f)
            assertEquals(y-3,c.sy(before.y),.001f)
            val turned = Camera(2000,3000,3.0,c.pose)
            assertEquals(before.x,turned.world(turned.sx(before.x),turned.sy(before.y)).x,.01)
        }
    }
    @Test fun preciseEraser() {
        val s = stroke(1,0.0,0.0)
        assertTrue(s.hit(Dot(0.0,25.0),Dot(25.0,0.0),1.0))
        assertFalse(s.hit(Dot(1.0,20.0),Dot(1.0,25.0),1.0))
        assertTrue(s.hit(Dot(20.0,30.0),Dot(20.0,30.0),.1))
    }
    @Test fun spatial100k() {
        val space = Space()
        val strokes = List(100000) { stroke(it,(it%400-200)*62.0,(it/400-125)*49.0) }
        strokes.forEach(space::add)
        repeat(25) {
            val view = Box(-500.0+it*36,-512.0,1000.0,120.0)
            assertEquals(strokes.filter { it.bounds.touches(view) },space.query(view))
        }
        assertEquals(100000,space.size)
        strokes.forEach { space.remove(it.id) }
        assertEquals(0,space.size)
        val huge = Stroke("long",tip,listOf(Dot(-1e7,-1e7),Dot(1e7,1e7)))
        space.add(huge)
        assertEquals(listOf(huge),space.query(Box(-1.0,-1.0,1.0,1.0)))
    }
}
