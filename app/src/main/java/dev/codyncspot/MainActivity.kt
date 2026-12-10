package dev.codyncspot

import android.app.Activity
import android.os.Bundle
import android.view.WindowManager
import dev.codyncspot.model.PairingState
import dev.codyncspot.model.SpotState
import dev.codyncspot.startup.StartupReporter
import dev.codyncspot.startup.StartupTimeline
import dev.codyncspot.ui.common.SpotType
import dev.codyncspot.ui.shell.SpotScreenView
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.cancel
import kotlinx.coroutines.launch

class MainActivity : Activity() {
    private val app get() = application as SpotApp
    private lateinit var presentation: SpotPresentation
    internal val screen: SpotScreenView get() = presentation.screen
    private var visibleScope: CoroutineScope? = null
    private lateinit var startupReporter: StartupReporter

    override fun onCreate(savedInstanceState: Bundle?) {
        if (app.launches++ > 0) app.startup.beginWarm()
        app.startup.measure(StartupTimeline.Step.ACTIVITY_CREATE) {
            super.onCreate(savedInstanceState)
            create()
        }
    }

    private fun create() {
        // Normally found already by SpotApp's background warm-up; this is how long the main thread still waited.
        app.startup.measure(StartupTimeline.Step.FONT_WAIT) { SpotType.typeface() }
        // Keep the display on only while its window exists (#8); no wake lock or permission.
        window.addFlags(WindowManager.LayoutParams.FLAG_KEEP_SCREEN_ON)
        presentation = app.createPresentation(this)
        screen.setForeground(false)
        screen.onPreferenceFailure = { android.util.Log.w("SpotBot", "Computer selection preference unavailable") }
        if (screen.preferenceError != null) {
            android.util.Log.w("SpotBot", "Computer selection preference unavailable")
        }
        screen.onForgetHost = { app.repository.forget(it) }
        setContentView(screen)
        ImmersiveMode.apply(window)
        startupReporter = StartupReporter(app.startup, window.decorView).also { it.attach() }
    }

    override fun onStart() {
        super.onStart()
        if (visibleScope != null) return
        app.startup.measure(StartupTimeline.Step.REPOSITORY_START) { app.repository.start() }
        screen.setForeground(true)
        visibleScope = CoroutineScope(SupervisorJob() + Dispatchers.Main.immediate).also { scope ->
            scope.launch { app.repository.state.collect { render(it) } }
        }
    }

    private fun render(state: SpotState) {
        val expected = state.pairing
        screen.onCancelPairing = {
            // A delayed success callback must not cancel a newer pairing not yet collected by the UI.
            // No generation exists in the contract: a different success object is conservatively left alone.
            if (expected !is PairingState.Paired || app.repository.state.value.pairing === expected) {
                app.repository.cancelPairing()
            }
        }
        // repository.start() loads the complete paired-host list synchronously before collection begins.
        presentation.bind(state, hostsInitialized = true)
        startupReporter.onState(state)
    }

    override fun onStop() {
        startupReporter.stop()
        screen.setForeground(false)
        visibleScope?.cancel()
        visibleScope = null
        app.repository.stop()
        super.onStop()
    }

    @Suppress("DEPRECATION") // targetSdk 30: let the shell consume back before platform navigation.
    override fun onBackPressed() {
        if (!screen.handleBack()) super.onBackPressed()
    }

    override fun onResume() {
        super.onResume()
        app.pairingInbox.flush()
        ImmersiveMode.apply(window)
    }

    override fun onWindowFocusChanged(hasFocus: Boolean) {
        super.onWindowFocusChanged(hasFocus)
        if (hasFocus) ImmersiveMode.apply(window)
    }
}
