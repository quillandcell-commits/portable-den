package com.quillandcell.portableden.emu

import android.graphics.Bitmap
import android.graphics.BitmapFactory
import android.text.format.DateUtils
import androidx.compose.foundation.selection.toggleable
import androidx.compose.ui.semantics.Role
import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.Image
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.interaction.MutableInteractionSource
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.aspectRatio
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.safeDrawingPadding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.lazy.LazyRow
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Button
import androidx.compose.material3.Card
import androidx.compose.material3.CardDefaults
import androidx.compose.material3.FilterChip
import androidx.compose.material3.FilledTonalButton
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.Slider
import androidx.compose.material3.Switch
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.produceState
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.focus.FocusRequester
import androidx.compose.ui.focus.focusRequester
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.asImageBitmap
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.dp
import com.quillandcell.portableden.ui.Den
import com.quillandcell.portableden.data.Cheat
import com.quillandcell.portableden.data.GamePrefs
import com.quillandcell.portableden.ui.GameSettingsPanel
import com.quillandcell.portableden.data.ScaleMode
import com.quillandcell.portableden.data.ScreenFilter
import com.quillandcell.portableden.data.ScreenOrientation
import com.quillandcell.portableden.data.TouchVisibility
import com.quillandcell.portableden.input.GamepadProfile
import com.quillandcell.portableden.input.LeftThumb
import com.quillandcell.portableden.input.RightStick
import com.quillandcell.portableden.saves.SaveSlots
import com.quillandcell.portableden.edition.LockIcon
import com.quillandcell.portableden.edition.LockedButton
import com.quillandcell.portableden.edition.LockedChip
import com.quillandcell.portableden.edition.LockedToggle
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext

/** What the pause menu shows and changes. Owned by EmulationActivity. */
data class PauseMenuModel(
    val title: String,
    val preset: GraphicsPreset,
    val touchVisibility: TouchVisibility,
    /** Last controller used (null = touch only). */
    val padName: String?,
    val padProfile: GamepadProfile?,
    val fastForward: Int,
    val fastForwardSpeed: Int,
    val slots: List<SaveSlots.Info>,
    val hasQuickSave: Boolean,
    /** This game's resolution (null = [defaultFactor]). */
    val upscale: Int? = null,
    val defaultFactor: Int = 2,
    /** Advanced settings changed for this game, and what applies otherwise. */
    val coreOptions: Map<String, String> = emptyMap(),
    val inheritedOptions: Map<String, String> = emptyMap(),
    /** Something was changed that only takes effect when the game starts. */
    val needsRestart: Boolean = false,
    val scaleMode: ScaleMode = ScaleMode.FIT,
    val leftThumb: LeftThumb = LeftThumb.BOTH,
    val rewindSeconds: Int = 0,
    val tilt: Boolean = false,
    val tiltDegrees: Int = 20,
    /** Remap screen open for the last-used controller; [capturing] = waiting for a press. */
    val remapping: Boolean = false,
    val capturing: PspButton? = null,
    /** What the remap screen edits: this game's own layout or the controller's. */
    val remapProfile: GamepadProfile? = null,
    val remapForGame: Boolean = false,
    val hasGameLayout: Boolean = false,
    val orientation: ScreenOrientation = ScreenOrientation.LANDSCAPE,
    val screenFilter: ScreenFilter = ScreenFilter.NONE,
    val cheatsOpen: Boolean = false,
    val cheats: List<Cheat> = emptyList(),
    val cheatsSupported: Boolean = true,
    val undoAvailable: Boolean = false,
    val gameVolume: Int = 100,
    val recoveryMinutes: Int = 5,
    /** This game's own settings ("Game settings"), and whether that panel is open. */
    val gamePrefs: GamePrefs? = null,
    val gameSettingsOpen: Boolean = false,
    val allGamesOpacity: Int = 55,
    /** Portable Den Lite without the paid app: full-edition features show a lock. */
    val locked: Boolean = false,
    /** The upgrade screen is open (after tapping a locked feature). */
    val upgradeOpen: Boolean = false,
    val fullInstalled: Boolean = false,
)

interface PauseMenuActions {
    fun resume()
    fun reset()
    fun exit()
    fun quickSave()
    fun quickLoad()
    fun saveSlot(slot: Int)
    fun loadSlot(slot: Int)
    fun deleteSlot(slot: Int)
    fun setFastForward(speed: Int)
    fun setPreset(p: GraphicsPreset)
    fun setUpscale(factor: Int?)
    fun setCoreOption(key: String, value: String?)
    /** [forGame]: the player chose "This game only" (or the game already has its own value). */
    fun setScaleMode(m: ScaleMode, forGame: Boolean)
    fun setLeftThumb(t: LeftThumb)
    fun setRewindSeconds(seconds: Int)
    fun setTilt(on: Boolean)
    fun setTiltDegrees(degrees: Int)
    fun takeScreenshot()
    fun restartToApply()
    fun openRemap()
    fun closeRemap()
    fun startCapture(button: PspButton)
    fun cancelCapture()
    fun clearBinding(button: PspButton)
    fun resetBindings()
    fun setRemapForGame(forGame: Boolean)
    fun clearGameLayout()
    fun setOrientation(o: ScreenOrientation, forGame: Boolean)
    fun setScreenFilter(f: ScreenFilter)
    fun openCheats()
    fun closeCheats()
    /** @return an error message, or null if added. */
    fun addCheat(name: String, code: String): String?
    fun toggleCheat(id: Long, enabled: Boolean)
    fun deleteCheat(id: Long)
    fun undoLoad()
    fun setTouchVisibility(v: TouchVisibility)
    fun editTouchLayout()
    fun setPadProfile(p: GamepadProfile)
    fun setGameVolume(percent: Int)
    fun setRecoveryMinutes(minutes: Int)
    fun openGameSettings()
    fun closeGameSettings()
    fun setGameSetting(key: String, value: String?)
    fun clearGameSettings()
    /** A locked feature was tapped (Lite): open the upgrade screen. */
    fun showUpgrade()
    fun closeUpgrade()
    fun openFull()
}

/** Works with touch and with a controller (D-pad to move, A to select, B to resume). */
@Composable
fun PauseMenu(model: PauseMenuModel, actions: PauseMenuActions) {
    val resumeFocus = remember { FocusRequester() }
    var slotDialog by remember { mutableStateOf<Int?>(null) }
    /** Waiting for "This game only" or "All games" (asked when the game has no own value yet). */
    var scopeAsk by remember { mutableStateOf<ScopeAsk?>(null) }
    val lock = model.locked
    fun scoped(key: String, label: String, apply: (Boolean) -> Unit) {
        // Settings for one game are a full-edition feature: Lite always changes it for all games.
        if (lock) apply(false)
        else if (model.gamePrefs?.hasOwn(key) == true) apply(true) else scopeAsk = ScopeAsk(label, apply)
    }
    // Back from the remap screen too: put controller focus on Resume again.
    LaunchedEffect(model.remapping) { if (!model.remapping) runCatching { resumeFocus.requestFocus() } }
    Box(
        Modifier.fillMaxSize().background(Color(0xB3000000))
            .clickable(interactionSource = remember { MutableInteractionSource() }, indication = null) { actions.resume() },
        contentAlignment = Alignment.Center,
    ) {
        Card(
            Modifier.safeDrawingPadding().padding(16.dp).widthIn(max = 640.dp)
                .clickable(interactionSource = remember { MutableInteractionSource() }, indication = null) { /* swallow */ },
            // The default card colour is the same as the chips' own, which hid which one is chosen.
            colors = CardDefaults.cardColors(containerColor = Den.SURFACE, contentColor = Den.TEXT),
        ) {
            val pad = model.padProfile
            if (model.upgradeOpen) {
                com.quillandcell.portableden.edition.UpgradeContent(
                    model.fullInstalled, onGet = actions::openFull, onNotNow = actions::closeUpgrade, modifier = Modifier.padding(20.dp),
                )
            } else if (model.remapping && pad != null) {
                RemapPanel(model.padName, model.remapProfile ?: pad, model.capturing, model.remapForGame, model.hasGameLayout, actions)
            } else if (model.cheatsOpen) {
                CheatPanel(model.cheats, model.cheatsSupported, actions)
            } else if (model.gameSettingsOpen && model.gamePrefs != null) {
                GameSettingsPanel(
                    gameTitle = model.title,
                    prefs = model.gamePrefs,
                    allGamesOpacity = model.allGamesOpacity,
                    onSet = actions::setGameSetting,
                    onClearAll = actions::clearGameSettings,
                    closeLabel = "Done",
                    onClose = actions::closeGameSettings,
                    modifier = Modifier.padding(20.dp),
                )
            } else Column(
                Modifier.verticalScroll(rememberScrollState()).padding(20.dp),
                verticalArrangement = Arrangement.spacedBy(10.dp),
            ) {
                Text("Paused", style = MaterialTheme.typography.labelLarge, color = MaterialTheme.colorScheme.primary)
                Text(model.title, style = MaterialTheme.typography.titleLarge)
                FlowRow(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                    Button(onClick = actions::resume, modifier = Modifier.focusRequester(resumeFocus)) { Text("Resume") }
                    FilledTonalButton(onClick = actions::quickSave) { Text("Quick save") }
                    FilledTonalButton(onClick = actions::quickLoad, enabled = model.hasQuickSave) { Text("Quick load") }
                    OutlinedButton(onClick = actions::takeScreenshot) { Text("Screenshot") }
                    OutlinedButton(onClick = actions::reset) { Text("Reset") }
                    TextButton(onClick = actions::exit) { Text("Exit game") }
                    // Lite: one clear way to see what the full edition adds.
                    if (lock) FilledTonalButton(onClick = actions::showUpgrade) { Text("⭐ Upgrade for HD") }
                }
                if (model.undoAvailable && !lock) {
                    OutlinedButton(onClick = actions::undoLoad) { Text("Undo last state load") }
                }
                Text(
                    if (lock) "Controller shortcuts: Select + RB quick save · Select + LB quick load"
                    else "Controller shortcuts: Select + RB quick save · Select + LB quick load · Select + Y fast-forward · Select + X rewind",
                    style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant,
                )

                Text("Fast-forward", style = MaterialTheme.typography.titleMedium)
                ChipRow {
                    listOf(1 to "Off", 2 to "2×", 3 to "3×", 4 to "4×", 8 to "8×").forEach { (s, l) ->
                        if (lock && s > 1) LockedChip(l, actions::showUpgrade)
                        else FilterChip(selected = model.fastForward == s, onClick = { actions.setFastForward(s) }, label = { Text(l) })
                    }
                }

                Text("Rewind", style = MaterialTheme.typography.titleMedium)
                ChipRow {
                    listOf(0 to "Off", 1 to "1 s steps", 2 to "2 s steps", 5 to "5 s steps").forEach { (v, l) ->
                        if (lock && v > 0) LockedChip(l, actions::showUpgrade)
                        else FilterChip(selected = model.rewindSeconds == v, onClick = { actions.setRewindSeconds(v) }, label = { Text(l) })
                    }
                }
                Text("Hold ◀◀ to go back. Needs a phone with 6 GB of memory or more, and slows the game slightly.",
                    style = MaterialTheme.typography.bodySmall)

                Text("Game volume ${model.gameVolume}%", style = MaterialTheme.typography.bodyMedium)
                Slider(
                    value = model.gameVolume.toFloat(), onValueChange = { actions.setGameVolume(it.toInt()) },
                    valueRange = 0f..100f, steps = 19, modifier = Modifier.fillMaxWidth(),
                )

                HorizontalDivider()
                Text("Save states", style = MaterialTheme.typography.titleMedium)
                val byIndex = model.slots.associateBy { it.slot }
                LazyRow(horizontalArrangement = Arrangement.spacedBy(10.dp)) {
                    val recovery = if (byIndex.containsKey(SaveSlots.RECOVERY)) listOf(SaveSlots.RECOVERY) else emptyList()
                    items((listOf(SaveSlots.AUTO) + recovery + listOf(SaveSlots.QUICK) + SaveSlots.MANUAL).toList()) { slot ->
                        // Lite: the Quick slot (plus Auto-save) is free; the 8 manual slots and Recovery are full-edition.
                        val slotLocked = lock && (slot in SaveSlots.MANUAL || slot == SaveSlots.RECOVERY)
                        SlotTile(slot, byIndex[slot], slotLocked) { if (slotLocked) actions.showUpgrade() else slotDialog = slot }
                    }
                }

                Text("Crash recovery", style = MaterialTheme.typography.bodyMedium)
                ChipRow {
                    listOf(0 to "Off", 2 to "Every 2 min", 5 to "Every 5 min", 10 to "Every 10 min").forEach { (m, l) ->
                        if (lock && m > 0) LockedChip(l, actions::showUpgrade)
                        else FilterChip(selected = model.recoveryMinutes == m, onClick = { actions.setRecoveryMinutes(m) }, label = { Text(l) })
                    }
                }
                Text("Keeps a spare state while you play. If a game freezes or the app closes, load it from the Recovery slot.",
                    style = MaterialTheme.typography.bodySmall)

                HorizontalDivider()
                Text("Screen and controls", style = MaterialTheme.typography.titleMedium)
                if (lock) LockedButton("Game settings…", actions::showUpgrade)
                else OutlinedButton(onClick = actions::openGameSettings) { Text("Game settings…") }
                val own = if (lock) 0 else model.gamePrefs?.ownCount() ?: 0
                Text(
                    if (own > 0) "$own setting${if (own == 1) "" else "s"} just for this game"
                    else "Orientation, picture, speed and controls just for this game",
                    style = MaterialTheme.typography.bodySmall,
                )
                Text("Graphics", style = MaterialTheme.typography.titleMedium)
                ChipRow {
                    GraphicsPreset.entries.forEach { p ->
                        if (lock && p.factor > 1) LockedChip(p.label, actions::showUpgrade)
                        else FilterChip(selected = model.preset == p, onClick = { actions.setPreset(p) }, label = { Text(p.label) })
                    }
                }
                Text("Resolution", style = MaterialTheme.typography.bodyMedium)
                ChipRow {
                    FilterChip(selected = model.upscale == null, onClick = { actions.setUpscale(null) }, label = { Text("Default (${model.defaultFactor}×)") })
                    CoreSettings.UPSCALE_CHOICES.forEach { f ->
                        if (lock && f > 1) LockedChip("$f×", actions::showUpgrade)
                        else FilterChip(selected = model.upscale == f, onClick = { actions.setUpscale(f) }, label = { Text(if (f == 1) "1× original" else "$f×") })
                    }
                }
                Text("Applies right away. If the game slows down, go one step lower.", style = MaterialTheme.typography.bodySmall)
                Text("Picture size", style = MaterialTheme.typography.bodyMedium)
                ChipRow {
                    ScaleMode.entries.forEach { m ->
                        FilterChip(selected = model.scaleMode == m, onClick = {
                            scoped(GamePrefs.SCALE, "Picture size: ${m.label}") { forGame -> actions.setScaleMode(m, forGame) }
                        }, label = { Text(m.label) })
                    }
                }
                Text("Screen filter", style = MaterialTheme.typography.bodyMedium)
                ChipRow {
                    ScreenFilter.entries.forEach { f ->
                        if (lock && f != ScreenFilter.NONE) LockedChip(f.label, actions::showUpgrade)
                        else FilterChip(selected = model.screenFilter == f, onClick = { actions.setScreenFilter(f) }, label = { Text(f.label) })
                    }
                }
                Text("LCD, scanlines and CRT show when the picture is at least twice the console's height.",
                    style = MaterialTheme.typography.bodySmall)
                Text("Orientation", style = MaterialTheme.typography.bodyMedium)
                ChipRow {
                    ScreenOrientation.entries.forEach { o ->
                        FilterChip(selected = model.orientation == o, onClick = {
                            scoped(GamePrefs.ORIENTATION, "Orientation: ${o.label}") { forGame -> actions.setOrientation(o, forGame) }
                        }, label = { Text(o.label) })
                    }
                }
                Text("Advanced, for this game", style = MaterialTheme.typography.titleMedium)
                if (lock) {
                    LockedButton("Emulator settings for this game…", actions::showUpgrade)
                    Text("Settings for every game are in Settings → Advanced.", style = MaterialTheme.typography.bodySmall)
                } else CoreSettingsList(model.coreOptions, model.inheritedOptions, onChange = actions::setCoreOption)
                if (lock) Unit else if (model.needsRestart) {
                    FilledTonalButton(onClick = actions::restartToApply) { Text("Restart game to apply") }
                    Text("Your progress is kept: Portable Den saves to the Auto slot and picks up right there.",
                        style = MaterialTheme.typography.bodySmall)
                } else {
                    Text("Saved for this game.", style = MaterialTheme.typography.bodySmall)
                }

                HorizontalDivider()
                Text("Cheats", style = MaterialTheme.typography.titleMedium)
                val on = model.cheats.count { it.enabled }
                if (lock) LockedButton("Add cheat codes…", actions::showUpgrade)
                else OutlinedButton(onClick = actions::openCheats) {
                    Text(if (model.cheats.isEmpty()) "Add cheat codes…" else "Cheats ($on of ${model.cheats.size} on)…")
                }

                HorizontalDivider()
                Text("On-screen controls", style = MaterialTheme.typography.titleMedium)
                ChipRow {
                    TouchVisibility.entries.forEach { v ->
                        FilterChip(
                            selected = model.touchVisibility == v, onClick = { actions.setTouchVisibility(v) },
                            label = { Text(v.label.substringBefore(" (")) },
                        )
                    }
                }
                Text("Left thumb", style = MaterialTheme.typography.bodyMedium)
                ChipRow {
                    LeftThumb.entries.forEach { t ->
                        FilterChip(selected = model.leftThumb == t, onClick = { actions.setLeftThumb(t) }, label = { Text(t.label) })
                    }
                }
                OutlinedButton(onClick = actions::editTouchLayout) { Text("Edit on-screen buttons…") }
                Text("Move, resize or hide buttons, tune the stick, and turn on combo buttons (one touch = two buttons, e.g. L+R).",
                    style = MaterialTheme.typography.bodySmall)

                if (lock) LockedToggle("Tilt steering", actions::showUpgrade)
                else Row(
                    Modifier.fillMaxWidth().toggleable(value = model.tilt, role = Role.Switch, onValueChange = actions::setTilt),
                    verticalAlignment = Alignment.CenterVertically,
                ) {
                    Column(Modifier.weight(1f)) {
                        Text("Tilt steering")
                        Text("Tilt the phone to move the stick. However you hold it when you resume counts as level.",
                            style = MaterialTheme.typography.bodySmall)
                    }
                    Switch(checked = model.tilt, onCheckedChange = null)
                }
                if (model.tilt) {
                    Text("Full stick at ${model.tiltDegrees}°", style = MaterialTheme.typography.bodyMedium)
                    Slider(value = model.tiltDegrees.toFloat(), onValueChange = { actions.setTiltDegrees(it.toInt()) },
                        valueRange = 8f..45f, modifier = Modifier.fillMaxWidth())
                }

                if (pad != null) {
                    HorizontalDivider()
                    Text("Controller: ${model.padName ?: "gamepad"}", style = MaterialTheme.typography.titleMedium)
                    if (lock) LockedButton("Remap buttons…", actions::showUpgrade)
                    else OutlinedButton(onClick = actions::openRemap) { Text("Remap buttons…") }
                    Text("Stick deadzone ${(pad.stickDeadzone * 100).toInt()}%", style = MaterialTheme.typography.bodyMedium)
                    Slider(
                        value = pad.stickDeadzone, onValueChange = { actions.setPadProfile(pad.copy(stickDeadzone = it)) },
                        valueRange = 0f..0.4f, modifier = Modifier.fillMaxWidth(),
                    )
                    Text("Stick range ${(pad.stickRange * 100).toInt()}%", style = MaterialTheme.typography.bodyMedium)
                    Text("Lower it if full tilt feels too twitchy.",
                        style = MaterialTheme.typography.bodySmall)
                    Slider(
                        value = pad.stickRange, onValueChange = { actions.setPadProfile(pad.copy(stickRange = it)) },
                        valueRange = GamepadProfile.MIN_RANGE..1f, modifier = Modifier.fillMaxWidth(),
                    )
                    Text("Right stick", style = MaterialTheme.typography.bodyMedium)
                    ChipRow {
                        RightStick.entries.forEach { r ->
                            if (lock && r != pad.rightStick) LockedChip(r.label, actions::showUpgrade)
                            else FilterChip(selected = pad.rightStick == r, onClick = { actions.setPadProfile(pad.copy(rightStick = r)) }, label = { Text(r.label) })
                        }
                    }
                }
            }
        }
    }

    scopeAsk?.let { ask ->
        // Buttons stacked under the question and the text scrolls, so nothing is cut off or
        // overlaps sideways at the largest text size.
        AlertDialog(
            onDismissRequest = { scopeAsk = null },
            title = { Text(ask.label) },
            text = {
                Column(Modifier.verticalScroll(rememberScrollState())) {
                    Text("Use this for ${model.title} only, or for all games?")
                    Spacer(Modifier.height(12.dp))
                    TextButton(onClick = { scopeAsk = null; ask.apply(true) }, modifier = Modifier.fillMaxWidth()) { Text("This game only") }
                    TextButton(onClick = { scopeAsk = null; ask.apply(false) }, modifier = Modifier.fillMaxWidth()) { Text("All games") }
                    TextButton(onClick = { scopeAsk = null }, modifier = Modifier.fillMaxWidth()) { Text("Cancel") }
                }
            },
            confirmButton = {},
        )
    }

    slotDialog?.let { slot ->
        val info = model.slots.firstOrNull { it.slot == slot }
        AlertDialog(
            onDismissRequest = { slotDialog = null },
            title = { Text(SaveSlots.label(slot)) },
            text = {
                Text(
                    if (info == null) "Empty. Save the current moment here?"
                    else "Saved ${ago(info.savedAt)}." + when (slot) {
                        SaveSlots.AUTO -> " Written automatically when you leave the game."
                        SaveSlots.RECOVERY -> " Written automatically while you play, in case the game or app stops."
                        else -> ""
                    },
                )
            },
            confirmButton = {
                Row(horizontalArrangement = Arrangement.spacedBy(4.dp)) {
                    if (info != null) TextButton(onClick = { slotDialog = null; actions.loadSlot(slot) }) { Text("Load") }
                    if (slot != SaveSlots.AUTO && slot != SaveSlots.RECOVERY) {
                        TextButton(onClick = { slotDialog = null; actions.saveSlot(slot) }) { Text(if (info == null) "Save" else "Overwrite") }
                    }
                }
            },
            dismissButton = {
                Row {
                    if (info != null) TextButton(onClick = { slotDialog = null; actions.deleteSlot(slot) }) { Text("Delete") }
                    TextButton(onClick = { slotDialog = null }) { Text("Cancel") }
                }
            },
        )
    }
}

private class ScopeAsk(val label: String, val apply: (forGame: Boolean) -> Unit)

@Composable
private fun SlotTile(slot: Int, info: SaveSlots.Info?, locked: Boolean, onClick: () -> Unit) {
    val thumb by produceState<Bitmap?>(null, info?.thumb?.path, info?.savedAt) {
        value = info?.thumb?.let { f -> withContext(Dispatchers.IO) { runCatching { BitmapFactory.decodeFile(f.path) }.getOrNull() } }
    }
    Column(
        Modifier.width(132.dp).clip(RoundedCornerShape(10.dp)).clickable(onClick = onClick)
            .border(BorderStroke(1.dp, MaterialTheme.colorScheme.outlineVariant), RoundedCornerShape(10.dp))
            .padding(6.dp),
        verticalArrangement = Arrangement.spacedBy(4.dp),
    ) {
        Box(
            Modifier.fillMaxWidth().aspectRatio(480f / 272f).clip(RoundedCornerShape(6.dp))
                .background(MaterialTheme.colorScheme.surfaceVariant),
            contentAlignment = Alignment.Center,
        ) {
            val bmp = thumb
            if (locked) LockIcon(22.dp)
            else if (bmp != null) Image(bmp.asImageBitmap(), null, contentScale = ContentScale.Crop, modifier = Modifier.fillMaxSize())
            else Text(if (info == null) "Empty" else "Saved", style = MaterialTheme.typography.bodySmall, textAlign = TextAlign.Center)
        }
        Text(SaveSlots.label(slot), style = MaterialTheme.typography.labelLarge)
        Text(info?.let { ago(it.savedAt) } ?: "—", style = MaterialTheme.typography.bodySmall)
    }
}

private fun ago(time: Long): String =
    DateUtils.getRelativeTimeSpanString(time, System.currentTimeMillis(), DateUtils.MINUTE_IN_MILLIS).toString()

@Composable
private fun ChipRow(content: @Composable () -> Unit) {
    Row(Modifier.fillMaxWidth().horizontalScroll(rememberScrollState()), horizontalArrangement = Arrangement.spacedBy(8.dp)) {
        content()
    }
}
