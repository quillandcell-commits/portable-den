package com.quillandcell.portableden.data

import android.app.Activity
import android.content.Context
import android.content.SharedPreferences
import com.google.android.play.core.review.ReviewManagerFactory

/**
 * One-time Google Play in-app review prompt (same rule across the Den family, copied from Disc Den).
 * Asked once, after the player has had 3 play sessions of at least 5 minutes, and only on the
 * home or library screen (never during play). Google decides whether the card actually shows;
 * the app sends nothing itself and never asks again.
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

    /** Marks it asked first (so it can never repeat), then hands over to Google Play. */
    fun launch(activity: Activity) {
        prefs(activity).edit().putBoolean(KEY_ASKED, true).commit()
        runCatching {
            val manager = ReviewManagerFactory.create(activity)
            manager.requestReviewFlow().addOnCompleteListener { task ->
                if (task.isSuccessful && !activity.isFinishing) {
                    runCatching { manager.launchReviewFlow(activity, task.result) }
                }
            }
        }
    }
}
