package com.quillandcell.portableden.data

import android.app.Activity
import android.content.Context

/**
 * Portable Den Lite: no in-app review prompt, so Lite contains no Google Play Core library
 * (only open-source code next to the GPL emulation core). Same API as the full edition's
 * ReviewPrompt (src/full), which asks once through Google Play.
 */
object ReviewPrompt {
    const val MIN_SESSION_SECS = 5 * 60L
    const val SESSIONS_NEEDED = 3

    fun recordSession(ctx: Context, secs: Long) = Unit

    fun shouldAsk(ctx: Context): Boolean = false

    /** Pure rule, kept identical to the full edition's (and unit-tested there). */
    fun isDue(asked: Boolean, sessions: Int) = !asked && sessions >= SESSIONS_NEEDED

    fun launch(activity: Activity) = Unit
}
