package com.quillandcell.portableden.home

import android.graphics.Bitmap
import android.graphics.BitmapFactory
import android.net.Uri
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.Image
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.WindowInsets
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.safeDrawing
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.layout.windowInsetsPadding
import androidx.compose.foundation.lazy.LazyRow
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.produceState
import androidx.compose.runtime.remember
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.scale
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.asImageBitmap
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.viewinterop.AndroidView
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import com.quillandcell.portableden.R
import com.quillandcell.portableden.data.Game
import com.quillandcell.portableden.library.GameCover
import com.quillandcell.portableden.library.LibraryViewModel
import com.quillandcell.portableden.disc.GameFiles
import com.quillandcell.portableden.saves.PlayTime
import com.quillandcell.portableden.saves.SaveSlots
import com.quillandcell.portableden.ui.Den
import com.quillandcell.portableden.ui.launchSafely
import com.quillandcell.portableden.den.DenFamily
import com.quillandcell.portableden.ui.DenFamilyStyle
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import java.io.File

/**
 * The front door, shared in look and layout with Cartridge Den: continue playing, jump into
 * the library, add games, saves and homebrew, then recently played.
 */
@Composable
fun HomeScreen(
    vm: LibraryViewModel,
    onPlay: (Long) -> Unit,
    onLibrary: () -> Unit,
    onSettings: () -> Unit,
    onInstall: () -> Unit,
) {
    val context = LocalContext.current
    val state by vm.state.collectAsStateWithLifecycle()
    val filesDir = context.filesDir
    val folderPicker = rememberLauncherForActivityResult(ActivityResultContracts.OpenDocumentTree()) { uri: Uri? ->
        // Go to the library so the scan's progress is visible.
        uri?.let { vm.addFolder(it); onLibrary() }
    }
    val installed by produceState(0, state.totalGames) {
        value = withContext(Dispatchers.IO) { GameFiles.installedDir(filesDir).list()?.size ?: 0 }
    }
    val recent = state.recent.map { it.game }.filter { it.lastPlayedAt != null }
    val last = recent.firstOrNull()
    com.quillandcell.portableden.ui.ReviewPromptEffect()

    Box(Modifier.fillMaxSize().background(Den.BG), contentAlignment = Alignment.TopCenter) {
        Column(
            Modifier
                .fillMaxSize()
                .verticalScroll(rememberScrollState())
                .windowInsetsPadding(WindowInsets.safeDrawing),
            horizontalAlignment = Alignment.CenterHorizontally,
        ) {
            // Keep a phone-like column in landscape and on tablets instead of stretching edge to edge.
            Column(Modifier.widthIn(max = 560.dp).fillMaxWidth().padding(start = 20.dp, end = 20.dp, top = 12.dp, bottom = 32.dp)) {
                Header(onSettings)

                if (last != null) {
                    SectionTitle("Continue playing")
                    ContinueCard(last, filesDir, onPlay)
                    Spacer(Modifier.height(20.dp))
                }

                val count = state.totalGames
                TileRow(
                    Tile("🎮", "My library", if (count == 1) "1 game" else "$count games", Den.ACCENT, onLibrary),
                    Tile("📂", "Add games", "Pick a folder", Den.ACCENT_2) { folderPicker.launchSafely(null, context) },
                )
                Spacer(Modifier.height(12.dp))
                TileRow(
                    Tile("💾", "Saves", "Back up & restore", Den.PURPLE, onSettings),
                    Tile("🧩", "Homebrew", if (installed == 0) "Install a .zip or .7z" else "$installed installed", Den.CORAL, onInstall),
                )
                Spacer(Modifier.height(20.dp))

                if (state.loaded && count == 0) GettingStarted { folderPicker.launchSafely(null, context) }

                val others = recent.drop(1).take(10)
                if (others.isNotEmpty()) {
                    SectionTitle("Recently played")
                    LazyRow(horizontalArrangement = Arrangement.spacedBy(12.dp)) {
                        items(others, key = { it.id }) { g -> RecentItem(g, filesDir) { onPlay(g.id) } }
                    }
                    Spacer(Modifier.height(20.dp))
                }

                // "More from the Den": the other Den apps. Null (nothing shown) until one is on Google
                // Play, except in debug builds, which show them all as previews.
                val denSection = remember(context) { DenFamily.homeSection(context, DenFamilyStyle) }
                if (denSection != null) {
                    AndroidView(
                        factory = { denSection },
                        modifier = Modifier.fillMaxWidth().padding(top = 18.dp, bottom = 20.dp),
                    )
                }

                Text(
                    "Portable Den doesn't include or download commercial games. Only play games you own.",
                    color = Den.TEXT_DIM, fontSize = 12.sp, textAlign = TextAlign.Center,
                    modifier = Modifier.fillMaxWidth().padding(start = 12.dp, end = 12.dp, top = 8.dp),
                )
            }
        }
    }
}

@Composable
private fun Header(onSettings: () -> Unit) {
    Row(Modifier.fillMaxWidth().padding(top = 8.dp, bottom = 18.dp), verticalAlignment = Alignment.CenterVertically) {
        Box(
            Modifier.size(56.dp).clip(RoundedCornerShape(16.dp)).background(Den.LOGO_BG)
                .border(1.dp, Den.SURFACE_2, RoundedCornerShape(16.dp)),
        ) {
            Image(
                painterResource(R.drawable.ic_launcher_foreground), contentDescription = null,
                contentScale = ContentScale.Crop, modifier = Modifier.fillMaxSize().scale(1.4f),
            )
        }
        Column(Modifier.weight(1f).padding(start = 14.dp)) {
            Text(if (com.quillandcell.portableden.edition.Edition.isLite) com.quillandcell.portableden.edition.Edition.LITE_NAME else "Portable Den", color = Den.TEXT, fontSize = 26.sp, fontWeight = FontWeight.Bold)
            Text(greeting(), color = Den.TEXT_DIM, fontSize = 13.sp)
        }
        IconButton(onClick = onSettings, modifier = Modifier.size(44.dp)) {
            Icon(painterResource(R.drawable.ic_settings), contentDescription = "Settings", tint = Den.TEXT)
        }
    }
}

@Composable
private fun SectionTitle(t: String) {
    Text(t, color = Den.TEXT, fontSize = 16.sp, fontWeight = FontWeight.Bold, modifier = Modifier.padding(start = 2.dp, bottom = 10.dp))
}

/** The newest picture of where the player left off: Auto state, then any state. */
private fun latestThumb(filesDir: File, saveKey: String): File? {
    val auto = SaveSlots.thumbFile(filesDir, saveKey, SaveSlots.AUTO)
    if (auto.isFile) return auto
    return SaveSlots.gameDir(filesDir, saveKey).listFiles { f -> f.extension == "png" }?.maxByOrNull { it.lastModified() }
}

@Composable
private fun Thumb(game: Game, filesDir: File, modifier: Modifier) {
    val bmp by produceState<Bitmap?>(null, game.saveKey, game.lastPlayedAt) {
        value = withContext(Dispatchers.IO) { latestThumb(filesDir, game.saveKey)?.let { BitmapFactory.decodeFile(it.path) } }
    }
    val b = bmp
    if (b != null) {
        Image(b.asImageBitmap(), contentDescription = null, contentScale = ContentScale.Crop, modifier = modifier.background(Den.SURFACE_2))
    } else {
        GameCover(game, modifier) // never played to a save point yet: show its cover instead
    }
}

@Composable
private fun ContinueCard(game: Game, filesDir: File, onPlay: (Long) -> Unit) {
    val played by produceState(0L, game.id, game.lastPlayedAt) {
        value = withContext(Dispatchers.IO) { PlayTime.get(filesDir, game.saveKey) }
    }
    val shape = RoundedCornerShape(18.dp)
    Column(Modifier.fillMaxWidth().clip(shape).background(Den.SURFACE).clickable { onPlay(game.id) }) {
        Thumb(game, filesDir, Modifier.fillMaxWidth().height(150.dp))
        Row(Modifier.padding(start = 16.dp, top = 12.dp, end = 12.dp, bottom = 12.dp), verticalAlignment = Alignment.CenterVertically) {
            Column(Modifier.weight(1f).padding(end = 10.dp)) {
                Text(game.displayTitle, color = Den.TEXT, fontSize = 17.sp, fontWeight = FontWeight.Bold,
                    maxLines = 1, overflow = TextOverflow.Ellipsis)
                val parts = listOfNotNull(game.lastPlayedAt?.let { ago(it) }, PlayTime.label(played).ifEmpty { null })
                Text(parts.joinToString(" · "), color = Den.TEXT_DIM, fontSize = 12.sp, maxLines = 1, overflow = TextOverflow.Ellipsis)
            }
            PillButton("▶  Resume") { onPlay(game.id) }
        }
    }
}

@Composable
private fun PillButton(label: String, fill: Color = Den.ACCENT, onClick: () -> Unit) {
    Box(
        Modifier.clip(RoundedCornerShape(24.dp)).background(fill).clickable(onClick = onClick)
            .padding(horizontal = 20.dp, vertical = 12.dp),
    ) {
        Text(label, color = Den.ON_ACCENT, fontSize = 15.sp, fontWeight = FontWeight.Bold)
    }
}

private class Tile(val icon: String, val title: String, val sub: String, val color: Color, val onClick: () -> Unit)

@Composable
private fun TileRow(a: Tile, b: Tile) {
    Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(12.dp)) {
        TileView(a, Modifier.weight(1f))
        TileView(b, Modifier.weight(1f))
    }
}

@Composable
private fun TileView(t: Tile, modifier: Modifier) {
    Row(
        modifier.heightIn(min = 72.dp).clip(RoundedCornerShape(18.dp)).background(Den.SURFACE)
            .clickable(onClick = t.onClick).padding(start = 12.dp, top = 12.dp, end = 10.dp, bottom = 12.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        Box(
            Modifier.size(40.dp).clip(RoundedCornerShape(12.dp)).background(t.color.copy(alpha = 60 / 255f)),
            contentAlignment = Alignment.Center,
        ) { Text(t.icon, fontSize = 18.sp) }
        Column(Modifier.weight(1f).padding(start = 10.dp)) {
            // Grows with the phone's text size up to 1.5x, so a word like "Homebrew" never splits in the narrow tile.
            val grow = LocalDensity.current.fontScale.let { minOf(it, 1.5f) / it }
            Text(t.title, color = Den.TEXT, fontSize = (15 * grow).sp, lineHeight = (18 * grow).sp, fontWeight = FontWeight.Bold, maxLines = 2, overflow = TextOverflow.Ellipsis)
            Text(t.sub, color = Den.TEXT_DIM, fontSize = 12.sp, lineHeight = 15.sp, maxLines = 2, overflow = TextOverflow.Ellipsis)
        }
    }
}

@Composable
private fun RecentItem(game: Game, filesDir: File, onClick: () -> Unit) {
    Column(Modifier.width(132.dp).clickable(onClick = onClick)) {
        Thumb(game, filesDir, Modifier.width(132.dp).height(88.dp).clip(RoundedCornerShape(12.dp)))
        Text(game.displayTitle, color = Den.TEXT, fontSize = 12.sp, maxLines = 1, overflow = TextOverflow.Ellipsis,
            modifier = Modifier.padding(start = 2.dp, top = 6.dp, end = 2.dp))
    }
}

@Composable
private fun GettingStarted(onAdd: () -> Unit) {
    Column(
        Modifier.fillMaxWidth().clip(RoundedCornerShape(18.dp)).background(Den.SURFACE).padding(16.dp),
        verticalArrangement = Arrangement.spacedBy(8.dp),
    ) {
        Text("Let's get you playing", color = Den.TEXT, fontSize = 16.sp, fontWeight = FontWeight.Bold)
        Text(
            "Pick the folder with your game files (.iso, .cso, .zso, .chd, .pbp, .zip or .7z). Portable Den finds every game " +
                "inside, sets each one up and keeps the list up to date.",
            color = Den.TEXT_DIM, fontSize = 13.sp,
        )
        PillButton("📂  Pick a folder", fill = Den.ACCENT_2, onClick = onAdd)
    }
    Spacer(Modifier.height(20.dp))
}
