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
    private val version=17
    private val pictures=Pictures(ctx)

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
    internal suspend fun save(output:OutputStream,root:String?=null):Int=
        saveSelected(output,root?.let { setOf(it) })

    internal suspend fun saveSelected(output:OutputStream,roots:Set<String>?,progress:(Int,Int)->Unit={_,_->}):Int=withContext(Dispatchers.IO) {
        val digest=sha()
        val sink=BufferedOutputStream(output,128*1024)
        val data=DataOutputStream(DigestOutputStream(sink,digest))
        val total=lib.withTransaction {
            val graph=dao.documentLinks()
            val pairs=rel.pairs().first()
            val all=dao.documents().first()
            val include=if (roots==null) all.mapTo(hashSetOf()){it.id} else roots.toHashSet()
            if (roots!=null) {
                require(roots.isNotEmpty())
                // A project carries its connected documents so every excerpt has a source.
                val neighbors=mutableMapOf<String,MutableList<String>>()
                pairs.forEach {
                    neighbors.getOrPut(it.pdf){mutableListOf()}.add(it.board)
                    neighbors.getOrPut(it.board){mutableListOf()}.add(it.pdf)
                }
                for(e in graph) {
                    if(e.a==e.b) continue
                    neighbors.getOrPut(e.a){mutableListOf()}.add(e.b)
                    neighbors.getOrPut(e.b){mutableListOf()}.add(e.a)
                }
                val queue=ArrayDeque<String>()
                queue.addAll(roots)
                while (queue.isNotEmpty()) {
                    neighbors[queue.removeFirst()].orEmpty().forEach { if (include.add(it)) queue.add(it) }
                }
            }
            val docs=all.filter { it.id in include }
            require(docs.size==include.size) { "关联文档不完整" }
            val folders=dao.folders().first().associateBy { it.id }
            val dirs=mutableSetOf<String>()
            if (roots==null) dirs.addAll(folders.keys)
            for (doc in docs) {
                var parent=doc.folder
                while(parent!=null && dirs.add(parent)) parent=folders.getValue(parent).parent
            }
            val memberships=dao.memberships().first().filter { it.doc in include }
            val tagsUsed=memberships.mapTo(hashSetOf()) { it.tag }
            val tags=dao.tags().first().filter { roots==null || it.id in tagsUsed }
            val connections=pairs.filter { it.pdf in include }
            val photos=linkedSetOf<String>()
            with(data) {
                writeUTF(magic); writeInt(version)
                writeInt(dirs.size)
                for (key in dirs) with(folders.getValue(key)) {
                    writeUTF(id); writeUTF(name)
                    data.key(parent);writeBoolean(trash)
                }
                writeInt(tags.size)
                tags.forEach { writeUTF(it.id);writeUTF(it.name) }
                writeInt(docs.size)
                for ((i,d) in docs.withIndex()) {
                    currentCoroutineContext().ensureActive()
                    progress(i,docs.size)
                    writeUTF(d.id);writeUTF(d.name);writeUTF(d.kind.name);key(d.folder)
                    writeInt(d.pages);writeInt(d.page);writeLong(d.access)
                    writeBoolean(d.favorite);writeBoolean(d.pinned);writeBoolean(d.trash);writeUTF(d.paper.name)
                    writeInt(d.template ?: -1);writeInt(d.cover ?: -1)
                    if (d.kind==Kind.PDF) {
                        writePlan(dao.plan(d))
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
                    // Only generated paper can have a custom background. Preserve unstyled
                    // templates exactly as encoded in the original embedded PDF.
                    val style=when {
                        d.kind!=Kind.PDF -> dao.style(d.id).first() ?: BoardStyle(d.id)
                        d.template!=null -> dao.style(d.id).first()
                        else -> null
                    }
                    if(d.template!=null) writeBoolean(style!=null)
                    if(style!=null) {
                        writeInt(style.tint);writeInt(style.spacing);writeInt(style.opacity);writeInt(style.gridColor)
                    }
                    if(d.kind!=Kind.PDF) {
                        val regions=dao.regions(d.id).first()
                        writeInt(regions.size)
                        for(region in regions) {
                            writeUTF(region.id);writeUTF(region.name)
                            with(region.area) { writeDouble(l);writeDouble(t);writeDouble(r);writeDouble(b) }
                        }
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
                            val item=s.stroke()
                            item.card?.let { card ->
                                if(card.image.isNotEmpty()) photos.add(card.image)
                                card.source?.let { src ->
                                    require(connections.any { it.board==s.doc && it.pdf==src.pdf }) { "摘录关联不完整" }
                                }
                            }
                            writeUTF(s.id);writeInt(s.page);writeBoolean(s.visible);writeInt(s.data.size);write(s.data);writeUTF(s.layer)
                            writeUTF(item.item.key);writeUTF(s.bundle);writeLong(s.zIndex);writeBoolean(s.frozen)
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
                            writeInt(prior.size);write(prior);writeUTF(e.layer);writeBoolean(e.cut);writeUTF(e.batch)
                            seq=e.seq
                        }
                    }
                    writeStudy(dao,d.id)
                    writeProofs(dao,d.id)
                }
                writeInt(memberships.size)
                memberships.forEach { writeUTF(it.doc);writeUTF(it.tag) }
                writeInt(connections.size)
                connections.forEach {writeUTF(it.pdf);writeUTF(it.board);writeLong(it.used)}
                writeInt(0) // Legacy excerpts have moved into the versioned object stream.
                val edgeCount=graph.sumOf { if(it.a in include && it.b in include) it.total else 0 }
                for(d in docs.filter { it.kind!=Kind.PDF }) {
                    val topics=dao.topics(d.id).first()
                    require(topics.size<=200000)
                    writeInt(topics.size)
                    for(t in topics) {
                        writeUTF(t.id);writeUTF(t.title);writeDouble(t.x);writeDouble(t.y)
                        key(t.parent);writeBoolean(t.folded)
                    }
                }
                require(edgeCount in 0..200000)
                writeInt(edgeCount)
                // Match the v16 ascending row order inside this single snapshot.
                var cursor=0L
                var remaining=edgeCount
                while(remaining>0) {
                    currentCoroutineContext().ensureActive()
                    val batch=dao.archiveEdges(cursor)
                    check(batch.isNotEmpty()) { "关联数量不一致" }
                    for(row in batch) {
                        val edge=row.edge
                        if(edge.start.doc !in include || edge.end.doc !in include) continue
                        check(remaining>0)
                        for(ref in listOf(edge.start,edge.end)) {
                            writeUTF(ref.doc);writeUTF(ref.key);writeUTF(ref.type.name)
                            writeDouble(ref.x);writeDouble(ref.y)
                        }
                        writeUTF(edge.label);writeUTF(edge.wire.name);writeDouble(edge.dx);writeDouble(edge.dy);writeInt(edge.lineColor)
                        remaining--
                    }
                    cursor=batch.last().ordinal
                }
                writeInt(photos.size)
                for(key in photos) {
                    currentCoroutineContext().ensureActive()
                    val file=pictures.file(key)
                    require(file.length() in 1..Pictures.LIMIT) { "图片原件缺失" }
                    writeUTF(key);writeLong(file.length())
                    val hash=sha()
                    DigestInputStream(file.inputStream(),hash).use { it.copyTo(this,65536) }
                    require(hash.digest().hex()==key) { "图片原件校验失败" }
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
    internal suspend fun restore(input:InputStream,replace:String?=null):Int=withContext(Dispatchers.IO) {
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
                    val restored=with(data) { readLibrary(staged,parentJob,format,replace) }
                    val expected=ByteArray(32)
                    DataInputStream(source).readFully(expected)
                    require(MessageDigest.isEqual(expected,hash.digest()) && source.read()==-1) { "备份校验失败，原资料库未改动" }
                    for ((tmp,target) in staged) {
                        parentJob.ensureActive()
                        check(!target.exists() && tmp.renameTo(target)) { "无法保存恢复的原件" }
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

    private suspend fun DataInputStream.readLibrary(staged:MutableList<Pair<File,File>>,job:Job,format:Int,replace:String?):Int {
        val wrapper=Folder(name="恢复 · "+SimpleDateFormat("yyyy-MM-dd HHmmss",Locale.CHINA).format(Date()))
        dao.folder(wrapper)
        val folders=mutableMapOf("" to wrapper.id)
        val pending=mutableListOf<Folder>()
        repeat(count()) {
            val old=key()
            require(old !in folders)
            val item=Folder(name=label(),parent=readUTF(),trash=format>=17 && readBoolean())
            folders[old]=item.id
            pending.add(item)
        }
        val parents=pending.associate { it.id to folders.getValue(it.parent.orEmpty()) }
        val trashedFolders=pending.filter { it.trash }.mapTo(hashSetOf()) { it.id }
        val checked=hashSetOf(wrapper.id)
        for (folder in pending) {
            val path=hashSetOf<String>()
            var current=folder.id
            while (current !in checked) {
                require(path.add(current)) { "文件夹层级异常" }
                current=parents.getValue(current)
            }
            checked.addAll(path)
            require(folder.trash || parents[folder.id] !in trashedFolders) { "回收站文件夹状态异常" }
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
        val docs=linkedMapOf<String,Document>()
        // Include kind and old document in the namespace. Even a dangling reference gets a fresh ID.
        val identities=mutableMapOf<Pair<String,ObjectType>,MutableMap<String,String>>()
        fun ids(doc:String,type:ObjectType)=identities.getOrPut(doc to type) { hashMapOf() }
        val docKeys=hashMapOf<String,String>()
        val photos=linkedSetOf<String>()
        val requiredLinks=mutableSetOf<Triple<String,String,Int>>()
        repeat(count()) {
            job.ensureActive()
            val old=key()
            require(old !in docs)
            val id=docKeys.getOrPut(old,::uid)
            val title=label()
            val kind=Kind.valueOf(readUTF())
            val folder=folders.getValue(readUTF())
            val pages=count(1000000)
            require(pages>0 && (kind==Kind.PDF || pages==1))
            val page=index(pages)
            val time=readLong()
            val star=readBoolean();val pin=readBoolean();val trash=readBoolean()
            require(trash || folder !in trashedFolders) { "回收站中的文档状态异常" }
            val paper=Paper.valueOf(readUTF())
            val template=if(format>=13) readInt().takeUnless { it==-1 } else null
            val cover=if(format>=13) readInt().takeUnless { it==-1 } else null
            require(kind==Kind.PDF || (template==null && cover==null))
            require(cover==null || cover in 0 until pages)
            val plan=if(format>=12 && kind==Kind.PDF) readPlan(pages,template) else null
            require(plan==null || plan.position(page)>=0)
            val digest=if (kind==Kind.PDF) copyPdf(id,plan?.originals ?: pages,staged,job) else null
            val d=Document(id,title,kind,folder,pages,page,digest,time,star,pin,trash,paper,template,cover)
            docs[old]=d;dao.create(d)
            if(plan!=null) dao.savePages(plan.rows(id))
            if((format>=10 && kind!=Kind.PDF) || (format>=17 && template!=null && readBoolean())) {
                dao.saveStyle(BoardStyle(id,readInt(),readInt(),readInt(),if(format>=17) readInt() else 0))
            }
            if(format>=10 && kind!=Kind.PDF) {
                val areas=ids(old,ObjectType.AREA)
                repeat(count()) {
                    val region=uid()
                    require(areas.put(key(),region)==null)
                    dao.saveRegion(NamedArea(id,label(),Box(readDouble(),readDouble(),readDouble(),readDouble()),region))
                }
            }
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
            val objects=ids(old,ObjectType.INK)
            val bundles=hashMapOf<String,String>()
            val batches=hashMapOf<String,String>()
            fun remapped(map:MutableMap<String,String>):String {
                if(format<9) return ""
                val value=readUTF()
                require(value.length<=80)
                return if(value.isEmpty()) "" else map.getOrPut(value,::uid)
            }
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
                    require(decoded.tip.mark==null || (kind==Kind.PDF && format>=6))
                    require(decoded.figure==null || format>=8)
                    require(decoded.card==null || format>=9)
                    val layer=layerKey()
                    val oldKey=if(format>=9) key() else decoded.figure?.id?.toString() ?: oldStroke
                    val identity=objects.getOrPut(oldKey,::uid)
                    val group=remapped(bundles)
                    val z=if(format>=9) readLong() else 0L
                    require(z in -1000000000000000L..1000000000000000L)
                    val locked=format>=9 && readBoolean()
                    val card=decoded.card?.let { c ->
                        if(c.image.isNotEmpty()) photos.add(c.image)
                        c.source?.let { src ->
                            require(kind!=Kind.PDF)
                            if(src.original.isNotEmpty()) require(src.coordinates.sourceQuads().map { it.bounds }.reduce(Box::union)==src.crop)
                            val pdf=docKeys.getOrPut(src.pdf,::uid)
                            requiredLinks.add(Triple(pdf,id,src.page))
                            c.copy(source=src.copy(pdf=pdf))
                        } ?: c
                    }
                    val stroke=decoded.copy(figure=decoded.figure?.copy(id=UUID.fromString(identity)),card=card,
                        meta=Item(identity,layer,group,z,locked))
                    require(strokes.put(oldStroke,Triple(stroke.id,pageNo,layer))==null)
                    dao.insertStroke(stroke.row(id,pageNo).copy(visible=visible))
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
                    val prior=if(format==1) emptyList() else bytes(12000*81).decodeToString()
                        .let { if(it.isEmpty()) emptyList() else it.split(',') }
                    val layer=layerKey()
                    val cut=format>=7 && readBoolean()
                    val batch=remapped(batches)
                    val across=format>=5 && kind==Kind.PDF
                    val limit=if(!draw || across) 56000 else if(format==1) 1 else 12000
                    if(cut) require(draw && prior.size in ids.size..12000)
                    else require(prior.isEmpty() || (draw && prior.size==ids.size))
                    require(ids.size<=limit)
                    require((ids+prior).distinct().size==ids.size+prior.size)
                    fun remap(list:List<String>)=list.joinToString(",") {
                        val pair=strokes.getValue(it)
                        require((pair.second==p || across) && pair.third==layer)
                        pair.first
                    }
                    dao.restoreEdit(Edit(token=uid(),doc=id,page=p,draw=draw,ids=remap(ids),undone=undone,time=at,priorIds=remap(prior),layer=layer,cut=cut,batch=batch))
                }
            }
            if(format>=14) readStudy(dao,d,format,objects,ids(old,ObjectType.STUDY))
            if(format>=15) readProofs(dao,d)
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
        val byId=docs.values.associateBy { it.id }
        for((pdf,board,page) in requiredLinks) {
            require((pdf to board) in pairs && page in 0 until byId.getValue(pdf).pages) { "摘录来源不完整" }
        }
        if(format>=11) {
            for((old,doc) in docs) if(doc.kind!=Kind.PDF) {
                val names=ids(old,ObjectType.TOPIC)
                val nodes=List(count()) {
                    job.ensureActive()
                    val ident=names.getOrPut(key(),::uid)
                    val title=label()
                    val x=readDouble();val y=readDouble()
                    val parent=readUTF().takeIf { it.isNotEmpty() }?.let { names.getOrPut(it,::uid) }
                    Topic(doc.id,title,x,y,parent,readBoolean(),ident)
                }
                dao.replaceTopics(doc.id,nodes)
            }
            fun endpoint():Ref {
                val old=key()
                val doc=docs.getValue(old)
                val objectKey=key()
                val type=ObjectType.valueOf(readUTF())
                require(type!=ObjectType.STUDY || format>=16)
                require(doc.kind!=Kind.PDF || type==ObjectType.INK || type==ObjectType.STUDY)
                return Ref(doc.id,ids(old,type).getOrPut(objectKey,::uid),type,readDouble(),readDouble())
            }
            repeat(count()) {
                job.ensureActive()
                dao.insertReference(Reference(endpoint(),endpoint(),readUTF(),Wire.valueOf(readUTF()),readDouble(),readDouble(),
                    lineColor=if(format>=17) readInt() else 0))
            }
        }
        if(format>=9) repeat(count()) {
            job.ensureActive()
            val key=key()
            require(photos.remove(key)) { "图片引用异常" }
            val target=pictures.file(key)
            var left=readLong()
            require(left in 1..Pictures.LIMIT && pictures.folder.usableSpace>left+8388608)
            val tmp=File.createTempFile("restore-",".part",pictures.folder)
            var keep=false
            try {
                tmp.outputStream().use { out ->
                    val buffer=ByteArray(65536)
                    while(left>0) {
                        job.ensureActive()
                        val size=minOf(left,buffer.size.toLong()).toInt()
                        readFully(buffer,0,size);out.write(buffer,0,size);left-=size
                    }
                }
                require(Pictures.matches(tmp,key)) { "图片校验失败" }
                pictures.decode(tmp,512).recycle()
                if(target.exists()) require(Pictures.matches(target,key)) { "本地图片损坏" }
                else { staged.add(tmp to target);keep=true }
            } finally { if(!keep) tmp.delete() }
        }
        require(photos.isEmpty()) { "缺少图片资源" }
        if(replace!=null) {
            val original=requireNotNull(dao.find(replace))
            val restored=requireNotNull(docs[replace])
            require(!original.trash && original.kind==restored.kind)
            dao.setTrash(original.id,true)
            dao.move(restored.id,original.folder)
            dao.rename(restored.id,original.name)
            dao.setTrash(restored.id,false)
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
        try { require(pageCount(tmp)==pages) { "PDF 页数不符" } }
        catch(e:SecurityException) {
            // Passwords are never part of a backup. Verify the ciphertext above and the count on unlock.
            try {
                com.tom_roush.pdfbox.pdmodel.PDDocument.load(tmp).use {
                    require(it.isEncrypted && it.numberOfPages==pages)
                }
            } catch(_:com.tom_roush.pdfbox.pdmodel.encryption.InvalidPasswordException) { /* locked */ }
        }
        return digest
    }
}
