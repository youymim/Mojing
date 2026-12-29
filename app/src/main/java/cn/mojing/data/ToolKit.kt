package cn.mojing.data

import cn.mojing.core.Pen
import cn.mojing.editor.Brush
import cn.mojing.editor.EraseMode
import cn.mojing.editor.Eraser
import org.json.JSONArray
import org.json.JSONObject

enum class ToolGroup(val label:String) {
    HISTORY("撤销与重做"), MOVE("移动与套索"), FAVORITES("收藏笔"), INSERT("插入与对象"),
    SHAPES("图形与直尺"), PENS("四种笔"), ERASER("橡皮"), COLORS("颜色"), WIDTH("粗细")
}
enum class PenAction(val label:String) {
    ERASE("临时橡皮"), MENU("快捷盘"), UNDO("撤销"), REDO("重做"), IGNORE("忽略")
}
enum class WindowKind { SMALL, PORTRAIT, LANDSCAPE;
    companion object {
        fun of(w:Float,h:Float)=when {
            w<480 || h<300 -> SMALL
            w<h -> PORTRAIT
            else -> LANDSCAPE
        }
    }
}

data class Dock(val x:Float,val y:Float) {
    fun bounded()=Dock(x.coerceIn(0f,1f),y.coerceIn(0f,1f))
    fun snap(w:Float,h:Float,edge:Float):Dock {
        val a=bounded()
        fun align(v:Float,len:Float)=when {
            minOf(v,1-v)*len>edge -> v
            v<.5f -> 0f
            else -> 1f
        }
        return Dock(align(a.x,w),align(a.y,h))
    }
}

data class FavoritePen(val name:String,val pen:Pen,val color:Int,val width:Float,val opacity:Float,
                       val pressure:Float,val smooth:Float,val starred:Boolean=true,
                       val taper:Int=82,val straight:Boolean=false) {
    init {
        require(name.isNotBlank() && name.length<=24 && width in .5f..12f && opacity in .12f..1f &&
            pressure in 0f..2f && smooth in 0f.. .82f && taper in 0..100)
    }
    fun applyTo(b:Brush)=b.copy(pen=pen,argb=color,width=width,opacity=opacity,pressure=pressure,
        erase=false,hand=false,lasso=false,shape=null,ruler=false,smoothing=smooth,taper=taper,straight=straight)
    internal fun array()=JSONArray(listOf(name,pen.name,color,width,opacity,pressure,smooth,starred,taper,straight))
    companion object {
        internal fun read(p:JSONArray)=FavoritePen(p.getString(0),Pen.valueOf(p.getString(1)),p.getInt(2),
            p.getDouble(3).toFloat(),p.getDouble(4).toFloat(),p.getDouble(5).toFloat(),
            p.getDouble(6).toFloat(),p.getBoolean(7),p.optInt(8,82).coerceIn(0,100),p.optBoolean(9,false))
        fun capture(name:String,b:Brush,smooth:Float,starred:Boolean=true)=
            FavoritePen(name.trim(),b.pen,b.argb,b.width,b.opacity,b.pressure,b.smoothing ?: smooth,starred,b.taper,b.straight)
    }
}

data class ToolKit(
    val pens:List<FavoritePen> = emptyList(),
    val order:List<ToolGroup> = ToolGroup.entries,
    val hidden:Set<ToolGroup> = emptySet(),
    val left:Boolean=false,val floating:Boolean=false,
    val primary:PenAction=PenAction.ERASE,val secondary:PenAction=PenAction.ERASE,
    val tail:PenAction=PenAction.ERASE,
    val positions:Map<WindowKind,Dock> = emptyMap(),
    val tertiary:PenAction=PenAction.MENU,
    val hoverMenu:Boolean=false,
    val palm:Boolean=true,
    val profiles:Map<Pen,FavoritePen> = emptyMap(),
    val lastPen:Pen?=null,
    val rubber:Eraser=Eraser()
) {
    fun rememberPen(p:FavoritePen)=copy(profiles=profiles+(p.pen to p),lastPen=p.pen)
    fun restore(b:Brush):Brush {
        // Reopen ready to write. Keep the last eraser settings without arming deletion.
        val writing=b.copy(erase=false,hand=false,lasso=false,shape=null,ruler=false,rubber=rubber)
        return lastPen?.let(profiles::get)?.applyTo(writing) ?: writing
    }
    fun select(b:Brush,pen:Pen?,erase:Boolean=false,hand:Boolean=false,lasso:Boolean=false):Brush {
        val next=when {
            pen==null || (pen==b.pen && b.shape==null) -> b
            else -> profiles[pen]?.applyTo(b) ?: Brush.default(pen).copy(rubber=b.rubber,snap=b.snap)
        }
        return next.copy(erase=erase,hand=hand,lasso=lasso,shape=null,ruler=false)
    }

    fun dock(kind:WindowKind)=positions[kind] ?: Dock(if(left) 0f else 1f,.4f)
    fun handed(value:Boolean)=if(value==left) this else copy(left=value,
        positions=positions.mapValues { Dock(1-it.value.x,it.value.y) })
    fun encode():String=JSONObject().apply {
        put("pens",JSONArray().apply {
            for(p in pens) put(p.array())
        })
        put("profiles",JSONArray().apply { profiles.values.forEach { put(it.array()) } })
        put("lastPen",lastPen?.name)
        put("palm",palm)
        put("rubber",JSONObject().apply {
            put("mode",rubber.mode.name)
            put("radius",rubber.radius)
            put("markersOnly",rubber.markersOnly)
        })
        put("order",JSONArray(order.map { it.name }))
        put("hidden",JSONArray(hidden.map { it.name }))
        put("left",left);put("floating",floating)
        put("primary",primary.name);put("secondary",secondary.name);put("tail",tail.name);put("tertiary",tertiary.name)
        put("hoverMenu",hoverMenu)
        positions.forEach { (kind,point)->put(kind.name,JSONArray(listOf(point.x,point.y))) }
    }.toString()

    companion object {
        fun decode(raw:String?):ToolKit {
            if(raw.isNullOrBlank()) return ToolKit()
            val data=runCatching { JSONObject(raw) }.getOrNull() ?: return ToolKit()
            fun groups(key:String):List<ToolGroup> {
                val a=data.optJSONArray(key) ?: return emptyList()
                return (0 until a.length()).mapNotNull { i->ToolGroup.entries.find { it.name==a.optString(i) } }
            }
            fun action(key:String)=PenAction.entries.find { it.name==data.optString(key) } ?: PenAction.ERASE
            fun readPens(key:String):List<FavoritePen> {
                val a=data.optJSONArray(key) ?: return emptyList()
                return (0 until a.length()).mapNotNull { i ->
                    runCatching { FavoritePen.read(a.getJSONArray(i)) }.getOrNull()
                }
            }
            val rubber=data.optJSONObject("rubber")?.let { config->
                val radius=config.optDouble("radius").toFloat()
                Eraser(EraseMode.entries.find { it.name==config.optString("mode") } ?: EraseMode.WHOLE,
                    radius.takeIf { it in 2f..48f } ?: Eraser().radius,config.optBoolean("markersOnly"))
            } ?: Eraser()
            val pens=readPens("pens").distinctBy { it.name }
            val positions=WindowKind.entries.mapNotNull { k ->
                val p=data.optJSONArray(k.name) ?: return@mapNotNull null
                val x=p.optDouble(0).toFloat();val y=p.optDouble(1).toFloat()
                if(x.isFinite() && y.isFinite()) k to Dock(x,y).bounded() else null
            }.toMap()
            return ToolKit(pens,(groups("order")+ToolGroup.entries).distinct(),groups("hidden").toSet(),
                data.optBoolean("left"),data.optBoolean("floating"),action("primary"),action("secondary"),
                action("tail"),positions,PenAction.entries.find { it.name==data.optString("tertiary") } ?: PenAction.MENU,
                data.optBoolean("hoverMenu",false),data.optBoolean("palm",true),
                readPens("profiles").associateBy { it.pen },Pen.entries.find { it.name==data.optString("lastPen") },rubber)
        }
    }
}
