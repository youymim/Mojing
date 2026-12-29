package cn.mojing.ui

import android.view.WindowManager
import androidx.activity.compose.BackHandler
import androidx.compose.foundation.*
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.*
import androidx.compose.ui.geometry.*
import androidx.compose.ui.graphics.*
import androidx.compose.ui.graphics.drawscope.*
import androidx.compose.ui.platform.LocalView
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.semantics.*
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.*
import androidx.compose.ui.window.Dialog
import androidx.core.view.WindowCompat
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import cn.mojing.*
import cn.mojing.data.*

val colors:ColorScheme @Composable get()=MaterialTheme.colorScheme
val shape=RoundedCornerShape(9.dp)

@Composable fun Mojing(vm:Workspace) {
    val options by vm.options.collectAsStateWithLifecycle()
    val rescue by vm.rescueMode.collectAsStateWithLifecycle()
    val restoring by vm.restoring.collectAsStateWithLifecycle()
    val editor by vm.session.collectAsStateWithLifecycle()
    val busy by vm.busy.collectAsStateWithLifecycle()
    val transfer by vm.transfer.collectAsStateWithLifecycle()
    val error by vm.message.collectAsStateWithLifecycle()
    val scheme=when(options.theme) {
        Theme.LIGHT -> lightColorScheme(primary=Color(0xff416891),onPrimary=Color.White,
            surfaceContainerHigh=Color(0xfff7f9fd),secondaryContainer=Color(0xffdfeaf7),onSecondaryContainer=Color(0xff274e77),
            primaryContainer=Color(0xffdfeaf7),onPrimaryContainer=Color(0xff274e77),
            background=Color(0xfff6f8fb),surface=Color.White,onSurface=Color(0xff1d2c3e),
            onSurfaceVariant=Color(0xff607084),surfaceVariant=Color(0xffeff3f8),
            outlineVariant=Color(0xffdce3eb))
        Theme.NIGHT -> darkColorScheme(primary=Color(0xffa6c7eb),onPrimary=Color(0xff183452),
            primaryContainer=Color(0xff304a67),onPrimaryContainer=Color(0xffd9eaff),
            surface=Color(0xff202831),background=Color(0xff141a22),surfaceVariant=Color(0xff2a3441),
            onSurface=Color(0xffe6edf5),onSurfaceVariant=Color(0xffafbfce),outlineVariant=Color(0xff3d4a59))
        Theme.WARM -> lightColorScheme(primary=Color(0xff4d6983),surface=Color(0xfffff9e9),
            primaryContainer=Color(0xffe2e9ec),onPrimaryContainer=Color(0xff2e495e),
            background=Color(0xfff4eedf),surfaceVariant=Color(0xfff0eadb),
            outlineVariant=Color(0xffdfd6c4),onSurfaceVariant=Color(0xff6c675b))
    }
    val v=LocalView.current
    SideEffect {
        val window=(v.context as? MainActivity)?.window
        if (window!=null) WindowCompat.getInsetsController(window,v).apply {
            isAppearanceLightStatusBars=options.theme!=Theme.NIGHT
            isAppearanceLightNavigationBars=options.theme!=Theme.NIGHT
        }
    }
    val request by vm.password.collectAsStateWithLifecycle()
    MaterialTheme(colorScheme=scheme) {
        request?.let { prompt ->
            var value by remember(prompt) { mutableStateOf("") }
            val cancel={ prompt.answer.complete(null);Unit }
            AlertDialog(onDismissRequest=cancel,title={Text("本地解锁 PDF")},text={
                Column {
                    Text(if(prompt.retry) "密码不正确，请重试。" else "仅用于本次查看或删除授权，密码不会保存。")
                    OutlinedTextField(value,{value=it},singleLine=true,label={Text("打开密码")},
                        visualTransformation=androidx.compose.ui.text.input.PasswordVisualTransformation(),
                        keyboardOptions=androidx.compose.foundation.text.KeyboardOptions(
                            keyboardType=androidx.compose.ui.text.input.KeyboardType.Password))
                }
            },confirmButton={TextButton({prompt.answer.complete(value);value=""},enabled=value.isNotEmpty()) { Text("验证") }},
                dismissButton={TextButton(cancel) { Text("取消") }})
        }
        Surface(Modifier.fillMaxSize(),color=colors.background,contentColor=colors.onSurface) {
            Box(Modifier.fillMaxSize().safeDrawingPadding()) {
                // Avoid composing and measuring the library (and animating a
                // spinner over it) only to replace it with a restored editor.
                val s=editor
                when {
                    rescue -> Rescue(vm)
                    restoring -> Text("正在打开资料库…",Modifier.align(Alignment.Center),
                        color=colors.onSurfaceVariant)
                    s==null -> Home(vm,options)
                    else -> key(s) { Editor(vm,s,options) }
                }
                if (busy && !restoring) {
                    Surface(Modifier.fillMaxSize().clickable(enabled=true,onClick={}),
                        color=colors.background.copy(.72f)) {
                        Column(horizontalAlignment=Alignment.CenterHorizontally,verticalArrangement=Arrangement.Center) {
                            CircularProgressIndicator()
                            transfer?.let { Text(it,Modifier.padding(16.dp)) }
                        }
                    }
                }
                error?.let {
                    AlertDialog(onDismissRequest={vm.message.value=null},title={Text("墨境")},
                        text={Text(it)},confirmButton={TextButton({vm.message.value=null}) { Text("知道了") }})
                }
            }
        }
        BackHandler(enabled=busy) {}
    }
}

enum class Glyph {
    SPLIT,SORT,MENU,HOME,STAR,FOLDER,TAG,TRASH,SEARCH,BOARD,NOTE,PDF,MORE,GRID,LIST,PLUS,MINUS,BACK,UNDO,REDO,
    LASSO,ERASER,PEN,HAND,FOCUS,LEFT,RIGHT,SETTINGS,CLOSE,CHECK,PIN,UP,DOWN
}

@Composable fun Mark(g:Glyph,tint:Color=LocalContentColor.current,size:Dp=21.dp) {
    Canvas(Modifier.size(size)) {
        scale(this.size.width/24,Offset.Zero) {
            val stroke=Stroke(1.75f,cap=StrokeCap.Round,join=StrokeJoin.Round)
            fun line(x:Int,y:Int,a:Int,b:Int) = drawLine(tint,Offset(x.toFloat(),y.toFloat()),
                Offset(a.toFloat(),b.toFloat()),1.75f,StrokeCap.Round)
            fun path(vararg v:Int) {
                val p=Path()
                p.moveTo(v[0].toFloat(),v[1].toFloat())
                for(i in 2 until v.size step 2) p.lineTo(v[i].toFloat(),v[i+1].toFloat())
                drawPath(p,tint,style=stroke)
            }
            fun box(x:Int,y:Int,w:Int,h:Int)=drawRoundRect(tint,Offset(x.toFloat(),y.toFloat()),
                Size(w.toFloat(),h.toFloat()),CornerRadius(1.7f),style=stroke)
            when(g) {
                Glyph.SPLIT -> { box(3,4,7,16);box(14,4,7,16) }
                Glyph.SORT -> { line(3,6,21,6); line(3,12,16,12); line(3,18,10,18) }
                Glyph.MENU -> { box(3,4,18,16); line(9,4,9,20) }
                Glyph.HOME -> { drawCircle(tint,9f,Offset(12f,12f),style=stroke); path(12,7,12,12,16,14) }
                Glyph.STAR -> path(12,3,15,9,22,10,17,15,18,21,12,18,6,21,7,15,2,10,9,9,12,3)
                Glyph.FOLDER -> path(2,6,3,5,9,5,11,8,21,8,22,9,22,19,21,20,3,20,2,19,2,6)
                Glyph.TAG -> { path(3,4,12,4,21,13,13,21,3,11,3,4); drawCircle(tint,1.6f,Offset(8f,8f)) }
                Glyph.TRASH -> { path(5,6,7,21,17,21,19,6); line(3,6,21,6); line(10,3,14,3); line(12,10,12,17) }
                Glyph.SEARCH -> { drawCircle(tint,7f,Offset(10f,10f),style=stroke); line(15,15,21,21) }
                Glyph.BOARD -> { box(3,3,18,18); path(6,16,10,11,13,13,18,7) }
                Glyph.NOTE -> { box(4,3,16,18); line(8,3,8,21); line(11,8,16,8) }
                Glyph.PDF -> { path(5,3,14,3,19,8,19,21,5,21,5,3); path(14,3,14,8,19,8); line(9,13,15,13); line(9,17,13,17) }
                Glyph.MORE -> for(x in 5..19 step 7) drawCircle(tint,1.6f,Offset(x.toFloat(),12f))
                Glyph.GRID -> for(x in listOf(3,14)) for(y in listOf(3,14)) box(x,y,7,7)
                Glyph.LIST -> for(y in 5..19 step 7) { line(4,y,5,y); line(9,y,20,y) }
                Glyph.PLUS -> { line(5,12,19,12); line(12,5,12,19) }
                Glyph.MINUS -> line(5,12,19,12)
                Glyph.BACK -> { path(10,5,3,12,10,19); line(3,12,21,12) }
                Glyph.UNDO,Glyph.REDO -> {
                    val p=Path().apply { moveTo(4f,10f); cubicTo(17f,4f,22f,12f,19f,18f) }
                    scale(if (g==Glyph.UNDO) 1f else -1f,1f,Offset(12f,12f)) {
                        drawPath(p,tint,style=stroke)
                        drawPath(Path().apply { moveTo(5f,4f); lineTo(3f,10f); lineTo(9f,13f) },tint,style=stroke)
                    }
                }
                Glyph.LASSO -> {
                    drawOval(tint,Offset(2f,3f),Size(20f,14f),style=Stroke(1.75f,cap=StrokeCap.Round,
                        pathEffect=PathEffect.dashPathEffect(floatArrayOf(3f,3f))))
                    drawPath(Path().apply { moveTo(6f,16f); cubicTo(2f,20f,9f,23f,10f,18f)
                        cubicTo(11f,16f,10f,14f,8f,15f); cubicTo(6f,17f,12f,22f,18f,21f) },tint,style=stroke)
                }
                Glyph.ERASER -> { path(3,14,13,4,21,12,12,21,10,21,3,14); line(8,9,16,17); line(11,21,21,21) }
                Glyph.PEN -> { path(3,21,5,14,16,3,21,8,10,19,3,21); line(13,6,18,11) }
                Glyph.HAND -> path(6,12,6,6,9,6,9,3,12,3,12,5,15,5,15,7,18,7,18,16,15,21,9,21,3,14,3,12,6,14)
                Glyph.FOCUS -> { path(3,9,3,3,9,3); path(15,3,21,3,21,9); path(3,15,3,21,9,21); path(15,21,21,21,21,15) }
                Glyph.LEFT -> path(15,5,8,12,15,19)
                Glyph.RIGHT -> path(9,5,16,12,9,19)
                Glyph.SETTINGS -> { line(3,7,21,7); line(3,17,21,17); box(7,4,3,6); box(15,14,3,6) }
                Glyph.CLOSE -> { line(6,6,18,18); line(18,6,6,18) }
                Glyph.CHECK -> path(4,12,10,18,20,6)
                Glyph.PIN -> { path(8,4,16,4,15,11,19,15,5,15,9,11,8,4); line(12,15,12,21) }
                Glyph.UP -> path(6,15,12,9,18,15)
                Glyph.DOWN -> path(6,9,12,15,18,9)
            }
        }
    }
}
@OptIn(ExperimentalMaterial3Api::class)
@Composable fun Tool(g:Glyph,label:String,selected:Boolean=false,enabled:Boolean=true,click:()->Unit) {
    TooltipBox(positionProvider=TooltipDefaults.rememberPlainTooltipPositionProvider(),
        tooltip={ PlainTooltip { Text(label) } },state=rememberTooltipState()) {
    IconButton(click,Modifier.size(48.dp).semantics { contentDescription=label;this.selected=selected },
        enabled=enabled,colors=IconButtonDefaults.iconButtonColors(
            containerColor=if(selected) colors.primaryContainer else Color.Transparent,
            contentColor=if(selected) colors.onPrimaryContainer else colors.onSurface)) { Mark(g) }
    }
}
@Composable fun Entry(name:String,click:()->Unit) {
    DropdownMenuItem(text={ Text(name) },onClick=click)
}
@Composable fun NameDialog(title:String,initial:String="",dismiss:()->Unit,accept:(String)->Unit) {
    var value by remember { mutableStateOf(initial) }
    AlertDialog(onDismissRequest=dismiss,title={Text(title)},text={
        OutlinedTextField(value,{ value=it.take(120) },singleLine=true,label={Text("名称")},shape=shape)
    },confirmButton={TextButton({accept(value.trim()); dismiss()},enabled=value.isNotBlank()){Text("确定")}},
        dismissButton={TextButton(dismiss){Text("取消")}})
}
