package com.quillandcell.portableden.settings

import com.quillandcell.portableden.edition.Edition
import com.quillandcell.portableden.edition.LockedButton
import com.quillandcell.portableden.edition.LockedChip
import com.quillandcell.portableden.edition.LockedToggle
import com.quillandcell.portableden.edition.UpgradeDialog
import android.net.Uri
import com.quillandcell.portableden.R
import com.quillandcell.portableden.den.DenFamily
import com.quillandcell.portableden.ui.DenFamilyStyle
import androidx.compose.ui.viewinterop.AndroidView
import androidx.compose.ui.res.painterResource
import androidx.compose.material3.IconButton
import androidx.compose.material3.Icon
import com.quillandcell.portableden.ui.launchSafely
import androidx.compose.foundation.selection.selectable
import androidx.compose.foundation.selection.toggleable
import androidx.compose.ui.semantics.Role
import androidx.activity.compose.BackHandler
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.FilterChip
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.RadioButton
import androidx.compose.material3.Scaffold
import androidx.compose.material3.Switch
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.material3.TopAppBar
import androidx.compose.material3.SnackbarHost
import androidx.compose.material3.SnackbarHostState
import androidx.compose.runtime.Composable
import androidx.compose.runtime.collectAsState
import androidx.compose.material3.OutlinedButton
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.unit.dp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import com.quillandcell.portableden.data.AppSettings
import com.quillandcell.portableden.data.ScreenFilter
import com.quillandcell.portableden.data.ScreenOrientation
import com.quillandcell.portableden.data.TouchVisibility
import com.quillandcell.portableden.data.ScaleMode
import com.quillandcell.portableden.emu.CoreSettings
import com.quillandcell.portableden.emu.CoreSettingsList
import com.quillandcell.portableden.emu.GraphicsPreset
import com.quillandcell.portableden.library.LibraryViewModel

@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun SettingsScreen(vm: LibraryViewModel, onLicenses: () -> Unit, onBack: () -> Unit) {
    val context = LocalContext.current
    val settings = remember { AppSettings(context) }
    val state by vm.state.collectAsStateWithLifecycle()
    var preset by remember { mutableStateOf(settings.defaultPreset) }
    var touch by remember { mutableStateOf(settings.touchVisibility) }
    var haptics by remember { mutableStateOf(settings.haptics) }
    var fps by remember { mutableStateOf(settings.showFps) }
    var upscale by remember { mutableStateOf(settings.defaultUpscale) }
    var scale by remember { mutableStateOf(settings.scaleMode) }
    var core by remember { mutableStateOf(settings.coreDefaults) }
    var rewind by remember { mutableStateOf(settings.rewindSeconds) }
    var tilt by remember { mutableStateOf(settings.tilt) }
    var autoSave by remember { mutableStateOf(settings.autoSaveOnExit) }
    var autoResume by remember { mutableStateOf(settings.autoResume) }
    var ffSpeed by remember { mutableStateOf(settings.fastForwardSpeed) }
    var orientation by remember { mutableStateOf(settings.orientation) }
    var filter by remember { mutableStateOf(settings.screenFilter) }
    var hiRes by remember { mutableStateOf(settings.hiResTextures) }
    var coverFolder by remember { mutableStateOf(settings.coverFolderUri) }
    val coverDownload by vm.coverDownload.collectAsState()
    var coverWifi by remember { mutableStateOf(settings.coverWifiOnly) }
    var autoBackup by remember { mutableStateOf(settings.autoBackupUri) }
    val textures by vm.textures.collectAsStateWithLifecycle()
    val unpacked by vm.unpackedBytes.collectAsStateWithLifecycle()
    LaunchedEffect(Unit) { vm.refreshTextures(); vm.refreshUnpacked() }
    val coverFolderPicker = rememberLauncherForActivityResult(ActivityResultContracts.OpenDocumentTree()) { uri ->
        uri?.let { coverFolder = it.toString(); vm.setCoverFolder(it) }
    }
    val autoBackupPicker = rememberLauncherForActivityResult(ActivityResultContracts.OpenDocumentTree()) { uri ->
        uri?.let { autoBackup = it.toString(); vm.setAutoBackupFile(it) }
    }
    val textureFolderPicker = rememberLauncherForActivityResult(ActivityResultContracts.OpenDocumentTree()) { uri ->
        uri?.let { vm.importTextureFolder(it) }
    }
    val textureFilePicker = rememberLauncherForActivityResult(ActivityResultContracts.OpenDocument()) { uri ->
        uri?.let { vm.importTextureFile(it) }
    }
    val backupWriter = rememberLauncherForActivityResult(ActivityResultContracts.CreateDocument("application/zip")) { uri ->
        uri?.let { vm.exportBackup(it) }
    }
    val backupReader = rememberLauncherForActivityResult(ActivityResultContracts.OpenDocument()) { uri ->
        uri?.let { vm.importBackup(it) }
    }
    val saveZipReader = rememberLauncherForActivityResult(ActivityResultContracts.OpenDocument()) { uri -> uri?.let { vm.importSaves(it) } }
    val saveFolderReader = rememberLauncherForActivityResult(ActivityResultContracts.OpenDocumentTree()) { uri -> uri?.let { vm.importSavesFolder(it) } }
    val saveZipWriter = rememberLauncherForActivityResult(ActivityResultContracts.CreateDocument("application/zip")) { uri -> uri?.let { vm.exportSaves(it) } }
    val snackbar = remember { SnackbarHostState() }
    LaunchedEffect(state.status.message) {
        state.status.message?.let { snackbar.showSnackbar(it); vm.consumeMessage() }
    }
    val folderPicker = rememberLauncherForActivityResult(ActivityResultContracts.OpenDocumentTree()) { uri ->
        uri?.let { vm.addFolder(it) }
    }
    BackHandler(onBack = onBack)
    // Lite: locked features show a lock; tapping one opens the upgrade screen.
    val unlocked by Edition.unlocked.collectAsState()
    val lock = Edition.isLite && !unlocked
    var upgrade by remember { mutableStateOf(false) }
    val showUpgrade = { upgrade = true }
    if (upgrade) UpgradeDialog(onDismiss = { upgrade = false })

    Scaffold(snackbarHost = { SnackbarHost(snackbar) }, topBar = {
        TopAppBar(title = { Text("Settings") }, navigationIcon = { IconButton(onClick = onBack) { Icon(painterResource(R.drawable.ic_arrow_back), contentDescription = "Back") } })
    }) { padding ->
        Column(
            Modifier.padding(padding).fillMaxSize().verticalScroll(rememberScrollState()).padding(16.dp),
            horizontalAlignment = Alignment.CenterHorizontally,
        ) {
            Column(Modifier.widthIn(max = 640.dp).fillMaxWidth(), verticalArrangement = Arrangement.spacedBy(12.dp)) {
                if (Edition.isLite) {
                    Header(Edition.LITE_NAME)
                    if (lock) {
                        Text("Plays every game at no cost. Features with a lock come with ${Edition.FULL_NAME}, and your saves come with you.",
                            style = MaterialTheme.typography.bodySmall)
                        OutlinedButton(onClick = showUpgrade) { Text("See what ${Edition.FULL_NAME} adds") }
                    } else {
                        Text("Everything is unlocked, because ${Edition.FULL_NAME} is on this phone. It can bring over your saves too.",
                            style = MaterialTheme.typography.bodySmall)
                        OutlinedButton(onClick = { Edition.openFull(context) }) { Text("Open ${Edition.FULL_NAME}") }
                    }
                    HorizontalDivider()
                }
                Header("Graphics")
                Text("Default for every game. Each game can have its own in Game settings.",
                    style = MaterialTheme.typography.bodySmall)
                Row(Modifier.horizontalScroll(rememberScrollState()), horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                    GraphicsPreset.entries.forEach { p ->
                        if (lock && p.factor > 1) LockedChip(p.label, showUpgrade)
                        else FilterChip(selected = preset == p, onClick = { preset = p; settings.defaultPreset = p }, label = { Text(p.label) })
                    }
                }
                Text(preset.summary, style = MaterialTheme.typography.bodySmall)
                Text("Resolution", style = MaterialTheme.typography.titleSmall)
                Row(Modifier.horizontalScroll(rememberScrollState()), horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                    FilterChip(selected = upscale == null, onClick = { upscale = null; settings.defaultUpscale = null }, label = { Text("From above") })
                    CoreSettings.UPSCALE_CHOICES.forEach { f ->
                        if (lock && f > 1) LockedChip("$f×", showUpgrade)
                        else FilterChip(selected = upscale == f, onClick = { upscale = f; settings.defaultUpscale = f }, label = { Text(if (f == 1) "1× original" else "$f×") })
                    }
                }
                Text("Picture size", style = MaterialTheme.typography.titleSmall)
                Row(Modifier.horizontalScroll(rememberScrollState()), horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                    ScaleMode.entries.forEach { m ->
                        FilterChip(selected = scale == m, onClick = { scale = m; settings.scaleMode = m }, label = { Text(m.label) })
                    }
                }
                Text("Screen filter", style = MaterialTheme.typography.titleSmall)
                Row(Modifier.horizontalScroll(rememberScrollState()), horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                    ScreenFilter.entries.forEach { f ->
                        if (lock && f != ScreenFilter.NONE) LockedChip(f.label, showUpgrade)
                        else FilterChip(selected = filter == f, onClick = { filter = f; settings.screenFilter = f }, label = { Text(f.label) })
                    }
                }
                Text("Game screen orientation", style = MaterialTheme.typography.titleSmall)
                Row(Modifier.horizontalScroll(rememberScrollState()), horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                    ScreenOrientation.entries.forEach { o ->
                        FilterChip(selected = orientation == o, onClick = { orientation = o; settings.orientation = o }, label = { Text(o.label) })
                    }
                }
                Text("Portrait puts the picture at the top and the controls underneath, so your thumbs never cover the game.",
                    style = MaterialTheme.typography.bodySmall)
                Toggle("Show FPS counter", fps) { fps = it; settings.showFps = it }

                HorizontalDivider()
                Header("Texture packs")
                Text("High-resolution texture packs you already have (a folder, .zip or .7z). " +
                    "They're copied into Portable Den and used by the game whose disc ID is in the folder name. For other packs, open the game's details.",
                    style = MaterialTheme.typography.bodySmall)
                if (lock) {
                    LockedToggle("Use texture packs", showUpgrade)
                    LockedButton("Import a texture pack…", showUpgrade)
                } else Toggle("Use texture packs", hiRes) { hiRes = it; settings.hiResTextures = it }
                if (!lock) Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                    TextButton(onClick = { textureFolderPicker.launchSafely(null, context) }, enabled = textures.importing == null) {
                        Text("Import folder…")
                    }
                    TextButton(onClick = { textureFilePicker.launchSafely(arrayOf("*/*"), context) }, enabled = textures.importing == null) {
                        Text("Import file…")
                    }
                }
                textures.importing?.let { Text("Importing $it…", style = MaterialTheme.typography.bodySmall) }
                textures.packs.forEach { p ->
                    Row(verticalAlignment = Alignment.CenterVertically) {
                        Column(Modifier.weight(1f)) {
                            Text(p.name)
                            Text("%.1f MB · %d files".format(p.bytes / 1_048_576.0, p.files), style = MaterialTheme.typography.bodySmall)
                        }
                        TextButton(onClick = { vm.deleteTexturePack(p.name) }) { Text("Delete") }
                    }
                }

                HorizontalDivider()
                Header("Cover pictures")
                Toggle("Download cover art", coverDownload == true) { vm.setCoverDownload(it) }
                Text("Fetches box art from the libretro-thumbnails collection on GitHub. Only the game's name is sent, to fetch its picture. " +
                    "Each picture is downloaded once and kept on this device.", style = MaterialTheme.typography.bodySmall)
                if (coverDownload == true) Toggle("Only on Wi-Fi", coverWifi) { coverWifi = it; settings.coverWifiOnly = it }
                Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                    TextButton(onClick = { vm.refreshCovers() }) { Text("Refresh covers") }
                    TextButton(onClick = { vm.clearCoverCache() }) { Text("Clear cover cache") }
                }
                Text("The grid and list show the icon stored in each game first; the Box art view shows box art first. You can also pick a folder of your own " +
                    "pictures (for example ES-DE's downloaded_media/psp/covers): pictures named like a game file are matched, and so are pictures next to your games.",
                    style = MaterialTheme.typography.bodySmall)
                Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                    TextButton(onClick = { coverFolderPicker.launchSafely(null, context) }) {
                        Text(if (coverFolder == null) "Choose cover folder…" else "Change folder…")
                    }
                    if (coverFolder != null) TextButton(onClick = { coverFolder = null; vm.setCoverFolder(null) }) { Text("Remove") }
                }

                HorizontalDivider()
                Header("Controls")
                Text("On-screen controls", style = MaterialTheme.typography.titleSmall)
                TouchVisibility.entries.forEach { v ->
                    Row(Modifier.fillMaxWidth().selectable(
                            selected = touch == v, role = Role.RadioButton,
                            onClick = { touch = v; settings.touchVisibility = v },
                        ).padding(vertical = 6.dp),
                        verticalAlignment = Alignment.CenterVertically) {
                        RadioButton(selected = touch == v, onClick = null)
                        Text(v.label, Modifier.padding(start = 10.dp))
                    }
                }
                Text("Tip: open the pause menu in a game (Back, the ≡ button, or Start + Select) to move " +
                    "and resize the on-screen buttons or tune a controller.", style = MaterialTheme.typography.bodySmall)
                Toggle("Vibrate on button press", haptics) { haptics = it; settings.haptics = it }
                if (lock) LockedToggle("Tilt steering", showUpgrade)
                else Toggle("Tilt steering", tilt) { tilt = it; settings.tilt = it }

                HorizontalDivider()
                Header("Saves")
                Toggle("Auto-save when leaving a game", autoSave) { autoSave = it; settings.autoSaveOnExit = it }
                Toggle("Resume where I left off", autoResume) { autoResume = it; settings.autoResume = it }
                Text("When a game resumes you get a “Start fresh” button for a few seconds, and Reset is " +
                    "always in the pause menu, so a bad moment can never trap you.", style = MaterialTheme.typography.bodySmall)
                Text("Fast-forward speed", style = MaterialTheme.typography.titleSmall)
                Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                    listOf(2, 3, 4, 8).forEach { s ->
                        if (lock) LockedChip("$s×", showUpgrade)
                        else FilterChip(selected = ffSpeed == s, onClick = { ffSpeed = s; settings.fastForwardSpeed = s }, label = { Text("$s×") })
                    }
                }
                Text("Rewind steps", style = MaterialTheme.typography.titleSmall)
                Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                    listOf(0 to "Off", 1 to "1 s", 2 to "2 s", 5 to "5 s").forEach { (v, l) ->
                        if (lock && v > 0) LockedChip(l, showUpgrade)
                        else FilterChip(selected = rewind == v, onClick = { rewind = v; settings.rewindSeconds = v }, label = { Text(l) })
                    }
                }
                Text("Hold ◀◀ in a game to go back. Best on phones with 6 GB of memory or more.", style = MaterialTheme.typography.bodySmall)
                Text("Move saves to or from another device", style = MaterialTheme.typography.titleSmall)
                Text("Game saves in the console's own format, from a memory stick or another emulator.", style = MaterialTheme.typography.bodySmall)
                Row(Modifier.horizontalScroll(rememberScrollState()), horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                    TextButton(onClick = { saveZipReader.launchSafely(arrayOf("*/*"), context) }) { Text("Import .zip or .7z…") }
                    TextButton(onClick = { saveFolderReader.launchSafely(null, context) }) { Text("Import folder…") }
                    TextButton(onClick = { saveZipWriter.launchSafely("Portable Den SAVEDATA.zip", context) }) { Text("Export all…") }
                }
                if (!Edition.isLite && remember { Edition.liteInstalled(context) }) {
                    Text("From ${Edition.LITE_NAME}", style = MaterialTheme.typography.titleSmall)
                    Text("Copies Lite's saves and save states here. Where both have the same save, the newer one is kept.",
                        style = MaterialTheme.typography.bodySmall)
                    TextButton(onClick = { vm.importFromLite() }) { Text("Copy from ${Edition.LITE_NAME}") }
                }
                Text("Backup", style = MaterialTheme.typography.titleSmall)
                Text("One .zip with every game save and save state, plus your settings, button layouts, cheats, favourites and covers (never the games themselves). Keep it on an SD card, " +
                    "Google Drive or your PC, and restore it on a new phone.", style = MaterialTheme.typography.bodySmall)
                if (lock) Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                    LockedButton("Back up saves…", showUpgrade)
                    LockedButton("Restore…", showUpgrade)
                } else Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                    TextButton(onClick = {
                        val date = java.text.SimpleDateFormat("yyyy-MM-dd", java.util.Locale.US).format(java.util.Date())
                        backupWriter.launchSafely("Portable Den-saves-$date.zip", context)
                    }) { Text("Back up saves…") }
                    TextButton(onClick = { backupReader.launchSafely(arrayOf("application/zip", "application/octet-stream"), context) }) {
                        Text("Restore…")
                    }
                }
                Text("Automatic backup", style = MaterialTheme.typography.titleSmall)
                Text("After each play session Portable Den updates a backup in a folder you choose. It keeps two files there " +
                    "and rewrites the older one, so a good backup is always left. Choose a Google Drive (or other cloud) " +
                    "folder and that app keeps it synced: Portable Den itself never uploads anything.",
                    style = MaterialTheme.typography.bodySmall)
                if (lock) LockedButton("Turn on…", showUpgrade)
                else Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                    TextButton(onClick = { autoBackupPicker.launchSafely(null, context) }) {
                        Text(if (autoBackup == null) "Turn on…" else "Change folder…")
                    }
                    if (autoBackup != null) TextButton(onClick = { autoBackup = null; vm.setAutoBackupFile(null) }) { Text("Turn off") }
                }

                HorizontalDivider()
                Header("Game folders")
                if (state.folders.isEmpty()) Text("No folders yet.", style = MaterialTheme.typography.bodySmall)
                state.folders.forEach { f ->
                    Row(verticalAlignment = Alignment.CenterVertically) {
                        Text(f.displayName, Modifier.weight(1f))
                        TextButton(onClick = { vm.removeFolder(f) }) { Text("Remove") }
                    }
                }
                Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                    TextButton(onClick = { folderPicker.launchSafely(null, context) }) { Text("Add folder…") }
                    TextButton(onClick = { vm.rescanAll() }) { Text("Rescan now") }
                }
                if (unpacked > 0) Row(verticalAlignment = Alignment.CenterVertically) {
                    Column(Modifier.weight(1f)) {
                        Text("Unpacked games")
                        Text("%.1f MB. Games kept in .zip or .7z are unpacked once to play them.".format(unpacked / 1_048_576.0),
                            style = MaterialTheme.typography.bodySmall)
                    }
                    TextButton(onClick = { vm.clearUnpacked() }) { Text("Clear") }
                }

                HorizontalDivider()
                Header("Advanced")
                Text("Defaults for every game. The automatic choices suit nearly all of them.", style = MaterialTheme.typography.bodySmall)
                CoreSettingsList(core, null, locked = if (lock) CoreSettings.LOCKED_KEYS else emptySet(), onLocked = showUpgrade) { k, v ->
                    core = if (v == null) core - k else core + (k to v)
                    settings.coreDefaults = core
                }

                // "More from the Den": the other Den apps, just above About. Hidden in release builds
                // until one of them is on Google Play; debug builds show them all as previews.
                val denRows = remember(context) { DenFamily.settingsRows(context, DenFamilyStyle) }
                if (denRows.isNotEmpty()) {
                    HorizontalDivider()
                    Header("More from the Den")
                    AndroidView(
                        factory = { ctx ->
                            android.widget.LinearLayout(ctx).apply {
                                this.orientation = android.widget.LinearLayout.VERTICAL // "this.": Settings has its own `orientation`
                                denRows.forEach { addView(it) } // each row carries its own spacing
                            }
                        },
                        modifier = Modifier.fillMaxWidth(),
                    )
                }

                HorizontalDivider()
                Header("About")
                Text("${if (Edition.isLite) Edition.LITE_NAME else Edition.FULL_NAME} · zero ads · no tracking · no accounts", style = MaterialTheme.typography.bodySmall)
                Text("The emulation core is PPSSPP by Henrik Rydgård and contributors, used under the GNU GPL. " +
                    "Portable Den is a separate app by Quill and Cell LLC and is not affiliated with or endorsed by the PPSSPP project or any console maker.",
                    style = MaterialTheme.typography.bodySmall)
                TextButton(onClick = onLicenses) { Text("Open source licenses") }
                TextButton(onClick = {
                    runCatching { context.startActivity(android.content.Intent(android.content.Intent.ACTION_VIEW, Uri.parse("https://quillandcell.com/portable-den/privacy/"))) }
                }) { Text("Privacy policy") }
            }
        }
    }
}

@Composable
private fun Header(text: String) = Text(text, style = MaterialTheme.typography.titleMedium)

@Composable
private fun Toggle(label: String, value: Boolean, onChange: (Boolean) -> Unit) {
    // One TalkBack element ("label, switch, on"), and the whole row is the touch target.
    Row(
        Modifier.fillMaxWidth().toggleable(value = value, role = Role.Switch, onValueChange = onChange),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        Text(label, Modifier.weight(1f))
        Switch(checked = value, onCheckedChange = null)
    }
}
