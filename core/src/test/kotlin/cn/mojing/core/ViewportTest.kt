package cn.mojing.core

import org.junit.Assert.*
import org.junit.Test
import kotlin.math.*

class ViewportTest {
    private val tip=Tip(Pen.FOUNTAIN,0xff223355.toInt(),2f)
    private fun mark(i:Int):Stroke {
        val x=(i%400-200)*39.0
        val y=(i/400-125)*38.0
        return Stroke(i.toString(),tip,List(5) { Dot(x+it*11,y+(i+it*7)%19,.25f+it*.12f) })
    }
    @Test fun boundaryDeduplicationAndReplacementOrder() {
        val space=Space()
        fun line(id:String,x:Double)=Stroke(id,tip,listOf(Dot(-512.0,-256.0),Dot(x,256.0)))
        space.add(line("first",512.0))
        space.add(line("large",600000.0))
        space.replace("first",line("new",256.0))
        for(b in listOf(Box(-256.0,.0,.0,.0),Box(.0,-256.0,256.0,256.0),Box(-1e6,-1e6,1e6,1e6))) {
            assertEquals(listOf("new","large"),space.query(b).map { it.id })
        }
        space.remove("large")
        assertTrue(space.query(Box(1000.0,-1.0,1200.0,1.0)).isEmpty())
    }
    @Test fun sparseAndDenseViews() {
        val items=List(100000,::mark)
        val space=Space()
        for(s in items) space.add(s)
        val camera=Camera(1800,1200,1.0,Pose(.0,.0))
        val boxes=List(180) {
            camera.pose=Pose(-6000.0+it*68,3300.0*sin(it*.05),listOf(1.0,1.5,2.0,3.0)[it%4])
            camera.area()
        }
        for(i in boxes.indices step 23) {
            val area=boxes[i]
            assertEquals(items.filter { it.bounds.touches(area) },space.query(area))
        }
        repeat(2) { boxes.forEach { space.query(it) } }
        var checksum=0L
        val samples=List(720) { i->
            val start=System.nanoTime()
            val result=space.query(boxes[i%boxes.size])
            val elapsed=System.nanoTime()-start
            checksum+=result.size
            elapsed
        }.sorted()
        fun pct(p:Int)=samples[(samples.size*p+99)/100-1]/1000
        println("VIEWPORT strokes=100000 n=720 hits="+checksum+" p50_us="+pct(50)+" p95_us="+pct(95)+" p99_us="+pct(99))
        assertTrue(checksum>0)
    }
}
