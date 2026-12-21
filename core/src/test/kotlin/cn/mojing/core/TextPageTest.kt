package cn.mojing.core

import org.junit.Assert.*
import org.junit.Test

class TextPageTest {
    private fun glyph(s:String,x:Double,y:Double)=Glyph(s,
        Quad(Dot(x,y-10),Dot(x+8,y-10),Dot(x+8,y),Dot(x,y)),x,y,8.0,10.0)

    @Test fun shuffledColumnsAndLigature() {
        val page=layoutText(2,listOf(glyph("境",100.0,30.0),glyph("ﬁ",10.0,30.0),
            glyph("墨",100.0,10.0),glyph("of-",10.0,10.0)))
        assertEquals("of-\nfi\n墨\n境",page.text)
        assertEquals(2,page.matches("OFFI").single().first.quads.size)
        assertEquals("墨\n境",page.matches("墨境").single().first.text)
        assertEquals(2,page.nearest(Dot(104.0,7.0)))
        assertNull(page.nearest(Dot(50.0,7.0),5.0))
        assertEquals("fi",page.passage(page.word(1)).text)
    }

    @Test fun allStylesKeepDisjointLinesAndSurviveCodec() {
        val page=layoutText(0,listOf(glyph("墨",10.0,10.0),glyph("境",10.0,30.0)))
        for(style in MarkStyle.entries) {
            val mark=page.passage(0..1).stroke("a",style,0x227744)
            assertEquals(mark,InkCodec.decode("a",InkCodec.encode(mark)))
            assertEquals(2,mark.polygons().size)
            val q=mark.polygons().first()
            assertEquals(when(style) {
                MarkStyle.HIGHLIGHT -> 0.0
                MarkStyle.UNDERLINE -> 8.95
                MarkStyle.STRIKE -> 4.75
            },q.a.y,.001)
        }
    }
}
