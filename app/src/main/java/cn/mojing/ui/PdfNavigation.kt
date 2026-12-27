package cn.mojing.ui

import android.graphics.Bitmap
import android.graphics.Color
import android.graphics.Matrix
import android.graphics.pdf.PdfRenderer
import android.util.LruCache
import androidx.compose.foundation.*
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.*
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.*
import androidx.compose.ui.graphics.asImageBitmap
import androidx.compose.ui.semantics.*
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.*
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import cn.mojing.data.*
import cn.mojing.editor.Session
import kotlinx.coroutines.*
import kotlinx.coroutines.flow.catch
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import java.io.File
import kotlin.math.roundToInt

private class Previews(private val file:File,private val plan:cn.mojing.core.PagePlan) {
    private val lock=Mutex()
    private val cache=object:LruCache<Int,Bitmap>(4*1024*1024) {
        override fun sizeOf(key:Int,value:Bitmap)=value.allocationByteCount
    }
    suspend fun get(n:Int)=withContext(Dispatchers.IO) {
        lock.withLock {
            cache.get(n) ?: file.openPdf().use { pdf ->
                val leaf=plan.byId.getValue(n)
                if(leaf.source<0) return@withLock Bitmap.createBitmap(158,224,Bitmap.Config.ARGB_8888).apply { eraseColor(Color.WHITE) }
                pdf.openPage(leaf.source).use { page ->
                    val transform=leaf.transform(cn.mojing.core.PageSize(page.width,page.height))
                    val size=transform.size
                    val k=224f/maxOf(size.width,size.height)
                    val image=Bitmap.createBitmap((size.width*k).roundToInt().coerceAtLeast(1),
                        (size.height*k).roundToInt().coerceAtLeast(1),Bitmap.Config.ARGB_8888)
                    image.eraseColor(Color.WHITE)
                    ensureActive()
                    page.render(image,null,transform.renderMatrix(k),PdfRenderer.Page.RENDER_MODE_FOR_DISPLAY)
                    ensureActive()
                    cache.put(n,image)
                    image
                }
            }
        }
    }
}

@Composable internal fun PageRail(s:Session,close:()->Unit) {
    val current by s.currentPage.collectAsStateWithLifecycle()
    val previews=remember(s) { Previews(requireNotNull(s.pdf),s.plan) }
    val pos=s.plan.position(current)
    val list=rememberLazyListState(pos)
    LaunchedEffect(current) {
        if(list.layoutInfo.visibleItemsInfo.none { it.index==pos }) list.scrollToItem(pos)
    }
    Surface(Modifier.fillMaxHeight().width(108.dp),shadowElevation=4.dp) {
        Column(horizontalAlignment=Alignment.CenterHorizontally) {
            TextButton(close) { Text("收起缩略图",fontSize=12.sp) }
            LazyColumn(state=list,modifier=Modifier.fillMaxWidth()) {
                items(s.plan.order,key={ it }) { n ->
                    val bitmap by produceState<Result<Bitmap>?>(null,previews,n) {
                        value=try { Result.success(previews.get(n)) }
                        catch(e:CancellationException) { throw e }
                        catch(e:Exception) { Result.failure(e) }
                    }
                    val active=n==current
                    Column(Modifier.fillMaxWidth().semantics { selected=active }
                        .background(if(active) colors.primaryContainer else colors.surface)
                        .clickable { s.seek(n) }.padding(7.dp),horizontalAlignment=Alignment.CenterHorizontally) {
                        Box(Modifier.fillMaxWidth().height(100.dp),contentAlignment=Alignment.Center) {
                            val image=bitmap?.getOrNull()
                            when {
                                image!=null -> Image(image.asImageBitmap(),"第 ${s.number(n)} 页缩略图",Modifier.fillMaxSize())
                                bitmap==null -> CircularProgressIndicator(Modifier.size(18.dp),strokeWidth=2.dp)
                                else -> Text("预览失败",fontSize=12.sp)
                            }
                        }
                        Text("${s.number(n)}",fontSize=13.sp,color=if(active) colors.onPrimaryContainer else colors.onSurface)
                    }
                }
            }
        }
    }
}

@Composable internal fun PageMarks(s:Session,close:()->Unit) {
    var failed by remember(s) { mutableStateOf(false) }
    val marks by remember(s) { s.marks.catch { failed=true } }.collectAsStateWithLifecycle(initialValue=null)
    val state by s.state.collectAsStateWithLifecycle()
    val ready=!failed && state.error==null && !s.penDown && s.pose!=null && marks!=null
    var archived by remember { mutableStateOf(false) }
    var edit by remember { mutableStateOf<PdfMark?>(null) }
    var remove by remember { mutableStateOf<PdfMark?>(null) }
    edit?.let { item ->
        NameDialog(if(item.name=="第 ${s.number(item.page)} 页" && marks.orEmpty().none { it.id==item.id })
            "添加页面书签" else "重命名书签",item.name,{edit=null}) { s.putMark(item.copy(name=it)) }
        return
    }
    remove?.let { item ->
        AlertDialog(onDismissRequest={remove=null},title={Text("删除「${item.name}」？")},
            text={Text("原文和批注会保留。")},
            confirmButton={TextButton({s.removeMark(item);remove=null}) { Text("删除",color=colors.error) }},
            dismissButton={TextButton({remove=null}) { Text("取消") }})
        return
    }
    AlertDialog(onDismissRequest=close,title={Text("页面书签")},text={
        Column {
            Row(Modifier.horizontalScroll(rememberScrollState())) {
                FilterChip(!archived,{archived=false},{Text("收藏")})
                Spacer(Modifier.width(8.dp))
                FilterChip(archived,{archived=true},{Text("已归档")})
                TextButton({
                    archived=false
                    edit=PdfMark(s.doc.id,s.page,"第 ${s.number(s.page)} 页",s.index.paper(s.page).original(requireNotNull(s.pose)))
                },enabled=ready && s.index[s.page]!=null) { Text("添加本页") }
            }
            val list=marks.orEmpty().filter { it.archived==archived }
            when {
                failed || state.error!=null -> Text("书签读写异常，请关闭后重试",color=colors.error)
                marks==null -> LinearProgressIndicator()
                list.isEmpty() -> Text(if(archived) "还没有归档的页面书签" else "添加本页可保存阅读位置与缩放。")
                else -> LazyColumn(Modifier.heightIn(max=350.dp)) {
                    items(list,key={it.id}) { item ->
                        Column(Modifier.fillMaxWidth().clickable(enabled=ready) {
                            s.seek(item.page,item.pose)
                            close()
                        }.padding(top=10.dp)) {
                            Text(item.name,maxLines=2,overflow=TextOverflow.Ellipsis)
                            Text("第 ${s.number(item.page)} 页  ·  ${(item.pose.zoom*100).roundToInt()}%",fontSize=12.sp,color=colors.primary)
                        }
                        Row(Modifier.horizontalScroll(rememberScrollState())) {
                            TextButton({edit=item},enabled=ready) { Text("改名") }
                            TextButton({s.putMark(item.copy(archived=!archived))},enabled=ready) {
                                Text(if(archived) "取消归档" else "归档")
                            }
                            TextButton({remove=item},enabled=ready) { Text("删除",color=colors.error) }
                        }
                        HorizontalDivider()
                    }
                }
            }
        }
    },confirmButton={TextButton(close) { Text("完成") }})
}
