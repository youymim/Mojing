package cn.mojing.core

import org.junit.Assert.*
import org.junit.Test

class PagesTest {
    @Test fun sparseRandomSeekAndStableIdentity() {
        val index=PageIndex("doc",1001)
        index[1000]=PageSize(612,791)
        val requested=mutableListOf<Int>()
        val frames=index.layout(1000,Reading.DOWN,Box(0.0,0.0,100.0,100.0)) { requested.add(it) }
        assertEquals(listOf(999),requested)
        assertEquals(PageId("doc",1000),frames.single().id)
        assertNotEquals(index.id(2),PageIndex("copy",1001).id(2))
        assertThrows(IllegalArgumentException::class.java) { index.id(-1) }
        assertThrows(IllegalArgumentException::class.java) { PageSize(0,1) }
    }
    @Test fun clipSeamsAndReentries() {
        val index=PageIndex("id",2)
        index[0]=PageSize(600,800)
        index[1]=PageSize(800,600)
        for(mode in listOf(Reading.DOWN,Reading.RIGHT)) {
            val (a,b)=index.layout(0,mode,Box(-100.0,0.0,1500.0,1500.0))
            val end=b.document(Dot(400.0,300.0,.9f,1000))
            val start=Dot(300.0,400.0,.1f,0)
            val stroke=listOf(start,end,start)
            val first=a.split(stroke)
            val second=b.split(stroke)
            assertEquals(2,first.size)
            assertEquals(1,second.size)
            val edge=first[0].last()
            val next=second.single().first()
            assertTrue(edge.pressure<next.pressure && edge.ms<next.ms)
            assertEquals(16.0,if(mode.vertical) next.y+b.y-edge.y else next.x+b.x-edge.x,1e-8)
            val gap=if(mode.vertical) Dot(300.0,808.0) else Dot(608.0,400.0)
            assertTrue(a.split(listOf(gap)).isEmpty() && b.split(listOf(gap)).isEmpty())
        }
    }
    @Test fun originalCoordinatesWithFractionalCrop() {
        for(r in listOf(0,90,180,270)) {
            val geo=PageGeometry(PageSize(412,559),Box(-30.5,4.25,382.25,564.1),r)
            for(p in listOf(Dot(0.0,0.0),Dot(412.0,559.0),Dot(338.8,490.125))) {
                val q=geo.local(geo.original(p))
                assertEquals(p.x,q.x,1e-9)
                assertEquals(p.y,q.y,1e-9)
            }
        }
    }
}
