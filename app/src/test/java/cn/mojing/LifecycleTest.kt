package cn.mojing

import android.app.Application
import android.os.Looper
import androidx.lifecycle.ViewModelProvider
import androidx.lifecycle.ViewModelStore
import androidx.test.core.app.ApplicationProvider
import cn.mojing.core.*
import cn.mojing.data.*
import kotlinx.coroutines.runBlocking
import org.junit.Assert.*
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.Shadows
import org.robolectric.annotation.*

@RunWith(RobolectricTestRunner::class)
@Config(sdk=[34])
@SQLiteMode(SQLiteMode.Mode.NATIVE)
class LifecycleTest {
    @Test fun missingSourceEndsStartupWithoutRemovingEntry() {
        val app=ApplicationProvider.getApplicationContext<Application>()
        val missing=Document(name="缺少原文件",kind=Kind.PDF,pages=1)
        runBlocking {
            val db=Library.open(app)
            try { db.catalog().create(missing) } finally { db.close() }
            PreferencesStore(app).last(missing.id)
        }
        val models=ViewModelStore()
        val vm=ViewModelProvider(models,ViewModelProvider.AndroidViewModelFactory(app))[Workspace::class.java]
        try {
            val main=Shadows.shadowOf(Looper.getMainLooper())
            for(i in 0 until 1500) {
                main.idle()
                if(!vm.busy.value && vm.documents.value.any { it.id==missing.id }) break
                Thread.sleep(8)
            }
            assertFalse(vm.restoring.value)
            assertFalse(vm.busy.value)
            assertNotNull(vm.message.value)
            assertNull(vm.session.value)
            assertEquals(missing.id,vm.documents.value.single().id)
        } finally { models.clear() }
    }

    @Test fun finishWhileWritesArePending() {
        val app=ApplicationProvider.getApplicationContext<Application>()
        val models=ViewModelStore()
        val vm=ViewModelProvider(models,ViewModelProvider.AndroidViewModelFactory(app))[Workspace::class.java]
        fun await(condition:()->Boolean) {
            val main=Shadows.shadowOf(Looper.getMainLooper())
            repeat(1500) {
                main.idle()
                if(condition()) return
                Thread.sleep(8)
            }
            fail("等待写入或关闭超时 "+vm.message.value)
        }
        assertTrue(vm.restoring.value)
        await { !vm.busy.value }
        assertFalse(vm.restoring.value)
        vm.create("离开画布时自动保存",Kind.BOARD,null)
        await { !vm.busy.value }
        assertFalse(vm.restoring.value)
        val sheet=vm.session.value!!
        val pen=Tip(Pen.BALL,0xff14336a.toInt(),2f)
        repeat(40) { n -> sheet.draw(Stroke(uid(),pen,listOf(Dot(n.toDouble(),1.0)))) }
        sheet.moved(Pose(13.0,55.0,1.5))
        assertTrue(sheet.state.value.pending>0)
        models.clear()
        await { vm.released.isCompleted }
        runBlocking {
            vm.released.await()
            val db=Library.open(app)
            try {
                val dao=db.catalog()
                assertEquals(40,dao.region(sheet.doc.id,0,-20.0,-20.0,80.0,80.0).size)
                assertEquals(Pose(13.0,55.0,1.5),dao.camera(sheet.doc.id,0)?.pose)
            } finally { db.close() }
        }
    }
}
