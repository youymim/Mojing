package cn.mojing.ui

import androidx.compose.foundation.*
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.*
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.*
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.*
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import cn.mojing.data.*
import cn.mojing.editor.Session

/** Ordered from front to back in the panel. Positions in the data model run bottom to top. */
@Composable internal fun LayerPanel(session:Session,close:()->Unit) {
    val stack by session.layers.collectAsStateWithLifecycle()
    val saving by session.state.collectAsStateWithLifecycle()
    val ready=!saving.busy
    val active=stack.single { it.active }
    var naming by remember { mutableStateOf("") }
    val many=stack.size>=32
    fun change(layer:Layer)=session.updateLayers(stack.map { if(it.id==layer.id) layer else it })
    fun raise(distance:Int) {
        val list=stack.toMutableList()
        val source=list.removeAt(active.rank)
        list.add(active.rank+distance,source)
        session.updateLayers(list)
    }
    if(naming.isNotEmpty()) {
        val action=naming
        NameDialog(action,when(action) {
            "重命名图层" -> active.name
            "复制图层" -> active.name.take(110)+" 副本"
            else -> ""
        },{ naming="" }) { title ->
            if(action=="重命名图层") change(active.copy(name=title))
            else {
                val items=stack.map { it.copy(active=false) }.toMutableList()
                items.add(active.rank+1,Layer(active.doc,uid(),title))
                session.updateLayers(items,if(action=="复制图层") active.id else null)
            }
        }
        return
    }
    AlertDialog(onDismissRequest=close,title={
        Row(verticalAlignment=Alignment.CenterVertically) {
            Text("笔迹图层",Modifier.weight(1f))
            TextButton({naming="新建图层"},enabled=ready && !many) { Mark(Glyph.PLUS,size=16.dp); Spacer(Modifier.width(5.dp)); Text("新建图层") }
        }
    },text={
        Column {
            Text("上层盖住下层。书写、擦除、套索和撤销只作用于当前层。",fontSize=13.sp,
                lineHeight=19.sp,color=colors.onSurfaceVariant)
            Spacer(Modifier.height(10.dp))
            LazyColumn(Modifier.heightIn(max=250.dp)) {
                items(stack.asReversed(),key={it.id}) { layer ->
                    Surface(shape=shape,color=if(layer.active) colors.primaryContainer else colors.surface) {
                        Row(Modifier.fillMaxWidth().padding(horizontal=6.dp),verticalAlignment=Alignment.CenterVertically) {
                            Row(Modifier.weight(1f).clickable(enabled=ready) {
                                session.updateLayers(stack.map { it.copy(active=it.id==layer.id) })
                            }.padding(vertical=14.dp),verticalAlignment=Alignment.CenterVertically) {
                                if(layer.active) Mark(Glyph.CHECK,colors.primary,18.dp)
                                Text(layer.name,Modifier.padding(start=5.dp),fontWeight=if(layer.active) FontWeight.SemiBold else FontWeight.Normal,
                                    maxLines=1,overflow=TextOverflow.Ellipsis)
                            }
                            TextButton({change(layer.copy(shown=!layer.shown))},enabled=ready) { Text(if(layer.shown) "隐藏" else "显示") }
                            TextButton({change(layer.copy(locked=!layer.locked))},enabled=ready) { Text(if(layer.locked) "解锁" else "锁定") }
                        }
                    }
                }
            }
            HorizontalDivider(Modifier.padding(top=8.dp))
            Row(Modifier.horizontalScroll(rememberScrollState()),verticalAlignment=Alignment.CenterVertically) {
                Tool(Glyph.UP,"上移图层",enabled=ready && active.rank<stack.lastIndex) { raise(1) }
                Tool(Glyph.DOWN,"下移图层",enabled=ready && active.rank>0) { raise(-1) }
                TextButton({naming="重命名图层"},enabled=ready) { Text("重命名") }
                TextButton({naming="复制图层"},enabled=ready && !many) { Text("复制图层") }
            }
            if(many) Text("已达到 32 个图层上限",fontSize=13.sp)
            if(!ready && saving.error==null) LinearProgressIndicator(Modifier.fillMaxWidth())
            if(saving.error!=null) Text("请关闭面板，检查编辑器中的保存提示。",color=colors.error)
        }
    },confirmButton={ TextButton(close) { Text("完成") } })
}
