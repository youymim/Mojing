package cn.mojing.data

import kotlinx.coroutines.*
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.first

/** Undo semantic edits separately from the per-page pen history. */
class GraphHistory(private val db:Catalog,private val scope:CoroutineScope) {
    private class Change(val docs:Set<String>,val apply:suspend (Boolean)->Unit)
    private val undo=ArrayDeque<Change>()
    private val redo=ArrayDeque<Change>()
    val busy=MutableStateFlow(false)
    val available=MutableStateFlow(false to false)
    val error=MutableStateFlow<String?>(null)

    internal fun forget(docs:Set<String>) {
        check(!busy.value)
        undo.removeAll { it.docs.any(docs::contains) }
        redo.removeAll { it.docs.any(docs::contains) }
        available.value=undo.isNotEmpty() to redo.isNotEmpty()
    }
    private fun perform(block:suspend ()->Unit) {
        if(busy.value) return
        busy.value=true
        error.value=null
        scope.launch {
            try {
                block()
                available.value=undo.isNotEmpty() to redo.isNotEmpty()
            } catch(e:Exception) {
                if(e is CancellationException) throw e
                error.value=e.message?.takeIf { e is IllegalArgumentException } ?: "关系保存失败，请检查重复引用和存储空间"
            } finally { busy.value=false }
        }
    }
    private fun add(change:Change)=perform {
        change.apply(true)
        redo.clear()
        undo.add(change)
        if(undo.size>24) undo.removeFirst()
    }
    fun step(back:Boolean)=perform {
        val source=if(back) undo else redo
        val change=source.lastOrNull() ?: return@perform
        change.apply(!back)
        source.removeLast()
        (if(back) redo else undo).add(change)
    }
    fun edge(before:Reference?,after:Reference?)=add(Change(
        listOfNotNull(before,after).flatMap { listOf(it.start.doc,it.end.doc) }.toSet()) { forward->
        val target=if(forward) after else before
        val old=if(forward) before else after
        when {
            target==null->db.unlink(requireNotNull(old))
            old==null->db.insertReference(target)
            else->db.updateReference(target)
        }
    })
    fun tree(doc:String,before:List<Topic>,after:List<Topic>)=add(Change(setOf(doc)) { forward->
        withContext(Dispatchers.IO) {
            require(db.topics(doc).first()==if(forward) before else after) { "导图已更新，请按当前内容重试" }
            db.replaceTopics(doc,if(forward) after else before)
        }
    })
}
