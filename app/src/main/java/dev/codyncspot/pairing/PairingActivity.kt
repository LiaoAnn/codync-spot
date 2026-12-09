package dev.codyncspot.pairing

import android.app.Activity
import android.content.Intent
import android.os.Bundle
import dev.codyncspot.MainActivity
import dev.codyncspot.SpotApp

/** Explicit adb intent only. The secret extra is never forwarded, displayed or logged. */
class PairingActivity : Activity() {
    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        val link = intent.getStringExtra(EXTRA_LINK).orEmpty()
        intent.removeExtra(EXTRA_LINK)
        if (savedInstanceState == null) (application as SpotApp).pairingInbox.deliver(link)
        startActivity(
            Intent(
                this,
                MainActivity::class.java,
            ).addFlags(Intent.FLAG_ACTIVITY_CLEAR_TOP or Intent.FLAG_ACTIVITY_SINGLE_TOP),
        )
        finish()
    }

    companion object {
        const val EXTRA_LINK = "pairing_link"
    }
}
