package dev.codyncspot.storage

import android.content.Context
import dev.codyncspot.data.HostFilterStore
import dev.codyncspot.model.HostFilter
import dev.codyncspot.model.HostId
import org.junit.Assert.assertArrayEquals
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Rule
import org.junit.Test
import org.junit.rules.TemporaryFolder
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.RuntimeEnvironment
import org.robolectric.annotation.Config
import java.io.File
import java.io.IOException

@RunWith(RobolectricTestRunner::class)
@Config(sdk = [30], manifest = Config.NONE)
class HostFilterStoreTest {
    @get:Rule
    val temporary = TemporaryFolder()
    private val directory get() = File(temporary.root, "ui-preferences")
    private val preference get() = File(directory, "host-filter")
    private val selected = HostFilter.Single(HostId("fake-computer:stable-id"))
    private fun store(): HostFilterStore = AndroidHostFilterStore(directory)

    @Test
    fun firstLaunchDefaultsToAllWithoutWriting() {
        assertEquals(HostFilter.All, store().load().getOrThrow())
        assertFalse(directory.exists())
    }

    @Test
    fun singleAndAllSurviveRecreationFromDiskWithoutProcessCache() {
        store().save(selected).getOrThrow()
        assertEquals(selected, store().load().getOrThrow())
        assertEquals("1:single:fake-computer:stable-id", preference.readText())
        store().save(HostFilter.All).getOrThrow()
        assertEquals(HostFilter.All, store().load().getOrThrow())
        assertEquals("1:all", preference.readText())
        assertEquals(listOf("host-filter"), directory.list()!!.toList())
    }

    @Test
    fun invalidAndUnknownVersionsFailWithoutDeletingStoredValue() {
        directory.mkdirs()
        listOf("", "all", "2:all", "1:single:", "1:single:  ", "1:other", "1:all:extra").forEach {
            preference.writeText(it)
            val result = store().load()
            assertTrue(result.exceptionOrNull() is IllegalArgumentException)
            assertEquals("Invalid host filter preference", result.exceptionOrNull()!!.message)
            assertEquals(it, preference.readText())
        }
    }

    @Test
    fun malformedUtf8IsReportedAndPreserved() {
        directory.mkdirs()
        val bytes = "1:single:".toByteArray() + byteArrayOf(0xC3.toByte(), 0x28)
        preference.writeBytes(bytes)
        assertTrue(store().load().isFailure)
        assertArrayEquals(bytes, preference.readBytes())
    }

    @Test
    fun blankSingleCannotOverwritePreviousSelection() {
        store().save(selected).getOrThrow()
        assertTrue(store().save(HostFilter.Single(HostId(" "))).isFailure)
        assertEquals(selected, store().load().getOrThrow())
    }

    @Test
    fun readFailureIsObservableAndPreservesReason() {
        store().save(selected).getOrThrow()
        val error = IOException("fake read failure")
        val failing = AndroidHostFilterStore(directory, readFile = { throw error })
        assertEquals(error, failing.load().exceptionOrNull())
        assertEquals(selected, store().load().getOrThrow())
    }

    @Test
    fun realUnreadableFileDoesNotMasqueradeAsFirstLaunch() {
        directory.mkdirs()
        preference.mkdir()
        assertTrue(store().load().exceptionOrNull() is IOException)
        assertTrue(preference.isDirectory)
    }

    @Test
    fun failedStagingWritePreservesCommittedSelection() {
        store().save(selected).getOrThrow()
        val staging = File(directory, "host-filter.tmp")
        staging.mkdir()
        File(staging, "blocker").writeText("fake blocker")
        assertTrue(store().save(HostFilter.All).exceptionOrNull() is IOException)
        assertEquals(selected, store().load().getOrThrow())
    }

    @Test
    fun incompleteStagingFileNeverBecomesSelection() {
        directory.mkdirs()
        val staging = File(directory, "host-filter.tmp")
        staging.writeText("1:single:incomplete")
        assertEquals(HostFilter.All, store().load().getOrThrow())
        store().save(selected).getOrThrow()
        staging.writeText("1:all")
        assertEquals(selected, store().load().getOrThrow())
    }

    @Test
    fun contextConstructorUsesDedicatedUiDirectoryAndLeavesCredentialsUntouched() {
        val context: Context = RuntimeEnvironment.getApplication()
        val uiDirectory = File(context.filesDir, "ui-preferences")
        uiDirectory.deleteRecursively()
        val credentials = File(context.filesDir, "credentials")
        credentials.mkdirs()
        val hostFile = File(credentials, "hosts.json")
        val seedFile = File(credentials, "device-seed.bin")
        hostFile.writeText("fake-credential-sentinel")
        seedFile.writeBytes(byteArrayOf(1, 2, 3))
        val unrelated = context.getSharedPreferences("other-ui", Context.MODE_PRIVATE)
        unrelated.edit().putString("sentinel", "fake-value").commit()
        AndroidHostFilterStore(context).save(selected).getOrThrow()
        assertEquals(selected, AndroidHostFilterStore(uiDirectory).load().getOrThrow())
        assertEquals("fake-credential-sentinel", hostFile.readText())
        assertArrayEquals(byteArrayOf(1, 2, 3), seedFile.readBytes())
        assertEquals("fake-value", unrelated.getString("sentinel", null))
        assertEquals(HostFilter.All, store().load().getOrThrow())
    }
}
