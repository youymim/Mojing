package cn.mojing.core

import java.io.*
import kotlin.math.*

/** Object identity, layer and order are independent of the immutable undo revision. */
data class Item(val key:String,val layer:String="base",val bundle:String="",val rank:Long=0,val locked:Boolean=false)

enum class CardKind(val label:String) { IMAGE("图片"), TEXT("文本框"), NOTE("便签"), CLIP("摘录") }

data class Source(val pdf:String,val page:Int,val crop:Box,val title:String,val created:Long,
                  val original:String="",val coordinates:String="") {
    init {
        require(pdf.matches(Regex("[a-zA-Z0-9_-]{1,80}")) && page>=0 && title.length in 1..512)
        require(crop.l>=0 && crop.t>=0 && crop.r>crop.l && crop.b>crop.t && crop.r<=1e6 && crop.b<=1e6)
        require(original.length<=16000 && coordinates.length<=106496)
    }
}

/** Sizes in document units. Font and wrap width in logical units stay constant on resize. */
data class Card(val kind:CardKind,val center:Dot,val width:Double,val height:Double,val angle:Double=0.0,
                val text:String="",val font:Int=20,val image:String="",val source:Source?=null) {
    init {
        require(width in .001..1e6 && height in .001..1e6 && angle.isFinite() && font in 8..96)
        require(text.length<=16000 && (kind==CardKind.CLIP)==(source!=null))
        when(kind) {
            CardKind.IMAGE -> require(image.matches(Regex("[0-9a-f]{64}")) && text.isEmpty())
            CardKind.CLIP -> require(width in 1.0..100000.0 && height in .01..100000.0 && image.isEmpty() && (source!!.original.isEmpty()==text.isEmpty()))
            else -> require(image.isEmpty() && text.isNotBlank())
        }
    }
    fun stroke(id:String,color:Int,meta:Item?=null):Stroke {
        val box=Figure(ShapeKind.RECT,center,width/2,height/2,angle)
        val points=listOf(box.start,box.at(width/2,-height/2),box.end,box.at(-width/2,height/2),box.start)
        return Stroke(id,Tip(Pen.BALL,color,1f),points,card=this,meta=meta)
    }
    fun contains(p:Dot):Boolean {
        val x=p.x-center.x;val y=p.y-center.y
        return abs(x*cos(angle)+y*sin(angle))<=width/2 && abs(y*cos(angle)-x*sin(angle))<=height/2
    }
    internal fun bytes():ByteArray {
        val bytes=ByteArrayOutputStream()
        DataOutputStream(bytes).use { out ->
            with(out) {
                writeDouble(center.x);writeDouble(center.y);writeDouble(width);writeDouble(height);writeDouble(angle)
                writeUTF(text);writeInt(font);writeUTF(image)
                source?.let { s ->
                    writeUTF(s.pdf);writeInt(s.page)
                    for(v in listOf(s.crop.l,s.crop.t,s.crop.r,s.crop.b)) writeDouble(v)
                    writeUTF(s.title);writeLong(s.created);writeUTF(s.original)
                    val coords=s.coordinates.encodeToByteArray()
                    writeInt(coords.size);write(coords)
                }
            }
        }
        return bytes.toByteArray()
    }
    companion object {
        internal fun read(kind:CardKind,bytes:ByteArray):Card=DataInputStream(bytes.inputStream()).use {
            with(it) {
                val center=Dot(readDouble(),readDouble())
                val w=readDouble();val h=readDouble();val angle=readDouble()
                val text=readUTF();val font=readInt();val image=readUTF()
                val source=if(kind!=CardKind.CLIP) null else {
                    val id=readUTF();val page=readInt()
                    val box=Box(readDouble(),readDouble(),readDouble(),readDouble())
                    val title=readUTF();val created=readLong();val original=readUTF()
                    val size=readInt()
                    require(size in 0..106496)
                    Source(id,page,box,title,created,original,ByteArray(size).also(::readFully).decodeToString())
                }
                require(available()==0)
                Card(kind,center,w,h,angle,text,font,image,source)
            }
        }
    }
}
