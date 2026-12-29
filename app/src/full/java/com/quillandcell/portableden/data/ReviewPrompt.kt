package com.quillandcell.portableden.data

import android.app.Activity
import android.content.Context
import android.content.SharedPreferences
import android.app.AlertDialog
import android.content.Intent
import android.net.Uri

/**
 * One-time "rate us" prompt (same rule across the Den family, copied from Disc Den).
 * No Google Play Core library: it is closed source and this app is GPL, so the prompt is our own
 * small dialog that opens the app's Google Play page.
 * Asked once, after the player has had 3 play sessions of at least 5 minutes, and only on the
 * home or library screen (never during play). The app sends nothing itself and never asks again.
 *
 * Sessions are counted in the game process (:emu) and read in the main process, so the file is
 * opened in multi-process mode, like AppSettings.
 */
object ReviewPrompt {
    private const val PREFS = "review_prompt"
    private const val KEY_SESSIONS = "long_sessions"
    private const val KEY_ASKED = "asked"
    const val MIN_SESSION_SECS = 5 * 60L
    const val SESSIONS_NEEDED = 3

    @Suppress("DEPRECATION")
    private fun prefs(ctx: Context): SharedPreferences =
        ctx.applicationContext.getSharedPreferences(PREFS, Context.MODE_MULTI_PROCESS)

    /** Counts a finished play session; only ones of 5+ minutes count. */
    fun recordSession(ctx: Context, secs: Long) {
        if (secs < MIN_SESSION_SECS) return
        val p = prefs(ctx)
        p.edit().putInt(KEY_SESSIONS, p.getInt(KEY_SESSIONS, 0) + 1).commit()
    }

    fun shouldAsk(ctx: Context): Boolean {
        val p = prefs(ctx)
        return isDue(p.getBoolean(KEY_ASKED, false), p.getInt(KEY_SESSIONS, 0))
    }

    /** Pure rule, unit-tested. */
    fun isDue(asked: Boolean, sessions: Int) = !asked && sessions >= SESSIONS_NEEDED

    /** Marks it asked first (so it can never repeat), then asks once; "Rate it" opens Google Play. */
    fun launch(activity: Activity) {
        prefs(activity).edit().putBoolean(KEY_ASKED, true).commit()
        if (activity.isFinishing) return
        runCatching {
            AlertDialog.Builder(activity)
                .setTitle("Enjoying Portable Den?")
                .setMessage("A rating on Google Play helps other players find it. We'll only ask this once.")
                .setPositiveButton("Rate it") { _, _ -> openPlayPage(activity) }
                .setNegativeButton("Not now", null)
                .show()
        }
    }

    private fun openPlayPage(activity: Activity) {
        val id = activity.packageName
        val play = Intent(Intent.ACTION_VIEW, Uri.parse("market://details?id=$id")).setPackage("com.android.vending")
        if (runCatching { activity.startActivity(play) }.isFailure) {
            runCatching { activity.startActivity(Intent(Intent.ACTION_VIEW, Uri.parse("https://play.google.com/store/apps/details?id=$id"))) }
        }
    }
}
