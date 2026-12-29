package com.quillandcell.portableden.emu

import android.annotation.SuppressLint
import android.content.BroadcastReceiver
import android.content.Context
import android.content.IntentFilter
import android.content.Intent
import android.content.pm.ActivityInfo
import android.content.res.Configuration
import android.graphics.Color
import android.hardware.input.InputManager
import android.net.Uri
import android.os.Build
import android.os.Bundle
import android.os.Process
import android.os.SystemClock
import android.view.Gravity
import android.view.InputDevice
import android.view.View
import android.view.ViewGroup
import android.view.KeyEvent
import android.view.MotionEvent
import android.view.SurfaceHolder
import android.view.SurfaceView
import android.view.WindowManager
import android.widget.FrameLayout
import androidx.activity.ComponentActivity
import androidx.activity.OnBackPressedCallback
import androidx.activity.SystemBarStyle
import androidx.activity.enableEdgeToEdge
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.interaction.MutableInteractionSource
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.Row
import androidx.compose.material3.TextButton
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.material3.Button
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.Text
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.ComposeView
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.dp
import androidx.core.content.ContextCompat
import androidx.core.view.WindowCompat
import androidx.core.view.WindowInsetsCompat
import androidx.core.view.WindowInsetsControllerCompat
import androidx.lifecycle.lifecycleScope
import com.quillandcell.portableden.PortableDenApp
import com.quillandcell.portableden.bridge.NativeBridge
import com.quillandcell.portableden.bridge.SafVfs
import com.quillandcell.portableden.data.AppSettings
import com.quillandcell.portableden.data.Cheat
import com.quillandcell.portableden.data.ScaleMode
import com.quillandcell.portableden.data.ScreenFilter
import com.quillandcell.portableden.data.ScreenOrientation
import com.quillandcell.portableden.data.Game
import com.quillandcell.portableden.data.GamePrefs
import com.quillandcell.portableden.data.GameSettings
import com.quillandcell.portableden.data.allGames
import com.quillandcell.portableden.data.ProfileRepository
import com.quillandcell.portableden.data.TouchVisibility
import com.quillandcell.portableden.disc.Archive
import com.quillandcell.portableden.disc.ArchiveStore
import com.quillandcell.portableden.disc.GameFiles
import com.quillandcell.portableden.disc.GameTitles
import com.quillandcell.portableden.input.GamepadInput
import com.quillandcell.portableden.input.GamepadProfile
import com.quillandcell.portableden.input.KeyResult
import com.quillandcell.portableden.input.Keys
import com.quillandcell.portableden.input.LeftThumb
import com.quillandcell.portableden.input.PadState
import com.quillandcell.portableden.input.TiltInput
import com.quillandcell.portableden.input.TouchLayout
import com.quillandcell.portableden.input.TouchElement
import com.quillandcell.portableden.input.TouchState
import com.quillandcell.portableden.library.gameRow
import com.quillandcell.portableden.saves.PlayTime
import com.quillandcell.portableden.saves.SaveSlots
import com.quillandcell.portableden.saves.SaveStateRepository
import com.quillandcell.portableden.ui.PortableDenTheme
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.currentCoroutineContext
import kotlinx.coroutines.delay
import kotlinx.coroutines.isActive
import kotlinx.coroutines.launch
import kotlinx.coroutines.runBlocking
import kotlinx.coroutines.withContext
import java.io.File
import kotlin.math.roundToInt
import com.quillandcell.portableden.edition.Edition

/**
 * The game screen. A SurfaceView (the native renderer draws into it) with a Compose
 * overlay on top: Smart Touch controls, pause menu, FPS. Touch, tilt and every connected
 * controller all play the one player the console has, mixed together.
 *
 * Runs in the ":emu" process; leaving the game ends that process (clean core state).
 */
class EmulationActivity : ComponentActivity(), SurfaceHolder.Callback, PauseMenuActions {

    companion object {
        private const val EXTRA_GAME_ID = "game_id"
        private const val EXTRA_RESUME = "resume_auto"
        private const val RECOVERY_TICK_MS = 15_000L
        /** On-screen controls that are full-edition in Lite: drawn with a lock. */
        private val LOCKED_TOUCH = setOf(TouchElement.FAST_FORWARD, TouchElement.REWIND, TouchElement.COMBO1, TouchElement.COMBO2)
        /** Total time the exit may take on the main thread (Android's ANR limit is 5 s). */
        private const val EXIT_BUDGET_MS = 3_500L

        /** The game this process is running. It outlives the screen if Android recreates it. */
        private class Session(val gameId: Long, val options: Map<String, String>, var playedMs: Long = 0)
        private var session: Session? = null
        private var live: EmulationActivity? = null
        /** Saves started on the way to the background finish even if the screen is gone by then. */
        private val saver = CoroutineScope(SupervisorJob() + Dispatchers.IO)

        /** [resume]: continue from the Auto slot even if auto-resume is off (used by "Restart to apply"). */
        fun intent(context: Context, gameId: Long, resume: Boolean = false) =
            Intent(context, EmulationActivity::class.java).putExtra(EXTRA_GAME_ID, gameId).putExtra(EXTRA_RESUME, resume)

    }

    private sealed interface Phase {
        data object Loading : Phase
        data object Running : Phase
        data class Failed(val message: String) : Phase
    }

    // ---- Compose-observed state
    private var phase by mutableStateOf<Phase>(Phase.Loading)
    /** 0..100 while a packed game is being unpacked. */
    private var unpackPercent by mutableStateOf<Int?>(null)
    private var menuOpen by mutableStateOf(false)
    private var editingLayout by mutableStateOf(false)
    private var touchVisible by mutableStateOf(true)
    private var layout by mutableStateOf(TouchLayout.DEFAULT)
    private var fpsText by mutableStateOf<String?>(null)
    private var menuModel by mutableStateOf<PauseMenuModel?>(null)
    private var toast by mutableStateOf<String?>(null)
    private var resumedBanner by mutableStateOf(false)
    private var ffSpeed by mutableIntStateOf(1)
    private var remapping by mutableStateOf(false)
    private var capturing by mutableStateOf<PspButton?>(null)
    /** Remap edits this game's own layout (true) or the controller's layout for all games. */
    private var remapForGame = false
    private var cheatsOpen = false
    private var gameSettingsOpen = false
    /** Lite: the upgrade screen is showing in the pause menu. */
    private var upgradeOpen = false
    /** Lite without the paid app (checked again on every resume). */
    private val locked get() = Edition.locked(this)
    /** This game's own button opacity in percent ("Game settings"), or null for the layout's own. */
    private var ownOpacity by mutableStateOf<Int?>(null)
    /** Portrait: the picture sits at the top; controls use the space below it. */
    private var portrait by mutableStateOf(false)
    private var controlsTopPx by mutableIntStateOf(0)
    private var undoBanner by mutableStateOf(false)

    // ---- session
    private lateinit var settings: AppSettings
    private lateinit var profiles: ProfileRepository
    private lateinit var saveStates: SaveStateRepository
    private var resumedFromAuto = false
    private var toastJob: Job? = null
    private var game: Game? = null
    private var gameSettings: GameSettings? = null
    private var preset = GraphicsPreset.HD
    /** What the core was started with; a few settings only take effect at the next start. */
    private var runningOptions: Map<String, String> = emptyMap()
    private var restarting = false
    private var cheats: List<Cheat> = emptyList()
    private var cheatsSupported = true
    /** Button layout for this game only (applied to every controller), or null. */
    private var gameButtons: GamepadProfile? = null
    private var rewinding = false
    private var rewindJob: Job? = null
    private var tilt: TiltInput? = null
    private var tiltX = 0
    private var tiltY = 0
    private var selectPulse = false
    private var layoutLandscape = TouchLayout.DEFAULT
    private var layoutPortrait = TouchLayout.PORTRAIT_DEFAULT
    private lateinit var surfaceView: SurfaceView
    /** Snapshot taken just before a state is loaded, so an accidental load can be undone. */
    private val undoFile by lazy { File(cacheDir, "undo-load.state") }
    private var undoAvailable = false
    private var undoJob: Job? = null
    private var forcedResume = false
    private var captureJob: Job? = null
    /** Key whose release must not reach the menu (it was just captured for a remap). */
    private var swallowKeyUp: Int? = null
    private var touchVisibility = TouchVisibility.AUTO
    private var gameLoaded = false
    private var surfaceReady = false
    private var resumed = false
    private var holder: SurfaceHolder? = null
    private var playStartedAt = 0L
    private var playedMs = 0L
    private val jobs = mutableListOf<Job>()

    // ---- input
    /** [deviceProfile]: this controller's own settings; the live profile may add [gameButtons]. */
    private class Pad(val device: InputDevice, val input: GamepadInput, var deviceProfile: GamepadProfile)
    private val pads = mutableMapOf<Int, Pad>()  // deviceId -> pad
    private var touchState = TouchState()
    private var lastSent: PadState? = null
    private var lastPadDeviceId: Int? = null

    private val inputListener = object : InputManager.InputDeviceListener {
        override fun onInputDeviceAdded(deviceId: Int) = Unit
        override fun onInputDeviceChanged(deviceId: Int) = Unit
        override fun onInputDeviceRemoved(deviceId: Int) {
            pads.remove(deviceId)
            if (lastPadDeviceId == deviceId) {
                lastPadDeviceId = null
                if (remapping) closeRemap() else if (menuOpen) refreshMenuModel()
            }
            if (touchVisibility == TouchVisibility.AUTO && pads.isEmpty()) touchVisible = true
            pushInput()
        }
    }

    // ================================================================ lifecycle
    override fun onCreate(savedInstanceState: Bundle?) {
        // The app is always dark, so the status bar icons must stay light even when the phone is in light mode.
        enableEdgeToEdge(SystemBarStyle.dark(android.graphics.Color.TRANSPARENT), SystemBarStyle.dark(android.graphics.Color.TRANSPARENT))
        super.onCreate(savedInstanceState)
        // First of all, and not in the manifest: a fixed direction there flashed up before the player's own choice.
        settings = AppSettings(this)
        requestedOrientation = (earlyOrientation(intent.getLongExtra(EXTRA_GAME_ID, -1)) ?: settings.orientation).activityInfo()
        window.addFlags(WindowManager.LayoutParams.FLAG_KEEP_SCREEN_ON)
        WindowCompat.getInsetsController(window, window.decorView).apply {
            hide(WindowInsetsCompat.Type.systemBars())
            systemBarsBehavior = WindowInsetsControllerCompat.BEHAVIOR_SHOW_TRANSIENT_BARS_BY_SWIPE
        }
        val db = (application as PortableDenApp).database
        profiles = ProfileRepository(db)
        saveStates = SaveStateRepository(this, db)
        touchVisibility = settings.touchVisibility
        touchVisible = touchVisibility != TouchVisibility.NEVER

        surfaceView = SurfaceView(this).also { it.holder.addCallback(this) }
        val overlay = ComposeView(this).apply { setContent { PortableDenTheme { Overlay() } } }
        val root = FrameLayout(this).apply {
            setBackgroundColor(Color.BLACK)
            addView(surfaceView, FrameLayout.LayoutParams(-1, -1))
            addView(overlay, FrameLayout.LayoutParams(-1, -1))
        }
        setContentView(root)
        // Portrait or landscape follows the actual window shape (also right for split screen).
        root.addOnLayoutChangeListener { v, l, t, r, b, ol, ot, or_, ob ->
            if (r - l != or_ - ol || b - t != ob - ot) v.post { applyViewport() }
        }

        onBackPressedDispatcher.addCallback(this, object : OnBackPressedCallback(true) {
            override fun handleOnBackPressed() = when {
                editingLayout -> finishEditing()
                capturing != null -> cancelCapture()
                remapping -> closeRemap()
                cheatsOpen -> closeCheats()
                gameSettingsOpen -> closeGameSettings()
                menuOpen -> resume()
                phase is Phase.Failed || unpackPercent != null -> finish()
                else -> openMenu()
            }
        })
        getSystemService(InputManager::class.java).registerInputDeviceListener(inputListener, null)

        val gameId = intent.getLongExtra(EXTRA_GAME_ID, -1)
        forcedResume = intent.getBooleanExtra(EXTRA_RESUME, false)
        val other = live?.takeIf { it !== this && !it.isDestroyed }
        val busy = other != null || session?.let { it.gameId != gameId } == true
        if (!busy) live = this
        lifecycleScope.launch {
            if (busy) return@launch switchGame(other, gameId)
            val error = withContext(Dispatchers.IO) { boot(gameId) }
            if (error != null) {
                phase = Phase.Failed(error)
                return@launch
            }
            gameLoaded = true
            phase = Phase.Running
            // Counts as played from the start, so it shows under "Continue playing" even if the phone closes the app.
            game?.let { g -> lifecycleScope.launch(Dispatchers.IO) { runCatching { (application as PortableDenApp).database.games().recordPlay(g.id, System.currentTimeMillis(), 0) } } }
            if (resumedFromAuto && forcedResume) {
                showToast("Applied")
            } else if (resumedFromAuto) {
                resumedBanner = true
                lifecycleScope.launch { delay(8000); resumedBanner = false }
            }
            holder?.let { NativeBridge.setSurface(it.surface) } // surface may have arrived during boot
            applyGameSettings()
            applyViewport()
            updateRunning()
            startLoops()
        }
    }

    /**
     * A launcher opened a game while another one was still in the background. One process runs one
     * game, so save the old one, let this process end and start the new game in a fresh one.
     */
    private suspend fun switchGame(other: EmulationActivity?, gameId: Long) {
        val old = other?.game
        if (other != null && old != null && other.gameLoaded && !other.restarting && settings.autoSaveOnExit) withContext(Dispatchers.IO) {
            if (other.saveStates.save(old, SaveSlots.AUTO)) other.saveStates.record(old, SaveSlots.AUTO)
        }
        restarting = true
        other?.restarting = true
        startActivity(RestartActivity.intent(this, gameId, forcedResume).apply {
            intent.data?.let { setDataAndType(it, intent.type).addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION) }
        })
        other?.finish()
        finish()
    }

    /** @return null on success, else a message for the player. Runs on Dispatchers.IO. */
    private suspend fun boot(gameId: Long): String? {
        val db = (application as PortableDenApp).database
        var g = db.games().get(gameId) ?: return "This game is no longer in your library."
        // Lite: settings for one game, a game's own buttons and cheats are full-edition features.
        val gs = db.gameSettings().get(gameId).takeUnless { locked }
        game = g
        gameSettings = gs
        preset = gs?.graphicsPreset ?: settings.defaultPreset
        gameButtons = gs?.buttonMap?.let { GamepadProfile.decode(it) }
        layoutLandscape = profiles.touchLayout(portrait = false)
        layoutPortrait = profiles.touchLayout(portrait = true)
        layout = if (portrait) layoutPortrait else layoutLandscape
        session?.takeIf { it.gameId == g.id }?.let { s ->
            // Only the screen was recreated: the game is still here, exactly where it was.
            runningOptions = s.options
            playedMs = s.playedMs
            cheats = if (locked) emptyList() else db.cheats().forGame(g.id)
            cheatsSupported = g.gameCode.isNotBlank()
            NativeBridge.setFastForward(1)
            return null
        }

        val path = try {
            gamePath(g)
        } catch (e: ArchiveStore.UnpackError) {
            return e.message
        } ?: return "Portable Den can't open ${g.fileName}. It may have been moved or deleted. If it's still there, open Settings → Game folders and add the folder again."
        g = game ?: g
        val version = runCatching { packageManager.getPackageInfo(packageName, 0).let { if (Build.VERSION.SDK_INT >= 28) it.longVersionCode else @Suppress("DEPRECATION") it.versionCode.toLong() } }.getOrDefault(1L)
        val system = try {
            GameFiles.prepareSystem(this, version)
        } catch (e: java.io.IOException) {
            return "Your phone's storage is full. Free some space and try again."
        }
        val stick = GameFiles.memoryStick(filesDir).apply { mkdirs() }
        cheats = if (locked) emptyList() else db.cheats().forGame(g.id)
        cheatsSupported = g.gameCode.isNotBlank()
        writeCheats()
        NativeBridge.start(system.absolutePath, stick.absolutePath)?.let { return it }
        runningOptions = currentCoreOptions()
        NativeBridge.setOptions(runningOptions)
        NativeBridge.loadGame(path)?.let { why ->
            return "${g.displayTitle} couldn't start: $why\n\nIf the file came from another tool, try a fresh copy of your disc."
        }
        session = Session(g.id, runningOptions)
        NativeBridge.setScreenFilter(gp().screenFilter.nativeId)
        NativeBridge.setScaleMode(gp().scaleMode.nativeId)
        NativeBridge.setVolume(settings.gameVolume / 100f)
        NativeBridge.setRewind(settings.rewindSeconds * 1000)
        // Lemuroid-style pick-up-and-play: continue from the Auto slot (with "Start fresh").
        if ((forcedResume || gp().autoResume) && saveStates.has(g, SaveSlots.AUTO)) {
            resumedFromAuto = saveStates.load(g, SaveSlots.AUTO)
        }
        return null
    }

    /** Where the core finds the game: a real path for installed homebrew, else through [SafVfs]. */
    private suspend fun gamePath(g: Game): String? {
        val uri = Uri.parse(g.documentUri)
        if (uri.scheme == "file") return uri.path?.takeIf { File(it).isFile }
        SafVfs.init(this)
        val readable = runCatching { contentResolver.openFileDescriptor(uri, "r")?.use { true } }.getOrNull() == true
        if (!readable) return null
        if (Archive.isArchive(g.fileName)) return unpacked(g, uri)
        val folder = g.folderId?.let { id -> (application as PortableDenApp).database.folders().observeAllOnce().firstOrNull { it.id == id } }
        if (folder != null && g.relativePath.isNotEmpty()) {
            SafVfs.registerFolder(folder.id, Uri.parse(folder.treeUri))
            return SafVfs.folderPath(folder.id, g.relativePath)
        }
        return SafVfs.registerFile(g.id, g.fileName, uri)
    }

    /** A packed game: unpacks it (once), and fills in what the library couldn't see from outside. */
    private suspend fun unpacked(g: Game, uri: Uri): String {
        val job = currentCoroutineContext()[Job]
        val file = ArchiveStore(this).open(uri, g.fileName, g.fileSize, g.fileLastModified,
            progress = { pct -> runOnUiThread { unpackPercent = pct } }, cancelled = { job?.isActive == false })
        runOnUiThread { unpackPercent = null }
        if (g.gameCode.isEmpty() && g.headerTitle.isEmpty()) {
            GameFiles.probe(contentResolver, Uri.fromFile(file))?.let { info ->
                val better = gameRow(g, g.folderId, g.documentUri, g.relativePath, g.fileName, "", g.fileSize, g.fileLastModified, info)
                    .let { if (info.title.length >= 2) it.copy(displayTitle = GameTitles.pick(info, g.fileName, "")) else it }
                GameFiles.saveIcon(filesDir, better.saveKey, info.icon)
                (application as PortableDenApp).database.games().upsert(better)
                game = better
            }
        }
        return file.absolutePath
    }

    private fun currentCoreOptions(): Map<String, String> = CoreSettings.build(
        preset = preset,
        upscale = gameSettings?.upscaleFactor ?: settings.defaultUpscale,
        defaults = settings.coreDefaults,
        game = CoreSettings.decode(gameSettings?.coreOptions),
        texturePacks = settings.hiResTextures && TexturePacks.hasFor(filesDir, game?.gameCode.orEmpty()),
        cheats = cheats.any { it.enabled },
    )

    private fun writeCheats() {
        val id = game?.gameCode.orEmpty()
        if (id.isBlank()) return
        CheatCodes.writeFile(GameFiles.memoryStick(filesDir), id, cheats.filter { it.enabled }.map { it.name to it.code })
    }

    /** Sends the enabled cheats to the core (call off the main thread). */
    private fun applyCheats() {
        writeCheats()
        NativeBridge.setOptions(currentCoreOptions())
        NativeBridge.reloadCheats()
    }

    // ---- portrait / landscape
    private fun ScreenOrientation.activityInfo() = when (this) {
        ScreenOrientation.LANDSCAPE -> ActivityInfo.SCREEN_ORIENTATION_SENSOR_LANDSCAPE
        ScreenOrientation.PORTRAIT -> ActivityInfo.SCREEN_ORIENTATION_SENSOR_PORTRAIT
        ScreenOrientation.AUTO -> ActivityInfo.SCREEN_ORIENTATION_FULL_USER
    }

    override fun onConfigurationChanged(newConfig: Configuration) {
        super.onConfigurationChanged(newConfig)
        surfaceView.post { applyViewport() }
    }

    /**
     * Landscape: the picture fills the screen (letterboxed by the renderer). Portrait: the
     * picture takes the top, below any camera cutout, and touch controls get the rest.
     */
    private fun applyViewport() {
        val root = surfaceView.parent as? View ?: return
        val w = root.width
        val h = root.height
        if (w == 0 || h == 0) return
        val nowPortrait = h > w
        val lp = surfaceView.layoutParams as FrameLayout.LayoutParams
        if (nowPortrait) {
            val aspect = 480f / 272f
            val top = if (Build.VERSION.SDK_INT >= 28) root.rootWindowInsets?.displayCutout?.safeInsetTop ?: 0 else 0
            val vh = (w / aspect).roundToInt().coerceAtMost(h / 2)
            if (lp.height != vh || lp.topMargin != top || lp.gravity != Gravity.TOP) {
                lp.width = ViewGroup.LayoutParams.MATCH_PARENT
                lp.height = vh
                lp.topMargin = top
                lp.gravity = Gravity.TOP
                surfaceView.layoutParams = lp
            }
            controlsTopPx = top + vh
        } else {
            if (lp.height != ViewGroup.LayoutParams.MATCH_PARENT || lp.topMargin != 0) {
                lp.width = ViewGroup.LayoutParams.MATCH_PARENT
                lp.height = ViewGroup.LayoutParams.MATCH_PARENT
                lp.topMargin = 0
                lp.gravity = Gravity.NO_GRAVITY
                surfaceView.layoutParams = lp
            }
            controlsTopPx = 0
        }
        if (nowPortrait != portrait || layout !== (if (nowPortrait) layoutPortrait else layoutLandscape)) {
            if (!editingLayout) {
                portrait = nowPortrait
                layout = if (nowPortrait) layoutPortrait else layoutLandscape
            }
        }
    }

    private fun startLoops() {
        jobs += lifecycleScope.launch { // Play time + crash recovery (rolling state every N minutes of actual play)
            var playedSince = 0L
            while (isActive) {
                delay(RECOVERY_TICK_MS)
                val minutes = settings.recoveryMinutes
                if (!isRunning()) continue
                game?.let { g -> withContext(Dispatchers.IO) { runCatching { PlayTime.add(filesDir, g.saveKey, RECOVERY_TICK_MS / 1000) } } }
                if (minutes == 0) continue
                playedSince += RECOVERY_TICK_MS
                if (playedSince < minutes * 60_000L) continue
                val g = game ?: continue
                playedSince = 0
                withContext(Dispatchers.IO) {
                    if (saveStates.saveRecovery(g)) saveStates.record(g, SaveSlots.RECOVERY)
                }
            }
        }
        jobs += lifecycleScope.launch { // FPS counter
            var lastFrames = NativeBridge.stats().framesRun
            var lastTime = System.nanoTime()
            while (isActive) {
                delay(500)
                if (NativeBridge.contextLost()) { restartToApply(); return@launch } // graphics driver reset
                if (!settings.showFps) { fpsText = null; continue }
                val s = NativeBridge.stats()
                val now = System.nanoTime()
                fpsText = "%.0f fps".format((s.framesRun - lastFrames) * 1e9 / (now - lastTime))
                lastFrames = s.framesRun; lastTime = now
            }
        }
    }

    private fun isRunning() = gameLoaded && resumed && surfaceReady && !menuOpen && !editingLayout

    private fun updateRunning() {
        if (!gameLoaded) return
        val run = isRunning()
        NativeBridge.setPaused(!run)
        val now = SystemClock.elapsedRealtime()
        if (run && playStartedAt == 0L) playStartedAt = now
        if (!run && playStartedAt != 0L) { playedMs += now - playStartedAt; playStartedAt = 0L }
        if (run && gp().tilt) startTilt() else stopTilt()
        if (!run) stopRewind()
    }

    override fun onResume() {
        super.onResume()
        // Lite: Portable Den may have been installed (or removed) while we were away.
        checkEntitlement()
        if (Edition.isLite) runCatching {
            ContextCompat.registerReceiver(this, packageWatcher, IntentFilter().apply {
                addAction(Intent.ACTION_PACKAGE_ADDED); addAction(Intent.ACTION_PACKAGE_REMOVED)
                addAction(Intent.ACTION_PACKAGE_CHANGED); addAction(Intent.ACTION_PACKAGE_REPLACED)
                addDataScheme("package")
            }, ContextCompat.RECEIVER_NOT_EXPORTED)
            watching = true
        }
        resumed = true
        updateRunning()
    }

    /**
     * Lite: is Portable Den (still) here? Looked up fresh. Portable Den arriving unlocks the game's own
     * settings, buttons and cheats now; Portable Den being removed or disabled switches the full-edition
     * features off right here, without ending the game (settings that only take effect on a restart wait
     * for the next time the game is opened).
     */
    private fun checkEntitlement() {
        val wasLocked = locked
        Edition.refresh(this)
        if (wasLocked && !locked) unlockedNow()
        if (!wasLocked && locked && gameLoaded) relockedNow()
    }

    /** [locked], checked fresh: every full-edition action asks this right before it runs. */
    private fun lockedNow(): Boolean {
        if (Edition.isLite) checkEntitlement()
        return locked
    }

    /** Lite, while on screen: Portable Den installed, removed, disabled or updated. */
    private var watching = false
    private val packageWatcher = object : BroadcastReceiver() {
        override fun onReceive(context: Context, intent: Intent) {
            if (intent.data?.schemeSpecificPart == Edition.FULL_PACKAGE) checkEntitlement()
        }
    }

    override fun onPause() {
        if (watching) { runCatching { unregisterReceiver(packageWatcher) }; watching = false }
        resumed = false
        updateRunning()
        super.onPause()
    }

    override fun onStop() {
        super.onStop()
        // Backgrounded: Android may kill us without onDestroy, so write the Auto slot now.
        if (!isFinishing && !restarting && gameLoaded && settings.autoSaveOnExit) {
            val g = game ?: return
            saver.launch { runCatching { if (saveStates.save(g, SaveSlots.AUTO)) saveStates.record(g, SaveSlots.AUTO) } }
        }
    }

    override fun onDestroy() {
        jobs.forEach { it.cancel() }
        getSystemService(InputManager::class.java).unregisterInputDeviceListener(inputListener)
        super.onDestroy()
        if (live === this) live = null
        if (!isFinishing) session?.playedMs = playedMs
        if (isFinishing) {
            updateRunning()
            // Everything that must happen on the way out (Auto-save, play time, battery-save flush
            // and core shutdown) runs in order on one worker thread with ONE shared time budget,
            // well under Android's 5 s ANR limit. A wedged ROM (retro_run() never returns) or slow
            // storage can't freeze the exit: after the budget the process is killed regardless.
            // Every file write is atomic (temp file + rename), so a cut-off write leaves the old file.
            val g = game
            val autoSave = gameLoaded && settings.autoSaveOnExit && !restarting
            val seconds = playedMs / 1000
            val db = (application as PortableDenApp).database
            val shutdown = Thread {
                if (g != null) {
                    if (autoSave) runCatching {
                        if (saveStates.save(g, SaveSlots.AUTO)) runBlocking { saveStates.record(g, SaveSlots.AUTO) }
                    }
                    runCatching { runBlocking { db.games().recordPlay(g.id, System.currentTimeMillis(), seconds) } }
                    runCatching { com.quillandcell.portableden.data.ReviewPrompt.recordSession(applicationContext, seconds) }
                }
                NativeBridge.stop()
            }.apply { start() }
            shutdown.join(EXIT_BUDGET_MS)
            Process.killProcess(Process.myPid())
        }
    }

    // ================================================================ surface
    override fun surfaceCreated(holder: SurfaceHolder) {
        this.holder = holder
        surfaceReady = true
        if (gameLoaded) NativeBridge.setSurface(holder.surface)
        updateRunning()
    }

    override fun surfaceChanged(holder: SurfaceHolder, format: Int, width: Int, height: Int) {
        // While a game runs the renderer reads the window size every frame; a paused picture needs a nudge.
        if (gameLoaded) NativeBridge.redraw()
    }

    override fun surfaceDestroyed(holder: SurfaceHolder) {
        surfaceReady = false
        this.holder = null
        updateRunning()
        if (gameLoaded) NativeBridge.setSurface(null) // blocks until the render thread lets go
    }

    // ================================================================ overlay
    @androidx.compose.runtime.Composable
    private fun Overlay() {
        Box(Modifier.fillMaxSize()) {
            when (val p = phase) {
                Phase.Loading -> Column(
                    Modifier.align(Alignment.Center).padding(32.dp),
                    horizontalAlignment = Alignment.CenterHorizontally,
                    verticalArrangement = Arrangement.spacedBy(16.dp),
                ) {
                    CircularProgressIndicator()
                    unpackPercent?.let {
                        Text("Unpacking… $it%", color = androidx.compose.ui.graphics.Color.White)
                        Text("Only needed the first time.", color = androidx.compose.ui.graphics.Color.LightGray)
                    }
                }
                is Phase.Failed -> Column(
                    Modifier.align(Alignment.Center).padding(32.dp),
                    horizontalAlignment = Alignment.CenterHorizontally,
                    verticalArrangement = Arrangement.spacedBy(16.dp),
                ) {
                    Text(p.message, color = androidx.compose.ui.graphics.Color.White, textAlign = TextAlign.Center)
                    Button(onClick = { finish() }) { Text("Back to library") }
                }
                Phase.Running -> {
                    if ((touchVisible && !menuOpen) || editingLayout) {
                        val topDp = with(LocalDensity.current) { controlsTopPx.toDp() }
                        // Lite: combo buttons are off for drawing and for touch input alike (the editor still shows them, locked).
                        val playLayout = if (locked && !editingLayout) layout.withShown(TouchElement.COMBO1, false).withShown(TouchElement.COMBO2, false) else layout
                        Box(Modifier.fillMaxSize().padding(top = topDp)) { TouchControls(
                            layout = ownOpacity?.takeIf { !editingLayout }?.let { playLayout.copy(opacity = it / 100f) } ?: playLayout,
                            editing = editingLayout,
                            haptics = settings.haptics,
                            onState = { s -> touchState = s; pushInput() },
                            onMenu = ::openMenu,
                            onLayoutChange = { layout = it },
                            onEditDone = ::finishEditing,
                            onEditReset = {
                                layout = if (portrait) TouchLayout.PORTRAIT_DEFAULT else TouchLayout.DEFAULT
                            },
                            fastForwardActive = ffSpeed > 1,
                            onFastForward = ::fastForwardTapped,
                            lockedElements = if (locked) LOCKED_TOUCH else emptySet(),
                            onLocked = { finishEditing(); showUpgrade() },
                            rewindOn = settings.rewindSeconds > 0,
                            onRewind = { on -> if (on) startRewind() else stopRewind() },
                        ) }
                    } else if (!touchVisible && !menuOpen && touchVisibility == TouchVisibility.AUTO) {
                        // Hidden because a controller is in use: any tap brings the buttons back.
                        Box(Modifier.fillMaxSize().clickable(
                            interactionSource = remember { MutableInteractionSource() }, indication = null,
                        ) { touchVisible = true })
                    }
                    val status = listOfNotNull(fpsText, if (ffSpeed > 1) "▶▶ ${ffSpeed}×" else null)
                    if (status.isNotEmpty()) {
                        Text(status.joinToString("  ·  "), color = androidx.compose.ui.graphics.Color.White,
                            modifier = Modifier.align(Alignment.TopCenter)
                                .padding(top = if (portrait) with(LocalDensity.current) { controlsTopPx.toDp() } else 60.dp))
                    }
                    if (resumedBanner && !menuOpen) {
                        androidx.compose.foundation.layout.Row(
                            Modifier.align(Alignment.TopCenter).padding(top = 56.dp)
                                .androidxBackground(),
                            verticalAlignment = Alignment.CenterVertically,
                        ) {
                            Text("Resumed where you left off", color = androidx.compose.ui.graphics.Color.White,
                                modifier = Modifier.padding(start = 16.dp))
                            androidx.compose.material3.TextButton(onClick = {
                                resumedBanner = false
                                NativeBridge.reset()
                                showToast("Started fresh (your Auto-save is kept until you exit)")
                            }) { Text("Start fresh") }
                        }
                    }
                    if (undoBanner && !menuOpen) {
                        Row(
                            Modifier.align(Alignment.TopCenter).padding(top = 56.dp).androidxBackground(),
                            verticalAlignment = Alignment.CenterVertically,
                        ) {
                            Text("State loaded", color = androidx.compose.ui.graphics.Color.White,
                                modifier = Modifier.padding(start = 16.dp))
                            TextButton(onClick = ::undoLoad) { Text("Undo") }
                        }
                    }
                    toast?.let {
                        Text(it, color = androidx.compose.ui.graphics.Color.White,
                            modifier = Modifier.align(Alignment.BottomCenter).padding(bottom = 32.dp).androidxBackground()
                                .padding(horizontal = 16.dp, vertical = 8.dp))
                    }
                    if (menuOpen) menuModel?.let { PauseMenu(it, this@EmulationActivity) }
                }
            }
        }
    }

    // ================================================================ pause menu
    private fun openMenu() {
        if (phase !is Phase.Running || menuOpen) return
        refreshMenuModel()
        menuOpen = true
        touchState = TouchState()
        pushInput()
        updateRunning()
    }

    private fun refreshMenuModel() {
        val pad = lastPadDeviceId?.let { pads[it] }
        val slots = game?.let { saveStates.list(it) }.orEmpty()
        menuModel = PauseMenuModel(
            title = game?.displayTitle ?: "",
            preset = preset,
            touchVisibility = touchVisibility,
            padName = pad?.device?.name,
            padProfile = pad?.input?.profile,
            remapProfile = pad?.let { if (remapForGame) gameButtons?.let { gb -> it.deviceProfile.withButtonsFrom(gb) } ?: it.deviceProfile else it.deviceProfile },
            remapForGame = remapForGame,
            hasGameLayout = gameButtons != null,
            fastForward = ffSpeed,
            fastForwardSpeed = gp().fastForwardSpeed,
            slots = slots,
            hasQuickSave = slots.any { it.slot == SaveSlots.QUICK },
            upscale = gameSettings?.upscaleFactor,
            defaultFactor = settings.defaultUpscale ?: preset.factor,
            coreOptions = CoreSettings.decode(gameSettings?.coreOptions),
            inheritedOptions = preset.coreOptions() + settings.coreDefaults,
            needsRestart = CoreSettings.restartNeeded(runningOptions, currentCoreOptions()),
            scaleMode = gp().scaleMode,
            leftThumb = layout.leftThumb,
            rewindSeconds = settings.rewindSeconds,
            tilt = gp().tilt,
            tiltDegrees = settings.tiltDegrees,
            remapping = remapping && pad != null,
            capturing = capturing,
            orientation = gp().orientation,
            screenFilter = gp().screenFilter,
            cheatsOpen = cheatsOpen,
            gameSettingsOpen = gameSettingsOpen,
            gamePrefs = gp(),
            allGamesOpacity = ((if (portrait) layoutPortrait else layoutLandscape).opacity * 100).roundToInt(),
            cheats = cheats,
            cheatsSupported = cheatsSupported,
            undoAvailable = undoAvailable,
            gameVolume = settings.gameVolume,
            recoveryMinutes = settings.recoveryMinutes,
            locked = locked,
            upgradeOpen = upgradeOpen,
            fullInstalled = upgradeOpen && Edition.fullInstalled(this),
        )
    }

    private fun showToast(text: String) {
        toast = text
        toastJob?.cancel()
        toastJob = lifecycleScope.launch { delay(2500); toast = null }
    }

    // ---- save states (all disk + native work off the main thread)
    override fun quickSave() = saveSlot(SaveSlots.QUICK)
    override fun quickLoad() = loadSlot(SaveSlots.QUICK)

    override fun saveSlot(slot: Int) {
        if (lockedNow() && slot != SaveSlots.QUICK) { showUpgrade(); return }
        val g = game ?: return
        lifecycleScope.launch {
            val ok = withContext(Dispatchers.IO) { saveStates.save(g, slot).also { if (it) saveStates.record(g, slot) } }
            showToast(if (ok) "Saved · ${SaveSlots.label(slot)}" else "Couldn't save")
            if (menuOpen) refreshMenuModel()
        }
    }

    override fun loadSlot(slot: Int) {
        if (lockedNow() && slot != SaveSlots.QUICK && slot != SaveSlots.AUTO) { showUpgrade(); return }
        val g = game ?: return
        lifecycleScope.launch {
            val ok: Boolean? = withContext(Dispatchers.IO) {
                if (!saveStates.has(g, slot)) {
                    null
                } else {
                    // Keep "right now" so a load pressed by mistake can be undone.
                    undoAvailable = NativeBridge.saveState(undoFile.absolutePath)
                    saveStates.load(g, slot)
                }
            }
            if (ok == null) { showToast("${SaveSlots.label(slot)} is empty"); return@launch }
            if (ok) {
                showToast("Loaded · ${SaveSlots.label(slot)}")
                if (undoAvailable) showUndoBanner()
            } else {
                showToast(loadFailureMessage(g, slot))
            }
            if (ok && menuOpen) resume()
        }
    }

    private fun showUndoBanner() {
        if (lockedNow()) return // "Undo load" is a full-edition feature
        undoBanner = true
        undoJob?.cancel()
        undoJob = lifecycleScope.launch { delay(6000); undoBanner = false }
    }

    /** Goes back to the moment just before the last state load. */
    override fun undoLoad() {
        undoBanner = false
        undoJob?.cancel()
        if (lockedNow()) { undoAvailable = false; refreshMenuModel(); return } // a full-edition feature
        if (!undoAvailable) return
        lifecycleScope.launch {
            val ok = withContext(Dispatchers.IO) { NativeBridge.loadState(undoFile.absolutePath) }
            undoAvailable = false
            showToast(if (ok) "Undone: back to before the load" else "Couldn't undo")
            if (menuOpen) { refreshMenuModel(); if (ok) resume() }
        }
    }

    /** A state from an older Portable Den/core version can't always be read: say so plainly. */
    private suspend fun loadFailureMessage(g: Game, slot: Int): String {
        val saved = withContext(Dispatchers.IO) {
            runCatching { (application as PortableDenApp).database.saveStates().get(g.id, slot)?.coreVersion }.getOrNull()
        }
        val now = runCatching { NativeBridge.coreName() }.getOrNull()
        return if (saved != null && now != null && saved != now) {
            "That state was made by an older version of Portable Den and can't be loaded. Your in-game save is safe."
        } else {
            "Couldn't load that state"
        }
    }

    override fun deleteSlot(slot: Int) {
        val g = game ?: return
        lifecycleScope.launch {
            withContext(Dispatchers.IO) { saveStates.delete(g, slot) }
            refreshMenuModel()
        }
    }

    // ---- fast-forward
    override fun setFastForward(speed: Int) {
        if (lockedNow() && speed > 1) { showUpgrade(); return }
        ffSpeed = speed.coerceIn(1, 8)
        val chosen = ffSpeed
        if (chosen > 1) scoped(GamePrefs.FF, "$chosen") { settings.fastForwardSpeed = chosen }
        NativeBridge.setFastForward(ffSpeed)
        if (menuOpen) refreshMenuModel()
    }

    private fun toggleFastForward() {
        // Lite, controller shortcut: a short note, never a screen in the middle of play.
        setFastForward(if (ffSpeed > 1) 1 else gp().fastForwardSpeed)
    }

    /** Lite: the on-screen ▶▶ was tapped. The player asked for it, so pause and show what it is. */
    private fun fastForwardTapped() {
        if (!lockedNow()) { toggleFastForward(); return }
        openMenu()
        showUpgrade()
    }

    // ---- Lite
    override fun showUpgrade() {
        if (!menuOpen) openMenu()
        upgradeOpen = true
        refreshMenuModel()
    }

    override fun closeUpgrade() { upgradeOpen = false; refreshMenuModel() }

    override fun openFull() {
        upgradeOpen = false
        refreshMenuModel()
        Edition.openFull(this)
    }

    /** Portable Den was just installed: this game's own settings, buttons and cheats apply now. */
    /** Lite again (Portable Den went away): back to Lite's rules while the game keeps running. */
    private fun relockedNow() {
        ffSpeed = 1
        NativeBridge.setFastForward(1)
        stopRewind()
        NativeBridge.setRewind(0)
        gameSettings = null
        gameButtons = null
        cheats = emptyList()
        cheatsOpen = false
        gameSettingsOpen = false
        remapping = false
        captureJob?.cancel() // a button capture that was waiting ends here; nothing it hears is saved
        capturing = null
        undoJob?.cancel() // and so does an "Undo load" offer
        undoBanner = false
        undoAvailable = false
        pads.keys.drop(1).forEach { pads.remove(it) } // Lite: one controller
        pads.values.forEach { it.deviceProfile = it.deviceProfile.withButtonsFrom(GamepadProfile()) }
        refreshPadProfiles()
        preset = settings.defaultPreset
        lifecycleScope.launch {
            withContext(Dispatchers.IO) { runCatching { applyCheats() } }
            applyGameSettings()
            refreshMenuModel()
        }
    }

    private fun unlockedNow() {
        val g = game ?: return
        lifecycleScope.launch {
            val db = (application as PortableDenApp).database
            val gs = withContext(Dispatchers.IO) { db.gameSettings().get(g.id) }
            val c = withContext(Dispatchers.IO) { db.cheats().forGame(g.id) }
            gameSettings = gs
            gameButtons = gs?.buttonMap?.let { GamepadProfile.decode(it) }
            gs?.graphicsPreset?.let { preset = it }
            cheats = c
            pads.values.forEach { p -> p.deviceProfile = withContext(Dispatchers.IO) { profiles.gamepadProfile(p.device.descriptor, p.device.name) } }
            refreshPadProfiles()
            withContext(Dispatchers.IO) { runCatching { applyCheats() } }
            upgradeOpen = false
            applyGameSettings()
            NativeBridge.setRewind(settings.rewindSeconds * 1000)
            refreshMenuModel()
        }
    }

    override fun resume() {
        upgradeOpen = false
        captureJob?.cancel()
        capturing = null
        remapping = false
        cheatsOpen = false
        gameSettingsOpen = false
        menuOpen = false
        updateRunning()
    }

    override fun reset() {
        NativeBridge.reset()
        resume()
    }

    override fun exit() = finish()

    /** Sends the settings that can change while playing; the rest wait for a restart. */
    private fun pushOptions() {
        val wanted = currentCoreOptions()
        NativeBridge.setOptions(wanted.filterKeys { k -> CoreSettings.ALL.none { it.key == k && it.needsRestart } })
        refreshMenuModel()
    }

    override fun setPreset(p: GraphicsPreset) {
        if (lockedNow()) {
            if (p.factor > 1) { showUpgrade(); return }
            // Lite has no settings for one game: the choice is for every game.
            preset = p
            settings.defaultPreset = p
            pushOptions()
            return
        }
        preset = p
        saveGameSettings { it.copy(graphicsPreset = p) }
        pushOptions()
    }

    override fun setCoreOption(key: String, value: String?) {
        if (lockedNow()) { showUpgrade(); return }
        val now = CoreSettings.decode(gameSettings?.coreOptions)
        val next = if (value == null) now - key else now + (key to value)
        saveGameSettings { it.copy(coreOptions = CoreSettings.encode(next).ifEmpty { null }) }
        pushOptions()
    }

    override fun setScaleMode(m: ScaleMode, forGame: Boolean) {
        scoped(GamePrefs.SCALE, m.name, forGame) { settings.scaleMode = m }
        NativeBridge.setScaleMode(gp().scaleMode.nativeId)
        refreshMenuModel()
    }

    override fun setLeftThumb(t: LeftThumb) {
        val l = layout.withLeftThumb(t)
        layout = l
        if (portrait) layoutPortrait = l else layoutLandscape = l
        val forPortrait = portrait
        lifecycleScope.launch(Dispatchers.IO) { profiles.saveTouchLayout(l, portrait = forPortrait) }
        refreshMenuModel()
    }

    // ---- rewind (hold ◀◀, or Select + X on a controller)
    override fun setRewindSeconds(seconds: Int) {
        if (lockedNow() && seconds > 0) { showUpgrade(); return }
        settings.rewindSeconds = seconds
        NativeBridge.setRewind(seconds * 1000)
        refreshMenuModel()
    }

    private fun startRewind() {
        if (settings.rewindSeconds == 0 || rewindJob?.isActive == true || !isRunning()) return
        NativeBridge.setPaused(true)
        rewindJob = lifecycleScope.launch {
            while (isActive) {
                val left = withContext(Dispatchers.IO) { NativeBridge.rewindStep() }
                if (left < 0) showToast("Nothing to rewind to yet")
                if (left <= 0) break
                delay(250)
            }
        }
    }

    private fun stopRewind() {
        val job = rewindJob ?: return
        rewindJob = null
        job.cancel()
        if (isRunning()) NativeBridge.setPaused(false)
    }

    // ---- tilt steering
    override fun setTilt(on: Boolean) { if (lockedNow() && on) { showUpgrade(); return }; scoped(GamePrefs.TILT, "$on") { settings.tilt = on }; refreshMenuModel() }
    override fun setTiltDegrees(degrees: Int) { settings.tiltDegrees = degrees; refreshMenuModel() }

    private fun startTilt() {
        if (tilt != null) return
        // However the phone is held at this moment counts as "level".
        tilt = TiltInput(this, settings.tiltDegrees) { x, y -> tiltX = x; tiltY = y; pushInput() }.also { it.start() }
    }

    private fun stopTilt() {
        tilt?.stop()
        tilt = null
        if (tiltX != 0 || tiltY != 0) { tiltX = 0; tiltY = 0; pushInput() }
    }

    /** The game's picture at full resolution, without any on-screen button. */
    override fun takeScreenshot() {
        val title = game?.displayTitle ?: "Game"
        lifecycleScope.launch {
            val ok = withContext(Dispatchers.IO) { runCatching { Screenshots.save(this@EmulationActivity, title) }.getOrDefault(false) }
            showToast(if (ok) (if (Build.VERSION.SDK_INT >= 29) "Saved to Pictures/Portable Den" else "Picture saved in Android/data/$packageName/files/Pictures") else "Couldn't save the picture")
        }
    }

    override fun setOrientation(o: ScreenOrientation, forGame: Boolean) {
        scoped(GamePrefs.ORIENTATION, o.name, forGame) { settings.orientation = o }
        requestedOrientation = gp().orientation.activityInfo()
        refreshMenuModel()
    }

    override fun setScreenFilter(f: ScreenFilter) {
        if (lockedNow() && f != ScreenFilter.NONE) { showUpgrade(); return }
        scoped(GamePrefs.FILTER, f.name) { settings.screenFilter = f }
        NativeBridge.setScreenFilter(gp().screenFilter.nativeId)
        refreshMenuModel()
    }

    // ---- Game settings (this game's own values; see GamePrefs)
    private fun gp() = GamePrefs(settings.allGames(), gameSettings)

    /**
     * A change made in the pause menu: it goes to this game's own value if the game has one (or the
     * player chose "This game only"), and to the setting for all games otherwise.
     */
    private fun scoped(key: String, value: String, forGame: Boolean = false, allGames: () -> Unit) {
        if (forGame || gp().hasOwn(key)) saveGameSettings { GamePrefs.with(it, key, value) } else allGames()
    }

    /** The game's own screen direction, read before the first frame so it never flashes the other way. */
    private fun earlyOrientation(gameId: Long): ScreenOrientation? = runCatching {
        (application as PortableDenApp).database.openHelper.readableDatabase
            .query("SELECT overrides FROM game_settings WHERE game_id = ?", arrayOf<Any>(gameId))
            .use { c -> if (c.moveToFirst()) c.getString(0) else null }
    }.getOrNull()?.let { GamePrefs.decode(it)[GamePrefs.ORIENTATION] }
        ?.let { n -> ScreenOrientation.entries.firstOrNull { it.name == n } }

    /** Applies everything Game settings controls, straight away. */
    private fun applyGameSettings() {
        val p = gp()
        requestedOrientation = p.orientation.activityInfo()
        NativeBridge.setScaleMode(p.scaleMode.nativeId)
        NativeBridge.setScreenFilter(p.screenFilter.nativeId)
        if (touchVisibility != p.touchVisibility) {
            touchVisibility = p.touchVisibility
            touchVisible = p.touchVisibility != TouchVisibility.NEVER
        }
        ownOpacity = p.buttonOpacity
        if (ffSpeed > 1 && ffSpeed != p.fastForwardSpeed) { ffSpeed = p.fastForwardSpeed; NativeBridge.setFastForward(ffSpeed) }
        updateRunning() // tilt
        if (preset != p.preset) preset = p.preset
        if (gameLoaded) pushOptions() else refreshMenuModel() // graphics and resolution
    }

    override fun openGameSettings() { if (lockedNow()) { showUpgrade(); return }; gameSettingsOpen = true; refreshMenuModel() }

    /** Closing Game settings goes straight back to the game. */
    override fun closeGameSettings() = resume()

    override fun setGameSetting(key: String, value: String?) {
        saveGameSettings { GamePrefs.with(it, key, value) }
        applyGameSettings()
    }

    override fun clearGameSettings() {
        saveGameSettings { GamePrefs.cleared(it) }
        applyGameSettings()
    }

    // ---- cheats
    override fun openCheats() { if (lockedNow()) { showUpgrade(); return }; cheatsOpen = true; refreshMenuModel() }

    override fun closeCheats() { cheatsOpen = false; refreshMenuModel() }

    /** @return an error for the player, or null when the cheat was added. */
    override fun addCheat(name: String, code: String): String? {
        val g = game ?: return "No game"
        val parsed = CheatCodes.parse(code)
        if (parsed is CheatCodes.Result.Error) return parsed.message
        parsed as CheatCodes.Result.Ok
        val cheat = Cheat(gameId = g.id, name = name.trim().ifEmpty { "Cheat ${cheats.size + 1}" }.take(60),
            code = parsed.code, enabled = true)
        updateCheats { db ->
            val id = db.cheats().upsert(cheat)
            cheats + cheat.copy(id = id)
        }
        return null
    }

    override fun toggleCheat(id: Long, enabled: Boolean) = updateCheats { db ->
        db.cheats().setEnabled(id, enabled)
        cheats.map { if (it.id == id) it.copy(enabled = enabled) else it }
    }

    override fun deleteCheat(id: Long) = updateCheats { db ->
        db.cheats().delete(id)
        cheats.filter { it.id != id }
    }

    private fun updateCheats(change: suspend (com.quillandcell.portableden.data.AppDatabase) -> List<Cheat>) {
        lifecycleScope.launch {
            withContext(Dispatchers.IO) {
                cheats = change((application as PortableDenApp).database)
                applyCheats()
            }
            refreshMenuModel()
        }
    }

    // ---- resolution
    override fun setUpscale(factor: Int?) {
        if (lockedNow()) { if ((factor ?: 1) > 1) showUpgrade() else refreshMenuModel(); return }
        saveGameSettings { it.copy(upscaleFactor = factor) }
        pushOptions()
    }

    /**
     * Saves to the Auto slot, ends this :emu process and starts the game again (via
     * [RestartActivity] in the main process, which waits for this one to be gone) so the new
     * settings take effect. The player lands back exactly where they were.
     */
    override fun restartToApply() {
        val g = game ?: return
        if (restarting) return
        restarting = true
        NativeBridge.setPaused(true)
        lifecycleScope.launch {
            val saved = withContext(Dispatchers.IO) {
                // Let the DB write from saveGameSettings land before the new process reads it.
                (application as PortableDenApp).database.gameSettings().upsert(gameSettings ?: GameSettings(g.id))
                runCatching { saveStates.save(g, SaveSlots.AUTO) }.getOrDefault(false)
                    .also { if (it) saveStates.record(g, SaveSlots.AUTO) }
            }
            if (!saved) {
                // Never end a game whose progress couldn't be saved: the change waits for the next start.
                restarting = false
                updateRunning()
                showToast("Couldn't save your progress, so the game wasn't restarted. The change applies next time you open it.")
                return@launch
            }
            menuOpen = false
            phase = Phase.Loading
            startActivity(RestartActivity.intent(this@EmulationActivity, g.id).apply {
                // A game opened from another app: pass its read permission on through the restart.
                this@EmulationActivity.intent.data?.let {
                    setDataAndType(it, this@EmulationActivity.intent.type).addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION)
                }
            })
            finish()
        }
    }

    // ---- button remapping (pause menu → Controller → Remap buttons)
    override fun openRemap() { if (lockedNow()) { showUpgrade(); return }; remapping = true; refreshMenuModel() }

    override fun closeRemap() { cancelCapture(); remapping = false; refreshMenuModel() }

    override fun startCapture(button: PspButton) {
        if (lockedNow()) { showUpgrade(); return }
        capturing = button
        captureJob?.cancel()
        captureJob = lifecycleScope.launch { delay(10_000); cancelCapture() }
        refreshMenuModel()
    }

    override fun cancelCapture() {
        captureJob?.cancel()
        capturing = null
        refreshMenuModel()
    }

    override fun clearBinding(button: PspButton) {
        remapBase()?.let { applyRemap(it.unbind(button)) }
    }

    override fun resetBindings() {
        remapBase()?.let { applyRemap(it.withDefaultButtons()) }
    }

    override fun setRemapForGame(forGame: Boolean) {
        remapForGame = forGame
        refreshMenuModel()
    }

    /** Drops this game's own layout: every controller goes back to its own buttons. */
    override fun clearGameLayout() {
        gameButtons = null
        saveGameSettings { it.copy(buttonMap = null) }
        refreshPadProfiles()
        refreshMenuModel()
    }

    /** The layout the remap screen is editing right now. */
    private fun remapBase(): GamepadProfile? {
        val pad = lastPadDeviceId?.let { pads[it] } ?: return null
        val gb = gameButtons
        return if (remapForGame && gb != null) pad.deviceProfile.withButtonsFrom(gb) else pad.deviceProfile
    }

    private fun applyRemap(updated: GamepadProfile) {
        val pad = lastPadDeviceId?.let { pads[it] } ?: return
        if (remapForGame) {
            gameButtons = updated
            saveGameSettings { it.copy(buttonMap = updated.encode()) }
        } else {
            pad.deviceProfile = pad.deviceProfile.withButtonsFrom(updated)
            val p = pad.deviceProfile
            lifecycleScope.launch(Dispatchers.IO) { profiles.saveGamepadProfile(pad.device.descriptor, p) }
        }
        refreshPadProfiles()
        refreshMenuModel()
    }

    /** Live profile of every controller = its own settings + this game's buttons, if any. */
    private fun refreshPadProfiles() {
        val gb = gameButtons
        pads.values.forEach { it.input.profile = if (gb != null) it.deviceProfile.withButtonsFrom(gb) else it.deviceProfile }
    }

    /** @return true if the event was used by an active capture. */
    private fun captureInput(deviceId: Int, keyCode: Int?): Boolean {
        val button = capturing ?: return false
        if (deviceId != lastPadDeviceId) return true // only the controller being remapped
        when {
            keyCode == null -> return true
            keyCode in GamepadProfile.RESERVED -> cancelCapture()
            GamepadProfile.isBindable(keyCode) -> {
                if (pads[deviceId] == null) return true
                captureJob?.cancel()
                capturing = null
                if (lockedNow()) { refreshMenuModel(); return true } // Portable Den went away mid-capture
                remapBase()?.let { applyRemap(it.rebind(button, keyCode)) }
                val name = GamepadProfile.keyLabel(keyCode) ?: KeyEvent.keyCodeToString(keyCode).removePrefix("KEYCODE_")
                showToast("${button.label} → $name")
            }
        }
        return true
    }

    override fun setGameVolume(percent: Int) {
        settings.gameVolume = percent
        NativeBridge.setVolume(percent / 100f)
        refreshMenuModel()
    }

    override fun setRecoveryMinutes(minutes: Int) {
        if (lockedNow() && minutes > 0) { showUpgrade(); return }
        settings.recoveryMinutes = minutes
        refreshMenuModel()
    }

    override fun setTouchVisibility(v: TouchVisibility) {
        scoped(GamePrefs.CONTROLS, v.name) { settings.touchVisibility = v }
        touchVisibility = v
        touchVisible = v != TouchVisibility.NEVER
        refreshMenuModel()
    }

    override fun editTouchLayout() {
        menuOpen = false
        // The editor's opacity slider shows (and changes) this game's own opacity when it has one.
        ownOpacity?.let { layout = layout.copy(opacity = it / 100f) }
        editingLayout = true
        updateRunning() // stays paused while editing
    }

    private fun finishEditing() {
        editingLayout = false
        var l = layout
        val forPortrait = portrait
        if (gp().hasOwn(GamePrefs.OPACITY)) {
            saveGameSettings { GamePrefs.with(it, GamePrefs.OPACITY, "${(l.opacity * 100).roundToInt()}") }
            ownOpacity = gp().buttonOpacity
            l = l.copy(opacity = (if (forPortrait) layoutPortrait else layoutLandscape).opacity)
            layout = l
        }
        if (forPortrait) layoutPortrait = l else layoutLandscape = l
        lifecycleScope.launch(Dispatchers.IO) { profiles.saveTouchLayout(l, portrait = forPortrait) }
        updateRunning()
        applyViewport() // the window may have rotated while editing
    }

    /** Stick settings in the pause menu (p = the live profile, edited). */
    override fun setPadProfile(p: GamepadProfile) {
        val pad = lastPadDeviceId?.let { pads[it] } ?: return
        if (lockedNow() && p.rightStick != pad.input.profile.rightStick) { showUpgrade(); return }
        val gb = gameButtons
        if (gb != null) {
            // Stick feel belongs to the controller; what the right stick does belongs to the game layout.
            if (gb.rightStick != p.rightStick) {
                gameButtons = gb.copy(rightStick = p.rightStick)
                saveGameSettings { it.copy(buttonMap = gameButtons?.encode()) }
            }
            pad.deviceProfile = pad.deviceProfile.copy(stickDeadzone = p.stickDeadzone, stickRange = p.stickRange)
        } else {
            pad.deviceProfile = p
        }
        val saved = pad.deviceProfile
        lifecycleScope.launch(Dispatchers.IO) { profiles.saveGamepadProfile(pad.device.descriptor, saved) }
        refreshPadProfiles()
        refreshMenuModel()
    }

    private fun saveGameSettings(change: (GameSettings) -> GameSettings) {
        val g = game ?: return
        val updated = change(gameSettings ?: GameSettings(g.id))
        gameSettings = updated
        lifecycleScope.launch(Dispatchers.IO) { (application as PortableDenApp).database.gameSettings().upsert(updated) }
    }

    // ================================================================ gamepads
    @SuppressLint("RestrictedApi") // lint false positive: Activity.dispatchKeyEvent is public API
    override fun dispatchKeyEvent(event: KeyEvent): Boolean {
        val device = event.device
        if (device == null || !isGamepad(event.source) || phase !is Phase.Running) return super.dispatchKeyEvent(event)
        if (menuOpen && capturing != null) {
            if (event.action == KeyEvent.ACTION_DOWN && event.repeatCount == 0) {
                captureInput(device.id, event.keyCode)
                swallowKeyUp = event.keyCode
            }
            return true
        }
        if (event.action == KeyEvent.ACTION_UP && swallowKeyUp == event.keyCode) {
            swallowKeyUp = null
            return true
        }
        if (menuOpen && remapping && event.keyCode in listOf(Keys.BUTTON_B, Keys.BUTTON_MODE, Keys.BUTTON_START)) {
            if (event.action == KeyEvent.ACTION_UP) closeRemap()
            return true
        }
        if (menuOpen) {
            // Let Compose handle D-pad focus; map pad buttons to menu actions.
            return when (event.keyCode) {
                Keys.BUTTON_B, Keys.BUTTON_MODE -> { if (event.action == KeyEvent.ACTION_UP) resume(); true }
                Keys.BUTTON_START -> { if (event.action == KeyEvent.ACTION_UP) resume(); true }
                Keys.BUTTON_A -> super.dispatchKeyEvent(KeyEvent(event.action, KeyEvent.KEYCODE_DPAD_CENTER))
                else -> super.dispatchKeyEvent(event)
            }
        }
        if (editingLayout) return super.dispatchKeyEvent(event)
        if (otherPadInLite(device)) return true
        val pad = padFor(device)
        if (event.repeatCount > 0) return true
        return when (pad.input.onKey(event.keyCode, event.action == KeyEvent.ACTION_DOWN)) {
            KeyResult.IGNORED -> super.dispatchKeyEvent(event)
            KeyResult.OPEN_MENU -> { pad.input.reset(); pushInput(); openMenu(); true }
            KeyResult.QUICK_SAVE -> { pushInput(); quickSave(); true }
            KeyResult.QUICK_LOAD -> { pushInput(); quickLoad(); true }
            KeyResult.FAST_FORWARD -> { pushInput(); fastForwardTapped(); true }
            KeyResult.REWIND -> { pushInput(); startRewind(); true }
            KeyResult.SELECT_TAP -> { onPadUsed(device.id); pulseSelect(); true }
            KeyResult.CONSUMED -> { if (event.action == KeyEvent.ACTION_UP) stopRewind(); onPadUsed(device.id); pushInput(); true }
        }
    }

    override fun dispatchGenericMotionEvent(event: MotionEvent): Boolean {
        val device = event.device
        if (device != null && capturing != null && isGamepad(event.source) && event.action == MotionEvent.ACTION_MOVE) {
            val code = GamepadInput.captureFromAxes(
                lt = maxOf(event.getAxisValue(MotionEvent.AXIS_LTRIGGER), event.getAxisValue(MotionEvent.AXIS_BRAKE)),
                rt = maxOf(event.getAxisValue(MotionEvent.AXIS_RTRIGGER), event.getAxisValue(MotionEvent.AXIS_GAS)),
                hatX = event.getAxisValue(MotionEvent.AXIS_HAT_X),
                hatY = event.getAxisValue(MotionEvent.AXIS_HAT_Y),
            )
            if (code != null) captureInput(device.id, code)
            return true
        }
        if (device == null || !isGamepad(event.source) || event.action != MotionEvent.ACTION_MOVE ||
            phase !is Phase.Running || menuOpen || editingLayout
        ) return super.dispatchGenericMotionEvent(event)
        if (otherPadInLite(device)) return true
        val pad = padFor(device)
        pad.input.onAxes(
            lx = event.getAxisValue(MotionEvent.AXIS_X),
            ly = event.getAxisValue(MotionEvent.AXIS_Y),
            rx = event.getAxisValue(MotionEvent.AXIS_Z),
            ry = event.getAxisValue(MotionEvent.AXIS_RZ),
            lt = maxOf(event.getAxisValue(MotionEvent.AXIS_LTRIGGER), event.getAxisValue(MotionEvent.AXIS_BRAKE)),
            rt = maxOf(event.getAxisValue(MotionEvent.AXIS_RTRIGGER), event.getAxisValue(MotionEvent.AXIS_GAS)),
            hatX = event.getAxisValue(MotionEvent.AXIS_HAT_X),
            hatY = event.getAxisValue(MotionEvent.AXIS_HAT_Y),
        )
        // Idle Bluetooth sticks jitter; only count the pad as "in use" when it actually says
        // something after the deadzone, otherwise touch controls would re-hide right after a tap.
        if (pad.input.state() != PadState.NEUTRAL) onPadUsed(device.id)
        pushInput()
        return true
    }

    private var otherPadNoted = false

    /**
     * Lite plays with one controller: the first one used, until it's disconnected. More controllers
     * at once are a full-edition feature, so a second one is ignored (with one short note).
     */
    private fun otherPadInLite(device: InputDevice): Boolean {
        if (!locked || pads.isEmpty() || device.id in pads) return false
        if (!otherPadNoted) { otherPadNoted = true; showToast("${Edition.LITE_NAME} uses one controller at a time") }
        return true
    }

    private fun padFor(device: InputDevice): Pad = pads.getOrPut(device.id) {
        val start = gameButtons?.let { GamepadProfile().withButtonsFrom(it) } ?: GamepadProfile()
        val pad = Pad(device, GamepadInput(start), GamepadProfile())
        // Load this controller's saved settings (created from the Modern Gamepad template).
        lifecycleScope.launch {
            val saved = withContext(Dispatchers.IO) { profiles.gamepadProfile(device.descriptor, device.name) }
            // Lite: the default buttons (remapping is a full-edition feature); stick feel stays the player's.
            pad.deviceProfile = if (locked) saved.withButtonsFrom(GamepadProfile()) else saved
            refreshPadProfiles()
        }
        pad
    }

    private fun onPadUsed(deviceId: Int) {
        lastPadDeviceId = deviceId
        if (touchVisibility == TouchVisibility.AUTO && touchVisible && !editingLayout) touchVisible = false
    }

    /** Presses the console's Select for a moment (it was tapped, not held for a shortcut). */
    private fun pulseSelect() {
        selectPulse = true
        pushInput()
        lifecycleScope.launch { delay(90); selectPulse = false; pushInput() }
    }

    /** Mixes touch, tilt and every controller, and sends the result if it changed. */
    private fun pushInput() {
        var s = touchState.toPad()
        for (pad in pads.values) s = s.merge(pad.input.state())
        if (selectPulse) s = s.copy(buttons = s.buttons + PspButton.SELECT)
        if (s.stickX == 0 && s.stickY == 0) s = s.copy(stickX = tiltX, stickY = tiltY)
        if (s != lastSent) {
            NativeBridge.setInput(0, s.mask, s.stickX, s.stickY, s.rightX, s.rightY)
            lastSent = s
        }
    }

    private fun isGamepad(source: Int) =
        source and InputDevice.SOURCE_GAMEPAD == InputDevice.SOURCE_GAMEPAD ||
            source and InputDevice.SOURCE_JOYSTICK == InputDevice.SOURCE_JOYSTICK
}

/** Translucent pill behind overlay text. */
private fun Modifier.androidxBackground(): Modifier =
    this.then(
        Modifier.background(
            androidx.compose.ui.graphics.Color(0xCC101418),
            androidx.compose.foundation.shape.RoundedCornerShape(20.dp),
        ),
    )
