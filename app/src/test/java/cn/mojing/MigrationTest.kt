package cn.mojing

import android.content.Context
import androidx.test.core.app.ApplicationProvider
import cn.mojing.core.*
import cn.mojing.data.*
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.runBlocking
import org.json.JSONObject
import org.junit.Assert.*
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.*

@RunWith(RobolectricTestRunner::class)
@Config(sdk=[34])
@SQLiteMode(SQLiteMode.Mode.NATIVE)
class MigrationTest {
    @Test fun openV1WithoutDeletingInk()=checkUpgrade(1)
    @Test fun openV15()=checkUpgrade(15)
    @Test fun conflictingV15RollsBack()=checkUpgrade(15,true)
    @Test fun openV14()=checkUpgrade(14)
    @Test fun conflictingV14RollsBack()=checkUpgrade(14,true)
    @Test fun openV13()=checkUpgrade(13)
    @Test fun conflictingV13RollsBack()=checkUpgrade(13,true)
    @Test fun openV12()=checkUpgrade(12)
    @Test fun conflictingV12RollsBack()=checkUpgrade(12,true)
    @Test fun openV11()=checkUpgrade(11)
    @Test fun conflictingV11RollsBack()=checkUpgrade(11,true)
    @Test fun openV10()=checkUpgrade(10)
    @Test fun conflictingV10RollsBack()=checkUpgrade(10,true)
    @Test fun openV9()=checkUpgrade(9)
    @Test fun conflictingV9RollsBack()=checkUpgrade(9,true)
    @Test fun openV8WithExcerpt()=checkUpgrade(8)
    @Test fun conflictingV8RollsBack()=checkUpgrade(8,true)
    @Test fun openV7WithoutDeletingInk()=checkUpgrade(7)
    @Test fun conflictingV7ColumnRollsBack()=checkUpgrade(7,true)
    @Test fun openV6WithoutDeletingInk()=checkUpgrade(6)
    @Test fun openV5WithoutDeletingInk()=checkUpgrade(5)
    @Test fun openV4WithoutDeletingInk()=checkUpgrade(4)

    @Test fun conflictingV6ColumnRollsBack()=checkUpgrade(6,true)
    @Test fun conflictingV5TableRollsBack()=checkUpgrade(5,true)

    private fun checkUpgrade(version:Int,conflict:Boolean=false)=runBlocking {
        val ctx=ApplicationProvider.getApplicationContext<Context>()
        val dbName=uid()
        val schema=java.io.File("schemas/cn.mojing.data.Library/$version.json").bufferedReader().use {
            JSONObject(it.readText()).getJSONObject("database")
        }
        val sample=Stroke(uid(),Tip(Pen.PENCIL,123,1f),listOf(Dot(42.0,15.0)))
        val raw=ctx.openOrCreateDatabase(dbName,0,null)
        try {
            val entities=schema.getJSONArray("entities")
            repeat(entities.length()) { index ->
                val item=entities.getJSONObject(index)
                fun sql(data:JSONObject)=raw.execSQL(data.getString("createSql").replace("\${TABLE_NAME}",item.getString("tableName")))
                sql(item)
                val indices=item.optJSONArray("indices")
                if (indices!=null) repeat(indices.length()) { sql(indices.getJSONObject(it)) }
            }
            raw.execSQL("INSERT INTO documents(id,name,kind,folder,pages,page,sha256,access,favorite,pinned,trash,paper) VALUES('book','代数','BOARD',null,1,0,null,1,0,0,0,'DOTS')")
            raw.execSQL("INSERT INTO strokes(id,doc,page,l,t,r,b,data,visible) VALUES(?,'book',0,40,12,45,20,?,1)",
                arrayOf(sample.id,InkCodec.encode(sample)))
            raw.execSQL("INSERT INTO cameras VALUES('book',0,1.5,-4.5,2.0)")
            if(version==15) {
                raw.execSQL("INSERT INTO folders VALUES('dir','收藏夹',NULL)")
                raw.execSQL("INSERT INTO BoardStyle VALUES('book',0,24,50)")
                raw.execSQL("""INSERT INTO Reference(id,a_doc,a_key,a_type,a_x,a_y,b_doc,b_key,b_type,b_x,b_y,label,wire,dx,dy)
                    VALUES ('edge','book','a','POINT',1,2,'book','b','POINT',4,8,'关联','LINE',0,0)""")
            }
            if(version==8) {
                raw.execSQL("""INSERT INTO excerpts(id,pdf,board,title,page,l,t,r,b,x,y,width,created)
                    VALUES('clip','pdf','book','教材',0,0,0,100,60,200,100,200,1)""")
                raw.execSQL("""INSERT INTO excerpts(id,pdf,board,title,page,l,t,r,b,x,y,width,created,original,content,coordinates,textHeight)
                    VALUES('text','pdf','book','教材',0,0,0,100,60,200,300,200,2,'原文','笔记','0,0,100,0,100,60,0,60',80)""")
            }
            if(conflict) raw.execSQL(if(version==15) "CREATE TABLE pending_purge (invalid TEXT)" else if(version==14) "CREATE TABLE TextBlock (invalid TEXT)" else if(version==13) "CREATE TABLE StudyItem (invalid TEXT)" else if(version==12) "ALTER TABLE documents ADD COLUMN template TEXT" else if(version==11) "CREATE TABLE pdf_pages (invalid TEXT)" else if(version==10) "CREATE TABLE Topic (invalid TEXT)" else if(version==9) "CREATE TABLE BoardStyle (invalid TEXT)" else if(version==8) "ALTER TABLE edits ADD COLUMN batch TEXT" else if(version==7) "ALTER TABLE edits ADD COLUMN cut TEXT" else if(version==6) "ALTER TABLE excerpts ADD COLUMN content TEXT" else "CREATE TABLE reading (invalid TEXT)")
            raw.version=version
        } finally { raw.close() }
        val lib=Library.open(ctx,dbName)
        try {
            if(conflict) {
                assertTrue(runCatching { lib.catalog().find("book") }.isFailure)
                ctx.openOrCreateDatabase(dbName,0,null).use { old ->
                    assertEquals(version,old.version)
                    old.rawQuery("SELECT data FROM strokes WHERE doc='book'",null).use {
                        assertTrue(it.moveToFirst())
                        assertArrayEquals(InkCodec.encode(sample),it.getBlob(0))
                    }
                    old.rawQuery(if(version==15) "SELECT name FROM pragma_table_info('folders') WHERE name='trash'" else if(version==14) "SELECT name FROM pragma_table_info('TextBlock') WHERE name='doc'" else if(version==13) "SELECT name FROM pragma_table_info('StudyItem') WHERE name='doc'" else if(version==12) "SELECT name FROM pragma_table_info('documents') WHERE name='cover'" else if(version==11) "SELECT name FROM pragma_table_info('pdf_pages') WHERE name='rank'" else if(version==10) "SELECT name FROM sqlite_master WHERE name='Reference'" else if(version==9) "SELECT name FROM sqlite_master WHERE name='NamedArea'" else if(version==8) "SELECT name FROM pragma_table_info('strokes') WHERE name='bundle'" else if(version==7) "SELECT name FROM pragma_table_info('edits') WHERE name='cut' AND type='INTEGER'" else if(version==6) "SELECT name FROM pragma_table_info('excerpts') WHERE name='original'" else "SELECT name FROM sqlite_master WHERE name='pdf_marks'",null).use {
                        assertFalse(it.moveToFirst())
                    }
                }
                return@runBlocking
            }
            val dao=lib.catalog()
            assertEquals("代数",dao.find("book")?.name)
            if(version==15) {
                assertEquals(Folder("dir","收藏夹"),dao.directory("dir"))
                assertEquals(BoardStyle("book",0,24,50),dao.style("book").first())
                val edge=dao.references().first().single()
                assertEquals(0,edge.lineColor)
                assertEquals("关联",edge.label)
            }
            assertFalse(dao.pendingCleanup().first())
            assertNull(dao.find("book")?.template);assertNull(dao.find("book")?.cover)
            val row=dao.region("book",0,0.0,0.0,50.0,50.0).single()
            assertEquals(sample,InkCodec.decode(row.id,row.data))
            assertEquals(Pose(1.5,-4.5,2.0),dao.camera("book",0)?.pose)
            assertTrue(dao.bookmarks("book").first().isEmpty())
            val mark=Bookmark("book","重点",Pose(-50.0,100.0,3.5))
            dao.putBookmark(mark)
            assertEquals(listOf(mark),dao.bookmarks("book").first())
            assertTrue(lib.relations().pairs().first().isEmpty())
            val clips=lib.relations().excerpts().first()
            if(version==8) {
                assertEquals(listOf("clip","text"),clips.map { it.id })
                assertEquals("笔记",clips.last().content)
                assertEquals("原文",clips.last().original)
                assertEquals(200.0,clips.first().x,0.0)
            } else assertTrue(clips.isEmpty())
        } finally { lib.close();ctx.deleteDatabase(dbName) }
    }
}
