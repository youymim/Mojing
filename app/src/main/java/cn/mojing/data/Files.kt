package cn.mojing.data

import android.content.Context
import android.graphics.pdf.PdfRenderer
import android.net.Uri
import android.os.ParcelFileDescriptor
import android.provider.OpenableColumns
import androidx.datastore.preferences.core.*
import androidx.datastore.preferences.preferencesDataStore
import java.io.*
import java.security.MessageDigest
import kotlinx.coroutines.*
import kotlinx.coroutines.flow.*

private val Context.preferences by preferencesDataStore("workspace")
enum class Theme { LIGHT, NIGHT, WARM }
data class Options(val theme:Theme=Theme.LIGHT,val finger:Boolean=false,val grid:Boolean=true,
                   val last:String="",val smooth:Float=.32f,val companionId:String="",
                   val backup:BackupLocation=BackupLocation(),val gestures:Boolean=true,val recognize:Boolean=false,
                   val tools:ToolKit=ToolKit(),val fastInk:Boolean=true)
class PreferencesStore(private val context:Context) {
    private val tools=stringPreferencesKey("editor_tools")
    suspend fun tools(update:(ToolKit)->ToolKit) {
        context.preferences.edit { p->p[tools]=update(ToolKit.decode(p[tools])).encode() }
    }
    private val theme = stringPreferencesKey("theme")
    private val fastInk=booleanPreferencesKey("fast_ink")
    suspend fun fastInk(on:Boolean) { context.preferences.edit { it[fastInk]=on } }
    private val finger = booleanPreferencesKey("finger")
    private val recognize=booleanPreferencesKey("hold_shapes")
    private val gestures = booleanPreferencesKey("finger_shortcuts")
    private val grid = booleanPreferencesKey("grid")
    private val last = stringPreferencesKey("last")
    private val partner = stringPreferencesKey("partner")
    private val smooth = floatPreferencesKey("smooth")
    private val tree = stringPreferencesKey("backup_tree")
    private val hours=intPreferencesKey("backup_hours")
    private val keep=intPreferencesKey("backup_keep")
    private val increments=booleanPreferencesKey("backup_increments")
    private val owner=stringPreferencesKey("backup_owner")
    private val verified = longPreferencesKey("backup_verified")
    suspend fun backup(folder:BackupLocation) {
        context.preferences.edit {
            it[tree]=folder.tree
            it[verified]=folder.verifiedAt
            it[hours]=folder.hours
            it[keep]=folder.keep
            it[increments]=folder.incremental
            it[owner]=folder.owner
        }
    }
    val options = context.preferences.data.map { p ->
        Options(Theme.entries.find { it.name==p[theme] } ?: Theme.LIGHT,
            p[finger] ?: false,p[grid] ?: true,p[last].orEmpty(),p[smooth] ?: .32f,p[partner].orEmpty(),
            BackupLocation(p[tree].orEmpty(),p[verified] ?: 0L,p[hours] ?: 24,p[keep] ?: 0,p[increments] ?: false,p[owner].orEmpty()),p[gestures] ?: true,p[recognize] ?: false,ToolKit.decode(p[tools]),p[fastInk] ?: true)
    }
    suspend fun theme(t:Theme) { context.preferences.edit { it[theme]=t.name } }
    suspend fun finger(on:Boolean) { context.preferences.edit { it[finger]=on } }
    suspend fun recognize(on:Boolean) { context.preferences.edit { it[recognize]=on } }
    suspend fun gestures(on:Boolean) { context.preferences.edit { it[gestures]=on } }
    suspend fun grid(on:Boolean) { context.preferences.edit { it[grid]=on } }
    suspend fun last(id:String,other:String="") { context.preferences.edit { it[last]=id; it[partner]=other } }
    suspend fun smooth(v:Float) { context.preferences.edit { it[smooth]=v } }
}

fun File.openPdf():PdfRenderer {
    val fd = ParcelFileDescriptor.open(this,ParcelFileDescriptor.MODE_READ_ONLY)
    return try { PdfRenderer(fd) } catch(e:Exception) { fd.close(); throw e }
}

class Originals(private val context:Context,private val db:Catalog) {
    private val directory get() = File(context.filesDir,"originals")
    fun file(id:String) = File(directory,"$id.pdf")
    internal suspend fun import(uri:Uri,parent:String?,ask:suspend (Boolean)->String={error("请输入 PDF 打开密码")},
        inspected:(PdfInfo)->Unit={}):Document = withContext(Dispatchers.IO) {
        val resolver = context.contentResolver
        val title = runCatching {
            resolver.query(uri,arrayOf(OpenableColumns.DISPLAY_NAME),null,null,null)?.use {
                if (it.moveToFirst()) it.getString(0) else null
            }
        }.getOrNull()?.replace(Regex("(?i)\\.pdf$"),"")?.trim()?.take(160)
        val id = uid()
        check(directory.isDirectory || directory.mkdirs()) { "无法创建文档目录" }
        val tmp = File(directory,"$id.part")
        val target = file(id)
        val digest = MessageDigest.getInstance("SHA-256")
        try {
            val input = resolver.openInputStream(uri) ?: throw IOException("无法读取所选文件")
            input.use {
                FileOutputStream(tmp).use { out ->
                    val buf = ByteArray(128*1024)
                    while (true) {
                        ensureActive()
                        val n = input.read(buf)
                        if (n<0) break
                        if (directory.usableSpace < n+8L*1024*1024) throw IOException("空间不足，请先清理存储")
                        digest.update(buf,0,n)
                        out.write(buf,0,n)
                    }
                    out.fd.sync()
                }
            }
            val info=inspectPdf(context,tmp,ask)
            inspected(info)
            val count = if(info.access!=null) info.count else tmp.openPdf().use { pdf ->
                require(pdf.pageCount>0) { "文档没有可读页面" }
                pdf.openPage(0).use { require(it.width>0 && it.height>0) }
                pdf.pageCount
            }
            val doc = Document(id,title?.ifBlank { null } ?: "导入的文档",Kind.PDF,parent,count,
                sha256=digest.digest().joinToString("") { "%02x".format(it) })
            withContext(NonCancellable) {
                check(!target.exists() && tmp.renameTo(target)) { "保存原件失败" }
                try { db.create(doc) } catch(e:Exception) { target.delete(); throw e }
            }
            doc
        } finally { tmp.delete() }
    }
}
