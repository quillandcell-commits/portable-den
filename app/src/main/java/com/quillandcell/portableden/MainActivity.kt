package com.quillandcell.portableden

import android.annotation.SuppressLint
import androidx.lifecycle.ViewModelProvider
import androidx.lifecycle.lifecycleScope
import com.quillandcell.portableden.emu.EmuProcess
import com.quillandcell.portableden.edition.Edition
import android.net.Uri
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import android.os.Bundle
import android.view.InputDevice
import android.view.KeyEvent
import androidx.activity.ComponentActivity
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.compose.setContent
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.ui.platform.LocalContext
import androidx.activity.SystemBarStyle
import androidx.activity.enableEdgeToEdge
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Button
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.lifecycle.viewmodel.compose.viewModel
import com.quillandcell.portableden.emu.EmulationActivity
import com.quillandcell.portableden.home.HomeScreen
import com.quillandcell.portableden.library.LibraryScreen
import com.quillandcell.portableden.library.LibraryViewModel
import com.quillandcell.portableden.licenses.LicensesScreen
import com.quillandcell.portableden.settings.SettingsScreen
import com.quillandcell.portableden.ui.PortableDenTheme
import com.quillandcell.portableden.ui.launchSafely

private enum class Screen { HOME, LIBRARY, SETTINGS, LICENSES }

class MainActivity : ComponentActivity() {
    /**
     * Controller navigation (Retroid, Odin, AYN, any Bluetooth pad): A = select, B = back.
     * Android does this through fallback keys on most devices; doing it explicitly makes it
     * reliable everywhere. The D-pad moves focus through the library as usual.
     */
    @SuppressLint("RestrictedApi") // lint false positive: Activity.dispatchKeyEvent is public API
    override fun dispatchKeyEvent(event: KeyEvent): Boolean {
        val fromPad = event.source and InputDevice.SOURCE_GAMEPAD == InputDevice.SOURCE_GAMEPAD
        if (fromPad) {
            when (event.keyCode) {
                KeyEvent.KEYCODE_BUTTON_A ->
                    return super.dispatchKeyEvent(KeyEvent(event.downTime, event.eventTime, event.action,
                        KeyEvent.KEYCODE_DPAD_CENTER, event.repeatCount, event.metaState, event.deviceId, 0,
                        event.flags, InputDevice.SOURCE_DPAD))
                KeyEvent.KEYCODE_BUTTON_B -> {
                    if (event.action == KeyEvent.ACTION_UP) onBackPressedDispatcher.onBackPressed()
                    return true
                }
            }
        }
        return super.dispatchKeyEvent(event)
    }

    private var launching = false

    /**
     * Starts a game, first waiting (usually 0-1 s) if the previous game's ":emu" process is
     * still shutting down: otherwise the new game screen could land in a dying process.
     */
    private fun play(gameId: Long) {
        if (launching) return
        launching = true
        lifecycleScope.launch {
            try {
                withContext(Dispatchers.IO) { EmuProcess.awaitExit(this@MainActivity) }
                startActivity(EmulationActivity.intent(this@MainActivity, gameId))
            } finally {
                launching = false
            }
        }
    }

    override fun onResume() {
        super.onResume()
        // Lite unlocks (or locks again) the moment Portable Den is installed or removed: no restart.
        Edition.refresh(this)
        // Portable Den: offer once to bring over Lite's saves.
        ViewModelProvider(this)[LibraryViewModel::class.java].checkLiteOffer()
        // Back from a game (or the app): refresh the automatic backup if any save changed.
        ViewModelProvider(this)[LibraryViewModel::class.java].autoBackupIfDue()
    }

    override fun onCreate(savedInstanceState: Bundle?) {
        // The app is always dark, so the status bar icons must stay light even when the phone is in light mode.
        enableEdgeToEdge(SystemBarStyle.dark(android.graphics.Color.TRANSPARENT), SystemBarStyle.dark(android.graphics.Color.TRANSPARENT))
        super.onCreate(savedInstanceState)
        setContent {
            PortableDenTheme {
                val vm: LibraryViewModel = viewModel()
                var screen by rememberSaveable { mutableStateOf(Screen.HOME) }
                // Settings opens from Home or the Library; Back returns to whichever it came from.
                var settingsReturn by rememberSaveable { mutableStateOf(Screen.HOME) }
                fun openSettings(from: Screen) { settingsReturn = from; screen = Screen.SETTINGS }
                val context = LocalContext.current
                val zipPicker = rememberLauncherForActivityResult(ActivityResultContracts.OpenDocument()) { uri ->
                    // Installs it and starts it; from then on it's in the library.
                    uri?.let { vm.openSingleFile(it) { id -> play(id) } }
                }
                val liteOffer by vm.liteOffer.collectAsState()
                val folderHint by vm.folderHint.collectAsState()
                val folderAgain = rememberLauncherForActivityResult(ActivityResultContracts.OpenDocumentTree()) { uri ->
                    vm.folderHintAnswered(chosen = uri != null)
                    uri?.let { vm.addFolder(it) }
                }
                if (liteOffer) {
                    AlertDialog(
                        onDismissRequest = {},
                        title = { Text("Bring over your Lite saves?") },
                        text = {
                            Text("${Edition.LITE_NAME} is on this phone. Copy its game saves and save states " +
                                "into ${Edition.FULL_NAME}? Where both have the same save, the newer one is kept. Lite keeps its own copy.")
                        },
                        confirmButton = { Button(onClick = { vm.importFromLite() }) { Text("Copy now") } },
                        dismissButton = { TextButton(onClick = { vm.dismissLiteOffer() }) { Text("Not now") } },
                    )
                } else folderHint?.let { hint ->
                    AlertDialog(
                        onDismissRequest = { vm.dismissFolderHint() },
                        title = { Text("Choose your games folder") },
                        text = { Text("Android doesn't let one app hand its folder access to another, so pick your games folder once more. The picker opens where it was.") },
                        confirmButton = { Button(onClick = { folderAgain.launchSafely(Uri.parse(hint), context) }) { Text("Choose folder") } },
                        dismissButton = { TextButton(onClick = { vm.dismissFolderHint() }) { Text("Later") } },
                    )
                }
                val coverDownload by vm.coverDownload.collectAsState()
                if (coverDownload == null) {
                    AlertDialog(
                        onDismissRequest = {}, // one tap to answer, asked only once
                        title = { Text("Cover art") },
                        text = { Text("Download cover art for your games? Only game names are sent, to fetch images. No accounts or tracking.") },
                        confirmButton = { Button(onClick = { vm.setCoverDownload(true) }) { Text("Yes") } },
                        dismissButton = { TextButton(onClick = { vm.setCoverDownload(false) }) { Text("No thanks") } },
                    )
                }
                when (screen) {
                    Screen.HOME -> HomeScreen(
                        vm,
                        onPlay = { id -> play(id) },
                        onLibrary = { screen = Screen.LIBRARY },
                        onSettings = { openSettings(Screen.HOME) },
                        onInstall = { zipPicker.launchSafely(arrayOf("application/zip", "application/x-zip-compressed", "application/x-7z-compressed", "application/octet-stream"), context) },
                    )
                    Screen.LIBRARY -> LibraryScreen(
                        vm,
                        onPlay = { id -> play(id) },
                        onSettings = { openSettings(Screen.LIBRARY) },
                        onBack = { screen = Screen.HOME },
                    )
                    Screen.SETTINGS -> SettingsScreen(vm, onLicenses = { screen = Screen.LICENSES }, onBack = { screen = settingsReturn })
                    Screen.LICENSES -> LicensesScreen(onBack = { screen = Screen.SETTINGS })
                }
            }
        }
    }
}
