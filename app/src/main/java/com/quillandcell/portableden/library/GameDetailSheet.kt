package com.quillandcell.portableden.library

import android.net.Uri
import android.text.format.DateUtils
import com.quillandcell.portableden.ui.launchSafely
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.clickable
import com.quillandcell.portableden.ui.GameSettingsPanel
import com.quillandcell.portableden.ui.Den
import com.quillandcell.portableden.data.allGames
import com.quillandcell.portableden.data.GamePrefs
import androidx.compose.ui.draw.clip
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.background
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.layout.ExperimentalLayoutApi
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.aspectRatio
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.navigationBarsPadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Button
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.FilterChip
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.ModalBottomSheet
import androidx.compose.material3.ModalBottomSheetProperties
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.material3.Switch
import androidx.compose.material3.rememberModalBottomSheetState
import androidx.compose.runtime.Composable
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.produceState
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.unit.dp
import com.quillandcell.portableden.R
import com.quillandcell.portableden.art.CoverIndex
import com.quillandcell.portableden.data.AppSettings
import com.quillandcell.portableden.data.GameWithSettings
import com.quillandcell.portableden.disc.Region
import com.quillandcell.portableden.emu.CoreSettings
import com.quillandcell.portableden.emu.CoreSettingsList
import com.quillandcell.portableden.emu.GraphicsPreset
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext

@OptIn(ExperimentalMaterial3Api::class, ExperimentalLayoutApi::class)
@Composable
fun GameDetailSheet(item: GameWithSettings, vm: LibraryViewModel, onPlay: () -> Unit, onDismiss: () -> Unit) {
    val game = item.game
    val settings = item.settings
    val context = LocalContext.current
    val appDefault = remember { AppSettings(context).defaultPreset }
    val app = remember { AppSettings(context) }
    val texturePicker = rememberLauncherForActivityResult(ActivityResultContracts.OpenDocument()) { uri: Uri? ->
        uri?.let { vm.importTextureFile(it, game.gameCode) }
    }
    val textureFolder = rememberLauncherForActivityResult(ActivityResultContracts.OpenDocumentTree()) { uri: Uri? ->
        uri?.let { vm.importTextureFolder(it, game.gameCode) }
    }
    val cheatPicker = rememberLauncherForActivityResult(ActivityResultContracts.OpenDocument()) { uri: Uri? ->
        uri?.let { vm.importCheats(game, it) }
    }
    val saveExporter = rememberLauncherForActivityResult(ActivityResultContracts.CreateDocument("application/zip")) { uri: Uri? ->
        uri?.let { vm.exportSaves(it, game) }
    }
    var renaming by remember { mutableStateOf(false) }
    var gameSettingsOpen by remember { mutableStateOf(false) }
    val allGamesOpacity by produceState(55) { value = vm.allGamesOpacity() }
    var findingCover by remember { mutableStateOf(false) }
    // Lite: settings for one game, cheats and texture packs are full-edition (shown with a lock).
    val unlocked by com.quillandcell.portableden.edition.Edition.unlocked.collectAsState()
    val lock = com.quillandcell.portableden.edition.Edition.isLite && !unlocked
    var upgrade by remember { mutableStateOf(false) }
    if (upgrade) com.quillandcell.portableden.edition.UpgradeDialog(onDismiss = { upgrade = false })
    val coverPicker = rememberLauncherForActivityResult(ActivityResultContracts.OpenDocument()) { uri: Uri? ->
        uri?.let { vm.setCover(game, it) }
    }

    ModalBottomSheet(onDismissRequest = onDismiss, sheetState = rememberModalBottomSheetState(skipPartiallyExpanded = true),
        // Light status icons on our dark sheet, even when the phone is in light mode.
        properties = ModalBottomSheetProperties(isAppearanceLightStatusBars = false, isAppearanceLightNavigationBars = false)) {
        if (gameSettingsOpen && !lock) {
            GameSettingsPanel(
                gameTitle = game.displayTitle,
                prefs = GamePrefs(app.allGames(), settings),
                allGamesOpacity = allGamesOpacity,
                onSet = { k, v -> vm.setGameSetting(game.id, k, v) },
                onClearAll = { vm.clearGameSettings(game.id) },
                closeLabel = "Back",
                onClose = { gameSettingsOpen = false },
                modifier = Modifier.padding(horizontal = 20.dp).navigationBarsPadding().padding(bottom = 16.dp),
            )
            androidx.activity.compose.BackHandler { gameSettingsOpen = false }
        } else Column(
            Modifier.verticalScroll(rememberScrollState()).padding(horizontal = 20.dp).navigationBarsPadding(),
            verticalArrangement = Arrangement.spacedBy(14.dp),
        ) {
            Row(horizontalArrangement = Arrangement.spacedBy(16.dp), verticalAlignment = Alignment.CenterVertically) {
                GameCover(game, titleSize = 12, modifier = Modifier.width(132.dp).aspectRatio(COVER_ASPECT))
                Column(Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(4.dp)) {
                    Text(game.displayTitle, style = MaterialTheme.typography.titleLarge)
                    val region = Region.entries.firstOrNull { it.name == game.regionCode } ?: Region.UNKNOWN
                    Text(
                        listOfNotNull(
                            if (game.homebrew) "Homebrew" else region.label.ifEmpty { null },
                            game.gameCode.ifBlank { null },
                            game.version.ifBlank { null }?.let { "v$it" },
                            game.container.label,
                        ).distinct().joinToString(" · "),
                        style = MaterialTheme.typography.bodySmall,
                    )
                    Text(playedLine(game.lastPlayedAt, game.playTimeSeconds), style = MaterialTheme.typography.bodySmall)
                }
            }

            // FlowRow: at the largest text sizes Rename and Favourite wrap under Play instead of squeezing it.
            FlowRow(
                horizontalArrangement = Arrangement.spacedBy(12.dp),
                verticalArrangement = Arrangement.spacedBy(4.dp),
            ) {
                Button(onClick = onPlay, modifier = Modifier.widthIn(min = 150.dp)) {
                    Icon(painterResource(R.drawable.ic_play), contentDescription = null)
                    Text("  Play")
                }
                TextButton(onClick = { renaming = true }) { Text("Rename") }
                TextButton(onClick = { vm.toggleFavorite(game) }) {
                    Icon(painterResource(if (game.isFavorite) R.drawable.ic_star else R.drawable.ic_star_border), contentDescription = null)
                    Text(" Favourite")
                }
            }

            Section("Settings and cover", null) {
                val own = if (lock) 0 else GamePrefs(app.allGames(), settings).ownCount()
                Column(
                    Modifier.fillMaxWidth().clip(RoundedCornerShape(12.dp)).background(Den.SURFACE)
                        .clickable { if (lock) upgrade = true else gameSettingsOpen = true }.padding(horizontal = 14.dp, vertical = 10.dp),
                ) {
                    Row(verticalAlignment = Alignment.CenterVertically) {
                        Text("⚙  Game settings…", style = MaterialTheme.typography.bodyLarge, modifier = Modifier.weight(1f))
                        if (lock) com.quillandcell.portableden.edition.LockIcon()
                    }
                    Text(
                        if (own > 0) "$own setting${if (own == 1) "" else "s"} just for this game"
                        else "Orientation, picture, speed and controls just for this game",
                        style = MaterialTheme.typography.bodySmall, color = if (own > 0) Den.ACCENT else Den.TEXT_DIM,
                    )
                }
                Chips {
                    TextButton(onClick = { coverPicker.launchSafely(arrayOf("image/*"), context) }) { Text("Set cover…") }
                    TextButton(onClick = {
                        if (vm.coverDownload.value == true) findingCover = true
                        else android.widget.Toast.makeText(context, "Turn on Download cover art in Settings first.", android.widget.Toast.LENGTH_LONG).show()
                    }) { Text("Find box art…") }
                    if (game.customArtUri != null) TextButton(onClick = { vm.setCover(game, null) }) { Text("Reset cover") }
                }
            }

            Section("Advanced", "Emulator settings for this game only. Graphics, resolution and the screen are in Game settings.") {
                val preset = settings?.graphicsPreset ?: appDefault
                if (lock) com.quillandcell.portableden.edition.LockedButton("Emulator settings for this game…", { upgrade = true })
                else CoreSettingsList(CoreSettings.decode(settings?.coreOptions), preset.coreOptions() + app.coreDefaults) { k, v -> vm.setCoreOption(game.id, k, v) }
            }

            if (game.gameCode.isNotBlank()) {
                Section("Saves", "In the console's own format, so they also work on a real memory stick or in another emulator.") {
                    TextButton(onClick = { saveExporter.launchSafely("${game.gameCode} saves.zip", context) }) { Text("Export this game's saves…") }
                }
                Section("Cheats", "Import a cheat file you have (cheat.db, or an .ini for this game). Cheats start switched off.") {
                    if (lock) com.quillandcell.portableden.edition.LockedButton("Import cheat file…", { upgrade = true })
                    else TextButton(onClick = { cheatPicker.launchSafely(arrayOf("*/*"), context) }) { Text("Import cheat file…") }
                }
                Section("Texture pack", "Replaces this game's textures with pictures from a pack you have.") {
                    if (lock) com.quillandcell.portableden.edition.LockedButton("Import a texture pack…", { upgrade = true })
                    else Chips {
                        TextButton(onClick = { texturePicker.launchSafely(arrayOf("*/*"), context) }) { Text("Import .zip or .7z…") }
                        TextButton(onClick = { textureFolder.launchSafely(null, context) }) { Text("Import folder…") }
                    }
                }
            }

            Section("File", null) {
                Text(
                    buildString {
                        append(game.fileName)
                        if (game.headerTitle.isNotBlank()) append("\nTitle in file: ").append(game.headerTitle)
                    },
                    style = MaterialTheme.typography.bodySmall,
                )
            }
            if (game.documentUri.startsWith("file:")) {
                TextButton(onClick = { vm.uninstall(game); onDismiss() }) { Text("Uninstall", color = MaterialTheme.colorScheme.error) }
            }
            Text("")
        }
    }

    if (findingCover) {
        var query by remember { mutableStateOf(CoverIndex.plainTitle(game.displayTitle)) }
        val hits by produceState<List<String>?>(null, query) { value = vm.searchCovers(query) }
        AlertDialog(
            onDismissRequest = { findingCover = false },
            title = { Text("Find box art") },
            text = {
                Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                    OutlinedTextField(value = query, onValueChange = { query = it }, singleLine = true, label = { Text("Game name") }, modifier = Modifier.fillMaxWidth())
                    val list = hits.orEmpty()
                    if (hits != null && list.isEmpty()) Text("No box art with that name. Try fewer words.")
                    LazyColumn(Modifier.heightIn(max = 320.dp)) {
                        items(list, key = { it }) { name ->
                            Text(name, Modifier.fillMaxWidth().clickable { findingCover = false; vm.useBoxArt(game, name) }.padding(vertical = 10.dp))
                        }
                    }
                }
            },
            confirmButton = { TextButton(onClick = { findingCover = false }) { Text("Cancel") } },
        )
    }

    if (renaming) {
        var text by remember { mutableStateOf(game.displayTitle) }
        AlertDialog(
            onDismissRequest = { renaming = false },
            title = { Text("Rename") },
            text = { OutlinedTextField(value = text, onValueChange = { text = it }, singleLine = true) },
            confirmButton = { TextButton(onClick = { vm.rename(game, text); renaming = false }) { Text("Save") } },
            dismissButton = { TextButton(onClick = { renaming = false }) { Text("Cancel") } },
        )
    }
}

@Composable
private fun Section(title: String, help: String?, content: @Composable () -> Unit) {
    Column(verticalArrangement = Arrangement.spacedBy(6.dp)) {
        Text(title, style = MaterialTheme.typography.titleMedium)
        help?.let { Text(it, style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant) }
        content()
    }
}

@Composable
private fun Chips(content: @Composable () -> Unit) {
    Row(Modifier.fillMaxWidth().horizontalScroll(rememberScrollState()), horizontalArrangement = Arrangement.spacedBy(8.dp)) {
        content()
    }
}

private fun playedLine(lastPlayed: Long?, seconds: Long): String {
    if (lastPlayed == null) return "Not played yet"
    val ago = DateUtils.getRelativeTimeSpanString(lastPlayed, System.currentTimeMillis(), DateUtils.MINUTE_IN_MILLIS)
    val h = seconds / 3600
    val m = (seconds % 3600) / 60
    val time = if (h > 0) "${h}h ${m}m" else "${m}m"
    return "Played $ago · $time total"
}
