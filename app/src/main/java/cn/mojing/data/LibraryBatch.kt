package cn.mojing.data

import android.content.Context
import android.net.Uri
import androidx.room.withTransaction
import cn.mojing.editor.shortReason
import kotlinx.coroutines.*
import java.io.File

enum class BatchAction(val label:String) {
    MOVE("移动"),TRASH("移入回收站"),RESTORE("恢复"),TAG("加标签"),EXPORT("导出工程")
}
data class BatchStatus(val action:BatchAction,val target:String?,val documents:List<Document>,
                       val done:Int=0,val failures:Map<String,String> = emptyMap(),
                       val running:Boolean=true,val cancelled:Boolean=false,val detail:String="") {
    val retry get()=documents.filterIndexed { index,d -> index>=done || d.id in failures }
}

internal class LibraryBatch(private val context:Context,private val lib:Library) {
    private val dao=lib.catalog()
    private suspend fun validateDirectory(id:String?) {
        val visited=hashSetOf<String>()
        var next=id
        while(next!=null) {
            require(visited.add(next)) { "目录存在循环" }
            val folder=requireNotNull(dao.directory(next)) { "目录已不存在" }
            require(!folder.trash) { "请先恢复所在文件夹" }
            next=folder.parent
        }
    }

    suspend fun apply(id:String,action:BatchAction,target:String?)=lib.withTransaction {
        val d=requireNotNull(dao.find(id)) { "文档不存在" }
        require(!d.trash || action==BatchAction.RESTORE || action==BatchAction.TRASH) { "请先恢复文档" }
        when(action) {
            BatchAction.TRASH -> dao.setTrash(id,true)
            BatchAction.RESTORE -> if(d.trash) {
                validateDirectory(d.folder)
                require(!dao.conflict(d.folder,d.name,id)) { "原目录已有同名文档，请先改名" }
                dao.setTrash(id,false)
            }
            BatchAction.MOVE -> if(d.folder!=target) {
                validateDirectory(target)
                require(!dao.conflict(target,d.name,id)) { "目标目录已有同名文档" }
                dao.move(id,target)
            }
            BatchAction.TAG -> {
                require(target!=null && dao.hasTag(target)) { "标签不存在" }
                dao.assign(Membership(id,target))
            }
            BatchAction.EXPORT -> error("请指定工程保存位置")
        }
        Unit
    }

    suspend fun execute(initial:BatchStatus,uri:Uri?=null,report:(BatchStatus)->Unit) {
        var result=initial
        report(result)
        try {
            if(initial.action==BatchAction.EXPORT) {
                require(uri!=null && uri.scheme=="content") { "请选择保存位置" }
                withContext(Dispatchers.IO) {
                    val temp=File.createTempFile("collection-", ".part",context.cacheDir)
                    try {
                        val ids=initial.documents.mapTo(linkedSetOf()) { it.id }
                        temp.outputStream().use { output->
                            Archive(context,lib).saveSelected(output,ids) { index,total->
                                report(initial.copy(detail="含关联资料 · 正在打包 "+(index+1)+" / "+total))
                            }
                        }
                        ensureActive()
                        report(initial.copy(detail="正在写入工程"))
                        requireNotNull(context.contentResolver.openOutputStream(uri,"wt")).use { out->
                            temp.inputStream().use { input->
                                val buf=ByteArray(131072)
                                while(true) {
                                    ensureActive()
                                    val n=input.read(buf)
                                    if(n<0) break
                                    out.write(buf,0,n)
                                }
                            }
                        }
                        result=initial.copy(done=initial.documents.size)
                    } finally { temp.delete() }
                }
            } else for((i,d) in initial.documents.withIndex()) {
                currentCoroutineContext().ensureActive()
                try { apply(d.id,initial.action,initial.target) }
                catch(e:CancellationException) { throw e }
                catch(e:Exception) { result=result.copy(failures=result.failures+(d.id to e.shortReason())) }
                result=result.copy(done=i+1)
                report(result)
            }
        } catch(e:CancellationException) {
            result=result.copy(cancelled=true)
            throw e
        } catch(e:Exception) {
            result=result.copy(detail=e.shortReason())
        } finally { report(result.copy(running=false)) }
    }
}
