package cn.mojing.ui

import android.Manifest
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.*
import androidx.compose.foundation.gestures.detectTapGestures
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.*
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Modifier
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.asComposePath
import cn.mojing.editor.Ribbon
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.unit.dp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import cn.mojing.Workspace
import cn.mojing.data.*
import cn.mojing.core.Dot
import cn.mojing.core.Stroke
import cn.mojing.editor.Session
import kotlinx.coroutines.*
import kotlin.math.*

@Composable internal fun AudioPanel(vm:Workspace,s:Session,dismiss:()->Unit) {
    val voice=vm.voice
    val db=vm.studyStore
    val tracks by remember(s) { db.tracks(s.doc.id) }.collectAsStateWithLifecycle(emptyList())
    val live by voice.state.collectAsStateWithLifecycle()
    val finishing by voice.finishing.collectAsStateWithLifecycle()
    val warning by voice.message.collectAsStateWithLifecycle()
    val current=live
    val scope=rememberCoroutineScope()
    var name by remember { mutableStateOf("") }
    var resume by remember { mutableStateOf<StudyItem?>(null) }
    var selected by remember { mutableStateOf<StudyItem?>(null) }
    var remove by remember { mutableStateOf<StudyItem?>(null) }
    val request=rememberLauncherForActivityResult(ActivityResultContracts.RequestPermission()) { ok->
        if(!ok) voice.message.value="未允许麦克风，仍可继续记笔记"
        else resume?.let { voice.resume(it) } ?: voice.start(s.doc.id,s.page,name)
    }
    remove?.let { item->
        AlertDialog(onDismissRequest={remove=null},title={Text("永久删除录音和时间标记？")},
            text={Text("文档中的笔迹将保留。")},confirmButton={TextButton({
                scope.launch { db.deleteTrack(item.id);remove=null;selected=null }
            }) {Text("删除")}},dismissButton={TextButton({remove=null}) {Text("取消")}})
        return
    }
    AlertDialog(onDismissRequest=dismiss,title={Text("录音与笔迹")},text={
        LazyColumn(Modifier.heightIn(max=490.dp)) {
            item {
                if(warning.isNotBlank()) Text(warning,color=colors.error)
                if(finishing) Text("正在保存最后一段…")
                else if(current==null) {
                    OutlinedTextField(name,{name=it.take(80)},label={Text("录音名称")})
                    Text("仅在前台录音。离开应用或失去音频焦点时停止。录音随普通工程备份。")
                    Button({resume=null;request.launch(Manifest.permission.RECORD_AUDIO)}) {Text("开始录音")}
                } else {
                    Text(current.track.title+" · "+current.ms/1000+" 秒")
                    Row {
                        if(current.writing) TextButton({
                            if(current.paused) {resume=current.track;request.launch(Manifest.permission.RECORD_AUDIO)}
                            else voice.stop(true)
                        }) {Text(if(current.paused) "继续" else "暂停")}
                        TextButton({voice.stop()}) {Text("停止")}
                    }
                }
                selected?.takeIf { current?.writing!=true }?.let { track->
                    Timeline(vm,track,current,dismiss)
                }
            }
            items(tracks,key={it.id}) { item->
                HorizontalDivider()
                Text(item.title)
                Row(Modifier.horizontalScroll(rememberScrollState())) {
                    TextButton({selected=item},enabled=current==null && !finishing) {Text("回放")}
                    TextButton({resume=item;request.launch(Manifest.permission.RECORD_AUDIO)},enabled=current==null && !finishing) {Text("续录")}
                    TextButton({scope.launch {db.updateStudy(item.copy(title=name.trim()))}},enabled=current==null && !finishing && name.isNotBlank()) {Text("用上方名称改名")}
                    TextButton({remove=item},enabled=current==null && !finishing) {Text("删除")}
                }
            }
        }
    },confirmButton={TextButton(dismiss) {Text(if(current?.writing==true) "返回书写" else "关闭")}})
}

private data class Timed(val cue:StudyItem,val stroke:Stroke,val page:Int)
@Composable private fun Timeline(vm:Workspace,track:StudyItem,current:Listening?,dismiss:()->Unit) {
    var position by remember(track.id) { mutableLongStateOf(0L) }
    var total by remember(track.id) { mutableLongStateOf(0L) }
    var frames by remember(track.id) { mutableStateOf(emptyList<Timed>()) }
    var silent by remember(track.id) { mutableStateOf(false) }
    var batch by remember(track.id) { mutableIntStateOf(0) }
    val times by produceState(emptyList<Long>(),track.id) {value=vm.studyStore.cueTimes(track.id)}
    LaunchedEffect(position,times) {
        if(times.isNotEmpty()) {
            val result=times.binarySearch(position)
            batch=(if(result>=0) result else (-result-2).coerceAtLeast(0))/300
        }
    }
    var more by remember(track.id) { mutableStateOf(false) }
    val db=vm.studyStore
    LaunchedEffect(track.id,batch,current?.writing) {
        withContext(Dispatchers.IO) {
            val end=db.duration(track.id)
            val cues=db.cues(track.id,batch*300)
            val rows=db.timedRows(track.doc,cues.map { it.title }).associateBy { it.objectKey }
            val points=cues.take(300).filter { it.at<end }.mapNotNull { cue->rows[cue.title]?.let { Timed(cue,it.stroke(),it.page) } }
            withContext(Dispatchers.Main) { total=end;frames=points;more=cues.size>300 }
        }
    }
    LaunchedEffect(current) {
        if(current?.track?.id==track.id) position=current.ms
        if(current!=null) silent=false
    }
    LaunchedEffect(silent) {
        if(silent) {
            val origin=android.os.SystemClock.elapsedRealtime()-position
            while(position<total) { delay(32);position=minOf(total,android.os.SystemClock.elapsedRealtime()-origin) }
            silent=false
        }
    }
    fun seek(ms:Long) { silent=false;vm.voice.stop();position=ms.coerceIn(0,total) }
    Text(track.title+" · "+position/1000+" / "+total/1000+" 秒")
    if(frames.isEmpty()) Text("本段无可见时间标记，旧笔迹没有录音时间。")
    else {
        val page=frames.lastOrNull { it.cue.at<=position }?.page ?: frames.first().page
        val visible=remember(frames,page) {frames.filter { it.page==page }}
        val box=remember(visible) { visible.map { it.stroke.bounds }.reduce { a,b->a.union(b) }.expand(5.0) }
        val traces=remember(visible,box) {
            visible.map { line->
                val stroke=line.stroke
                Ribbon(stroke.tip,box.l,box.t,1.0).load(stroke).path.asComposePath()
            }
        }
        fun xy(p:Dot,w:Float,h:Float):Offset {
            val f=min(w/(box.r-box.l),h/(box.b-box.t))
            return Offset(((p.x-box.l)*f).toFloat(),((p.y-box.t)*f).toFloat())
        }
        Text("点按笔迹定位，灰色表示尚未写到")
        Canvas(Modifier.fillMaxWidth().height(165.dp).background(Color.White).pointerInput(visible) {
            detectTapGestures { p->
                fun distance(line:Timed):Float {
                    val stroke=line.stroke
                    val rings=stroke.contours.ifEmpty { listOf(stroke.points) }
                    return rings.minOf { points->
                        var best=Float.MAX_VALUE
                        var a=xy(points.first(),size.width.toFloat(),size.height.toFloat())
                        for(dot in points) {
                            val b=xy(dot,size.width.toFloat(),size.height.toFloat())
                            val d=b-a
                            val u=p-a
                            val t=((u.x*d.x+u.y*d.y)/(d.x*d.x+d.y*d.y).coerceAtLeast(.001f)).coerceIn(0f,1f)
                            best=min(best,(u-d*t).getDistance())
                            a=b
                        }
                        best
                    }
                }
                visible.minByOrNull(::distance)?.takeIf { distance(it)<22.dp.toPx() }?.let { seek(it.cue.at) }
            }
        }) {
            val factor=min(size.width/(box.r-box.l),size.height/(box.b-box.t)).toFloat()
            drawContext.canvas.save()
            drawContext.canvas.scale(factor,factor)
            for((i,line) in visible.withIndex()) {
                val color=if(line.cue.at<=position) Color(0xff173f69) else Color.LightGray
                drawPath(traces[i],color)
            }
            drawContext.canvas.restore()
        }
        Row {

            TextButton({
                val t=visible.lastOrNull {it.cue.at<=position} ?: visible.first()
                vm.voice.stop();dismiss();vm.showSource(track.copy(page=page,area=t.stroke.bounds))
            }) {Text("定位原页")}
        }
    }
    if(more || batch>0) Row {
        TextButton({seek(times[(batch-1)*300])},enabled=batch>0 && times.isNotEmpty()) {Text("前段")}
        TextButton({seek(times[(batch+1)*300])},enabled=more && times.size>(batch+1)*300) {Text("后段")}
    }
    Slider(position.toFloat().coerceIn(0f,maxOf(1f,total.toFloat())),{seek(it.toLong())},valueRange=0f..maxOf(1f,total.toFloat()))
    Row {
        TextButton({silent=false;vm.voice.play(track,if(position>=total) 0 else position)},enabled=current==null && total>0) {Text("从此播放")}
        TextButton({if(position>=total) position=0;silent=!silent},enabled=current==null && total>0) {Text(if(silent) "暂停回放" else "仅笔迹")}
    }
}
