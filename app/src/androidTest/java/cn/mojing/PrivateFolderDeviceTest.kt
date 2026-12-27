package cn.mojing

import android.content.ContextWrapper
import android.security.keystore.KeyGenParameterSpec
import android.security.keystore.KeyProperties
import androidx.test.ext.junit.runners.AndroidJUnit4
import androidx.test.platform.app.InstrumentationRegistry
import cn.mojing.data.*
import kotlinx.coroutines.runBlocking
import org.junit.Assert.*
import org.junit.Test
import org.junit.runner.RunWith
import java.io.*
import java.security.KeyStore
import javax.crypto.KeyGenerator
import javax.crypto.SecretKey

/** The test owns its directory and random alias. It cannot replace a working vault key. */
@RunWith(AndroidJUnit4::class)
class PrivateFolderDeviceTest {
    @Test fun authenticatedReadThenMissingDeviceKey()=runBlocking {
        val host=InstrumentationRegistry.getInstrumentation().targetContext
        val alias="mojing-test-"+uid()
        val directory=File(host.cacheDir,alias).apply { check(mkdir()) }
        val context=object:ContextWrapper(host) {
            override fun getNoBackupFilesDir()=directory
        }
        val keys=KeyStore.getInstance("AndroidKeyStore").apply { load(null) }
        check(!keys.containsAlias(alias))
        try {
            val folder=PrivateFolder(context) { create->
                if(create) KeyGenerator.getInstance("AES","AndroidKeyStore").run {
                    init(KeyGenParameterSpec.Builder(alias,KeyProperties.PURPOSE_ENCRYPT or KeyProperties.PURPOSE_DECRYPT)
                        .setKeySize(256).setBlockModes(KeyProperties.BLOCK_MODE_GCM)
                        .setEncryptionPaddings(KeyProperties.ENCRYPTION_PADDING_NONE).build())
                    generateKey()
                } else requireNotNull(keys.getKey(alias,null) as? SecretKey)
            }
            val key=folder.unlock("isolated-device-test".toCharArray(),true)
            folder.add(key,"合成条目",true) { DataOutputStream(it).writeUTF("test-data") }
            val reopened=folder.unlock("isolated-device-test".toCharArray(),false)
            val item=folder.list(reopened).single()
            assertEquals("test-data",folder.open(reopened,item) { DataInputStream(it).readUTF() })
            keys.deleteEntry(alias)
            assertTrue(runCatching { folder.unlock("isolated-device-test".toCharArray(),false) }.isFailure)
            assertTrue(item.file.isFile)
        } finally {
            if(keys.containsAlias(alias)) keys.deleteEntry(alias)
            directory.deleteRecursively()
        }
        Unit
    }
}
