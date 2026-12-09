package dev.codyncspot

import android.content.pm.PackageManager
import android.view.ViewGroup
import dev.codyncspot.ui.shell.SpotScreenView
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.Robolectric
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config

@RunWith(RobolectricTestRunner::class)
@Config(sdk = [30])
class IntegrationWiringTest {
    @Test
    fun launcherUsesTheRealScreen() {
        val controller = Robolectric.buildActivity(MainActivity::class.java).setup()
        try {
            val content = controller.get().findViewById<ViewGroup>(android.R.id.content)
            assertTrue("MainActivity must show SpotScreenView", content.getChildAt(0) is SpotScreenView)
        } finally {
            controller.pause().stop().destroy()
        }
    }

    @Test
    fun manifestInstallsApplicationAndExplicitPairingEntry() {
        val activity = Robolectric.buildActivity(MainActivity::class.java).setup().get()
        val info = activity.packageManager.getPackageInfo(activity.packageName, PackageManager.GET_ACTIVITIES)
        assertEquals("dev.codyncspot.SpotApp", info.applicationInfo!!.className)
        assertTrue(
            "explicit exported pairing entry is registered",
            info.activities!!.any { it.name == "dev.codyncspot.pairing.PairingActivity" && it.exported },
        )
    }
}
