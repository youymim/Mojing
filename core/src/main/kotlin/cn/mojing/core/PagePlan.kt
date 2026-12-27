package cn.mojing.core

/** Signed insets in unrotated reader points. Negative values create writable margins. */
data class Insets(val left:Int=0,val top:Int=0,val right:Int=0,val bottom:Int=0) {
    init { require(listOf(left,top,right,bottom).all { it in -10000..1000000 }) }
}

data class Leaf(val id:Int,val source:Int=id,val turn:Int=0,val edges:Insets=Insets(),
                val removed:Boolean=false,val copiedFrom:Int?=null) {
    init { require(id>=0 && source>=-1 && turn in 0..3) }
    fun transform(size:PageSize)=PaperTransform(size,turn,edges)
}
enum class Spread(val label:String) { SINGLE("单页"), PAIRS("双页"), COVER("双页 · 封面单列") }

/** IDs are allocated monotonically. Hidden pages retain all their relations and history. */
data class PagePlan(val originals:Int,val leaves:List<Leaf>,val spread:Spread=Spread.SINGLE,val template:Int?=null) {
    constructor(count:Int):this(count,List(count) { Leaf(it) })
    val byId=leaves.associateBy { it.id }
    val order=leaves.filterNot { it.removed }.map { it.id }
    private val positions=order.withIndex().associate { it.value to it.index }
    init {
        require(originals in 1..leaves.size && leaves.size<=1000000 && order.isNotEmpty())
        require(byId.size==leaves.size && (template==null || template in 0 until originals))
        for(p in leaves) {
            require(p.id<leaves.size && p.source<originals)
            if(p.id<originals) require(p.source==p.id && p.copiedFrom==null)
            else if(p.copiedFrom==null) require(p.source==(template ?: -1))
            else require(p.copiedFrom in 0 until p.id && byId[p.copiedFrom]?.source==p.source)
        }
    }
    fun position(id:Int)=positions[id] ?: -1
    fun group(id:Int):Int {
        val i=position(id)
        return when(spread) {
            Spread.SINGLE -> i
            Spread.PAIRS -> i/2
            Spread.COVER -> (i+1)/2
        }
    }
    fun members(g:Int):List<Int> {
        if(g<0) return emptyList()
        val start=when(spread) {
            Spread.SINGLE -> g
            Spread.PAIRS -> g*2
            Spread.COVER -> if(g==0) 0 else g*2-1
        }
        if(start !in order.indices) return emptyList()
        return if(start+1<order.size && group(order[start+1])==g) order.subList(start,start+2)
            else listOf(order[start])
    }
    fun next(id:Int,dir:Int)=members(group(id)+dir).firstOrNull() ?: -1
    fun change(id:Int,update:(Leaf)->Leaf)=copy(leaves=leaves.map { if(it.id==id) update(it) else it })
    fun insert(after:Int,duplicate:Boolean):PagePlan {
        val item=if(duplicate) byId.getValue(after).copy(id=leaves.size,copiedFrom=after)
            else Leaf(leaves.size,template ?: -1)
        return copy(leaves=leaves.toMutableList().apply { add(indexOf(byId.getValue(after))+1,item) })
    }
    fun move(id:Int,to:Int):PagePlan {
        val index=leaves.indexOf(byId.getValue(order[to]))
        return copy(leaves=leaves.toMutableList().apply { remove(byId.getValue(id));add(index,byId.getValue(id)) })
    }
}

class PaperTransform(val raw:PageSize,val turn:Int,val edges:Insets) {
    private val w=raw.width-edges.left-edges.right
    private val h=raw.height-edges.top-edges.bottom
    init { require(w>0 && h>0 && edges.left<raw.width && edges.right<raw.width &&
        edges.top<raw.height && edges.bottom<raw.height) { "裁切后没有可读页面" } }
    val size=if(turn%2==0) PageSize(w,h) else PageSize(h,w)
    fun display(p:Dot):Dot {
        val x=p.x-edges.left
        val y=p.y-edges.top
        return when(turn) {
            0 -> p.copy(x=x,y=y)
            1 -> p.copy(x=h-y,y=x)
            2 -> p.copy(x=w-x,y=h-y)
            else -> p.copy(x=y,y=w-x)
        }
    }
    fun original(p:Dot):Dot {
        val x=when(turn) { 0->p.x;1->p.y;2->w-p.x;else->w-p.y }
        val y=when(turn) { 0->p.y;1->h-p.x;2->h-p.y;else->p.x }
        return p.copy(x=x+edges.left,y=y+edges.top)
    }
    fun display(b:Box)=Box.between(display(Dot(b.l,b.t)),display(Dot(b.r,b.b)))
    fun display(p:Pose)=display(Dot(p.x,p.y)).let { Pose(it.x,it.y,p.zoom) }
    fun original(p:Pose)=original(Dot(p.x,p.y)).let { Pose(it.x,it.y,p.zoom) }
}
