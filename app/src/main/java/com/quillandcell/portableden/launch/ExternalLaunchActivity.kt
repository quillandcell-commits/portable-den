package com.quillandcell.portableden.launch

import android.content.Intent
import android.graphics.Color
import android.net.Uri
import android.os.Bundle
import android.view.Gravity
import android.view.ViewGroup.LayoutParams.WRAP_CONTENT
import android.widget.FrameLayout
import android.widget.ProgressBar
import android.widget.Toast
import androidx.activity.ComponentActivity
import androidx.lifecycle.lifecycleScope
import com.quillandcell.portableden.PortableDenApp
import com.quillandcell.portableden.emu.EmuProcess
import com.quillandcell.portableden.emu.EmulationActivity
import com.quillandcell.portableden.library.GameImporter
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext

/**
 * Entry point for frontends (ES-DE, Daijisho, Beacon) and "Open with" from file managers:
 * ACTION_VIEW with the game's content:// URI (the frontend's SAF/"%ROMSAF%"-style variable).
 *
 * If the same game is already in one of the player's library folders, that entry is used
 * (its settings and cover); otherwise the file is added as a single game. The URI grant is
 * passed on to the game screen, so it keeps read access for as long as the game runs.
 * Leaving the game returns to the frontend.
 */
class ExternalLaunchActivity : ComponentActivity() {

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        if (savedInstanceState != null) { finish(); return } // already handled before a recreation
        val uri: Uri? = intent?.data ?: intent?.let { extraUri(it) }
        if (uri == null || uri.scheme != "content") {
            Toast.makeText(this, "Portable Den needs the game as a content:// link (use your frontend's SAF/URI option).",
                Toast.LENGTH_LONG).show()
            finish()
            return
        }
        // Plain views: this screen is only up for a moment before the game's own screen replaces it.
        setContentView(FrameLayout(this).apply {
            setBackgroundColor(Color.BLACK)
            addView(ProgressBar(context), FrameLayout.LayoutParams(WRAP_CONTENT, WRAP_CONTENT, Gravity.CENTER))
        })
        lifecycleScope.launch {
            val db = (application as PortableDenApp).database
            val result = withContext(Dispatchers.IO) {
                EmuProcess.awaitExit(this@ExternalLaunchActivity)
                GameImporter(this@ExternalLaunchActivity, db).import(uri, preferLibraryCopy = true)
            }
            when (result) {
                is GameImporter.Result.Ok -> {
                    val launch = EmulationActivity.intent(this@ExternalLaunchActivity, result.gameId)
                    if (!result.fromLibrary) {
                        // Hand our temporary read permission on to the game screen (other process, same app).
                        launch.setDataAndType(uri, intent.type).addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION)
                    }
                    startActivity(launch)
                }
                is GameImporter.Result.NotAGame -> toast("${result.name} isn't a game Portable Den can play.")
                is GameImporter.Result.Unreadable -> toast("Portable Den wasn't given permission to read ${result.name}.")
            }
            finish()
        }
    }

    private fun toast(text: String) = Toast.makeText(this, text, Toast.LENGTH_LONG).show()

    /** Some launchers put the URI in an extra instead of the data field. */
    private fun extraUri(intent: Intent): Uri? =
        listOf("ROM", "rom", "uri", Intent.EXTRA_STREAM).firstNotNullOfOrNull { key ->
            @Suppress("DEPRECATION")
            when (val v = intent.extras?.get(key)) {
                is Uri -> v
                is String -> runCatching { Uri.parse(v) }.getOrNull()?.takeIf { it.scheme == "content" }
                else -> null
            }
        }
}
