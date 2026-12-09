package dev.codyncspot.data

import org.junit.Assert.assertTrue
import org.junit.Test
import java.io.File

/** model/ and data/ are shared by JVM-only code (protocol, roster, connection): no Android types in them. */
class NoAndroidInModelTest {
    @Test
    fun modelAndDataImportNothingFromAndroid() {
        val root = File(requireNotNull(System.getProperty("user.dir"))).resolve("src/main/java/dev/codyncspot")
        val files = listOf(
            "model",
            "data",
        ).flatMap { root.resolve(it).walk().filter { f -> f.extension == "kt" }.toList() }
        assertTrue("no sources found under $root", files.isNotEmpty())
        val offenders = files.filter { f ->
            f.readLines().any {
                it.startsWith("import android.") || it.startsWith("import androidx.")
            }
        }
        assertTrue("Android imports in $offenders", offenders.isEmpty())
    }
}
