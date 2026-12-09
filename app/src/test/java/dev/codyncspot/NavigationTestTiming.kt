package dev.codyncspot

import dev.codyncspot.ui.shell.ROUTE_TRANSITION_MS

/** A render-frame allowance after the production transition, advanced on Robolectric's looper (never sleep). */
internal const val ROUTE_TRANSITION_SETTLE_MS = ROUTE_TRANSITION_MS + 20L
