package cn.mojing.ui

import android.net.Uri
import android.content.Context
import android.content.Intent
import android.provider.DocumentsContract
import androidx.activity.compose.*
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.*
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.grid.*
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.BasicTextField
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.ui.*
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.*
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.*
import androidx.compose.ui.window.Dialog
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import cn.mojing.*
import cn.mojing.R
import cn.mojing.data.*
import java.text.SimpleDateFormat
import java.util.*

private val Kind.symbol get()=when(this) { Kind.PDF->Glyph.PDF; Kind.BOARD->Glyph.BOARD; Kind.NOTE->Glyph.NOTE }
internal val Document.displayKind get()=when {
    template!=null -> "多页笔记"
    kind==Kind.PDF -> "PDF"
    kind==Kind.BOARD -> "无限画布"
    else -> "自由笔记"
}
private val Kind.hue get()=when(this) {
    Kind.PDF->Color(0xffb45545); Kind.BOARD->Color(0xff38786c); Kind.NOTE->Color(0xff426a97)
}

@Composable private fun NavRow(g:Glyph,title:String,chosen:Boolean=false,click:()->Unit) {
    Row(Modifier.fillMaxWidth().heightIn(min=48.dp).clip(shape).background(if (chosen) colors.primaryContainer else Color.Transparent)
        .clickable(onClick=click).padding(horizontal=14.dp,vertical=12.dp),
        verticalAlignment=Alignment.CenterVertically,horizontalArrangement=Arrangement.spacedBy(12.dp)) {
        val fg=if(chosen) colors.onPrimaryContainer else colors.onSurfaceVariant
        Mark(g,fg,19.dp)
        Text(title,color=fg,maxLines=1,overflow=TextOverflow.Ellipsis,fontSize=15.sp,
            fontWeight=if(chosen) FontWeight.SemiBold else FontWeight.Normal)
    }
}
@Composable private fun Action(label:String,icon:Glyph,primary:Boolean=false,go:()->Unit) {
    Surface(onClick=go,shape=shape,color=if (primary) colors.primary else colors.surface,
        contentColor=if(primary) colors.onPrimary else colors.onSurface,
        border=if (primary) null else BorderStroke(1.dp,colors.outlineVariant)) {
        Row(Modifier.heightIn(min=48.dp).padding(horizontal=15.dp,vertical=12.dp),verticalAlignment=Alignment.CenterVertically,
            horizontalArrangement=Arrangement.spacedBy(8.dp)) { Mark(icon,size=18.dp); Text(label,fontSize=14.sp) }
    }
}

private class LocalBackupDirectory:ActivityResultContracts.OpenDocumentTree() {
    override fun createIntent(context:Context,input:Uri?):Intent =
        super.createIntent(context,input).putExtra(Intent.EXTRA_LOCAL_ONLY,true)
}

@Composable private fun BackupDialog(vm:Workspace,settings:BackupLocation,dismiss:()->Unit,select:()->Unit,
                                     backup:()->Unit,disable:()->Unit) {
    val enabled=settings.tree.isNotBlank()
    var points by remember { mutableStateOf(false) }
    if(points) { RestorePoints(vm) { points=false };return }
    AlertDialog(onDismissRequest=dismiss,title={Text("本地自动备份")},text={
        Column(Modifier.verticalScroll(rememberScrollState()),verticalArrangement=Arrangement.spacedBy(12.dp)) {
            if(enabled) {
                val folder=runCatching { DocumentsContract.getTreeDocumentId(Uri.parse(settings.tree)) }
                    .getOrDefault("已选择本地文件夹")
                Text(folder,fontWeight=FontWeight.SemiBold,color=colors.primary)
                Text(if(settings.verifiedAt==0L) "此目录还没有已校验的备份" else
                    "上次校验通过  "+SimpleDateFormat("yyyy-MM-dd HH:mm",Locale.CHINA).format(Date(settings.verifiedAt)))
            }
            Text("从编辑器返回资料库时检查是否到期。普通库备份含原件、回收站和历史，不含加密文件夹。文件未经加密，请选择安全目录。")
            if(enabled) {
                Row(Modifier.horizontalScroll(rememberScrollState())) {
                    for((n,label) in listOf(1 to "每小时",6 to "6 小时",24 to "每日",168 to "每周"))
                        FilterChip(settings.hours==n,{vm.retention(n,settings.keep,settings.incremental)},{Text(label)})
                }
                Row(Modifier.horizontalScroll(rememberScrollState())) {
                    listOf(0,3,7,14,30).forEach { n->
                        FilterChip(settings.keep==n,{vm.retention(settings.hours,n,settings.incremental)},
                            {Text(if(n==0) "全部保留" else "留 "+n+" 份")})
                    }
                }
                Row(verticalAlignment=Alignment.CenterVertically) {
                    Text("全量之间使用增量",Modifier.weight(1f))
                    Switch(settings.incremental,{vm.retention(settings.hours,settings.keep,it)})
                }
                Text("仅轮换本机在当前目录新建的备份。校验通过后清理超出份数的旧文件，仍需依赖的全量包继续保留。迁移时请复制整组文件。",style=MaterialTheme.typography.bodySmall)
                TextButton({points=true}) { Text("按恢复点校验并恢复") }
            }
            if(enabled) {
                TextButton(select) { Text("更换文件夹") }
                TextButton(disable) { Text("关闭自动备份",color=colors.error) }
            }
        }
    },confirmButton={
        TextButton(if(enabled) backup else select) { Text(if(enabled) "立即备份" else "选择本地文件夹") }
    },dismissButton={TextButton(dismiss){Text("返回")}})
}

@Composable fun Home(vm:Workspace,options:Options) {
    val totals by vm.pageTotals.collectAsStateWithLifecycle()
    val documents by vm.documents.collectAsStateWithLifecycle()
    val allFolders by vm.folders.collectAsStateWithLifecycle()
    val folders=remember(allFolders) { allFolders.filterNot { it.trash } }
    var sorting by rememberSaveable { mutableIntStateOf(0) }
    var sortMenu by remember { mutableStateOf(false) }
    val tags by vm.tags.collectAsStateWithLifecycle()
    val links by vm.links.collectAsStateWithLifecycle()
    var section by rememberSaveable { mutableStateOf("recent") }
    var search by rememberSaveable { mutableStateOf("") }
    var chosen by rememberSaveable(section,search) { mutableStateOf(arrayListOf<String>()) }
    var dialog by rememberSaveable { mutableStateOf("") }
    var currentId by rememberSaveable { mutableStateOf("") }
    val current=documents.find { it.id==currentId }
    val folder=folders.find { it.id==section }
    val tag=tags.find { it.id==section }
    val launcher=rememberLauncherForActivityResult(ActivityResultContracts.OpenDocument()) {
        if(it!=null) vm.import(it,folder?.id)
    }
    var exportId by rememberSaveable { mutableStateOf<String?>(null) }
    var editable by rememberSaveable { mutableStateOf(false) }
    val pdfCopy=rememberLauncherForActivityResult(ActivityResultContracts.CreateDocument("application/pdf")) { uri ->
        if(uri!=null) exportId?.let { vm.annotatedPdf(uri,it,editable) }
    }
    val archive=rememberLauncherForActivityResult(ActivityResultContracts.CreateDocument("application/octet-stream")) { uri ->
        if(uri!=null) vm.backup(uri,exportId)
    }
    val backupTree=rememberLauncherForActivityResult(remember { LocalBackupDirectory() }) { uri ->
        if(uri!=null) vm.setBackupFolder(uri)
    }
    val restore=rememberLauncherForActivityResult(ActivityResultContracts.OpenDocument()) { uri ->
        if(uri!=null) vm.restore(uri)
    }
    val title=when(section) {
        "favorite"->"我的收藏"
        "trash"->"回收站"
        "root"->"根目录"
        "all"->"全部笔记"
        else->folder?.name ?: tag?.let { "# "+it.name } ?: "最近打开"
    }
    val list=remember(documents,links,section,search,folders,tags,sorting) {
        val ids=links.filter { it.tag==section }.mapTo(hashSetOf()){it.doc}
        val matches=documents.filter { d ->
            d.trash==(section=="trash") && d.name.contains(search.trim(),true) && when {
                section=="favorite"->d.favorite
                tag!=null->d.id in ids
                folder!=null->d.folder==folder.id
                section=="root"->d.folder==null
                else->true
            }
        }
        when(sorting) {
            1 -> matches.sortedWith(compareByDescending<Document> { it.pinned }.thenBy { it.name.lowercase() })
            2 -> matches.sortedWith(compareByDescending<Document> { it.pinned }.thenBy { it.displayKind })
            else -> matches
        }
    }
    BoxWithConstraints(Modifier.fillMaxSize()) {
        val wide=maxWidth>=780.dp
        val short=maxHeight<500.dp
        var nav by rememberSaveable(wide) { mutableStateOf(wide) }
        var themes by remember { mutableStateOf(false) }
        fun select(id:String) { section=id; search=""; if(!wide) nav=false }
        BackHandler((nav && !wide) || section!="recent" || search.isNotEmpty()) {
            if(nav && !wide) nav=false else if(search.isNotEmpty()) search=""
            else select(folder?.parent ?: if(folder==null) "recent" else "root")
        }
        BackHandler(chosen.isNotEmpty()) { chosen=arrayListOf() }
        val rail:@Composable ()->Unit = {
            Surface(Modifier.width(232.dp).fillMaxHeight(),color=colors.surface) {
                Column(Modifier.verticalScroll(rememberScrollState()).padding(14.dp)) {
                    Row(Modifier.height(65.dp).padding(start=12.dp),verticalAlignment=Alignment.CenterVertically) {
                        Image(painterResource(R.drawable.logo),null,Modifier.size(33.dp))
                        Spacer(Modifier.width(12.dp))
                        Text("墨境",fontSize=22.sp,letterSpacing=2.sp,fontWeight=FontWeight.Bold)
                        Spacer(Modifier.weight(1f))
                        Tool(Glyph.CLOSE,"收起导航") { nav=false }
                    }
                    Spacer(Modifier.height(12.dp))
                    NavRow(Glyph.HOME,"最近打开",section=="recent"){ select("recent") }
                    NavRow(Glyph.NOTE,"全部笔记",section=="all"){select("all")}
                    NavRow(Glyph.STAR,"我的收藏",section=="favorite"){ select("favorite") }
                    NavRow(Glyph.TRASH,"回收站",section=="trash"){ select("trash") }
                    HorizontalDivider(Modifier.padding(vertical=16.dp))
                    Row(verticalAlignment=Alignment.CenterVertically) {
                        Text("文件夹",Modifier.weight(1f).padding(start=12.dp),fontSize=13.sp,color=colors.onSurfaceVariant)
                        Tool(Glyph.PLUS,"新建文件夹"){dialog="新建文件夹"}
                    }
                    NavRow(Glyph.FOLDER,"根目录",section=="root"){select("root")}
                    folders.filter { it.parent==null }.forEach { f ->
                        NavRow(Glyph.FOLDER,f.name,f.id==section){select(f.id)}
                    }
                    Spacer(Modifier.height(12.dp))
                    Row(verticalAlignment=Alignment.CenterVertically) {
                        Text("标签",Modifier.weight(1f).padding(start=12.dp),fontSize=13.sp,color=colors.onSurfaceVariant)
                        Tool(Glyph.PLUS,"新建标签"){dialog="新建标签"}
                    }
                    tags.forEach { t -> NavRow(Glyph.TAG,t.name,t.id==section){select(t.id)} }
                }
            }
        }
        Row(Modifier.fillMaxSize()) {
            if (nav && wide) { rail(); VerticalDivider() }
            Column(Modifier.weight(1f).padding(horizontal=if(wide) 28.dp else 12.dp)) {
                Row(Modifier.fillMaxWidth().heightIn(min=if(short) 52.dp else 72.dp),verticalAlignment=Alignment.CenterVertically) {
                    Tool(Glyph.MENU,"文件导航") { nav=!nav }
                    Spacer(Modifier.width(10.dp))
                    Row(Modifier.weight(1f).clip(shape).background(colors.surface)
                        .border(1.dp,colors.outlineVariant,shape).heightIn(min=48.dp).padding(horizontal=14.dp),
                        verticalAlignment=Alignment.CenterVertically) {
                        Mark(Glyph.SEARCH,colors.onSurfaceVariant,18.dp)
                        Spacer(Modifier.width(10.dp))
                        BasicTextField(search,{search=it},Modifier.weight(1f),singleLine=true,
                            textStyle=TextStyle(color=colors.onSurface,fontSize=15.sp),cursorBrush=SolidColor(colors.primary)) {
                            if (search.isEmpty()) Text("搜索当前列表",color=colors.onSurfaceVariant,fontSize=15.sp)
                            it()
                        }
                        if(search.isNotEmpty()) Tool(Glyph.CLOSE,"清除搜索"){search=""}
                    }
                    Spacer(Modifier.width(10.dp))
                    Box {
                        Tool(Glyph.SETTINGS,"主题与备份"){themes=true}
                        DropdownMenu(themes,{themes=false}) {
                            Entry("离线识别与全文搜索"){themes=false;dialog="离线识别"}
                            Entry("错题本"){themes=false;dialog="错题本"}
                            Entry("书写与性能"){themes=false;dialog="书写与性能"}
                            Entry("加密文件夹"){themes=false;dialog="加密文件夹"}
                            Entry("口令加密备份"){themes=false;dialog="口令加密备份"}
                            Entry("恢复口令备份"){themes=false;dialog="恢复口令备份"}
                            Entry("备份资料库"){themes=false; dialog="备份资料库"}
                            Entry("本地自动备份"+if(options.backup.tree.isNotBlank()) " · 已开启" else "") {
                                themes=false; dialog="本地自动备份"
                            }
                            Entry("恢复备份或导入工程"){themes=false; dialog="恢复备份或导入工程"}
                            HorizontalDivider()
                            listOf("浅色","深色","护眼米黄").forEachIndexed { n,label ->
                                Entry((if (options.theme.ordinal==n) "✓  " else "")+label) {
                                    vm.theme(Theme.entries[n]); themes=false
                                }
                            }
                        }
                    }
                }
                if(section!="trash") Row(Modifier.horizontalScroll(rememberScrollState()),
                    horizontalArrangement=Arrangement.spacedBy(10.dp)) {
                    Action("新建笔记",Glyph.NOTE,true){dialog="新建笔记"}
                    Action("无限画布",Glyph.BOARD){dialog="无限画布"}
                    Action("导入 PDF",Glyph.PDF){launcher.launch(arrayOf("application/pdf"))}
                }
                Spacer(Modifier.height(if(short) 4.dp else 16.dp))
                Row(verticalAlignment=Alignment.CenterVertically) {
                    if (folder!=null) Tool(Glyph.BACK,"上级目录"){select(folder.parent ?: "root")}
                    Text(title,Modifier.weight(1f),fontSize=23.sp,fontWeight=FontWeight.SemiBold,
                        maxLines=1,overflow=TextOverflow.Ellipsis)
                    if(folder!=null) TrashFolderButton(vm,folder) { select(folder.parent ?: "root") }
                    if(folder!=null || section=="root") Tool(Glyph.PLUS,"新建子文件夹"){dialog="新建文件夹"}
                    Text("${list.size} 份",color=colors.onSurfaceVariant,fontSize=13.sp)
                    Box {
                        Tool(Glyph.SORT,"排序"){ sortMenu=true }
                        DropdownMenu(sortMenu,{sortMenu=false}) {
                            listOf("最近打开","按名称","按类型").forEachIndexed { i,label ->
                                Entry((if(sorting==i) "✓ " else "")+label) { sorting=i;sortMenu=false }
                            }
                        }
                    }
                    Tool(if(options.grid) Glyph.LIST else Glyph.GRID,"切换列表或网格"){vm.grid(!options.grid)}
                }
                val ids=remember(chosen) { chosen.toSet() }
                LibrarySelection(vm,list.filter { it.id in ids },folders,tags,
                    { chosen=ArrayList(list.map { it.id }) },{chosen=arrayListOf()})
                TrashActions(vm,section=="trash",list.filter { it.id in ids },allFolders,documents) { chosen=arrayListOf() }
                Spacer(Modifier.height(8.dp))
                val subs=if(section=="root" || folder!=null) folders.filter { it.parent==folder?.id } else emptyList()
                if (list.isEmpty() && subs.isEmpty()) {
                    Column(Modifier.fillMaxWidth().weight(1f),horizontalAlignment=Alignment.CenterHorizontally,
                        verticalArrangement=Arrangement.Center) {
                        Mark(if(section=="trash") Glyph.TRASH else Glyph.NOTE,colors.primary,42.dp)
                        Spacer(Modifier.height(18.dp))
                        Text(when {
                            search.isNotBlank()->"没有匹配的文件"
                            section=="trash"->if(allFolders.any { it.trash }) "没有单独的文件" else "回收站为空"
                            section=="recent"->"从第一份笔记开始"
                            else->"这里还没有文件"
                        },fontSize=19.sp,fontWeight=FontWeight.Medium)
                        if (section=="recent" && search.isBlank())
                            Text("按页书写选笔记，自由铺开思路选无限画布",Modifier.padding(top=8.dp),color=colors.onSurfaceVariant,fontSize=14.sp)
                    }
                } else LazyVerticalGrid(if(options.grid) GridCells.Adaptive(218.dp) else GridCells.Fixed(1),
                    Modifier.weight(1f),contentPadding=PaddingValues(bottom=26.dp),
                    horizontalArrangement=Arrangement.spacedBy(12.dp),verticalArrangement=Arrangement.spacedBy(10.dp)) {
                    items(subs,key={it.id}) { f ->
                        Surface(shape=shape){ NavRow(Glyph.FOLDER,f.name){select(f.id)} }
                    }
                    items(list,key={it.id}) { d ->
                        DocumentItem(vm,d,options.grid,totals[d.id] ?: d.pages,chosen.isNotEmpty(),d.id in ids,{
                            chosen=ArrayList(if(d.id in ids) chosen-d.id else chosen+d.id)
                        }) { currentId=d.id; dialog=it }
                    }
                }
            }
        }
        if(nav && !wide) {
            Box(Modifier.fillMaxSize().background(Color.Black.copy(.24f)).clickable { nav=false })
            rail()
        }
        val dismiss={dialog=""}
        when(dialog) {
            ""->Unit
            "本地自动备份" -> BackupDialog(vm,options.backup,dismiss,
                select={ dismiss(); backupTree.launch(null) },
                backup={ dismiss(); vm.backupNow() },
                disable={ dismiss(); vm.setBackupFolder(null) })
            "离线识别" -> IndexDialog(vm,null,dismiss)
            "错题本" -> QuestionBook(vm,null,dismiss)
            "书写与性能" -> PerformanceDialog(vm,options.fastInk,dismiss)
            "加密文件夹" -> PrivatePanel(vm,documents,folders,dismiss)
            "口令加密备份","恢复口令备份" -> PortableDialog(vm,dialog=="恢复口令备份",dismiss)
            "历史版本" -> current?.let { HistoryDialog(vm,it,dismiss) }
            "新建笔记" -> NewNotebook(vm,folder?.id,null,dismiss)
            "另存为多页笔记" -> current?.let { NewNotebook(vm,it.folder,it,dismiss) }
            "设置封面页" -> current?.let { CoverPicker(vm,it,dismiss) }
            "导出批注 PDF" -> if(current!=null && current.kind==Kind.PDF) {
                AlertDialog(onDismissRequest=dismiss,title={Text("导出批注 PDF")},text={
                    Column {
                        Text("按当前页序另存。裁切不是脱敏。原件与签名保持不变，签名文件不生成修改副本。")
                        Row(verticalAlignment=Alignment.CenterVertically) {
                            RadioButton(!editable,{editable=false})
                            Text("合并保真副本")
                        }
                        Row(verticalAlignment=Alignment.CenterVertically) {
                            RadioButton(editable,{editable=true})
                            Text("标准可编辑批注")
                        }
                        Text(if(editable) "手写与文字标记、文本框、便签可编辑，图片作为图章，便签点开看正文。编辑后笔锋及字体可能变化。图形、切割轮廓和连线请用合并模式。"
                            else "将可见笔迹和图片写入页面。关联画布、已移除页和历史请用「导出工程」保留。",fontSize=13.sp)
                    }
                },confirmButton={TextButton({
                    exportId=current.id
                    pdfCopy.launch(current.name.replace('/','-')+"-批注.pdf")
                    dismiss()
                }) { Text("另存副本") }},dismissButton={ TextButton(dismiss) { Text("取消") } })
            }
            "导出工程","备份资料库","恢复备份或导入工程" -> {
                val importing=dialog=="恢复备份或导入工程"
                val project=dialog=="导出工程"
                AlertDialog(onDismissRequest=dismiss,title={Text(dialog)},text={
                    Text(when {
                        importing->"选择可信的 .mojing 文件。文档将作为副本恢复到新文件夹，已有文档保留，同名标签合并。"
                        project->"包含当前笔记、所有相连的 PDF 和画布、摘录与历史，可能含已移入回收站的关联文档。文件未加密，请保存在安全位置。"
                        else->"包含所有本地文档、原始 PDF、笔迹、历史、文件夹、标签与回收站。文件未加密，请保存在安全位置。"
                    })
                },confirmButton={TextButton({
                    if(importing) restore.launch(arrayOf("*/*"))
                    else {
                        exportId=if(project) currentId else null
                        val stamp=SimpleDateFormat("yyyyMMdd-HHmmss",Locale.CHINA).format(Date())
                        archive.launch((if(project) "墨境工程" else "墨境资料库")+"-$stamp.mojing")
                    }
                    dismiss()
                }){Text(if(importing) "选择文件" else "选择保存位置")}},dismissButton={TextButton(dismiss){Text("取消")}})
            }
            "移动到","管理标签" -> if(current!=null) {
                AlertDialog(onDismissRequest=dismiss,title={Text(dialog)},text={
                    Column(Modifier.verticalScroll(rememberScrollState())) {
                        if(dialog=="移动到") {
                            NavRow(Glyph.FOLDER,"根目录",current.folder==null){vm.move(current,null);dismiss()}
                            folders.forEach { f ->
                                val parent=folders.find { it.id==f.parent }?.name
                                NavRow(Glyph.FOLDER,if(parent==null) f.name else "$parent / ${f.name}",current.folder==f.id) {
                                    vm.move(current,f.id); dismiss()
                                }
                            }
                        } else {
                            tags.forEach { t ->
                                val m=Membership(current.id,t.id)
                                NavRow(if (m in links) Glyph.CHECK else Glyph.TAG,t.name,m in links) {
                                    vm.assign(m,m !in links)
                                }
                            }
                            TextButton({dialog="新建标签"}) { Text("新建标签") }
                        }
                    }
                },confirmButton={TextButton(dismiss){Text("完成")}})
            }
            else -> NameDialog(dialog,if(dialog=="重命名") current?.name.orEmpty() else "",dismiss) { name ->
                when(dialog) {
                    "重命名" -> current?.let { vm.rename(it,name) }
                    "无限画布" -> vm.create(name,Kind.BOARD,folder?.id)
                    "新建文件夹" -> vm.folder(name,folder?.id)
                    "新建标签" -> vm.tag(name)
                }
            }
        }
    }
}

@OptIn(ExperimentalFoundationApi::class)
@Composable private fun DocumentItem(vm:Workspace,d:Document,grid:Boolean,visiblePages:Int,
    selecting:Boolean,checked:Boolean,toggle:()->Unit,action:(String)->Unit) {
    var more by remember { mutableStateOf(false) }
    val date=remember(d.access){ SimpleDateFormat("MM 月 dd 日  HH:mm",Locale.CHINA).format(Date(d.access)) }
    Surface(shape=shape,color=if(checked) colors.primaryContainer else colors.surface,
        border=BorderStroke(1.dp,if(checked) colors.primary else colors.outlineVariant)) {
        Column(Modifier.combinedClickable(onClick={if(selecting) toggle() else if(d.trash) more=true else vm.open(d)},
            onLongClickLabel="多选",onLongClick=toggle).padding(horizontal=14.dp,vertical=10.dp)) {
            if(grid) LibraryImage(vm,d,Modifier.fillMaxWidth().height(106.dp)) { Mark(if(d.template!=null) Glyph.NOTE else d.kind.symbol,if(d.template!=null) Kind.NOTE.hue else d.kind.hue) }
            Row(verticalAlignment=Alignment.CenterVertically) {
                if(!grid) LibraryImage(vm,d,Modifier.size(44.dp)) {
                    Mark(if(d.template!=null) Glyph.NOTE else d.kind.symbol,if(d.template!=null) Kind.NOTE.hue else d.kind.hue)
                }
                Spacer(Modifier.width(10.dp))
                Text(if (grid) {
                    d.displayKind+if(d.kind==Kind.PDF) "  ·  $visiblePages 页" else ""
                } else d.name,Modifier.weight(1f),color=if(grid) colors.onSurfaceVariant else colors.onSurface,
                    fontSize=if(grid) 13.sp else 16.sp,maxLines=1,overflow=TextOverflow.Ellipsis)
                if (d.pinned) Mark(Glyph.PIN,colors.primary,17.dp)
                if (d.favorite) Mark(Glyph.STAR,Color(0xffc28a28),18.dp)
                if(selecting) Checkbox(checked,{toggle()}) else Box {
                    Tool(Glyph.MORE,"文件操作"){more=true}
                    DropdownMenu(more,{more=false}) {
                        Entry("多选"){more=false;toggle()}
                        if(!d.trash) Entry("历史版本"){more=false;action("历史版本")}
                        if(!d.trash) {
                            Entry(if(d.favorite) "取消收藏" else "收藏"){vm.star(d);more=false}
                            Entry(if(d.pinned) "取消置顶" else "置顶"){vm.pin(d);more=false}
                            for (label in listOf("重命名","移动到","管理标签","导出工程"))
                                Entry(label){action(label);more=false}
                            if(d.kind==Kind.PDF) {
                                Entry("设置封面页"){action("设置封面页");more=false}
                                Entry(if(d.template==null) "导出批注 PDF" else "导出整本 PDF"){action("导出批注 PDF");more=false}
                            } else Entry("另存为多页笔记"){action("另存为多页笔记");more=false}
                        }
                        Entry(if(d.trash) "恢复文件" else "移入回收站"){vm.trash(d);more=false}
                        if(d.trash) PurgeEntry(vm,d){more=false}
                    }
                }
            }
            if (grid) {
                Text(d.name,Modifier.padding(top=12.dp),fontWeight=FontWeight.SemiBold,fontSize=17.sp,
                    maxLines=1,overflow=TextOverflow.Ellipsis)
                Text(date,Modifier.padding(top=5.dp,bottom=6.dp),color=colors.onSurfaceVariant,fontSize=12.sp)
            }
        }
    }
}

@Composable private fun PerformanceDialog(vm:Workspace,fast:Boolean,dismiss:()->Unit) {
    val stats=vm.performance
    var enabled by remember { mutableStateOf(stats.enabled) }
    var report by remember { mutableStateOf(stats.report()) }
    AlertDialog(onDismissRequest=dismiss,title={ Text("书写与性能") },text={
        Column(Modifier.verticalScroll(rememberScrollState())) {
            Row(verticalAlignment=Alignment.CenterVertically) {
                Text("交互时请求高刷",Modifier.weight(1f))
                Switch(fast,vm::fastInk)
            }
            Text("同分辨率最高请求 144 Hz，静止后交回系统。实际刷新取决于设备和省电设置。")
            Row(verticalAlignment=Alignment.CenterVertically) {
                Text("本次运行采样",Modifier.weight(1f))
                Switch(enabled,{ enabled=it;stats.enabled=it })
            }
            Text("开启后进入文档试写，再返回查看。仅在内存统计。绘制计时取最近输入事件至应用开始绘制，不含屏幕显示时间。")
            Spacer(Modifier.height(10.dp))
            Text(report,style=MaterialTheme.typography.bodySmall)
            TextButton({ stats.clear();report=stats.report() }) { Text("清空统计") }
        }
    },confirmButton={TextButton(dismiss) {Text("完成")}})
}
