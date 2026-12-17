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
    @Test fun openV1WithoutDeletingInk()=runBlocking {
        val ctx=ApplicationProvider.getApplicationContext<Context>()
        val dbName=uid()
        val v1=java.io.File("schemas/cn.mojing.data.Library/1.json").bufferedReader().use {
            JSONObject(it.readText()).getJSONObject("database")
        }
        val sample=Stroke(uid(),Tip(Pen.PENCIL,123,1f),listOf(Dot(42.0,15.0)))
        val raw=ctx.openOrCreateDatabase(dbName,0,null)
        try {
            val entities=v1.getJSONArray("entities")
            repeat(entities.length()) { index ->
                val item=entities.getJSONObject(index)
                fun sql(data:JSONObject)=raw.execSQL(data.getString("createSql").replace("\${TABLE_NAME}",item.getString("tableName")))
                sql(item)
                val indices=item.optJSONArray("indices")
                if (indices!=null) repeat(indices.length()) { sql(indices.getJSONObject(it)) }
            }
            raw.execSQL("INSERT INTO documents VALUES('book','代数','BOARD',null,1,0,null,1,0,0,0,'DOTS')")
            raw.execSQL("INSERT INTO strokes(id,doc,page,l,t,r,b,data,visible) VALUES(?,'book',0,40,12,45,20,?,1)",
                arrayOf(sample.id,InkCodec.encode(sample)))
            raw.version=1
        } finally { raw.close() }
        val lib=Library.open(ctx,dbName)
        try {
            val dao=lib.catalog()
            assertEquals("代数",dao.find("book")?.name)
            val row=dao.region("book",0,0.0,0.0,50.0,50.0).single()
            assertEquals(sample,InkCodec.decode(row.id,row.data))
            assertTrue(lib.relations().pairs().first().isEmpty())
            assertTrue(lib.relations().excerpts().first().isEmpty())
        } finally { lib.close();ctx.deleteDatabase(dbName) }
    }
}
