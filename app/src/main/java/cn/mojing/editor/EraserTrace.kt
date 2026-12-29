package cn.mojing.editor

import androidx.compose.runtime.*

/** In-memory counters and transforms only. No document identifiers, content, paths or raw coordinates. */
internal object EraserTrace {
    private val lines=ArrayDeque<String>()
    private var state by mutableStateOf(false)
    var enabled:Boolean
        get()=state
        set(value) {
            state=value
            if(!value) clear()
        }
    fun clear()=lines.clear()
    fun report()=lines.joinToString("\n")
    inline fun record(message:()->String) {
        if(!enabled) return
        if(lines.size==100) lines.removeFirst()
        lines.addLast(message())
    }
}
