package cn.mojing.core

import org.junit.Assert.*
import org.junit.Test

class PagePlanTest {
    @Test fun stableIdsAcrossEdits() {
        val p=PagePlan(3).insert(0,true).insert(3,false).move(4,0)
        assertEquals(listOf(4,0,3,1,2),p.order)
        assertEquals(0,p.byId.getValue(3).source)
        assertEquals(0,p.byId.getValue(3).copiedFrom)
        assertEquals(-1,p.byId.getValue(4).source)
        val hidden=p.change(0) { it.copy(removed=true) }
        assertEquals(-1,hidden.position(0))
        assertEquals(p,hidden.change(0) { it.copy(removed=false) })
        assertThrows(IllegalArgumentException::class.java) { PagePlan(1).change(0) { it.copy(removed=true) } }
        assertThrows(IllegalArgumentException::class.java) { PagePlan(1,listOf(Leaf(0),Leaf(0))) }
    }
    @Test fun oddAndEvenSpreadsPreserveAnchor() {
        for(count in 1..7) for(mode in Reading.entries) for(spread in Spread.entries) {
            val p=PagePlan(count).copy(spread=spread)
            val index=PageIndex("id",count,p)
            for(i in 0 until count) index[i]=if(i%2==0) PageSize(600,800) else PageSize(900,400)
            val groups=p.order.groupBy(p::group).values.toList()
            if(spread==Spread.COVER) assertEquals(listOf(0),groups.first())
            if(spread==Spread.PAIRS && count%2==1) assertEquals(listOf(count-1),groups.last())
            for(i in p.order) {
                val frames=index.layout(i,mode,Box(-8000.0,-8000.0,8000.0,8000.0))
                val current=frames.first()
                assertEquals(i,current.page)
                assertEquals(0.0,current.x,0.0)
                assertEquals(0.0,current.y,0.0)
                val group=groups[p.group(i)]
                val box=index.spread(i).bounds
                assertEquals(group.toSet(),frames.filter { box.contains(it.bounds) }.map { it.page }.toSet())
                for(a in frames) for(b in frames) if(a!=b) assertFalse(a.bounds.touches(b.bounds))
                if(mode.continuous) assertEquals(count,frames.size)
                assertEquals(groups.getOrNull(p.group(i)+1)?.first() ?: -1,p.next(i,1))
            }
        }
    }
    @Test fun rotatedGutterClippingAndWritableMargins() {
        for(turn in 0..3) {
            val paper=Leaf(0,turn=turn,edges=Insets(-35,12,4,-100)).transform(PageSize(600,800))
            val f=Frame(PageId("d",0),paper.size,-200.0,150.0,paper)
            val p=Dot(-22.0,899.0,.45f,55)
            assertTrue(f.contains(f.document(p)))
            assertEquals(p,f.local(f.document(p)))
            assertEquals(p,f.split(listOf(f.document(p))).single().single())
            assertEquals(Box(-35.0,12.0,596.0,900.0),f.local(f.bounds))
            val pose=Pose(77.0,310.0,1.8)
            assertEquals(pose,paper.original(paper.display(pose)))
        }
        assertThrows(IllegalArgumentException::class.java) { Leaf(0,edges=Insets(340,0,280,0)).transform(PageSize(600,800)) }
    }
}
