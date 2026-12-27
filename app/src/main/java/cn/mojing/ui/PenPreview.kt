package cn.mojing.ui

import android.graphics.Paint
import androidx.compose.foundation.*
import androidx.compose.foundation.layout.*
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.*
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.nativeCanvas
import androidx.compose.ui.semantics.*
import androidx.compose.ui.unit.dp
import cn.mojing.core.*
import cn.mojing.editor.*
import kotlin.math.*

@Composable internal fun PenPreview(brush:Brush,smooth:Float) {
    Canvas(Modifier.fillMaxWidth().height(76.dp).background(Color(0xfffaf9f5),shape)
        .semantics { contentDescription="笔触预览" }) {
        val tip=brush.tip()
        val points=ArrayList<Dot>()
        for(i in 0..80) {
            val t=i/80.0
            val p=Dot(16+t*208,38+sin(4*PI*t)*13,brush.sense((.1+.88*sin(PI*t)).toFloat()),i*5)
            points.add(Nib.sample(p,points.lastOrNull(),points.getOrNull(i-2),smooth,i==80))
        }
        val k=min(size.width/240.0,size.height/76.0)
        val ribbon=Ribbon(tip,120-size.width/2/k,38-size.height/2/k,k)
        ribbon.load(Stroke("preview",tip,points))
        ribbon.draw(drawContext.canvas.nativeCanvas,Paint(Paint.ANTI_ALIAS_FLAG))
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
                Text("半径  ${tool.radius.roundToInt()} dp")
                Slider(tool.radius,{tool=tool.copy(radius=it)},valueRange=2f..48f)
            } else Text(if(tool.mode==EraseMode.RECT) "拖动对角线，在松手时擦除矩形内的笔迹。"
                else "沿边界圈选，松手时自动闭合并擦除内部笔迹。")
            Row(verticalAlignment=Alignment.CenterVertically) {
                Text("只擦荧光笔",Modifier.weight(1f))
                Switch(tool.markersOnly,{tool=tool.copy(markersOnly=it)})
            }
            Text("只影响当前可编辑图层。文字标记请在批注列表中编辑。",style=MaterialTheme.typography.bodySmall)
        }
    },confirmButton={ TextButton({apply(tool)}) { Text("应用") } },
        dismissButton={ TextButton(dismiss) { Text("取消") } })
}
