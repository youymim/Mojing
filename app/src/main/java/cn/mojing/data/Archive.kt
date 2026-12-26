package cn.mojing.data

import android.content.Context
import android.net.Uri
import androidx.room.withTransaction
import cn.mojing.core.*
import java.io.*
import java.security.*
import java.text.SimpleDateFormat
import java.util.*
import kotlinx.coroutines.*
import kotlinx.coroutines.flow.first

/** Logical snapshot, independent of SQLite's WAL and database layout. All output IDs and paths
 * on restore are allocated locally. The SHA-256 footer detects damage, not the producer's identity. */
class Archive(private val ctx:Context,private val lib:Library,
              private val pageCount:(File)->Int={ file -> file.openPdf().use { it.pageCount } }) {
    private val dao=lib.catalog()
    private val rel=lib.relations()
    private val originals=Originals(ctx,dao)
    private fun sha()=MessageDigest.getInstance("SHA-256")
    private fun ByteArray.hex()=joinToString("") { "%02x".format(it) }
    private val magic="MOJING-ARCHIVE"
    private val version=8

    suspend fun export(uri:Uri,root:String?):Int=withContext(Dispatchers.IO) {
        val out=ctx.contentResolver.openOutputStream(uri,"wt") ?: error("无法写入所选位置")
        out.use { save(it,root) }
    }

    suspend fun import(uri:Uri):Int=withContext(Dispatchers.IO) {
        val input=ctx.contentResolver.openInputStream(uri) ?: error("无法读取所选备份")
        input.use { restore(it) }
    }

    private fun DataOutputStream.key(value:String?)=writeUTF(value.orEmpty())
    private fun DataInputStream.key():String=readUTF().also { require(it.length in 1..80 && ',' !in it) }
    private fun DataInputStream.label():String=readUTF().also { require(it.isNotBlank() && it.length<=512) }
    private fun DataInputStream.count(max:Int=200000)=readInt().also { require(it in 0..max) }
    private fun DataInputStream.index(n:Int)=readInt().also { require(it in 0 until n) }
    private fun DataInputStream.bytes(max:Int)=ByteArray(count(max)).also { readFully(it) }

    /** Manual backups are started from the library. Acquire a single consistent read snapshot. */
    internal suspend fun save(output:OutputStream,root:String?=null):Int=withContext(Dispatchers.IO) {
        val digest=sha()
        val sink=BufferedOutputStream(output,128*1024)
        val data=DataOutputStream(DigestOutputStream(sink,digest))
        val total=lib.withTransaction {
            val pairs=rel.pairs().first()
            val all=dao.documents().first()
            val include=if (root==null) all.mapTo(hashSetOf()){it.id} else hashSetOf(root)
            if (root!=null) {
                // A project carries its connected documents so every excerpt has a source.
                val neighbors=mutableMapOf<String,MutableList<String>>()
                pairs.forEach {
                    neighbors.getOrPut(it.pdf){mutableListOf()}.add(it.board)
                    neighbors.getOrPut(it.board){mutableListOf()}.add(it.pdf)
                }
                val queue=ArrayDeque<String>()
                queue.add(root)
                while (queue.isNotEmpty()) {
                    neighbors[queue.removeFirst()].orEmpty().forEach { if (include.add(it)) queue.add(it) }
                }
            }
            val docs=all.filter { it.id in include }
            require(docs.size==include.size) { "关联文档不完整" }
            val folders=dao.folders().first().associateBy { it.id }
            val dirs=mutableSetOf<String>()
            if (root==null) dirs.addAll(folders.keys)
            for (doc in docs) {
                var parent=doc.folder
                while(parent!=null && dirs.add(parent)) parent=folders.getValue(parent).parent
            }
            val memberships=dao.memberships().first().filter { it.doc in include }
            val tagsUsed=memberships.mapTo(hashSetOf()) { it.tag }
            val tags=dao.tags().first().filter { root==null || it.id in tagsUsed }
            val connections=pairs.filter { it.pdf in include }
            val clips=rel.excerpts().first().filter { it.board in include }
            with(data) {
                writeUTF(magic); writeInt(version)
                writeInt(dirs.size)
                for (key in dirs) with(folders.getValue(key)) {
                    writeUTF(id); writeUTF(name)
                    data.key(parent)
                }
                writeInt(tags.size)
                tags.forEach { writeUTF(it.id);writeUTF(it.name) }
                writeInt(docs.size)
                for (d in docs) {
                    currentCoroutineContext().ensureActive()
                    writeUTF(d.id);writeUTF(d.name);writeUTF(d.kind.name);key(d.folder)
                    writeInt(d.pages);writeInt(d.page);writeLong(d.access)
                    writeBoolean(d.favorite);writeBoolean(d.pinned);writeBoolean(d.trash);writeUTF(d.paper.name)
                    if (d.kind==Kind.PDF) {
                        val file=originals.file(d.id)
                        val length=file.length()
                        require(length>0) { "缺少原件「${d.name}」" }
                        writeLong(length)
                        val hash=sha()
                        val size=DigestInputStream(file.inputStream(),hash).use { it.copyTo(this,128*1024) }
                        val actual=hash.digest().hex()
                        require(length==size && actual==d.sha256) { "原件校验失败「${d.name}」" }
                        writeUTF(actual)
                    }
                    val layers=dao.layers(d.id).ifEmpty { listOf(Layer(d.id)) }
                    validateLayers(d.id,layers)
                    writeInt(layers.size)
                    for (layer in layers) {
                        writeUTF(layer.id);writeUTF(layer.name)
                        writeBoolean(layer.shown);writeBoolean(layer.locked);writeBoolean(layer.active)
                    }
                    val cameras=dao.cameras(d.id)
                    writeInt(cameras.size)
                    for (c in cameras) {
                        writeInt(c.page);writeDouble(c.pose.x);writeDouble(c.pose.y);writeDouble(c.pose.zoom)
                    }
                    // Store oldest first so new local IDs preserve the list order on restore.
                    val bookmarks=dao.bookmarks(d.id).first()
                    require(bookmarks.size<=200000 && (d.kind!=Kind.PDF || bookmarks.isEmpty()))
                    writeInt(bookmarks.size)
                    for (item in bookmarks.asReversed()) {
                        writeUTF(item.name)
                        writeDouble(item.pose.x);writeDouble(item.pose.y);writeDouble(item.pose.zoom)
                    }
                    if(d.kind==Kind.PDF) {
                        writeUTF((dao.reader(d.id)?.mode ?: Reading.HORIZONTAL).name)
                        val marks=dao.pdfMarks(d.id).first()
                        require(marks.size<=200000)
                        writeInt(marks.size)
                        for(m in marks.asReversed()) {
                            require(m.page in 0 until d.pages)
                            writeInt(m.page);writeUTF(m.name);writeBoolean(m.archived)
                            writeDouble(m.pose.x);writeDouble(m.pose.y);writeDouble(m.pose.zoom)
                        }
                    }
                    var offset=0
                    while (true) {
                        currentCoroutineContext().ensureActive()
                        val batch=dao.inkBatch(d.id,offset)
                        writeInt(batch.size)
                        if (batch.isEmpty()) break
                        for (s in batch) {
                            InkCodec.decode(s.id,s.data)
                            writeUTF(s.id);writeInt(s.page);writeBoolean(s.visible);writeInt(s.data.size);write(s.data);writeUTF(s.layer)
                        }
                        offset+=batch.size
                    }
                    var seq=0L
                    while (true) {
                        val batch=dao.historyBatch(d.id,seq)
                        writeInt(batch.size)
                        if (batch.isEmpty()) break
                        for (e in batch) {
                            writeInt(e.page);writeBoolean(e.draw);writeBoolean(e.undone);writeLong(e.time)
                            val ids=e.ids.toByteArray()
                            writeInt(ids.size);write(ids)
                            val prior=e.priorIds.toByteArray()
                            writeInt(prior.size);write(prior);writeUTF(e.layer);writeBoolean(e.cut)
                            seq=e.seq
                        }
                    }
                }
                writeInt(memberships.size)
                memberships.forEach { writeUTF(it.doc);writeUTF(it.tag) }
                writeInt(connections.size)
                connections.forEach {writeUTF(it.pdf);writeUTF(it.board);writeLong(it.used)}
                writeInt(clips.size)
                for (clip in clips) {
                    writeUTF(clip.pdf);writeUTF(clip.board);writeUTF(clip.title);writeInt(clip.page)
                    val box=clip.crop
                    for (v in listOf(box.l,box.t,box.r,box.b,clip.x,clip.y,clip.width)) writeDouble(v)
                    writeLong(clip.created)
                    writeBoolean(clip.original!=null)
                    if(clip.original!=null) {
                        writeUTF(clip.original)
                        writeUTF(requireNotNull(clip.content))
                        val bytes=requireNotNull(clip.coordinates).encodeToByteArray()
                        writeInt(bytes.size)
                        write(bytes)
                        writeDouble(requireNotNull(clip.textHeight))
                    }
                }
            }
            docs.size
        }
        data.flush()
        sink.write(digest.digest())
        sink.flush()
        total
    }

    /** Copy all payloads into new internal files. A failed import cannot delete an existing note. */
    internal suspend fun restore(input:InputStream):Int=withContext(Dispatchers.IO) {
        val staged=mutableListOf<Pair<File,File>>()
        var committed=false
        try {
            val source=BufferedInputStream(input,128*1024)
            val hash=sha()
            val data=DataInputStream(DigestInputStream(source,hash))
            require(data.readUTF()==magic) { "请选择墨境备份或工程文件" }
            val format=data.readInt()
            require(format in 1..version) { "请选择支持的墨境备份或工程文件" }
            // Do not allow cancellation between committing SQLite and marking the files as live.
            val parentJob=currentCoroutineContext().job
            withContext(NonCancellable) {
                val result=lib.withTransaction {
                    val restored=with(data) { readLibrary(staged,parentJob,format) }
                    val expected=ByteArray(32)
                    DataInputStream(source).readFully(expected)
                    require(MessageDigest.isEqual(expected,hash.digest()) && source.read()==-1) { "备份校验失败，原资料库未改动" }
                    for ((tmp,target) in staged) {
                        parentJob.ensureActive()
                        check(!target.exists() && tmp.renameTo(target)) { "无法保存恢复的 PDF" }
                    }
                    parentJob.ensureActive()
                    restored
                }
                committed=true
                result
            }
        } finally {
            if (!committed) for ((tmp,target) in staged) {
                // Each target is a random ID and is only ours if the rename succeeded.
                if (tmp.exists()) tmp.delete() else target.delete()
            }
        }
    }

    private suspend fun DataInputStream.readLibrary(staged:MutableList<Pair<File,File>>,job:Job,format:Int):Int {
        val wrapper=Folder(name="恢复 · "+SimpleDateFormat("yyyy-MM-dd HHmmss",Locale.CHINA).format(Date()))
        dao.folder(wrapper)
        val folders=mutableMapOf("" to wrapper.id)
        val pending=mutableListOf<Folder>()
        repeat(count()) {
            val old=key()
            require(old !in folders)
            val item=Folder(name=label(),parent=readUTF())
            folders[old]=item.id
            pending.add(item)
        }
        val parents=pending.associate { it.id to folders.getValue(it.parent.orEmpty()) }
        val checked=hashSetOf(wrapper.id)
        for (folder in pending) {
            val path=hashSetOf<String>()
            var current=folder.id
            while (current !in checked) {
                require(path.add(current)) { "文件夹层级异常" }
                current=parents.getValue(current)
            }
            checked.addAll(path)
            dao.folder(folder.copy(parent=parents.getValue(folder.id)))
        }
        val tags=mutableMapOf<String,String>()
        repeat(count()) {
            val old=key()
            require(old !in tags)
            val name=label()
            dao.tag(Tag(name=name))
            tags[old]=requireNotNull(dao.tagId(name))
        }
        val docs=mutableMapOf<String,Document>()
        repeat(count()) {
            job.ensureActive()
            val old=key()
            require(old !in docs)
            val id=uid()
            val title=label()
            val kind=Kind.valueOf(readUTF())
            val folder=folders.getValue(readUTF())
            val pages=count(1000000)
            require(pages>0 && (kind==Kind.PDF || pages==1))
            val page=index(pages)
            val time=readLong()
            val star=readBoolean();val pin=readBoolean();val trash=readBoolean()
            val paper=Paper.valueOf(readUTF())
            val digest=if (kind==Kind.PDF) copyPdf(id,pages,staged,job) else null
            val d=Document(id,title,kind,folder,pages,page,digest,time,star,pin,trash,paper)
            docs[old]=d;dao.create(d)
            val layers=if(format<3) listOf(Layer(id)) else List(count(32)) { rank ->
                Layer(id,key(),label(),rank,readBoolean(),readBoolean(),readBoolean())
            }
            validateLayers(id,layers)
            require(kind!=Kind.PDF || layers==listOf(Layer(id)))
            if(layers!=listOf(Layer(id))) dao.putLayers(layers)
            fun layerKey():String=if(format<3) "base" else key().also { l -> require(layers.any { it.id==l }) }
            repeat(count(pages)) {
                val p=index(pages)
                val pose=Pose(readDouble(),readDouble(),readDouble())
                require(pose.zoom in .08..48.0 && kotlin.math.abs(pose.x)<=1e10 && kotlin.math.abs(pose.y)<=1e10)
                dao.camera(CameraRow(id,p,pose))
            }
            if(format>=4) repeat(count(if(kind==Kind.PDF) 0 else 200000)) {
                job.ensureActive()
                dao.putBookmark(Bookmark(id,label(),Pose(readDouble(),readDouble(),readDouble())))
            }
            if(format>=5 && kind==Kind.PDF) {
                dao.putReader(ReaderSettings(id,Reading.valueOf(readUTF())))
                repeat(count()) {
                    job.ensureActive()
                    val source=index(pages)
                    val name=label()
                    val archived=readBoolean()
                    dao.putMark(PdfMark(id,source,name,Pose(readDouble(),readDouble(),readDouble()),archived))
                }
            }
            val objects=hashMapOf<java.util.UUID,java.util.UUID>()
            val strokes=hashMapOf<String,Triple<String,Int,String>>()
            while (true) {
                job.ensureActive()
                val n=count(128)
                if (n==0) break
                repeat(n) {
                    val oldStroke=key()
                    val pageNo=index(pages)
                    val visible=readBoolean()
                    val blob=bytes(InkCodec.MAX_BYTES)
                    val decoded=InkCodec.decode(uid(),blob)
                    val stroke=decoded.figure?.let { f ->
                        require(format>=8)
                        decoded.copy(figure=f.copy(id=objects.getOrPut(f.id) { java.util.UUID.randomUUID() }))
                    } ?: decoded
                    require(stroke.tip.mark==null || (kind==Kind.PDF && format>=6))
                    val layer=layerKey()
                    require(strokes.put(oldStroke,Triple(stroke.id,pageNo,layer))==null)
                    dao.insertStroke(InkRow(stroke.id,id,pageNo,stroke.bounds,if(stroke===decoded) blob else InkCodec.encode(stroke),visible,layer))
                }
            }
            while (true) {
                job.ensureActive()
                val n=count(256)
                if(n==0) break
                repeat(n) {
                    val p=index(pages)
                    val draw=readBoolean();val undone=readBoolean();val at=readLong()
                    val ids=bytes(2*1024*1024).decodeToString().split(',')
                    val prior=if(format==1) emptyList() else bytes(2000*81).decodeToString()
                        .let { if(it.isEmpty()) emptyList() else it.split(',') }
                    val layer=layerKey()
                    val cut=format>=7 && readBoolean()
                    val across=format>=5 && kind==Kind.PDF
                    val limit=if(!draw || across) 56000 else if(format==1) 1 else 2000
                    if(cut) require(draw && prior.size in ids.size..2000)
                    else require(prior.isEmpty() || (draw && prior.size==ids.size))
                    require(ids.size<=limit)
                    require((ids+prior).distinct().size==ids.size+prior.size)
                    fun remap(list:List<String>)=list.joinToString(",") {
                        val pair=strokes.getValue(it)
                        require((pair.second==p || across) && pair.third==layer)
                        pair.first
                    }
                    dao.restoreEdit(Edit(token=uid(),doc=id,page=p,draw=draw,ids=remap(ids),undone=undone,time=at,priorIds=remap(prior),layer=layer,cut=cut))
                }
            }
        }
        repeat(count(1000000)) { dao.assign(Membership(docs.getValue(key()).id,tags.getValue(key()))) }
        val pairs=hashSetOf<Pair<String,String>>()
        repeat(count(1000000)) {
            val pdf=docs.getValue(key());val board=docs.getValue(key())
            require(pdf.kind==Kind.PDF && board.kind!=Kind.PDF)
            require(pairs.add(pdf.id to board.id))
            rel.connect(Pairing(pdf.id,board.id,readLong()))
        }
        repeat(count(1000000)) {
            val pdf=docs.getValue(key());val board=docs.getValue(key())
            require((pdf.id to board.id) in pairs)
            val title=label();val p=index(pdf.pages)
            val box=Box(readDouble(),readDouble(),readDouble(),readDouble())
            val x=readDouble()
            val y=readDouble()
            val width=readDouble()
            val created=readLong()
            if(format>=6 && readBoolean()) {
                val original=readUTF()
                val content=readUTF()
                val coords=bytes(MAX_CLIP_LINES*208).decodeToString()
                require(coords.sourceQuads().map { it.bounds }.reduce(Box::union)==box)
                rel.insert(Excerpt(uid(),pdf.id,board.id,title,p,box,x,y,width,created,original,content,coords,readDouble()))
            } else rel.insert(Excerpt(uid(),pdf.id,board.id,title,p,box,x,y,width,created))
        }
        return docs.size
    }

    private fun DataInputStream.copyPdf(id:String,pages:Int,staged:MutableList<Pair<File,File>>,job:Job):String {
        val target=originals.file(id)
        val folder=checkNotNull(target.parentFile)
        check((folder.isDirectory || folder.mkdirs()) && !target.exists())
        var left=readLong()
        require(left in 1..(folder.usableSpace-8L*1024*1024)) { "空间不足或 PDF 长度异常" }
        val tmp=File.createTempFile("restore-",".part",folder)
        staged.add(tmp to target)
        val hash=sha()
        FileOutputStream(tmp).use { out ->
            val buf=ByteArray(128*1024)
            while (left>0) {
                job.ensureActive()
                val n=minOf(left,buf.size.toLong()).toInt()
                readFully(buf,0,n)
                out.write(buf,0,n)
                hash.update(buf,0,n)
                left-=n
            }
            out.fd.sync()
        }
        val digest=readUTF()
        require(digest==hash.digest().hex()) { "备份中的 PDF 校验失败" }
        require(pageCount(tmp)==pages) { "PDF 页数不符" }
        return digest
    }
}
