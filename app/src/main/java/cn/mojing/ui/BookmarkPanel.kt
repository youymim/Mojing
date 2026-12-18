package cn.mojing.ui

import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.*
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import cn.mojing.data.Bookmark
import cn.mojing.editor.Session
import cn.mojing.editor.SheetView
import kotlinx.coroutines.flow.catch
import kotlin.math.roundToInt

@Composable internal fun BookmarkPanel(session:Session,view:SheetView,close:()->Unit) {
    val saving by session.state.collectAsStateWithLifecycle()
    var failed by remember(session) { mutableStateOf(false) }
    val source=remember(session) { session.bookmarks.catch { failed=true } }
    val marks by source.collectAsStateWithLifecycle(initialValue=null)
    val ready=!saving.busy && !failed && marks!=null && session.pose!=null
    var adding by remember { mutableStateOf(false) }
    var editing by remember { mutableStateOf<Bookmark?>(null) }
    var deleting by remember { mutableStateOf<Bookmark?>(null) }
    if(adding || editing!=null) {
        val item=editing
        NameDialog(if(item==null) "收藏当前位置" else "重命名书签",item?.name.orEmpty(),
            {adding=false;editing=null}) { session.saveBookmark(it,item) }
        return
    }
    deleting?.let { item ->
        AlertDialog(onDismissRequest={deleting=null},title={Text("删除书签？")},
            text={Text("删除「${item.name}」后，画布内容仍会保留。")},
            confirmButton={TextButton({session.deleteBookmark(item);deleting=null}) { Text("删除",color=colors.error) }},
            dismissButton={TextButton({deleting=null}) { Text("取消") }})
        return
    }
    AlertDialog(onDismissRequest=close,title={
        Row(verticalAlignment=Alignment.CenterVertically) {
            Text("位置书签",Modifier.weight(1f))
            TextButton({adding=true},enabled=ready) {
                Mark(Glyph.PLUS,size=16.dp)
                Spacer(Modifier.width(4.dp))
                Text("收藏当前位置")
            }
        }
    },text={
        Column(Modifier.fillMaxWidth()) {
            when {
                failed -> Text("无法读取书签，请关闭后重试。",color=colors.error)
                saving.error!=null -> Text("请关闭面板，检查编辑器中的保存提示。",color=colors.error)
                marks==null -> LinearProgressIndicator(Modifier.fillMaxWidth())
                marks.isNullOrEmpty() -> Text("收藏画布的中心位置和缩放比例，之后轻点书签即可返回。")
                else -> {
                    Text("轻点名称返回保存的位置和缩放比例。",fontSize=13.sp,color=colors.onSurfaceVariant)
                    Spacer(Modifier.height(8.dp))
                    LazyColumn(Modifier.heightIn(max=300.dp)) {
                        items(marks.orEmpty(),key={it.id}) { item ->
                            Row(Modifier.fillMaxWidth(),verticalAlignment=Alignment.CenterVertically) {
                                Column(Modifier.weight(1f).clickable(enabled=ready) {
                                    if(view.visitBookmark(item)) close()
                                }.padding(vertical=10.dp)) {
                                    Text(item.name,maxLines=2,overflow=TextOverflow.Ellipsis)
                                    val pose=item.pose
                                    Text("${(pose.zoom*100).roundToInt()}%  ·  (${pose.x.toLong()}, ${pose.y.toLong()})",
                                        fontSize=12.sp,color=colors.onSurfaceVariant,maxLines=1,overflow=TextOverflow.Ellipsis)
                                }
                                TextButton({editing=item},enabled=ready) { Text("重命名") }
                                TextButton({deleting=item},enabled=ready) { Text("删除",color=colors.error) }
                            }
                        }
                    }
                }
            }
        }
    },confirmButton={TextButton(close) { Text("完成") }})
}
