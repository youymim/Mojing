package cn.mojing.ui

import androidx.compose.foundation.*
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.*
import androidx.compose.foundation.text.KeyboardActions
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.foundation.text.selection.SelectionContainer
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.ui.*
import androidx.compose.ui.platform.*
import androidx.compose.ui.text.*
import androidx.compose.ui.text.input.ImeAction
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.*
import cn.mojing.data.*
import cn.mojing.editor.Session
import cn.mojing.editor.shortReason
import kotlinx.coroutines.CancellationException

@Composable internal fun TextReader(s:Session,close:()->Unit,jump:(List<TextMatch>,Int)->Unit) {
    val context=LocalContext.current.applicationContext
    val clipboard=LocalClipboardManager.current
    val focus=LocalFocusManager.current
    var input by rememberSaveable { mutableStateOf("") }
    var query by rememberSaveable { mutableStateOf("") }
    var copied by remember(query) { mutableStateOf(false) }
    var result by remember(query) { mutableStateOf<TextResult?>(null) }
    var error by remember(query) { mutableStateOf<String?>(null) }
    var scanned by remember(query) { mutableIntStateOf(0) }
    val request=query
    LaunchedEffect(request,s) {
        try {
            result=PdfText(context,plan=s.plan).read(requireNotNull(s.pdf),s.page,request) { scanned=it }
        } catch(e:CancellationException) { throw e }
        catch(e:Exception) { error="读取文字失败。"+e.shortReason() }
        catch(e:LinkageError) { error="文档使用了暂不支持的 PDF 特性" }
    }
    fun search() { focus.clearFocus(); query=input.trim() }
    val found=result
    AlertDialog(onDismissRequest=close,title={Text("PDF 文字")},text={
        Column {
            Row(verticalAlignment=Alignment.CenterVertically) {
                OutlinedTextField(input,{input=it.take(100)},Modifier.weight(1f),singleLine=true,
                    placeholder={Text("查找全文")},shape=shape,
                    keyboardOptions=KeyboardOptions(imeAction=ImeAction.Search),
                    keyboardActions=KeyboardActions(onSearch={search()}))
                TextButton({search()},enabled=input.isNotBlank()) { Text("查找") }
            }
            Row(verticalAlignment=Alignment.CenterVertically) {
                TextButton({input="";query="";focus.clearFocus()}) { Text("本页文字 · 第 ${s.number(s.page)} 页") }
                if(query.isEmpty() && !found?.pageText.isNullOrBlank()) {
                    Spacer(Modifier.weight(1f))
                    TextButton({
                        clipboard.setText(AnnotatedString(found!!.pageText))
                        copied=true
                    }) { Text(if(copied) "已复制" else "复制本页") }
                }
            }
            found?.warning?.let { Text(it,color=colors.error) }
            when {
                error!=null -> Text(error!!,color=colors.error)
                found==null -> {
                    LinearProgressIndicator(Modifier.fillMaxWidth())
                    Text(if(request.isBlank()) "正在提取本页文字…" else "正在查找  $scanned / ${s.doc.pages} 页")
                }
                request.isEmpty() -> {
                    if(found.pageText.isNotEmpty()) key(s.page) {
                        SelectionContainer {
                            Text(found.pageText,Modifier.heightIn(max=340.dp).verticalScroll(rememberScrollState()),
                                fontSize=16.sp,lineHeight=25.sp)
                        }
                    }
                }
                found.matches.isEmpty() -> Text("未在文字层中找到「$request」。扫描件尚不支持识别。")
                else -> {
                    Text(if(found.truncated) "仅列出前 200 个匹配处，请缩短查找范围" else "找到 ${found.matches.size} 个匹配处",
                        color=colors.onSurfaceVariant,fontSize=13.sp)
                    LazyColumn(Modifier.heightIn(max=340.dp)) {
                        itemsIndexed(found.matches) { index,m ->
                            Column(Modifier.fillMaxWidth().clickable { close(); jump(found.matches,index) }.padding(vertical=10.dp)) {
                                Text("第 ${s.number(m.page)} 页",fontWeight=FontWeight.SemiBold,color=colors.primary)
                                val start=m.snippet.indexOf(request,ignoreCase=true)
                                Text(buildAnnotatedString {
                                    append(m.snippet)
                                    if(start>=0) addStyle(SpanStyle(background=colors.primaryContainer,
                                        color=colors.onPrimaryContainer),start,start+request.length)
                                })
                            }
                            HorizontalDivider()
                        }
                    }
                }
            }
        }
    },confirmButton={TextButton(close) { Text("关闭") }})
}
