package cn.mojing.ui

import android.graphics.Paint
import androidx.compose.foundation.*
import androidx.compose.foundation.layout.*
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.*
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.luminance
import androidx.compose.ui.graphics.drawscope.Stroke as Outline
import androidx.compose.ui.graphics.nativeCanvas
import androidx.compose.ui.semantics.*
import androidx.compose.ui.unit.dp
import cn.mojing.core.*
import cn.mojing.editor.*
import kotlin.math.*

internal val Pen.title get()=when(this) {
    Pen.FOUNTAIN -> "钢笔"
    Pen.BALL -> "圆珠笔"
    Pen.PENCIL -> "铅笔"
    Pen.MARKER -> "荧光笔"
}

internal val Pen.usage get()=when(this) {
    Pen.FOUNTAIN -> "笔锋随轻重变化，适合正式笔记和标题。"
    Pen.BALL -> "粗细均匀，适合快速记录和数学推导。"
    Pen.PENCIL -> "轻写淡，重写深，适合草稿和辅助线。"
    Pen.MARKER -> "半透明宽笔头，适合在原文上突出重点。"
}

@Composable internal fun PenPreview(brush:Brush,smooth:Float,compare:Boolean=false) {
    val sample=remember(brush.pressure,smooth) {
        val points=ArrayList<Dot>(81)
        for(i in 0..80) {
            val t=i/80.0
            val p=Dot(16+t*208,38+sin(4*PI*t)*13,brush.sense((.1+.88*sin(PI*t)).toFloat()),i*5)
            points.add(Nib.sample(p,points.lastOrNull(),points.getOrNull(i-2),smooth,i==80))
        }
        points
    }
    val dark=Color(brush.argb).luminance()>.68f && brush.pen!=Pen.MARKER
    val background=if(dark) Color(0xff303842) else Color(0xfffaf9f5)
    val ink=if(dark) Color.White else Color(0xff394654)
    val comparing=compare && brush.pen in listOf(Pen.FOUNTAIN,Pen.BALL)
    val pens=if(comparing) listOf(Pen.FOUNTAIN,Pen.BALL) else listOf(brush.pen)
    Column(Modifier.fillMaxWidth().background(background,shape).padding(horizontal=10.dp)
        .semantics { contentDescription="笔触预览" }) {
        for(pen in pens) {
            Row(verticalAlignment=Alignment.CenterVertically) {
                if(comparing) Text(pen.title,Modifier.width(54.dp),color=ink,style=MaterialTheme.typography.labelMedium)
                Box(Modifier.weight(1f),contentAlignment=Alignment.Center) {
                    if(pen==Pen.MARKER) Text("在这里标出重点",color=ink,style=MaterialTheme.typography.bodyMedium)
                    val tip=brush.copy(pen=pen).tip()
                    val points=if(pen==Pen.MARKER && brush.straight) listOf(sample.first(),sample.last()) else sample
                    Canvas(Modifier.fillMaxWidth().height(if(comparing) 52.dp else 72.dp)) {
                        if(size.minDimension<=0) return@Canvas
                        val k=if(pen==Pen.MARKER) min(size.width/272.0,size.height/92.0)
                            else min(size.width/240.0,size.height/76.0)
                        val ribbon=Ribbon(tip,120-size.width/2/k,38-size.height/2/k,k)
                        ribbon.load(Stroke("preview",tip,points))
                        ribbon.draw(drawContext.canvas.nativeCanvas,Paint(Paint.ANTI_ALIAS_FLAG))
                    }
                }
            }
        }
    }
}

@Composable internal fun EraserDialog(initial:Eraser,dismiss:()->Unit,apply:(Eraser)->Unit) {
    var tool by remember { mutableStateOf(initial) }
    AlertDialog(onDismissRequest=dismiss,title={ Text("橡皮设置") },text={
        Column(Modifier.verticalScroll(rememberScrollState())) {
            for(pair in EraseMode.entries.chunked(2)) Row(horizontalArrangement=Arrangement.spacedBy(8.dp)) {
                for(mode in pair) FilterChip(tool.mode==mode,{ tool=tool.copy(mode=mode) },
                    { Text(mode.label+"擦除") },Modifier.weight(1f))
            }
            if(tool.mode==EraseMode.WHOLE || tool.mode==EraseMode.LOCAL) {
                val outline=colors.primary
                Canvas(Modifier.fillMaxWidth().height(102.dp).background(colors.surfaceVariant,shape)
                    .semantics { contentDescription="橡皮范围预览" }) {
                    drawCircle(outline.copy(alpha=.10f),tool.radius.dp.toPx())
                    drawCircle(outline,tool.radius.dp.toPx(),style=Outline(1.5.dp.toPx()))
                }
                Text("大小  ${(tool.radius*2).roundToInt()}")
                Slider(tool.radius,{tool=tool.copy(radius=it)},valueRange=2f..48f,
                    modifier=Modifier.semantics { contentDescription="橡皮大小" })
            } else Text(if(tool.mode==EraseMode.RECT) "拖动对角线，在松手时擦除矩形内的笔迹。"
                else "沿边界圈选，松手时自动闭合并擦除内部笔迹。")
            Row(verticalAlignment=Alignment.CenterVertically) {
                Text("只擦荧光笔",Modifier.weight(1f))
                Switch(tool.markersOnly,{tool=tool.copy(markersOnly=it)})
            }
            Text("草稿模式下只擦草稿，退出后可擦当前图层。文字批注请在批注列表中编辑。",style=MaterialTheme.typography.bodySmall)
        }
    },confirmButton={ TextButton({apply(tool)}) { Text("应用") } },
        dismissButton={ TextButton(dismiss) { Text("取消") } })
}
