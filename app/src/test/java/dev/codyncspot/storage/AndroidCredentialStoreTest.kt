package dev.codyncspot.storage

import dev.codyncspot.data.PairedHost
import dev.codyncspot.fake.SpotFixtures
import org.json.JSONObject
import org.junit.Assert.assertArrayEquals
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertThrows
import org.junit.Assert.assertTrue
import org.junit.Rule
import org.junit.Test
import org.junit.rules.TemporaryFolder
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config
import java.io.File
import java.io.IOException
import java.util.Base64
import javax.crypto.Cipher
import javax.crypto.spec.GCMParameterSpec
import javax.crypto.spec.SecretKeySpec

@RunWith(RobolectricTestRunner::class)
@Config(sdk = [30], manifest = Config.NONE)
class AndroidCredentialStoreTest {
    @get:Rule
    val temporary = TemporaryFolder()
    private val wrapper = FakeSeedWrapper()
    private val directory get() = File(temporary.root, "credentials")
    private fun store() = AndroidCredentialStore(directory, wrapper)
    private fun file(name: String) = File(directory, name)
    private val first =
        PairedHost(
            SpotFixtures.mine.id,
            SpotFixtures.mine.name,
            SpotFixtures.mine.device,
            "c2lnbg",
            listOf("http://host-one.invalid:19222", "http://192.0.2.10:19222"),
            SpotFixtures.NOW,
        )
    private val second =
        first.copy(
            id = SpotFixtures.work.id,
            name = SpotFixtures.work.name,
            device = null,
            urls = listOf("http://host-two.invalid:19222"),
            pairedAtMillis = SpotFixtures.NOW + 1,
        )

    @Test
    fun emptyStoreHasNoHosts() {
        assertEquals(emptyList<PairedHost>(), store().hosts())
    }

    @Test
    fun twoHostsSurviveNewInstanceWithAllFieldsInOrder() {
        store().saveHost(first)
        store().saveHost(second)
        assertEquals(listOf(first, second), store().hosts())
        val root = JSONObject(file("hosts.json").readText())
        assertEquals(setOf("version", "hosts"), root.keys().asSequence().toSet())
        assertEquals(
            setOf("computerId", "name", "device", "signKey", "urls", "pairedAtMillis"),
            root.getJSONArray("hosts").getJSONObject(0).keys().asSequence().toSet(),
        )
    }

    @Test
    fun replacementKeepsPositionAndUpdatesEveryField() {
        store().saveHost(first)
        store().saveHost(second)
        val replacement =
            first.copy(
                name = "更新後的電腦",
                device = "macmini",
                signKey = "bmV3",
                urls = listOf("https://replacement.invalid"),
                pairedAtMillis = 9,
            )
        store().saveHost(replacement)
        assertEquals(listOf(replacement, second), store().hosts())
    }

    @Test
    fun removingOneHostPreservesOtherAndSharedSeed() {
        val seed = store().deviceSeed()
        store().saveHost(first)
        store().saveHost(second)
        store().removeHost(first.id)
        assertEquals(listOf(second), store().hosts())
        assertArrayEquals(seed, store().deviceSeed())
        store().removeHost(first.id)
        assertEquals(listOf(second), store().hosts())
    }

    @Test
    fun seedSurvivesNewInstanceAndReturnsCopies() {
        val seed = store().deviceSeed()
        assertEquals(32, seed.size)
        val expected = seed.copyOf()
        seed.fill(0)
        assertArrayEquals(expected, store().deviceSeed())
        assertArrayEquals(expected, store().deviceSeed())
    }

    @Test
    fun clearDeletesHostsSeedTemporaryFilesAndKeyThenGeneratesNewSeed() {
        val seed = store().deviceSeed()
        store().saveHost(first)
        file("hosts.json.tmp").writeText("interrupted")
        file("device-seed.bin.tmp").writeText("interrupted")
        store().clearAll()
        assertTrue(directory.listFiles().orEmpty().isEmpty())
        assertEquals(1, wrapper.deleted)
        assertEquals(emptyList<PairedHost>(), store().hosts())
        assertFalse(seed.contentEquals(store().deviceSeed()))
    }

    @Test
    fun corruptHostsAreDeletedWithoutLosingSeed() {
        val seed = store().deviceSeed()
        val invalid =
            listOf(
                "{",
                """{"version":2,"hosts":[]}""",
                """{"version":1,"hosts":[{}]}""",
                """{"version":1,"hosts":"wrong"}""",
                """{"version":1,"hosts":[{"computerId":4}]}""",
            )
        invalid.forEach {
            file("hosts.json").writeText(it)
            file("hosts.json.tmp").writeText("interrupted")
            assertEquals(emptyList<PairedHost>(), store().hosts())
            assertFalse(file("hosts.json").exists())
            assertFalse(file("hosts.json.tmp").exists())
            assertArrayEquals(seed, store().deviceSeed())
        }
    }

    @Test
    fun temporaryFilesNeverOverrideCommittedData() {
        directory.mkdirs()
        file("hosts.json.tmp").writeText("incomplete")
        file("device-seed.bin.tmp").writeText("incomplete")
        assertEquals(emptyList<PairedHost>(), store().hosts())
        val seed = store().deviceSeed()
        store().saveHost(first)
        file("hosts.json.tmp").writeText("incomplete")
        file("device-seed.bin.tmp").writeText("incomplete")
        assertEquals(listOf(first), store().hosts())
        assertArrayEquals(seed, store().deviceSeed())
    }

    @Test
    fun diskContainsNoPlainSeedAndWrapperIsUsedAcrossInstances() {
        val seed = store().deviceSeed()
        store().saveHost(first)
        val encodings =
            listOf(
                seed,
                Base64.getEncoder().encode(seed),
                Base64.getUrlEncoder().withoutPadding().encode(seed),
                seed.joinToString("") { "%02x".format(it) }.toByteArray(),
            )
        directory.walkTopDown().filter { it.isFile }.forEach { file ->
            val bytes = file.readBytes().toList()
            encodings.forEach { needle ->
                assertFalse(bytes.windowed(needle.size).any { it == needle.toList() })
            }
        }
        assertArrayEquals(seed, store().deviceSeed())
        assertTrue(wrapper.unwraps > 0)
    }

    @Test
    fun brokenSeedFailsWithoutReplacingIdentityOrRevealingCause() {
        store().deviceSeed()
        val corrupt = byteArrayOf(0, 1, 2)
        file("device-seed.bin").writeBytes(corrupt)
        val error = assertThrows(IOException::class.java) { store().deviceSeed() }
        assertEquals("Cannot read device seed", error.message)
        assertEquals(null, error.cause)
        assertArrayEquals(corrupt, file("device-seed.bin").readBytes())
    }

    @Test
    fun failedTemporaryWritePreservesCommittedHostsAndSeed() {
        val seed = store().deviceSeed()
        store().saveHost(first)
        val bytes = file("hosts.json").readBytes()
        file("hosts.json.tmp").mkdir()
        File(file("hosts.json.tmp"), "blocker").writeText("prevent write")
        assertThrows(IOException::class.java) { store().saveHost(second) }
        assertArrayEquals(bytes, file("hosts.json").readBytes())
        assertArrayEquals(seed, store().deviceSeed())
    }

    @Test
    fun clearFailureIsReported() {
        store().deviceSeed()
        file("hosts.json.tmp").mkdir()
        File(file("hosts.json.tmp"), "blocker").writeText("prevent delete")
        assertThrows(IOException::class.java) { store().clearAll() }
    }

    @Test
    fun readFailurePreservesCommittedHostsAndPreventsOverwrite() {
        store().saveHost(first)
        val before = file("hosts.json").readBytes()
        val failing = AndroidCredentialStore(directory, wrapper, readFile = { throw IOException("unavailable") })
        listOf<() -> Unit>(
            { failing.hosts() },
            { failing.saveHost(second) },
            { failing.removeHost(first.id) },
        ).forEach { operation ->
            val error = assertThrows(IOException::class.java) { operation() }
            assertEquals("Cannot read paired hosts", error.message)
            assertEquals(null, error.cause)
            assertArrayEquals(before, file("hosts.json").readBytes())
        }
    }

    /** JVM AES-GCM stands in for AndroidKeyStore; it never passes plaintext through. */
    private class FakeSeedWrapper : SeedWrapper {
        private val key = SecretKeySpec(ByteArray(32) { (it + 1).toByte() }, "AES")
        var deleted = 0
        var unwraps = 0

        override fun wrap(seed: ByteArray): ByteArray {
            val cipher = Cipher.getInstance("AES/GCM/NoPadding")
            cipher.init(Cipher.ENCRYPT_MODE, key)
            return cipher.iv + cipher.doFinal(seed)
        }

        override fun unwrap(wrapped: ByteArray): ByteArray {
            require(wrapped.size == 12 + 32 + 16)
            unwraps++
            val cipher = Cipher.getInstance("AES/GCM/NoPadding")
            cipher.init(Cipher.DECRYPT_MODE, key, GCMParameterSpec(128, wrapped.copyOfRange(0, 12)))
            return cipher.doFinal(wrapped.copyOfRange(12, wrapped.size))
        }

        override fun deleteKey() {
            deleted++
        }
    }
}
