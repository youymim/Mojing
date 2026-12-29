package cn.mojing.data

import android.content.Context
import androidx.datastore.preferences.core.edit
import androidx.datastore.preferences.core.stringPreferencesKey
import androidx.datastore.preferences.preferencesDataStore
import kotlinx.coroutines.flow.map

/** Independent of the open document and of the editor's high-frequency state. */
private val Context.paletteStore by preferencesDataStore("palette")
private val favoritesKey=stringPreferencesKey("favorites")
private val recentKey=stringPreferencesKey("recent")

internal data class Palette(val favorites:List<Int> = emptyList(),val recent:List<Int> = emptyList()) {
    fun toggle(color:Int)=copy(favorites=if(color in favorites) favorites-color else favorites+color)
    fun move(color:Int,delta:Int):Palette {
        val index=favorites.indexOf(color)
        if(index<0 || index+delta !in favorites.indices) return this
        return copy(favorites=favorites.toMutableList().apply { add(index+delta,removeAt(index)) })
    }
    companion object {
        private fun colors(raw:String?)=raw.orEmpty().split(',').mapNotNull { it.toIntOrNull() }.distinct()
        fun read(context:Context)=context.paletteStore.data.map { p ->
            Palette(colors(p[favoritesKey]),colors(p[recentKey]))
        }
        suspend fun save(context:Context,color:Int,favorites:List<Int>?) {
            context.paletteStore.edit { p->
                if(favorites!=null) p[favoritesKey]=favorites.distinct().joinToString(",")
                p[recentKey]=(listOf(color)+colors(p[recentKey])).distinct().take(12).joinToString(",")
            }
        }
    }
}
