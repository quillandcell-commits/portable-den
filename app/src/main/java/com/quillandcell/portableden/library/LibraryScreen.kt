package com.quillandcell.portableden.library

import android.net.Uri
import android.text.format.DateUtils
import com.quillandcell.portableden.ui.launchSafely
import androidx.activity.compose.BackHandler
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.ExperimentalFoundationApi
import androidx.compose.foundation.border
import androidx.compose.foundation.combinedClickable
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.ui.focus.onFocusChanged
import androidx.compose.ui.input.key.Key
import androidx.compose.ui.input.key.KeyEventType
import androidx.compose.ui.input.key.key
import androidx.compose.ui.input.key.onPreviewKeyEvent
import androidx.compose.ui.input.key.type
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.aspectRatio
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.lazy.LazyRow
import androidx.compose.foundation.lazy.grid.GridCells
import androidx.compose.foundation.lazy.grid.GridItemSpan
import androidx.compose.foundation.lazy.grid.LazyVerticalGrid
import androidx.compose.foundation.lazy.grid.items
import androidx.compose.foundation.lazy.items
import androidx.compose.material3.Button
import androidx.compose.material3.DropdownMenu
import androidx.compose.material3.DropdownMenuItem
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.LinearProgressIndicator
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.Scaffold
import androidx.compose.material3.SnackbarHost
import androidx.compose.material3.SnackbarHostState
import androidx.compose.material3.Text
import androidx.compose.material3.TextField
import androidx.compose.material3.TextFieldDefaults
import androidx.compose.material3.TopAppBar
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import com.quillandcell.portableden.R
import com.quillandcell.portableden.data.Game
import com.quillandcell.portableden.data.GameWithSettings
import com.quillandcell.portableden.data.LibraryViewMode
import com.quillandcell.portableden.data.SortOrder

/**
 * The library: an adaptive grid (2 columns on a phone held upright, 4-8 on tablets,
 * foldables and landscape) of the player's own games. Tap = play, long-press or ⋮ = details.
 */
@OptIn(ExperimentalMaterial3Api::class, ExperimentalFoundationApi::class)
@Composable
fun LibraryScreen(vm: LibraryViewModel, onPlay: (Long) -> Unit, onSettings: () -> Unit, onBack: () -> Unit) {
    val context = androidx.compose.ui.platform.LocalContext.current
    val state by vm.state.collectAsStateWithLifecycle()
    val view by vm.view.collectAsStateWithLifecycle()
    var searching by rememberSaveable { mutableStateOf(false) }
    var menuOpen by remember { mutableStateOf(false) }
    var sortOpen by remember { mutableStateOf(false) }
    var viewOpen by remember { mutableStateOf(false) }
    var detailsFor by rememberSaveable { mutableStateOf<Long?>(null) }
    val snackbar = remember { SnackbarHostState() }
    com.quillandcell.portableden.ui.ReviewPromptEffect()

    val folderPicker = rememberLauncherForActivityResult(ActivityResultContracts.OpenDocumentTree()) { uri: Uri? ->
        uri?.let { vm.addFolder(it) }
    }
    val filePicker = rememberLauncherForActivityResult(ActivityResultContracts.OpenDocument()) { uri: Uri? ->
        uri?.let { vm.openSingleFile(it, onPlay) }
    }

    LaunchedEffect(state.status.message) {
        state.status.message?.let { snackbar.showSnackbar(it); vm.consumeMessage() }
    }
    BackHandler(enabled = searching) { searching = false; vm.setQuery("") }
    BackHandler(enabled = !searching && detailsFor == null, onBack = onBack)

    Scaffold(
        snackbarHost = { SnackbarHost(snackbar) },
        topBar = {
            TopAppBar(
                navigationIcon = {
                    IconButton(onClick = onBack) {
                        Icon(painterResource(R.drawable.ic_arrow_back), contentDescription = "Home")
                    }
                },
                title = {
                    if (searching) {
                        TextField(
                            value = state.filters.query,
                            onValueChange = vm::setQuery,
                            placeholder = { Text("Search your games") },
                            singleLine = true,
                            colors = TextFieldDefaults.colors(
                                focusedContainerColor = Color.Transparent, unfocusedContainerColor = Color.Transparent,
                            ),
                            modifier = Modifier.fillMaxWidth(),
                        )
                    } else {
                        Text("My library")
                    }
                },
                actions = {
                    IconButton(onClick = {
                        if (searching) vm.setQuery("")
                        searching = !searching
                    }) {
                        Icon(painterResource(if (searching) R.drawable.ic_close else R.drawable.ic_search),
                            contentDescription = if (searching) "Close search" else "Search")
                    }
                    Box {
                        IconButton(onClick = { viewOpen = true }) {
                            Icon(painterResource(when (view) {
                                LibraryViewMode.GRID -> R.drawable.ic_view_grid
                                LibraryViewMode.TALL -> R.drawable.ic_view_tall
                                LibraryViewMode.LIST -> R.drawable.ic_view_list
                            }), contentDescription = "View: ${view.label}")
                        }
                        DropdownMenu(expanded = viewOpen, onDismissRequest = { viewOpen = false }) {
                            LibraryViewMode.entries.forEach { m ->
                                DropdownMenuItem(
                                    text = { Text((if (m == view) "✓ " else "    ") + m.label) },
                                    onClick = { vm.setView(m); viewOpen = false },
                                )
                            }
                        }
                    }
                    Box {
                        IconButton(onClick = { sortOpen = true }) {
                            Icon(painterResource(R.drawable.ic_sort), contentDescription = "Sort and filter",
                                tint = if (state.filters.favoritesOnly) MaterialTheme.colorScheme.primary else androidx.compose.material3.LocalContentColor.current)
                        }
                        DropdownMenu(expanded = sortOpen, onDismissRequest = { sortOpen = false }) {
                            SortOrder.entries.forEach { s ->
                                DropdownMenuItem(
                                    text = { Text((if (s == state.filters.sort) "✓ " else "    ") + s.label) },
                                    onClick = { vm.setSort(s); sortOpen = false },
                                )
                            }
                            HorizontalDivider()
                            DropdownMenuItem(
                                text = { Text((if (state.filters.favoritesOnly) "✓ " else "    ") + "Favourites only") },
                                onClick = { vm.toggleFavoritesOnly(); sortOpen = false },
                            )
                        }
                    }
                    Box {
                        IconButton(onClick = { menuOpen = true }) {
                            Icon(painterResource(R.drawable.ic_more_vert), contentDescription = "More")
                        }
                        DropdownMenu(expanded = menuOpen, onDismissRequest = { menuOpen = false }) {
                            DropdownMenuItem(text = { Text("Add a game folder…") }, onClick = { menuOpen = false; folderPicker.launchSafely(null, context) })
                            DropdownMenuItem(text = { Text("Open a file…") }, onClick = { menuOpen = false; filePicker.launchSafely(arrayOf("*/*"), context) })
                            DropdownMenuItem(text = { Text("Rescan folders") }, onClick = { menuOpen = false; vm.rescanAll() })
                            DropdownMenuItem(text = { Text("Refresh covers") }, onClick = { menuOpen = false; vm.refreshCovers() })
                            DropdownMenuItem(text = { Text("Settings") }, onClick = { menuOpen = false; onSettings() })
                        }
                    }
                },
            )
        },
    ) { padding ->
        Column(Modifier.padding(padding).fillMaxSize()) {
            state.status.scanning?.let { p ->
                LinearProgressIndicator(Modifier.fillMaxWidth())
                Text(
                    "Scanning ${p.folder}… ${p.gamesFound} game${if (p.gamesFound == 1) "" else "s"} found",
                    style = MaterialTheme.typography.labelMedium,
                    modifier = Modifier.padding(horizontal = 16.dp, vertical = 4.dp),
                )
            }
            state.status.covers?.let { (done, total) ->
                LinearProgressIndicator(progress = { done.toFloat() / total }, modifier = Modifier.fillMaxWidth())
                Text("Downloading covers: $done of $total", style = MaterialTheme.typography.labelMedium,
                    modifier = Modifier.padding(horizontal = 16.dp, vertical = 4.dp))
            }
            when {
                !state.loaded -> Unit
                state.totalGames == 0 -> EmptyLibrary(
                    hasFolders = state.folders.isNotEmpty(),
                    onAddFolder = { folderPicker.launchSafely(null, context) },
                    onOpenFile = { filePicker.launchSafely(arrayOf("*/*"), context) },
                )
                else -> GameGrid(
                    view = view,
                    games = state.games,
                    recent = if (state.filters.query.isBlank() && !state.filters.favoritesOnly) state.recent else emptyList(),
                    onPlay = { onPlay(it.id) },
                    onDetails = { detailsFor = it.id },
                    onFavorite = vm::toggleFavorite,
                    emptyMessage = if (state.filters.favoritesOnly) "No favourites yet: tap ☆ on a game" else "No games match",
                )
            }
        }
    }

    detailsFor?.let { id ->
        val item = state.games.firstOrNull { it.game.id == id } ?: state.recent.firstOrNull { it.game.id == id }
        if (item != null) {
            GameDetailSheet(item, vm, onPlay = { detailsFor = null; onPlay(id) }, onDismiss = { detailsFor = null })
        } else {
            LaunchedEffect(id) { detailsFor = null } // game vanished (folder removed)
        }
    }
}

@OptIn(ExperimentalFoundationApi::class)
@Composable
private fun GameGrid(
    view: LibraryViewMode,
    games: List<GameWithSettings>,
    recent: List<GameWithSettings>,
    onPlay: (Game) -> Unit,
    onDetails: (Game) -> Unit,
    onFavorite: (Game) -> Unit,
    emptyMessage: String,
) {
    LazyVerticalGrid(
        columns = when (view) {
            LibraryViewMode.GRID -> GridCells.Adaptive(minSize = 150.dp)
            LibraryViewMode.TALL -> GridCells.Adaptive(minSize = 104.dp)
            LibraryViewMode.LIST -> GridCells.Adaptive(minSize = 320.dp)
        },
        contentPadding = PaddingValues(12.dp),
        horizontalArrangement = Arrangement.spacedBy(12.dp),
        verticalArrangement = Arrangement.spacedBy(if (view == LibraryViewMode.LIST) 6.dp else 16.dp),
        modifier = Modifier.fillMaxSize(),
    ) {
        if (recent.isNotEmpty()) {
            item(span = { GridItemSpan(maxLineSpan) }) {
                Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                    Text("Continue playing", style = MaterialTheme.typography.titleMedium)
                    LazyRow(horizontalArrangement = Arrangement.spacedBy(12.dp)) {
                        items(recent, key = { "r" + it.game.id }) { g ->
                            var focused by remember { mutableStateOf(false) }
                            GameCover(
                                g.game, titleSize = 13,
                                modifier = Modifier.width(132.dp).aspectRatio(COVER_ASPECT)
                                    .controllerFriendly(onDetails = { onDetails(g.game) }) { focused = it }
                                    .then(if (focused) Modifier.border(3.dp, MaterialTheme.colorScheme.primary, RoundedCornerShape(12.dp)) else Modifier)
                                    .combinedClickable(onClick = { onPlay(g.game) }, onLongClick = { onDetails(g.game) }),
                            )
                        }
                    }
                    Text("All games", style = MaterialTheme.typography.titleMedium, modifier = Modifier.padding(top = 8.dp))
                }
            }
        }
        if (games.isEmpty()) {
            item(span = { GridItemSpan(maxLineSpan) }) {
                Text(emptyMessage, textAlign = TextAlign.Center, modifier = Modifier.fillMaxWidth().padding(32.dp))
            }
        }
        items(games, key = { it.game.id }) { g ->
            var focused by remember { mutableStateOf(false) }
            val card = Modifier
                .controllerFriendly(onDetails = { onDetails(g.game) }) { focused = it }
                .then(if (focused) Modifier.border(3.dp, MaterialTheme.colorScheme.primary, RoundedCornerShape(14.dp)) else Modifier)
                .combinedClickable(onClick = { onPlay(g.game) }, onLongClick = { onDetails(g.game) })
                .padding(4.dp)
            if (view == LibraryViewMode.LIST) {
                Row(card.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(12.dp)) {
                    GameCover(g.game, titleSize = 9, modifier = Modifier.width(100.dp).aspectRatio(COVER_ASPECT))
                    Column(Modifier.weight(1f)) {
                        Text(g.game.displayTitle, maxLines = 2, overflow = TextOverflow.Ellipsis, style = MaterialTheme.typography.bodyLarge)
                        Text(listOf(if (g.game.homebrew) "Homebrew" else "PSP", g.game.container.label, regionBadge(g.game.regionCode)).filter { it.isNotEmpty() }.distinct().joinToString(" · "), maxLines = 1, overflow = TextOverflow.Ellipsis,
                            style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
                        Text(lastPlayed(g.game), maxLines = 1, overflow = TextOverflow.Ellipsis,
                            style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
                    }
                    CardButtons(g.game, onFavorite, onDetails)
                }
                return@items
            }
            if (view == LibraryViewMode.TALL) {
                Column(card, verticalArrangement = Arrangement.spacedBy(4.dp)) {
                    GameCover(g.game, titleSize = 13, boxArt = true, modifier = Modifier.fillMaxWidth().aspectRatio(0.58f))
                    Text(g.game.displayTitle, maxLines = 2, minLines = 2, overflow = TextOverflow.Ellipsis, style = MaterialTheme.typography.bodySmall)
                }
                return@items
            }
            Column(
                Modifier
                    .controllerFriendly(onDetails = { onDetails(g.game) }) { focused = it }
                    .then(if (focused) Modifier.border(3.dp, MaterialTheme.colorScheme.primary, RoundedCornerShape(14.dp)) else Modifier)
                    .combinedClickable(onClick = { onPlay(g.game) }, onLongClick = { onDetails(g.game) })
                    .padding(4.dp),
                verticalArrangement = Arrangement.spacedBy(4.dp),
            ) {
                GameCover(g.game, modifier = Modifier.fillMaxWidth().aspectRatio(COVER_ASPECT))
                Row(verticalAlignment = Alignment.CenterVertically) {
                    Text(
                        g.game.displayTitle, maxLines = 2, overflow = TextOverflow.Ellipsis,
                        style = MaterialTheme.typography.bodyMedium, modifier = Modifier.weight(1f),
                    )
                    CardButtons(g.game, onFavorite, onDetails)
                }
            }
        }
    }
}

@Composable
private fun CardButtons(game: Game, onFavorite: (Game) -> Unit, onDetails: (Game) -> Unit) {
    Row {
        IconButton(onClick = { onFavorite(game) }, modifier = Modifier.size(36.dp)) {
            Icon(
                painterResource(if (game.isFavorite) R.drawable.ic_star else R.drawable.ic_star_border),
                contentDescription = if (game.isFavorite) "Unfavourite" else "Favourite",
                tint = if (game.isFavorite) MaterialTheme.colorScheme.primary else MaterialTheme.colorScheme.onSurfaceVariant,
            )
        }
        IconButton(onClick = { onDetails(game) }, modifier = Modifier.size(36.dp)) {
            Icon(painterResource(R.drawable.ic_more_vert), contentDescription = "Details")
        }
    }
}

private fun lastPlayed(game: Game): String =
    game.lastPlayedAt?.let { "Played " + DateUtils.getRelativeTimeSpanString(it, System.currentTimeMillis(), DateUtils.MINUTE_IN_MILLIS) } ?: "Not played yet"

@Composable
private fun EmptyLibrary(hasFolders: Boolean, onAddFolder: () -> Unit, onOpenFile: () -> Unit) {
    Box(Modifier.fillMaxSize().padding(24.dp), contentAlignment = Alignment.Center) {
        Column(
            Modifier.widthIn(max = 480.dp),
            horizontalAlignment = Alignment.CenterHorizontally,
            verticalArrangement = Arrangement.spacedBy(16.dp),
        ) {
            Icon(painterResource(R.drawable.ic_folder), contentDescription = null, modifier = Modifier.size(56.dp),
                tint = MaterialTheme.colorScheme.primary)
            Text(
                if (hasFolders) "No games found in your folders yet" else "Add your games",
                style = MaterialTheme.typography.headlineSmall, textAlign = TextAlign.Center,
            )
            Text(
                "Point Portable Den at the folder where you keep copies of your own discs and homebrew " +
                    "(.iso, .cso, .zso, .chd, .pbp, .elf or .prx, also inside .zip and .7z). No system files are needed. Portable Den doesn't include or download any games.",
                textAlign = TextAlign.Center, style = MaterialTheme.typography.bodyMedium,
            )
            Button(onClick = onAddFolder, modifier = Modifier.fillMaxWidth()) {
                Icon(painterResource(R.drawable.ic_add), contentDescription = null)
                Text("  Choose game folder")
            }
            OutlinedButton(onClick = onOpenFile, modifier = Modifier.fillMaxWidth()) { Text("Open a file") }
        }
    }
}

/**
 * Handheld / gamepad friendliness for a game card: tracks focus (so a highlight can be
 * drawn) and opens the details sheet with Y, X or the Menu key, the controller equivalent
 * of a long-press. A selects and B goes back via Android's built-in gamepad fallbacks.
 */
private fun Modifier.controllerFriendly(onDetails: () -> Unit, onFocus: (Boolean) -> Unit): Modifier =
    this
        .onFocusChanged { onFocus(it.isFocused) }
        .onPreviewKeyEvent { e ->
            val detailsKey = e.key == Key.ButtonY || e.key == Key.ButtonX || e.key == Key.Menu
            if (detailsKey && e.type == KeyEventType.KeyUp) onDetails()
            detailsKey
        }
