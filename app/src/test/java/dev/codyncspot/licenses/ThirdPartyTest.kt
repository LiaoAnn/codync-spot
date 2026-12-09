package dev.codyncspot.licenses

import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.RuntimeEnvironment
import org.robolectric.annotation.Config
import java.io.File
import java.security.MessageDigest

@RunWith(RobolectricTestRunner::class)
@Config(sdk = [30])
class ThirdPartyTest {
    private val repo = requireNotNull(File(requireNotNull(System.getProperty("user.dir"))).parentFile)

    private fun sha256(bytes: ByteArray) = MessageDigest.getInstance("SHA-256").digest(bytes).joinToString("") {
        "%02x".format(it)
    }

    /** The vectors are upstream's file unchanged: the note next to it names its sha256. */
    @Test
    fun theTestVectorsMatchTheirSourceNote() {
        val vectors = requireNotNull(javaClass.getResource("/remote-relay-vectors.json")).readBytes()
        val note = requireNotNull(javaClass.getResource("/remote-relay-vectors.SOURCE.md")).readText()
        val noted = requireNotNull(
            Regex("sha256: `([0-9a-f]{64})`").find(note),
        ) { "no sha256 in the note" }.groupValues[1]
        assertEquals(noted, sha256(vectors))
        assertTrue(note.contains("v2.58.3"))
        assertTrue(note.contains("Apache"))
    }

    @Test
    fun upstreamsLicenseAndNoticeShipInTheApk() {
        val assets = RuntimeEnvironment.getApplication().assets
        val license = assets.open("codync/LICENSE").bufferedReader().readText()
        val notice = assets.open("codync/NOTICE").bufferedReader().readText()
        assertTrue(license.contains("Apache License"))
        assertTrue(notice.contains("Copyright 2026 Po Kai Lee"))
        assertEquals(repo.resolve("third_party/codync/NOTICE").readText(), notice)
    }
}
