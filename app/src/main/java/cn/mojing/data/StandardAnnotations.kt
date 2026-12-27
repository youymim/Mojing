package cn.mojing.data

import android.content.Context
import cn.mojing.core.*
import com.tom_roush.pdfbox.cos.*
import com.tom_roush.pdfbox.pdmodel.*
import com.tom_roush.pdfbox.pdmodel.common.PDRectangle
import com.tom_roush.pdfbox.pdmodel.graphics.state.PDExtendedGraphicsState
import com.tom_roush.pdfbox.pdmodel.interactive.annotation.*
import com.tom_roush.pdfbox.util.Matrix

private fun points(values:List<Dot>)=COSArray().apply {
    for(p in values) { add(COSFloat(p.x.toFloat()));add(COSFloat(p.y.toFloat())) }
}

internal fun PDPage.addStandard(context:Context,pdf:PDDocument,s:Stroke,geo:PageGeometry,matrix:Matrix) {
    val card=s.card
    val type=when {
        card?.kind==CardKind.TEXT -> "FreeText"
        card?.kind==CardKind.NOTE -> "Text"
        card?.kind==CardKind.IMAGE -> "Stamp"
        s.tip.mark==MarkStyle.HIGHLIGHT -> "Highlight"
        s.tip.mark==MarkStyle.UNDERLINE -> "Underline"
        s.tip.mark==MarkStyle.STRIKE -> "StrikeOut"
        s.contours.isNotEmpty() || s.figure!=null || card!=null ->
            error("发现切割轮廓、图形或摘录。请改选合并保真副本，保留完整外观。")
        else -> "Ink"
    }
    val box=s.bounds
    val bounds=Box.between(geo.original(Dot(box.l,box.t)),geo.original(Dot(box.r,box.b)))
    var rect=PDRectangle(bounds.l.toFloat(),bounds.t.toFloat(),(bounds.r-bounds.l).toFloat(),(bounds.b-bounds.t).toFloat())
    val argb=s.tip.argb
    val rgb=floatArrayOf(((argb shr 16) and 255)/255f,((argb shr 8) and 255)/255f,(argb and 255)/255f)
    val alpha=if(card==null) (argb ushr 24)/255f else 1f
    val dict=COSDictionary().apply {
        setName(COSName.TYPE,"Annot")
        setName(COSName.SUBTYPE,type)
        setItem(COSName.C,COSArray().apply { setFloatArray(rgb) })
        setFloat(COSName.CA,alpha)
        when(type) {
            "Ink" -> {
                setItem(COSName.getPDFName("InkList"),COSArray().apply {
                    val path=s.points.map(geo::original)
                    add(points(if(path.size==1) path+path else path))
                })
                setItem(COSName.BS,COSDictionary().apply { setFloat(COSName.W,s.tip.width) })
            }
            "FreeText" -> setString(COSName.DA,"/Helv ${requireNotNull(card).font} Tf ${rgb.joinToString(" ")} rg")
            "Text" -> setName(COSName.NAME,"Note")
            "Stamp" -> setName(COSName.NAME,"MojingImage")
            else -> setItem(COSName.getPDFName("QuadPoints"),points(s.points.chunked(4).flatMap {
                listOf(it[0],it[1],it[3],it[2]).map(geo::original)
            }))
        }
    }
    val annotation=PDAnnotation.createAnnotation(dict)
    if(type=="Text") {
        // Sticky notes have a fixed screen-size icon in readers such as Poppler.
        // Anchor the icon by its upper left, keeping it inside the rotated card.
        val x=((bounds.l+bounds.r)*.5).toFloat()
        val y=((bounds.t+bounds.b)*.5).toFloat()
        val k=minOf(18f,rect.width,rect.height)
        val dx=if(rotation==90 || rotation==180) k*.5f else -k*.5f
        val dy=if(rotation==180 || rotation==270) -k*.5f else k*.5f
        rect=PDRectangle(x+dx,y+dy-k,k,k)
        annotation.setNoRotate(true)
        annotation.setNoZoom(true)
    }
    annotation.rectangle=rect
    annotation.annotationName=s.id
    annotation.setPrinted(true)
    annotation.page=this
    if(card!=null) annotation.contents=card.text
    val appearance=PDAppearanceStream(pdf)
    appearance.resources=PDResources()
    appearance.bBox=rect
    PDPageContentStream(pdf,appearance).use { out ->
        if(type=="Text") {
            out.setNonStrokingColor(1f,.89f,.42f)
            out.addRect(rect.lowerLeftX,rect.lowerLeftY,rect.width,rect.height)
            out.fill()
            out.setNonStrokingColor(.41f,.29f,.09f)
            for(i in 1..3) out.addRect(rect.lowerLeftX+.2f*rect.width,rect.lowerLeftY+i*.24f*rect.height,
                rect.width*.6f,rect.height*.07f)
            out.fill()
        } else if(card!=null) {
            out.transform(matrix)
            out.cardPixels(context,pdf,s,s.bounds,true)
        } else {
            out.transform(matrix)
            out.setGraphicsStateParameters(PDExtendedGraphicsState().apply {
                nonStrokingAlphaConstant=alpha
                strokingAlphaConstant=alpha
            })
            out.drawInk(s)
        }
    }
    annotation.appearance=PDAppearanceDictionary().apply { setNormalAppearance(appearance) }
    annotations.add(annotation)
}

/** Freeze inherited boxes and resources before detaching from a possibly nested page tree. */
internal fun PDDocument.arrange(plan:PagePlan):Map<Int,PDPage> {
    val originals=pages.toList()
    for(page in originals) {
        page.resources=page.resources ?: PDResources()
        page.mediaBox=page.mediaBox
        page.cropBox=page.cropBox
        page.rotation=page.rotation
    }
    val output=plan.order.associateWith { id ->
        val leaf=plan.byId.getValue(id)
        when {
            leaf.source<0 -> PDPage(PDRectangle(blankSize.width.toFloat(),blankSize.height.toFloat()))
            leaf.source==id -> originals[id]
            else -> {
                val base=originals[leaf.source]
                val page=PDPage(COSDictionary(base.cosObject))
                page.annotations=base.annotations.map { a ->
                    require(a.subtype!="Widget") { "含交互表单的页无法安全复制，请保留工程" }
                    PDAnnotation.createAnnotation(COSDictionary(a.cosObject)).apply { setPage(page) }
                }
                page
            }
        }
    }
    if(plan.order.size!=originals.size || plan.order.indices.any { plan.order[it]!=it }) {
        for(i in originals.indices.reversed()) removePage(i)
        for(page in output.values) addPage(page)
    }
    return output
}

internal fun PDPage.adjust(leaf:Leaf,geo:PageGeometry) {
    if(leaf.edges!=Insets()) {
        val e=leaf.edges
        val box=Box.between(geo.original(Dot(e.left.toDouble(),e.top.toDouble())),
            geo.original(Dot((geo.size.width-e.right).toDouble(),(geo.size.height-e.bottom).toDouble())))
        val rect=PDRectangle(box.l.toFloat(),box.t.toFloat(),(box.r-box.l).toFloat(),(box.b-box.t).toFloat())
        mediaBox=rect
        cropBox=rect
    }
    rotation=(rotation+leaf.turn*90)%360
}
