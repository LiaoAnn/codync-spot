package dev.codyncspot

import android.app.Application
import android.graphics.Color
import android.view.Gravity
import android.widget.TextView
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.RuntimeEnvironment
import org.robolectric.annotation.Config
import org.robolectric.annotation.GraphicsMode
import java.io.File
import javax.xml.parsers.DocumentBuilderFactory

/**
 * The app is called "Spot Bot" (#26): upstream Codync's TRADEMARK.md doesn't allow other apps to use
 * the Codync name. The ids brain deploys by (applicationId, package, release tags) keep "codyncspot".
 */
@RunWith(RobolectricTestRunner::class)
@GraphicsMode(GraphicsMode.Mode.NATIVE)
@Config(sdk = [30], qualifiers = "w480dp-h480dp-round-mdpi")
class AppNameTest {
    @Test
    fun releaseAppIsSpotBot() {
        assertEquals(RELEASE_NAME, appName("src/main/res/values/strings.xml"))
    }

    @Test
    fun debugAppIsSpotBotDev() {
        assertEquals("$RELEASE_NAME (dev)", appName("src/debug/res/values/strings.xml"))
    }

    /** Unit tests build the debug variant: the launcher label resolves to the debug name. */
    @Test
    fun launcherLabelIsSpotBotDev() {
        val context: Application = RuntimeEnvironment.getApplication()
        val label = context.applicationInfo.loadLabel(context.packageManager).toString()
        assertEquals("$RELEASE_NAME (dev)", label)
    }

    @Test
    fun namesDoNotUseCodync() {
        for (path in listOf("src/main/res/values/strings.xml", "src/debug/res/values/strings.xml")) {
            assertFalse(path, appName(path).contains("codync", ignoreCase = true))
        }
    }

    /** Resource previews for owner review; these do not simulate the device launcher. */
    @Test
    fun namePreviews() {
        val context: Application = RuntimeEnvironment.getApplication()
        for ((variant, path) in listOf(
            "release" to "src/main/res/values/strings.xml",
            "debug" to "src/debug/res/values/strings.xml",
        )) {
            val view = TextView(context).apply {
                text = appName(path)
                textSize = 28f
                gravity = Gravity.CENTER
                setTextColor(Color.WHITE)
                setBackgroundColor(Color.rgb(0x12, 0x12, 0x12))
            }
            RoundShot.capture(view, "app-name-$variant-preview")
        }
    }

    /** Reads `app_name` straight from a source strings.xml (Gradle runs unit tests in the module dir). */
    private fun appName(path: String): String {
        val doc = DocumentBuilderFactory.newInstance().newDocumentBuilder().parse(File(path))
        val strings = doc.getElementsByTagName("string")
        val names = (0 until strings.length).map { strings.item(it) }
            .filter { it.attributes.getNamedItem("name")?.nodeValue == "app_name" }
            .map { it.textContent }
        return names.single()
    }

    private companion object {
        const val RELEASE_NAME = "Spot Bot"
    }
}
