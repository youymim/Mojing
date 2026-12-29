package cn.mojing.editor

import android.graphics.Canvas
import cn.mojing.core.Camera
import cn.mojing.core.Frame
import cn.mojing.data.*

/** Override only the generated template, never a captured cover or imported PDF.
 * Work in the visible area so even extreme zoom doesn't allocate a page bitmap. */
internal fun drawTemplatePaper(canvas:Canvas,s:Session,cam:Camera,frames:List<Frame>,paper:Paper,style:BoardStyle?) {
    val template=s.doc.template ?: return
    if(style==null || s.access!=null || style.doc!=s.doc.id) return
    for(f in frames) {
        if(s.plan.byId.getValue(f.page).source!=template) continue
        canvas.save()
        canvas.clipRect(cam.sx(f.x),cam.sy(f.y),cam.sx(f.bounds.r),cam.sy(f.bounds.b))
        val c=f.inkCamera(canvas,cam)
        canvas.clipRect(c.sx(0.0),c.sy(0.0),c.sx(f.paper.raw.width.toDouble()),c.sy(f.paper.raw.height.toDouble()))
        drawPaper(canvas,paper,c.area(),BoardSize(c.w,c.h,c.scale),style)
        canvas.restore()
    }
}
