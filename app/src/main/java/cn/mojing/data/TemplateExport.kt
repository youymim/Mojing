package cn.mojing.data

import com.tom_roush.pdfbox.pdmodel.PDPageContentStream

/** Source coordinates after toPdf(). Blend the grid once against opaque paper. */
internal fun PDPageContentStream.templatePaper(paper:Paper,style:BoardStyle,width:Int,height:Int) {
    require(width in 1..4096 && height in 1..4096) { "笔记模板尺寸异常" }
    val base=style.tint.takeUnless { it==0 } ?: if(paper==Paper.CREAM) 0xfff9f2dc.toInt() else 0xfffdfdfc.toInt()
    fun Int.byte(n:Int)=ushr(n) and 255
    setNonStrokingColor(base.byte(16),base.byte(8),base.byte(0))
    addRect(0f,0f,width.toFloat(),height.toFloat())
    fill()
    if(paper==Paper.CREAM || paper==Paper.PLAIN || style.opacity==0) return
    val line=style.gridColor.takeUnless { it==0 } ?: if(paper==Paper.DOTS) 0xffcad3df.toInt() else 0xffdce4ed.toInt()
    fun mix(n:Int)=(line.byte(n)*style.opacity+base.byte(n)*(100-style.opacity)+50)/100
    setNonStrokingColor(mix(16),mix(8),mix(0))
    setStrokingColor(mix(16),mix(8),mix(0))
    setLineWidth(.5f)
    val gap=style.spacing.takeUnless { it==0 } ?: if(paper==Paper.LINES) 32 else 24
    for(y in 0 until height step gap) {
        if(paper==Paper.DOTS) {
            for(x in 0 until width step gap) addRect(x-.8f,y-.8f,1.6f,1.6f)
            fill()
        } else {
            moveTo(0f,y.toFloat())
            lineTo(width.toFloat(),y.toFloat())
            stroke()
        }
    }
    if(paper==Paper.GRID) for(x in 0 until width step gap) {
        moveTo(x.toFloat(),0f)
        lineTo(x.toFloat(),height.toFloat())
        stroke()
    }
}
