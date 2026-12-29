package cn.mojing

import android.app.Application
import android.net.Uri
import androidx.room.withTransaction
import cn.mojing.core.*
import cn.mojing.core.Reading
import androidx.lifecycle.AndroidViewModel
import androidx.lifecycle.viewModelScope
import cn.mojing.data.*
import cn.mojing.editor.*
import kotlinx.coroutines.*
import kotlinx.coroutines.flow.*

class Workspace(app:Application):AndroidViewModel(app) {
    private val database=Library.open(app)
    private val journal=StrokeJournal(app)
    val rescueMode=MutableStateFlow(false)
    fun rescueTo(uri:Uri)=transition {
        withContext(Dispatchers.IO) {
            require(uri.scheme=="content")
            val app=getApplication<Application>()
            val output=requireNotNull(app.contentResolver.openOutputStream(uri,"wt"))
            output.use { rescue(app,it) }
        }
        message.value="已导出救援 ZIP，包含普通库原始文件。仅供离线修复，请妥善保管。"
    }
    private val uiLifetime=viewModelScope.coroutineContext.job
    // The final Activity may go away before Room has finished a stroke. Complete queued
    // edits on an independent scope and close Room only after all observers have stopped.
    private val edits=SupervisorJob()
    private val editingScope=CoroutineScope(edits+Dispatchers.Main.immediate)
    internal val released=CompletableDeferred<Unit>()
    override fun onCleared() {
        listOfNotNull(session.value,secondary.value).forEach { it.flush(); it.close() }
        voice.stop()
        edits.complete()
        CoroutineScope(Dispatchers.IO).launch {
            try {
                joinAll(uiLifetime,edits)
                database.close()
                released.complete(Unit)
            } catch(e:Exception) {
                released.completeExceptionally(e)
                android.util.Log.e("Mojing","关闭资料库失败",e)
            }
        }
        super.onCleared()
    }
    private val catalog=database.catalog()
    internal val voice=Voice(app,catalog,editingScope)
    private val preferences=PreferencesStore(app)
    private val files=Originals(app,catalog)
    internal val archive=Archive(app,database)
    internal val privateFolder=PrivateFolder(app)
    internal suspend fun exportPrivate(key:javax.crypto.SecretKey,entry:PrivateEntry,uri:Uri,chars:CharArray)=withContext(Dispatchers.IO) {
        val ctx=getApplication<Application>()
        try {
            privateFolder.open(key,entry) { input->
                require(uri.scheme=="content")
                requireNotNull(ctx.contentResolver.openOutputStream(uri,"wt")).use { raw->
                    SealedFiles.write(raw,{SealedFiles.password(chars,it)}) { output->
                        if(!entry.note) SealedFiles.transfer(input,output) else {
                            val text=java.io.DataInputStream(input).readUTF()
                            val db=androidx.room.Room.inMemoryDatabaseBuilder(ctx,Library::class.java).build()
                            try {
                                val d=Document(name=entry.label,kind=Kind.NOTE)
                                db.catalog().create(d)
                                val s=textCard(CardKind.TEXT,text,20,Dot(0.0,0.0),420.0).stroke(uid(),0xff213451.toInt())
                                db.catalog().record(Edit(token=uid(),doc=d.id,page=0,draw=true,ids=s.id),s.row(d.id,0))
                                Archive(ctx,db).save(output)
                            } finally { db.close() }
                        }
                    }
                }
            }
        } finally { chars.fill('\u0000') }
    }
    fun portable(uri:Uri,chars:CharArray,restore:Boolean)=transition {
        val context=getApplication<Application>()
        try {
            require(uri.scheme=="content")
            val n=withContext(Dispatchers.IO) {
                if(restore) {
                    requireNotNull(context.contentResolver.openInputStream(uri)).use { raw->
                        SealedFiles.read(raw) { SealedFiles.password(chars,it) }.use { archive.restore(it) }
                    }
                } else {
                    var total=0
                    requireNotNull(context.contentResolver.openOutputStream(uri,"wt")).use { raw->
                        SealedFiles.write(raw,{SealedFiles.password(chars,it)}) { total=archive.save(it) }
                    }
                    total
                }
            }
            message.value=if(restore) "已恢复到普通库，共 "+n+" 份文档。" else "已加密导出普通库 "+n+" 份文档。请在其他设备试恢复并另行保管口令。"
        } catch(e:CancellationException) { throw e }
        catch(_:Exception) { message.value="操作失败。请检查口令、文件完整性与可用空间，勿使用不完整的输出。" }
        finally { chars.fill('\u0000') }
    }
    val covers=Covers(app,database)
    internal val versions=Versions(app,database,covers)
    fun snapshot(d:Document,label:String)=transition {
        versions.capture(d,label)
        message.value="已保存历史版本。"
    }
    fun restoreVersion(d:Document,id:String,rollback:Boolean)=transition {
        val total=versions.restore(d,id,rollback)
        message.value=if(rollback) "回滚前已保存保护快照，旧文档保留在回收站，关联资料随版本恢复为副本。"
            else "已从历史版本恢复 "+total+" 份文档，原件保留。"
    }
    suspend fun order(d:Document)=withContext(Dispatchers.IO) { catalog.plan(d).order }
    fun cover(d:Document,page:Int?)=perform {
        val order=order(d)
        require(page==null || page in order) { "所选页面已移除" }
        catalog.cover(d.id,page)
    }
    fun notebook(name:String,parent:String?,size:SheetSize,landscape:Boolean,paper:Paper,count:Int,source:Document?)=transition {
        load(Notebooks(getApplication(),database).create(name,parent,size,landscape,paper,count,source))
    }
    val transfer=MutableStateFlow<String?>(null)
    class PasswordRequest(val retry:Boolean,val answer:CompletableDeferred<String?> = CompletableDeferred())
    val password=MutableStateFlow<PasswordRequest?>(null)
    private suspend fun askPassword(retry:Boolean):String {
        val prompt=PasswordRequest(retry)
        password.value=prompt
        return try { prompt.answer.await() ?: throw CancellationException("已取消打开") }
        finally { password.value=null }
    }
    data class Selection(val board:String,val area:Box?=null,val region:NamedArea?=null)
    val selection=MutableStateFlow<Selection?>(null)
    fun exportBoard(uri:Uri?,format:BoardFormat)=transition {
        val selected=selection.value ?: return@transition
        val area=selected.area ?: return@transition
        if(uri==null) {
            message.value="已取消另存，选区已保留。"
            return@transition
        }
        val board=secondary.value ?: session.value ?: return@transition
        if(board.doc.id!=selected.board || board.pdf!=null || !ready()) return@transition
        try {
            transfer.value="正在生成选区副本"
            BoardExport(getApplication(),database).export(selected.board,area,format,uri) { transfer.value=it }
            selection.value=null
            message.value="已另存为 ${format.name}，原笔记和编辑历史已保留。"
        } catch(e:Exception) {
            if(e is CancellationException) throw e
            message.value="导出失败，请勿使用本次生成的文件。"+e.shortReason()
        } catch(e:OutOfMemoryError) {
            message.value="可用内存不足，请缩小选区后重试。"
        } finally { transfer.value=null }
    }
    fun annotatedPdf(uri:Uri,id:String,editable:Boolean=false)=transition {
        if (session.value!=null && (session.value?.doc?.id!=id || !ready())) return@transition
        try {
            val pages=PdfExport(getApplication(),catalog,editable).export(id,uri) { transfer.value=it }
            message.value="已另存 $pages 页 PDF，原件和可编辑笔迹保留在墨境中。"
        } catch(e:Exception) {
            if(e is CancellationException) throw e
            message.value="导出失败，原件仍保留。请勿使用本次生成的文件。"+e.shortReason()
        } catch(e:LinkageError) {
            message.value="此文档使用了不支持的 PDF 特性，原件仍保留。请改用导出工程。"
        } finally { transfer.value=null }
    }
    fun backup(uri:Uri,root:String?)=transition {
        transfer.value="正在导出，请保持应用打开"
        try {
            val n=archive.export(uri,root)
            message.value="已导出 $n 份文档，包含笔迹和编辑历史。"
        } catch(e:Exception) {
            if (e is CancellationException) throw e
            message.value="导出未完成，请勿使用本次生成的文件。"+e.shortReason()
        } finally { transfer.value=null }
    }
    fun setBackupFolder(uri:Uri?)=transition {
        val old=preferences.options.first().backup
        val next=uri?.toString().orEmpty()
        withContext(Dispatchers.IO) {
            val folder=uri?.let { LocalTree(getApplication(),it) }
            folder?.grant()
            try {
                preferences.backup(if(next==old.tree) old else old.copy(tree=next,verifiedAt=0,owner=""))
            } catch(e:Exception) {
                if(old.tree!=next && e !is CancellationException) folder?.release()
                throw e
            }
            if(old.tree.isNotEmpty() && old.tree!=next) LocalTree(getApplication(),Uri.parse(old.tree)).release()
        }
        message.value=if(uri==null) "已关闭自动备份，原有备份文件保留。"
            else "已设置备份目录。从编辑器返回资料库时按频率自动备份，也可在设置中立即备份。"
    }
    fun retention(hours:Int,keep:Int,incremental:Boolean)=perform {
        val old=preferences.options.first().backup
        preferences.backup(old.copy(hours=hours,keep=keep,incremental=incremental))
    }
    private fun rolling(settings:BackupLocation):RollingBackup {
        val app=getApplication<Application>()
        return RollingBackup(app.cacheDir,archive,LocalTree(app,Uri.parse(settings.tree)))
    }
    suspend fun recoveryPoints()=rolling(preferences.options.first().backup).points()
    fun restorePoint(name:String)=transition {
        val n=rolling(preferences.options.first().backup).restore(name)
        message.value="恢复链已校验，已恢复 "+n+" 份文档副本。"
    }
    fun backupNow()=transition { dailyBackup(true) }
    private suspend fun dailyBackup(force:Boolean) {
        val target=preferences.options.first().backup
        if(target.tree.isEmpty() || (!force && !target.due())) return
        transfer.value="正在自动备份资料库，请保持应用打开"
        try {
            val active=if(target.owner.isEmpty()) target.copy(owner=uid().replace("-","")) else target
            if(active!=target) preferences.backup(active)
            val n=rolling(active).save(active) { transfer.value="正在回读并校验备份链" }
            preferences.backup(active.copy(verifiedAt=System.currentTimeMillis()))
            if(force) message.value="已备份并校验 $n 份文档。"
        } catch(e:Exception) {
            if(e is CancellationException) throw e
            message.value="自动备份未完成，本地资料库保留。请检查可用空间或重选目录后重试。"+e.shortReason()
        } finally { transfer.value=null }
    }
    fun restore(uri:Uri)=transition {
        transfer.value="正在校验并恢复，请保持应用打开"
        try {
            val n=archive.import(uri)
            message.value="已恢复 $n 份文档。可在「恢复」文件夹中查看，原笔记保留。"
        } catch(e:Exception) {
            if (e is CancellationException) throw e
            message.value="恢复失败，原资料库已保留。请检查文件完整性和可用空间。"
        } finally { transfer.value=null }
    }
    private val relations=database.relations()
    val secondary=MutableStateFlow<Session?>(null)
    val activeId=MutableStateFlow("")
    data class Locate(val id:String,val area:Box,val nonce:String=uid(),val text:cn.mojing.core.Passage?=null)
    val locate=MutableStateFlow<Locate?>(null)
    val session=MutableStateFlow<Session?>(null)
    // Separate initial restore from later operations. Replacing Home while a
    // picker or an export is running would discard its activity result handler.
    private val initialRestore=MutableStateFlow(true)
    val restoring=initialRestore.asStateFlow()
    val busy=MutableStateFlow(true)
    val message=MutableStateFlow<String?>(null)
    val brush=MutableStateFlow(Brush())
    val inkClipboard=MutableStateFlow<cn.mojing.core.InkGroup?>(null)
    private var copiedFrom:String?=null
    internal fun copyInk(doc:String?,ink:cn.mojing.core.InkGroup?) {
        copiedFrom=doc
        inkClipboard.value=ink
    }
    private fun forgetRemoved(ids:Set<String>) {
        graphHistory.forget(ids)
        if(copiedFrom in ids || inkClipboard.value?.strokes?.any { it.card?.source?.pdf in ids }==true)
            copyInk(null,null)
        route.value=route.value.filterNot { it.doc in ids }
        if(selection.value?.board in ids) selection.value=null
    }
    val hiddenPdf=MutableStateFlow<String?>(null)
    val options=preferences.options.catch { alert(it); emit(Options()) }
        .stateIn(viewModelScope,SharingStarted.Eagerly,Options())
    private fun <T> Flow<List<T>>.observe()=catch { alert(it) }
        .stateIn(viewModelScope,SharingStarted.Eagerly,emptyList())
    val documents=catalog.documents().observe()
    val pageTotals=catalog.pageTotals().catch { alert(it) }.map { list -> list.associate { it.doc to it.total } }.stateIn(viewModelScope,SharingStarted.Eagerly,emptyMap())
    val folders=catalog.folders().observe()
    val tags=catalog.tags().observe()
    val links=catalog.memberships().observe()
    val pairs=relations.pairs().observe()
    val excerpts=relations.excerpts().flowOn(Dispatchers.Default).observe()
    private fun alert(e:Throwable) {
        if(generateSequence<Throwable>(e) { it.cause }.take(8).any {
            it is android.database.sqlite.SQLiteDatabaseCorruptException ||
                it.message?.contains("not a database",ignoreCase=true)==true
        }) {
            rescueMode.value=true
            return
        }
        if (e is CancellationException) throw e
        message.value="操作失败。"+e.shortReason()
    }
    private fun perform(action:suspend ()->Unit) {
        viewModelScope.launch { try { action() } catch(e:Exception) { alert(e) } }
    }
    private fun transition(action:suspend ()->Unit) {
        if (busy.value) return
        busy.value=true
        perform { try { action() } finally { busy.value=false } }
    }
    internal val trashBin=TrashBin(app,database)
    internal fun recycleFolder(folder:Folder)=transition {
        check(session.value==null && batchJob?.isActive!=true) { "请等待当前操作完成" }
        trashBin.recycle(folder)
        message.value=if(folder.trash) "已恢复文件夹及其中的文件。" else "文件夹及内容已移入回收站。"
    }
    internal fun purge(plan:TrashPlan?)=transition {
        check(session.value==null && secondary.value==null && batchJob?.isActive!=true) { "请先退出编辑器并等待批量处理结束" }
        try {
            transfer.value="正在检查文件引用"
            indexJob?.cancelAndJoin()
            voice.stopAndJoin()
            graphHistory.busy.first { !it }
            edits.children.toList().joinAll()
            covers.trim()
            if(plan==null) trashBin.resume()
            else trashBin.purge(plan,::askPassword,committed={
                val deleted=plan.documents.mapTo(hashSetOf()) { it.id }
                withContext(Dispatchers.Main.immediate) { forgetRemoved(deleted) }
            }) { transfer.value=it }
            message.value=if(plan==null) "已完成待处理的文件清理。" else "已彻底删除 "+plan.documents.size+" 份文件和 "+plan.folders.size+" 个文件夹。"
        } finally {
            covers.trim()
            transfer.value=null
        }
    }
    internal fun clearBackupPoint(name:String,expected:BackupLocation)=transition {
        check(preferences.options.first().backup==expected) { "备份目录已变更，请重新选择" }
        rolling(expected).removePoint(name,expected.owner)
        message.value="已单独删除所选自动备份。"
    }

    init {
        perform {
            try {
                withContext(Dispatchers.IO) { catalog.find("") }
                try { trashBin.resume() }
                catch(e:CancellationException) { throw e }
                catch(_:Exception) { message.value="部分文件清理未完成，请在回收站重试。" }
                viewModelScope.launch { try { covers.observe() } catch(e:Exception) { alert(e) } }
                var rejected=0
                val pending=journal.replay(catalog) { rejected++ }
                val warnings=mutableListOf<String>()
                if(pending>0) warnings.add("已检查并重放 "+pending+" 份未清理的笔迹记录。")
                if(rejected>0) warnings.add("有 "+rejected+" 份待保存笔迹无法恢复，已保留原文件。请另存救援 ZIP。")
                if(withContext(Dispatchers.IO) { lowStorage(app.filesDir.usableSpace) })
                    warnings.add("本机剩余空间不足 64 MiB，请释放空间或将资料另存至其他设备。")
                if(warnings.isNotEmpty()) message.value=warnings.joinToString(" ")
                val prefs=preferences.options.first()
                brush.value=prefs.tools.restore(brush.value)
                if (prefs.last.isNotEmpty()) catalog.find(prefs.last)?.takeUnless { it.trash }?.let { main ->
                    val other=if (prefs.companionId.isBlank()) null
                        else catalog.find(prefs.companionId)?.takeUnless { it.trash || it.kind==Kind.PDF }
                    load(main,if(main.kind==Kind.PDF) other else null)
                }
            } finally {
                initialRestore.value=false
                busy.value=false
            }
        }
    }
    private suspend fun prepare(d:Document,custom:PagePlan?=null,reset:Boolean=false,info:PdfInfo?=null):Session {
        require(d.page in 0 until d.pages)
        val pdf=if(d.kind==Kind.PDF) files.file(d.id) else null
        val plan=custom ?: withContext(Dispatchers.IO) { catalog.plan(d) }
        require(plan.position(d.page)>=0) { "来源页已移除，请从页面管理恢复" }
        val access=if(pdf==null) null else {
            val checked=info ?: inspectPdf(getApplication(),pdf,::askPassword)
            require(checked.count==plan.originals) { "原件页数异常" }
            if(checked.signed) message.value="原件含签名，墨境不验证签名有效性。另存批注副本不保留签名效力。"
            checked.access
        }
        val sizes=withContext(Dispatchers.IO) {
            if(access!=null) access.measure(requireNotNull(pdf),plan.members(plan.group(d.page)))
            else pdf?.openPdf()?.use { reader ->
                require(reader.pageCount==plan.originals) { "原件页数异常" }
                plan.members(plan.group(d.page)).associateWith { reader.measure(plan.byId.getValue(it)) }
            }.orEmpty()
        }
        val size=sizes[d.page]
        val saved=if(reset) null else catalog.camera(d.id,d.page)?.pose
        val pose=if(saved==null || size==null) saved else plan.byId.getValue(d.page).transform(size).display(saved)
        return Session(d,pdf,catalog,editingScope,size?.width ?: 0,size?.height ?: 0,pose,
            catalog.reader(d.id)?.mode ?: Reading.HORIZONTAL,plan,sizes.entries.firstOrNull { it.key!=d.page }?.toPair(),access).also { it.journal=journal;it.voice=voice }
    }
    fun pages(s:Session,plan:PagePlan,focus:Int)=transition {
        if(session.value!==s || s.penDown || !ready()) return@transition
        require(s.access==null || plan.leaves==s.plan.leaves) { "加密文件仅供阅读" }
        val doc=s.doc.copy(page=focus,pages=plan.leaves.size)
        val fresh=prepare(doc,plan,reset=true,info=PdfInfo(plan.originals,s.access,false))
        withContext(Dispatchers.IO) { catalog.applyPlan(s.doc,s.plan,plan,focus) }
        session.value=fresh
        s.close()
    }
    private suspend fun load(d:Document, other:Document?=null, target:Locate?=null,info:PdfInfo?=null) {
        require(!d.trash && other?.trash!=true) { "请先从回收站恢复文档" }
        require(other==null || (d.kind==Kind.PDF && other.kind!=Kind.PDF))
        val old=listOfNotNull(session.value,secondary.value)
        fun reused(doc:Document)=old.find { it.doc.id==doc.id && it.page==doc.page }
        val main=reused(d) ?: prepare(d,info=info)
        val side=other?.let { reused(it) ?: prepare(it) }
        val now=System.currentTimeMillis()
        database.withTransaction {
            if (other!=null) {
                relations.connect(Pairing(d.id,other.id,now))
                catalog.opened(other.id,other.page,now)
            }
            catalog.opened(d.id,d.page,now)
        }
        preferences.last(d.id,other?.id.orEmpty())
        old.filter { it!==main && it!==side }.forEach { it.close() }
        if (main.doc.id!=hiddenPdf.value) hiddenPdf.value=null
        secondary.value=side
        session.value=main
        activeId.value=target?.id ?: d.id
        locate.value=target
    }
    fun flush() {
        session.value?.flush()
        secondary.value?.flush()
    }
    private suspend fun ready():Boolean {
        graphHistory.busy.first { !it }
        return listOfNotNull(session.value,secondary.value).all { safeToLeave(it) }
    }
    fun link(pdf:Document,board:Document)=transition {
        if (ready()) load(pdf,board)
    }
    fun newBoard(pdf:Document,title:String)=transition {
        if (!ready()) return@transition
        val board=Document(name=title,kind=Kind.BOARD,folder=pdf.folder)
        catalog.create(board)
        load(pdf,board)
    }
    fun standalone(doc:Document)=transition { if (ready()) load(doc) }
    fun jumpTo(clip:Excerpt,source:Boolean)=transition {
        if (!ready()) return@transition
        val pdf=checkNotNull(catalog.find(clip.pdf))
        val board=checkNotNull(catalog.find(clip.board))
        val selection=if(source && clip.original!=null) withContext(Dispatchers.Default) {
            cn.mojing.core.Passage(clip.page,clip.original,requireNotNull(clip.coordinates).sourceQuads())
        } else null
        val target=if (source) Locate(pdf.id,clip.crop,text=selection) else Locate(board.id,clip.bounds)
        load(pdf.copy(page=clip.page),board,target)
    }
    fun insert(clip:Excerpt) {
        val board=secondary.value ?: return
        val pdf=session.value ?: return
        if (pdf.access!=null) return
        if (board.doc.id!=clip.board || pdf.doc.id!=clip.pdf || clip.page !in 0 until pdf.doc.pages) return
        if(!board.currentLayer.editable) { message.value="请先切换到可写图层";return }
        board.draw(clip.asStroke(board.currentLayer.id))
        activeId.value=board.doc.id
    }
    private fun changeClip(clip:Excerpt,remove:Boolean=false,text:String?=null)=perform {
        val board=listOfNotNull(session.value,secondary.value).find { it.doc.id==clip.board }
        if(board!=null) check(!board.penDown && !board.state.value.busy) { "请等保存完成" }
        board?.penDown=true
        try {
            withContext(Dispatchers.IO) {
                val s=requireNotNull(catalog.liveObject(clip.board,clip.id)).stroke()
                require(s.item.bundle.isEmpty()) { "请用套索移动整组，或先取消组合" }
                val edited=if(text==null) clip else clip.withText(text)
                val c=requireNotNull(s.card)
                val next=c.copy(center=Dot(edited.x+c.width/2,edited.y+edited.height/2),
                    height=edited.height,text=edited.content.orEmpty())
                catalog.mixed(clip.board,0,listOf(s),if(remove) emptyList() else listOf(next.stroke(uid(),s.tip.argb,s.item)))
            }
        } finally { board?.penDown=false;board?.reloadObjects() }
    }
    fun moveClip(board:Session,clip:Excerpt) { if(clip.board==board.doc.id) changeClip(clip) }
    fun editClip(clip:Excerpt,value:String)=changeClip(clip,text=value)
    fun deleteClip(clip:Excerpt)=changeClip(clip,remove=true)
    fun addCard(target:Session,area:Box,kind:CardKind,value:String="",font:Int=20,color:Int=0xff213451.toInt(),uri:Uri?=null,png:ByteArray?=null)=perform {
        check(target.access==null && target.currentLayer.editable && !target.penDown && !target.state.value.busy) { "请先切换到可写图层并等待保存完成" }
        target.penDown=true
        try {
            val card=withContext(Dispatchers.IO) {
                val center=Dot((area.l+area.r)/2,(area.t+area.b)/2)
                val w=(area.r-area.l)*.62;val h=(area.b-area.t)*.68
                require(w>0 && h>0)
                if(kind==CardKind.IMAGE) {
                    val pictures=Pictures(getApplication())
                    val (key,ratio)=if(png!=null) png.inputStream().use { pictures.store(it) }
                        else pictures.import(requireNotNull(uri))
                    val size=minOf(w,h/ratio,600.0)
                    Card(kind,center,size,size*ratio,image=key)
                } else {
                    val c=textCard(kind,value,font,center,minOf(w,400.0))
                    if(c.height<=h) c else c.copy(width=c.width*h/c.height,height=h)
                }
            }
            target.draw(card.stroke(uid(),color))
        } finally { target.penDown=false }
    }
    private suspend fun safeToLeave(s:Session):Boolean {
        s.awaitSeek()
        if (s.penDown || s.cutting) return false
        s.flush()
        val state=s.state.first { it.pending==0 || it.error!=null }
        if (state.pending!=0) {
            message.value="还有编辑未保存，请先重试保存。"
            return false
        }
        return true
    }
    fun leave()=transition {
        val s=session.value ?: return@transition
        if (!ready()) return@transition
        preferences.last("")
        s.close()
        secondary.value?.close()
        secondary.value=null
        locate.value=null
        route.value=emptyList()
        session.value=null
        hiddenPdf.value=null
        dailyBackup(false)
    }
    fun page(index:Int) {
        if(!busy.value && selection.value==null) session.value?.seek(index)
    }
    internal val graph get()=catalog
    val graphHistory=GraphHistory(catalog,editingScope)
    val route=MutableStateFlow<List<Ref>>(emptyList())
    fun follow(ref:Ref,from:Ref?=null,back:Boolean=false)=transition {
        if(!ready()) return@transition
        val t=catalog.resolve(listOf(ref))[ref]
        if(t==null || !t.shown) {
            message.value="对象已隐藏、折叠或删除，请恢复后再试"
            if(back) route.value=route.value.dropLast(1)
            return@transition
        }
        val doc=requireNotNull(catalog.find(ref.doc))
        hiddenPdf.value=null
        load(doc.copy(page=t.page),target=Locate(doc.id,t.box))
        if(back) route.value=route.value.dropLast(1)
        else if(from!=null) route.value=(route.value+from).takeLast(32)
    }

    internal val studyStore get()=catalog
    internal val planner=Planner(app)
    internal fun clock(before:ClockRun?,next:ClockRun?)=perform { planner.change(before,next) }
    internal fun writeSheet(sheet:Worksheet,uri:Uri)=transition {
        require(uri.scheme=="content")
        val ctx=getApplication<Application>()
        sheet.export(ctx) { requireNotNull(ctx.contentResolver.openOutputStream(uri,"wt")) }
        message.value="已导出 "+sheet.size+" 页"+if(sheet.answers) "答案解析" else "练习卷"
    }
    internal val indexing=MutableStateFlow("")
    internal val paused=MutableStateFlow(false)
    internal val indexStatus=MutableStateFlow("")
    private var indexJob:Job?=null
    internal fun cancelIndex() { indexJob?.cancel() }
    internal fun recognize(doc:Document?,page:Int?=null,rebuild:Boolean=false) {
        if(indexJob?.isActive==true) return
        paused.value=false
        indexing.value="正在准备离线识别"
        indexJob=viewModelScope.launch(Dispatchers.IO) {
            var finished=0
            var ignored=0
            try {
                val app=getApplication<Application>()
                LocalOcr(app).use { engine->
                    val worker=IndexWorker(app,database,engine)
                    val list=if(doc==null) catalog.documents().first().filterNot { it.trash } else listOf(doc)
                    for(d in list) {
                        ensureActive()
                        val plan=if(d.kind==Kind.PDF) catalog.plan(d) else null
                        val ids=if(page!=null) listOf(page) else plan?.order ?: listOf(0)
                        for((i,p) in ids.withIndex()) {
                            ensureActive()
                            paused.first { !it }
                            indexing.value="离线识别 · "+d.name+" "+(i+1)+"/"+ids.size
                            try { if(worker.index(d,p,plan,rebuild)) finished++ }
                            catch(e:CancellationException) { throw e }
                            catch(e:Exception) {
                                if(doc!=null) throw e
                                ignored++
                                if(plan!=null) break
                            }
                        }
                    }
                }
                indexStatus.value="本次新建 "+finished+" 页，跳过异常文档 "+ignored+" 份。"
            } catch(e:CancellationException) { indexStatus.value="已停止，已完成的页面保留。";throw e }
            catch(e:LinkageError) { indexStatus.value="当前设备无法加载离线识别组件。" }
            catch(e:Exception) { indexStatus.value="索引未完成。"+e.shortReason() }
            finally { indexing.value="";paused.value=false }
        }
    }
    internal fun removeIndex(id:String)=perform { catalog.dropText(id) }
    internal fun proofread(row:TextBlock,text:String)=perform {
        check(catalog.correct(row.id,text)==1) { "原内容已变化，请重新索引" }
    }
    internal fun locateText(row:TextBlock)=transition {
        if(!ready()) return@transition
        val d=requireNotNull(catalog.find(row.doc))
        require(!d.trash && (d.kind!=Kind.PDF || catalog.plan(d).position(row.page)>=0)) { "来源已移除" }
        load(d.copy(page=row.page),target=Locate(d.id,row.box))
    }
    internal fun showSource(item:StudyItem)=transition {
        if(!ready()) return@transition
        val d=catalog.find(item.doc)
        require(d!=null && !d.trash) { "来源在回收站或已丢失，题目快照仍保留" }
        if(d.kind==Kind.PDF) require(catalog.plan(d).position(item.page)>=0) { "来源页已移除，请先恢复页面" }
        load(d.copy(page=item.page),target=Locate(d.id,item.area))
    }
    fun open(d:Document)=transition { load(d) }
    fun create(name:String,k:Kind,parent:String?)=transition {
        val d=Document(name=name,kind=k,folder=parent)
        catalog.create(d)
        load(d)
    }
    fun import(uri:Uri,parent:String?)=transition { var info:PdfInfo?=null
        val doc=files.import(uri,parent,::askPassword) { info=it }
        load(doc,info=info) }
    fun folder(name:String,parent:String?)=perform {
        database.withTransaction {
            require(parent==null || catalog.folders().first().any { it.id==parent && !it.trash }) {
                "上级文件夹已移除，请重新选择"
            }
            catalog.folder(Folder(name=name,parent=parent))
        }
    }
    fun tag(name:String)=perform { catalog.tag(Tag(name=name)) }
    fun assign(m:Membership,active:Boolean)=perform { if (active) catalog.assign(m) else catalog.unassign(m) }
    private val operations=LibraryBatch(app,database)
    val batch=MutableStateFlow<BatchStatus?>(null)
    private var batchJob:Job?=null
    fun cancelBatch() { batchJob?.cancel() }
    fun runBatch(items:List<Document>,action:BatchAction,target:String?=null,uri:Uri?=null) {
        if(items.isEmpty() || batchJob?.isActive==true || session.value!=null) return
        batchJob=viewModelScope.launch {
            operations.execute(BatchStatus(action,target,items.distinctBy { it.id }),uri) { batch.value=it }
        }
    }
    fun move(d:Document,f:String?)=perform { operations.apply(d.id,BatchAction.MOVE,f) }
    fun rename(d:Document,name:String)=perform { catalog.rename(d.id,name) }
    fun star(d:Document)=perform { catalog.star(d.id) }
    fun pin(d:Document)=perform { catalog.pin(d.id) }
    fun trash(d:Document)=perform { operations.apply(d.id,if(d.trash) BatchAction.RESTORE else BatchAction.TRASH,null) }
    fun paper(target:Session,p:Paper,style:BoardStyle)=transition {
        check((target===session.value || target===secondary.value) && target.doc.id==style.doc)
        check(target.access==null && (target.pdf==null || target.doc.template!=null))
        database.withTransaction {
            catalog.paper(style.doc,p)
            catalog.saveStyle(style)
        }
    }
    internal val performance=Performance()
    fun fastInk(value:Boolean)=perform { preferences.fastInk(value) }
    fun theme(t:Theme)=perform { preferences.theme(t) }
    fun grid(value:Boolean)=perform { preferences.grid(value) }
    fun finger(value:Boolean)=perform { preferences.finger(value) }
    fun recognize(value:Boolean)=perform { preferences.recognize(value) }
    fun gestures(value:Boolean)=perform { preferences.gestures(value) }
    fun smooth(value:Float)=perform { preferences.smooth(value) }
    val palette=MutableSharedFlow<Pair<Float,Float>>(extraBufferCapacity=1)
    fun tools(update:(ToolKit)->ToolKit)=perform { preferences.tools(update) }
    internal var exitSelection:(()->Unit)?=null
    fun choose(p:FavoritePen) {
        if(session.value?.penDown==true || secondary.value?.penDown==true) return
        exitSelection?.invoke()
        brush.value=p.applyTo(brush.value)
        smooth(p.smooth)
        tools { it.rememberPen(p) }
    }
    fun switchTool(pen:Pen?=null,erase:Boolean=false,hand:Boolean=false,lasso:Boolean=false) {
        if(session.value?.penDown==true || secondary.value?.penDown==true) return
        val b=brush.value
        exitSelection?.invoke()
        val selected=options.value.tools.select(b,pen,erase,hand,lasso)
        brush.value=selected
        if(pen!=null && pen!=options.value.tools.lastPen) {
            val profile=FavoritePen.capture(pen.name,selected,options.value.smooth,false)
            tools { it.rememberPen(profile) }
        }
    }
    fun shortcut(key:Int,shift:Boolean):Boolean {
        if(selection.value!=null || busy.value) return false
        val s=secondary.value?.takeIf { it.doc.id==activeId.value } ?: session.value ?: return false
        if ((hiddenPdf.value==s.doc.id || s.access!=null || s.penDown) && key!=android.view.KeyEvent.KEYCODE_S) return false
        when (key) {
            android.view.KeyEvent.KEYCODE_Z -> s.history(!shift)
            android.view.KeyEvent.KEYCODE_Y -> s.history(false)
            android.view.KeyEvent.KEYCODE_S -> flush()
            in android.view.KeyEvent.KEYCODE_1..android.view.KeyEvent.KEYCODE_4 ->
                switchTool(Pen.entries[key-android.view.KeyEvent.KEYCODE_1])
            android.view.KeyEvent.KEYCODE_E -> switchTool(erase=true)
            android.view.KeyEvent.KEYCODE_H -> switchTool(hand=true)
            android.view.KeyEvent.KEYCODE_L -> switchTool(lasso=true)
            else -> return false
        }
        return true
    }
}
