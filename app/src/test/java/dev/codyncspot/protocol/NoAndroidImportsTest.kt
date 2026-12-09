package dev.codyncspot.protocol

import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test
import java.io.File

/** The protocol package stays plain JVM code (AGENTS.md section 5). */
class NoAndroidImportsTest {
    @Test fun `no protocol source imports Android`() {
        val dir = File("src/main/java/dev/codyncspot/protocol")
        assertTrue("run from the app module: ${dir.absolutePath}", dir.isDirectory)
        val sources = dir.walk().filter { it.extension == "kt" }.toList()
        assertTrue(sources.isNotEmpty())
        val offenders = sources.filter { file ->
            file.readLines().any { it.trim().startsWith("import android.") || it.trim().startsWith("import androidx.") }
        }
        assertEquals(emptyList<File>(), offenders)
    }
}
