package cn.mojing.ui

import android.graphics.Color as AndroidColor
import androidx.compose.foundation.*
import androidx.compose.foundation.gestures.awaitEachGesture
import androidx.compose.foundation.gestures.awaitFirstDown
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.ui.*
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalConfiguration
import androidx.compose.ui.semantics.*
import androidx.compose.ui.unit.dp
import cn.mojing.data.Palette
import java.io.IOException
import kotlin.math.roundToInt
import kotlinx.coroutines.flow.catch
import kotlinx.coroutines.launch

private val basics=listOf("黑色" to 0x111418,"深灰" to 0x465364,"蓝色" to 0x265cd2,
    "红色" to 0xd2323c,"绿色" to 0x187550,"紫色" to 0x7544ba,"橙色" to 0xe87722,
    "粉色" to 0xdb5992,"黄色" to 0xffdb42,"青色" to 0x129cac,"白色" to 0xffffff,"藏蓝" to 0x213451)
internal val readingColors=listOf("柠檬黄" to 0xffda55,"薄荷绿" to 0x71dca3,
    "天空蓝" to 0x78c3ff,"浅粉色" to 0xff93ad,"浅紫色" to 0xc0a4f5)
private const val OPAQUE=-0x1000000
private fun hex(color:Int)="%06X".format(color and 0xffffff)

internal fun colorName(argb:Int):String {
    val rgb=argb and 0xffffff
    basics.find { it.second==rgb }?.let { return it.first }
    readingColors.find { it.second==rgb }?.let { return it.first }
    val hsv=FloatArray(3)
    AndroidColor.colorToHSV(argb,hsv)
    if(hsv[2]<.1f) return "黑色"
    if(hsv[1]<.08f) return when {
        hsv[2]>.95f -> "白色"
        hsv[2]<.42f -> "深灰"
        else -> "灰色"
    }
    val shade=when {
        hsv[2]<.55f -> "深"
        hsv[1]<.4f -> "浅"
        else -> ""
    }
    return shade+when(hsv[0].toInt()) {
        in 16..41 -> "橙色"
        in 42..74 -> "黄色"
        in 75..159 -> "绿色"
        in 160..199 -> "青色"
        in 200..251 -> "蓝色"
        in 252..309 -> "紫色"
        in 310..343 -> "粉色"
        else -> "红色"
    }
}

@Composable internal fun ColorPicker(label:String,color:Int,alpha:Boolean=false,onColor:(Int)->Unit) {
    var open by rememberSaveable { mutableStateOf(false) }
    TextButton({ open=true }) {
        Box(Modifier.size(24.dp).background(Color(color),CircleShape).border(1.dp,colors.outline,CircleShape))
        Spacer(Modifier.width(8.dp))
        Text(label)
    }
    if(open) ColorDialog(label,color,{open=false},alpha,onColor=onColor)
}

@Composable internal fun ColorSwatch(label:String,color:Int,chosen:Boolean,onClick:()->Unit) {
    Box(Modifier.size(48.dp).clickable(role=Role.Button,onClick=onClick)
        .semantics { contentDescription=label; selected=chosen },contentAlignment=Alignment.Center) {
        if(chosen) Box(Modifier.size(40.dp).border(2.dp,colors.primary,CircleShape))
        Box(Modifier.size(30.dp).background(Color(color),CircleShape).border(1.dp,colors.outline,CircleShape))
    }
}

@Composable private fun CompareColor(label:String,argb:Int,modifier:Modifier) {
    Column(modifier) {
        Text(label,style=MaterialTheme.typography.labelMedium)
        Canvas(Modifier.fillMaxWidth().height(30.dp).border(1.dp,colors.outlineVariant)) {
            val unit=10.dp.toPx()
            drawRect(Color.White)
            for(y in 0..(size.height/unit).toInt()) for(x in 0..(size.width/unit).toInt()) {
                if((x+y)%2==0) drawRect(Color(0xffd0d4dc),Offset(x*unit,y*unit),
                    Size(minOf(unit,size.width-x*unit),minOf(unit,size.height-y*unit)))
            }
            drawRect(Color(argb))
        }
    }
}

/** Consume from down, so a stylus can start directly on the desired shade even in a scrolling dialog. */
@Composable private fun Modifier.pickPoint(change:(Float,Float)->Unit):Modifier {
    val update by rememberUpdatedState(change)
    return pointerInput(Unit) {
        awaitEachGesture {
            val down=awaitFirstDown()
            var event=down
            while(event.pressed) {
                update((event.position.x/size.width.coerceAtLeast(1)).coerceIn(0f,1f),
                    (event.position.y/size.height.coerceAtLeast(1)).coerceIn(0f,1f))
                event.consume()
                event=awaitPointerEvent().changes.firstOrNull { it.id==down.id } ?: break
            }
        }
    }
}

@Composable private fun Shade(h:Float,s:Float,v:Float,select:(Float,Float,Float)->Unit) {
    val pure=Color.hsv(h,1f,1f)
    Canvas(Modifier.fillMaxWidth().height(132.dp).pickPoint { x,y-> select(h,x,1-y) }
        .semantics {
            contentDescription="调节颜色，向右更鲜艳，向上更亮"
            stateDescription="鲜艳度 ${(100*s).roundToInt()}%，亮度 ${(100*v).roundToInt()}%"
            customActions=listOf(
                CustomAccessibilityAction("亮一点") { select(h,s,(v+.1f).coerceAtMost(1f));true },
                CustomAccessibilityAction("暗一点") { select(h,s,(v-.1f).coerceAtLeast(0f));true },
                CustomAccessibilityAction("鲜艳一点") { select(h,(s+.1f).coerceAtMost(1f),v);true },
                CustomAccessibilityAction("浅淡一点") { select(h,(s-.1f).coerceAtLeast(0f),v);true })
        }) {
        drawRect(Brush.horizontalGradient(listOf(Color.White,pure)))
        drawRect(Brush.verticalGradient(listOf(Color.Transparent,Color.Black)))
        val at=Offset(size.width*s,size.height*(1-v))
        drawCircle(Color.Black,7.dp.toPx(),at,style=Stroke(4.dp.toPx()))
        drawCircle(Color.White,7.dp.toPx(),at,style=Stroke(2.dp.toPx()))
    }
    Canvas(Modifier.fillMaxWidth().height(48.dp).pickPoint { x,_-> select(x*360f,s,v) }
        .semantics {
            contentDescription="色相"
            progressBarRangeInfo=ProgressBarRangeInfo(h,0f..360f)
            setProgress { select(it.coerceIn(0f,360f),s,v);true }
        }) {
        val hues=(0..6).map { Color.hsv(it*60f,1f,1f) }
        drawRect(Brush.horizontalGradient(hues),Offset(0f,size.height*.32f),Size(size.width,size.height*.36f))
        val at=Offset(size.width*h/360f,size.height/2)
        drawCircle(Color.Black,12.dp.toPx(),at)
        drawCircle(Color.White,11.dp.toPx(),at)
        drawCircle(pure,8.dp.toPx(),at)
    }
}

@OptIn(ExperimentalLayoutApi::class)
@Composable internal fun ColorDialog(label:String,color:Int,dismiss:()->Unit,alpha:Boolean=false,
    preview:(@Composable (Int)->Unit)?=null,minAlpha:Float=0f,marker:Boolean=false,onColor:(Int)->Unit) {
    val context=LocalContext.current.applicationContext
    val scope=rememberCoroutineScope()
    val palette by remember(context) { Palette.read(context).catch { e->
        if(e !is IOException) throw e
        emit(Palette())
    } }.collectAsState(initial=null)
    var edits by remember { mutableStateOf<Palette?>(null) }
    val saved=edits ?: palette ?: Palette()
    val original=if(alpha) color else color or OPAQUE
    val hsv=remember(original) { FloatArray(3).also { AndroidColor.colorToHSV(original,it) } }
    var hue by rememberSaveable { mutableFloatStateOf(hsv[0]) }
    var saturation by rememberSaveable { mutableFloatStateOf(hsv[1]) }
    var value by rememberSaveable { mutableFloatStateOf(hsv[2]) }
    var opacity by rememberSaveable { mutableFloatStateOf(((original ushr 24)/255f).coerceAtLeast(minAlpha)) }
    var advanced by rememberSaveable { mutableStateOf(false) }
    var input by rememberSaveable { mutableStateOf(hex(original)) }
    var writing by remember { mutableStateOf(false) }
    var failed by remember { mutableStateOf(false) }
    val rgb=AndroidColor.HSVToColor(floatArrayOf(hue,saturation,value))
    val result=(rgb and 0xffffff) or ((opacity*255).roundToInt() shl 24)
    fun pick(argb:Int) {
        val parts=FloatArray(3)
        AndroidColor.colorToHSV(argb,parts)
        if(parts[1]!=0f) hue=parts[0]
        saturation=parts[1];value=parts[2];input=hex(argb)
    }
    fun choose(argb:Int) {
        pick(argb)
        if(alpha) opacity=((argb ushr 24)/255f).coerceAtLeast(minAlpha)
    }
    fun confirm() {
        if(writing) return
        writing=true
        scope.launch {
            try {
                Palette.save(context,result,edits?.favorites)
                onColor(result)
                dismiss()
            } catch(_:IOException) { failed=true;writing=false }
        }
    }
    val cancel={ if(!writing) dismiss() }
    val header:@Composable ()->Unit={
        Row(horizontalArrangement=Arrangement.spacedBy(8.dp)) {
            CompareColor("原色",original,Modifier.weight(1f))
            CompareColor("新颜色",result,Modifier.weight(1f))
        }
        preview?.invoke(result)
    }
    val pin=LocalConfiguration.current.screenHeightDp>=560
    AlertDialog(onDismissRequest=cancel,title={Text(label)},text={
        Column(Modifier.fillMaxWidth()) {
            if(pin) header()
            Column(Modifier.fillMaxWidth().verticalScroll(rememberScrollState())) {
                if(!pin) header()
                if(marker) {
                    Text("阅读常用",style=MaterialTheme.typography.labelLarge)
                    FlowRow {
                        for((title,c) in readingColors) ColorSwatch(title,c or OPAQUE,rgb==(c or OPAQUE)) { pick(c) }
                    }
                }
                FlowRow(Modifier.fillMaxWidth(),maxItemsInEachRow=6,horizontalArrangement=Arrangement.SpaceEvenly) {
                    for((title,c) in basics) ColorSwatch(title,c or OPAQUE,rgb==(c or OPAQUE)) { pick(c) }
                }
                Shade(hue,saturation,value) { h,s,v ->
                    hue=h;saturation=s;value=v
                    input=hex(AndroidColor.HSVToColor(floatArrayOf(h,s,v)))
                }
                if(alpha) {
                    Text("不透明度  ${(opacity*100).roundToInt()}%")
                    Slider(opacity,{opacity=it},valueRange=minAlpha..1f,
                        modifier=Modifier.semantics { contentDescription="不透明度" })
                }
                if(saved.recent.isNotEmpty()) {
                    Text("最近使用",style=MaterialTheme.typography.labelLarge)
                    Row(Modifier.horizontalScroll(rememberScrollState())) {
                        saved.recent.forEachIndexed { i,c-> ColorSwatch("最近颜色 ${i+1}，${colorName(c)}",c,c==result) { choose(c) } }
                    }
                }
                val favorite=if(alpha) result else saved.favorites.firstOrNull { (it or OPAQUE)==result } ?: result
                val index=saved.favorites.indexOf(favorite)
                Row(Modifier.horizontalScroll(rememberScrollState()),verticalAlignment=Alignment.CenterVertically) {
                    TextButton({ edits=saved.toggle(favorite) },enabled=palette!=null) {
                        Mark(Glyph.STAR);Text(if(index<0) "收藏颜色" else "取消收藏")
                    }
                    if(index>=0) {
                        Tool(Glyph.LEFT,"前移颜色",enabled=index>0) { edits=saved.move(favorite,-1) }
                        Tool(Glyph.RIGHT,"后移颜色",enabled=index<saved.favorites.lastIndex) { edits=saved.move(favorite,1) }
                    }
                }
                Row(Modifier.horizontalScroll(rememberScrollState())) {
                    saved.favorites.forEachIndexed { i,c-> ColorSwatch("收藏颜色 ${i+1}，${colorName(c)}",c,c==favorite) { choose(c) } }
                }
                TextButton({ advanced=!advanced;input=hex(rgb) }) { Text(if(advanced) "收起高级选项" else "高级选项") }
                if(advanced) OutlinedTextField(input,{ raw->
                    input=raw.removePrefix("#").filter { it.digitToIntOrNull(16)!=null }.take(6)
                    if(input.length==6) pick(input.toInt(16))
                },label={Text("十六进制颜色")},prefix={Text("#")},singleLine=true,
                    isError=input.length!=6,modifier=Modifier.fillMaxWidth())
                if(failed) Text("未能保存颜色，请检查可用空间并重试。",color=colors.error)
            }
        }
    },confirmButton={TextButton(::confirm,enabled=!writing && (!advanced || input.length==6)) { Text("确定") }},
        dismissButton={TextButton(cancel,enabled=!writing) { Text("取消") }})
}
