package dev.codyncspot.pairing

import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test
import java.io.File

/** Test both shell parsing layers with fake functions; never invokes adb or a device. */
class PairingCommandTest {
    @Test
    fun readmeCommandPreservesTheEncodedLinkThroughBothShells() {
        val shots = File(checkNotNull(System.getProperty("roundshots.dir")))
        val root = checkNotNull(checkNotNull(shots.parentFile).parentFile)
        val command = File(root, "README.md").readLines().single { it.startsWith("   ./dev/shell 'flock") }.trim()
        assertTrue(command.contains("flock --close -w 600 /locks/spot.lock ./dev/adb shell"))
        val link = generatedLink()
        val simulated = command
            .replace("<配對連結>", link)
            .replace("./dev/shell", "bash -c")
            .replace("flock --close -w 600 /locks/spot.lock ./dev/adb", "test_adb")
        val functions = """
            test_adb() { shift; bash -c "${'$'}*"; }
            am() { printf '%s' "${'$'}{@: -1}"; }
            export -f test_adb am
        """.trimIndent()
        val process = ProcessBuilder("bash", "-c", functions + "\n" + simulated).start()
        val output = process.inputStream.bufferedReader().readText()
        val error = process.errorStream.bufferedReader().readText()
        assertEquals("shell simulation: $error", 0, process.waitFor())
        assertTrue("ampersands and encoded fields survive both shell layers", output == link)
    }
}
