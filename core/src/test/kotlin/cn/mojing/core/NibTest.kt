package cn.mojing.core

import org.junit.Assert.*
import org.junit.Test

class NibTest {
    private fun line(ms:Int,p:Float)=List(7) { Dot(it*4.0,0.0,p,ms*it) }
    @Test fun curvesAndLift() {
        for(pen in Pen.entries) {
            val tip=Tip(pen,123,4f,dynamic=true)
            val slow=line(32,.8f)
            val body=tip.sizeAt(slow,3)
            assertTrue(tip.sizeAt(line(2,.8f),3)<body)
            assertTrue(tip.sizeAt(line(32,.2f),3)<body)
            assertTrue(tip.sizeAt(slow,0)<body)
            assertTrue(tip.sizeAt(slow,6)<body)
            assertTrue(tip.sizeAt(listOf(slow.first()),0)>0)
            val legacy=tip.copy(dynamic=false)
            assertEquals(legacy.diameter(.8f),legacy.sizeAt(slow,3))
        }
        assertEquals(.6f,Nib.pressure(0f,true,false,null))
        assertEquals(.6f,Nib.pressure(1f,false,false,null))
        assertEquals(.8f,Nib.pressure(0f,true,true,line(2,.8f).last()))
        val a=Dot(0.0,0.0); val b=Dot(5.0,0.0); val c=Dot(5.0,5.0)
        assertTrue(Nib.sample(c,b,a,.8f,false).y>3.9)
        assertEquals(c,Nib.sample(c,b,a,.8f,true))
    }
    @Test fun legacyAndContoursSurviveRoundtripAndLasso() {
        val old=Stroke("old",Tip(Pen.BALL,123,4f),line(4,.8f))
        assertEquals(1,InkCodec.encode(old)[4].toInt())
        val cut=old.copy(id="cut",tip=old.tip.copy(dynamic=true),contours=listOf(
            listOf(Dot(0.0,0.0),Dot(10.0,0.0),Dot(0.0,10.0))))
        val bytes=InkCodec.encode(cut)
        assertEquals(cut,InkCodec.decode("cut",bytes))
        val moved=InkGroup(listOf(cut)).transform(10.0,5.0,1.0,0.0) { "moved" }.strokes.single()
        assertEquals(Dot(10.0,5.0),moved.contours.single().first())
        assertEquals(24,moved.points.last().ms)
        bytes[bytes.size-6]=23
        assertTrue(runCatching { InkCodec.decode("bad",bytes) }.isFailure)
        val s=Space()
        val top=old.copy(id="top")
        val before=Space().apply { add(old);add(top) }
        s.add(old);s.add(top);s.replace("old",cut)
        val regions=mutableListOf<Box>()
        before.changed(s,regions::add)
        assertEquals(listOf(old.bounds,cut.bounds),regions)
        assertEquals(listOf("cut","top"),s.query(cut.bounds).map { it.id })
    }
}
