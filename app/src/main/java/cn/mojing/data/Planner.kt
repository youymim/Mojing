package cn.mojing.data

import android.content.Context
import android.os.SystemClock
import android.provider.Settings
import androidx.datastore.preferences.core.*
import androidx.datastore.preferences.preferencesDataStore
import kotlinx.coroutines.flow.map
import org.json.*
import kotlin.random.Random

private val Context.plans by preferencesDataStore("practice")
private val planKey=stringPreferencesKey("plan")
private val timeKey=stringPreferencesKey("clock")
private val pastKey=stringPreferencesKey("history")
private val process=uid()

internal data class Moment(val elapsed:Long,val boot:String,val wall:Long)
internal data class ClockRun(val target:String,val doc:String,val question:String,val since:Long,
    val measured:Long=0,val start:Long=-1,val boot:String="") {
    fun current(now:Moment)=measured+if(start>=0 && boot==now.boot && now.elapsed>=start) now.elapsed-start else 0L
    fun paused(now:Moment)=copy(measured=current(now),start=-1)
    fun resume(now:Moment)=paused(now).copy(start=now.elapsed,boot=now.boot)
    fun json()=JSONArray(listOf(target,doc,question,since,measured,start,boot))
    companion object {
        fun read(a:JSONArray)=ClockRun(a.getString(0),a.getString(1),a.getString(2),a.getLong(3),
            a.getLong(4),a.getLong(5),a.getString(6))
    }
}
internal data class Plan(val category:String="",val tag:String="",val history:Int=0,val count:Int=10,
    val seed:Int=1,val blank:Int=4,val ids:List<String> = emptyList()) {
    fun accepts(q:StudyItem,practiced:Set<String>)=q.category.contains(category,true) && q.tags.contains(tag,true) &&
        (history==0 || (q.id in practiced)==(history==2))
    fun pick(bank:List<StudyItem>,practiced:Set<String>)=copy(ids=bank.filter { accepts(it,practiced) }
        .map { it.id }.distinct().shuffled(Random(seed)).take(count))
    fun json()=JSONArray(listOf(category,tag,history,count,seed,blank,JSONArray(ids))).toString()
    companion object {
        fun read(s:String)=with(JSONArray(s)) {
            val keys=getJSONArray(6)
            Plan(getString(0),getString(1),getInt(2),getInt(3),getInt(4),getInt(5),
                List(keys.length()) { keys.getString(it) }.distinct())
        }
    }
}
internal class Planner(private val ctx:Context) {
    private val store=ctx.plans
    private val boot=Settings.Global.getInt(ctx.contentResolver,Settings.Global.BOOT_COUNT,-1)
        .takeIf { it>=0 }?.toString() ?: process
    fun now()=Moment(SystemClock.elapsedRealtime(),boot,System.currentTimeMillis())
    val plan=store.data.map { it[planKey]?.let(Plan::read) }
    val active=store.data.map { it[timeKey]?.let { s-> ClockRun.read(JSONArray(s)) } }
    val history=store.data.map { p->
        val a=JSONArray(p[pastKey] ?: "[]")
        List(a.length()) { ClockRun.read(a.getJSONArray(it)) }
    }
    suspend fun forget(docs:Set<String>,questions:Set<String>) {
        fun ClockRun.removed()=doc in docs || question in questions
        store.edit { p->
            p[planKey]?.let {
                val plan=Plan.read(it)
                p[planKey]=plan.copy(ids=plan.ids.filterNot(questions::contains)).json()
            }
            if(p[timeKey]?.let { ClockRun.read(JSONArray(it)).removed() }==true) p.remove(timeKey)
            p[pastKey]?.let {
                val old=JSONArray(it)
                val kept=JSONArray()
                repeat(old.length()) { n->
                    val row=old.getJSONArray(n)
                    if(!ClockRun.read(row).removed()) kept.put(row)
                }
                p[pastKey]=kept.toString()
            }
        }
    }
    suspend fun save(plan:Plan) { store.edit { it[planKey]=plan.json() } }
    suspend fun change(before:ClockRun?,next:ClockRun?) {
        store.edit { p->
            if(p[timeKey]!=before?.json()?.toString()) return@edit
            if(next!=null) p[timeKey]=next.json().toString()
            else if(before!=null) {
                val old=JSONArray(p[pastKey] ?: "[]")
                val list=JSONArray().put(before.paused(now()).json())
                repeat(minOf(old.length(),999)) { list.put(old.getJSONArray(it)) }
                p[pastKey]=list.toString()
                p.remove(timeKey)
            }
        }
    }
}
