package cn.mojing.data

import android.Manifest
import android.annotation.SuppressLint
import android.content.Context
import android.content.pm.PackageManager
import android.media.*
import android.os.SystemClock
import cn.mojing.core.Box
import kotlinx.coroutines.*
import kotlinx.coroutines.flow.MutableStateFlow

private const val rate=16000
private const val bytesPerMs=32
internal data class Listening(val track:StudyItem,val writing:Boolean,val ms:Long,val paused:Boolean=false)
internal data class CueTime(val id:String,val time:Long,val elapsed:Long)
internal fun StudyItem.child(type:Int,time:Long,name:String="",position:Long=SystemClock.elapsedRealtime(),
    data:ByteArray=byteArrayOf())=StudyItem(doc=doc,page=page,kind=type,parent=id,at=time,
        area=area,title=name,category=position.toString(),payload=data)

internal class Voice(private val ctx:Context,private val db:Catalog,private val scope:CoroutineScope) {
    val state=MutableStateFlow<Listening?>(null)
    val message=MutableStateFlow("")
    private val manager by lazy { ctx.getSystemService(AudioManager::class.java) }
    private val attributes=AudioAttributes.Builder().setUsage(AudioAttributes.USAGE_MEDIA)
        .setContentType(AudioAttributes.CONTENT_TYPE_SPEECH).build()
    private val focus=AudioFocusRequest.Builder(AudioManager.AUDIOFOCUS_GAIN_TRANSIENT)
        .setAudioAttributes(attributes).setOnAudioFocusChangeListener { if(it<0) interrupt("音频焦点变化，已中断") }.build()
    private var job:Job?=null
    val finishing=MutableStateFlow(false)
    @Volatile private var keep=false
    @Volatile private var mark:CueTime?=null
    fun stamp(doc:String):CueTime? {
        val m=mark ?: return null
        if(state.value?.track?.doc!=doc || !keep) return null
        val now=SystemClock.elapsedRealtime()
        return CueTime(m.id,m.time+(now-m.elapsed).coerceIn(0,250),now)
    }
    private fun interrupt(reason:String) {
        if(job?.isActive==true) { message.value=reason;stop() }
    }
    suspend fun stopAndJoin() {
        stop()
        job?.join()
    }
    fun stop(pause:Boolean=false) {
        if(job?.isActive==true) finishing.value=true
        keep=false
        mark=null
        val old=state.value
        state.value=if(pause && old?.writing==true) old.copy(paused=true) else null
    }
    fun start(doc:String,page:Int,name:String) {
        val track=StudyItem(doc=doc,page=page,kind=TRACK,area=Box(0.0,0.0,0.0,0.0),
            title=name.trim().take(80).ifEmpty { "课堂录音" })
        run(track,true,0,true)
    }
    fun resume(track:StudyItem)=run(track,true,0,false)
    fun play(track:StudyItem,ms:Long)=run(track,false,ms,false)
    private fun run(track:StudyItem,writing:Boolean,at:Long,fresh:Boolean) {
        if(job?.isActive==true) { message.value="正在结束上一段，请稍后再试";return }
        if(runCatching { manager.requestAudioFocus(focus) }.getOrNull()!=AudioManager.AUDIOFOCUS_REQUEST_GRANTED) {
            message.value="无法获取音频焦点";return
        }
        message.value=""
        keep=true
        state.value=Listening(track,writing,at)
        job=scope.launch(Dispatchers.IO) {
            try {
                if(fresh) db.insertStudy(track)
                if(writing) capture(track) else replay(track,at)
            } catch(e:CancellationException) { throw e }
            catch(e:Exception) { message.value=if(e is IllegalArgumentException) e.message.orEmpty() else "音频中断，请检查权限、设备和剩余空间" }
            finally {
                keep=false;mark=null
                runCatching { manager.abandonAudioFocusRequest(focus) }
                if(state.value?.paused!=true) state.value=null
                finishing.value=false
            }
        }
    }
    @SuppressLint("MissingPermission")
    private suspend fun capture(track:StudyItem) {
        val input=AudioRecord(MediaRecorder.AudioSource.MIC,rate,AudioFormat.CHANNEL_IN_MONO,
            AudioFormat.ENCODING_PCM_16BIT,maxOf(rate,AudioRecord.getMinBufferSize(rate,AudioFormat.CHANNEL_IN_MONO,AudioFormat.ENCODING_PCM_16BIT)))
        try {
            var ms=db.duration(track.id)
            // A hard kill may have committed the pen but lost the last PCM buffer.
            // Never let stale pointers jump into a newly appended session.
            db.trimStaleCues(track.id,ms)
            require(ms<86400000) { "已达单条录音时长上限，请新建录音" }
            val buffer=ByteArray(2*rate*2)
            var used=0
            var elapsed=SystemClock.elapsedRealtime()
            suspend fun flush() {
                val count=used/bytesPerMs*bytesPerMs
                if(count>0) {
                    db.insertStudy(track.child(AUDIO,ms,position=elapsed,data=buffer.copyOf(count)))
                    ms+=count/bytesPerMs
                    used=0
                    elapsed=SystemClock.elapsedRealtime()
                }
            }
            require(ctx.filesDir.usableSpace>24L*1024*1024) { "存储空间不足" }
            if(!keep) return
            input.startRecording()
            require(input.recordingState==AudioRecord.RECORDSTATE_RECORDING) { "麦克风不可用" }
            try {
                while(keep && ms<86400000) {
                    currentCoroutineContext().ensureActive()
                    require(ctx.checkSelfPermission(Manifest.permission.RECORD_AUDIO)==PackageManager.PERMISSION_GRANTED &&
                        input.activeRecordingConfiguration?.isClientSilenced!=true) { "麦克风已被占用或禁用" }
                    require(ctx.filesDir.usableSpace>16L*1024*1024) { "空间不足，已停止" }
                    val n=input.read(buffer,used,minOf(3200,buffer.size-used))
                    check(n>0)
                    used+=n
                    if(keep) {
                        val pos=ms+used/bytesPerMs
                        mark=CueTime(track.id,pos,SystemClock.elapsedRealtime())
                        state.value=Listening(track,true,pos)
                    }
                    if(used==buffer.size) flush()
                }
            } finally {
                runCatching { input.stop() }
                withContext(NonCancellable) { flush() }
            }
        } finally { input.release() }
    }
    private suspend fun replay(track:StudyItem,at:Long) {
        val output=AudioTrack.Builder().setAudioAttributes(attributes).setAudioFormat(AudioFormat.Builder()
            .setEncoding(AudioFormat.ENCODING_PCM_16BIT).setChannelMask(AudioFormat.CHANNEL_OUT_MONO)
            .setSampleRate(rate).build()).setBufferSizeInBytes(maxOf(6400,AudioTrack.getMinBufferSize(rate,
                AudioFormat.CHANNEL_OUT_MONO,AudioFormat.ENCODING_PCM_16BIT))).build()
        try {
            var pos=at
            var after=0L
            var frames=0L
            output.play()
            while(keep) {
                val piece=(if(after==0L) db.segment(track.id,pos) else db.nextAudio(track.id,after)) ?: break
                check(piece.at<=pos && pos<piece.at+piece.payload.size/bytesPerMs)
                after=db.studyOrdinal(piece.id)
                val raw=piece.payload
                var offset=((pos-piece.at).coerceAtLeast(0)*bytesPerMs).toInt()
                while(keep && offset<raw.size) {
                    currentCoroutineContext().ensureActive()
                    val written=output.write(raw,offset,minOf(3200,raw.size-offset))
                    check(written>0)
                    offset+=written;frames+=written/2
                    if(keep) state.value=Listening(track,false,at+output.playbackHeadPosition/16)
                }
                pos=piece.at+raw.size/bytesPerMs
            }
            withTimeoutOrNull(1500) {
                while(keep && output.playbackHeadPosition<frames) {
                    state.value=Listening(track,false,at+output.playbackHeadPosition/16)
                    delay(16)
                }
            }
            if(keep) state.value=Listening(track,false,pos)
            output.stop()
        } finally { output.release() }
    }
}
