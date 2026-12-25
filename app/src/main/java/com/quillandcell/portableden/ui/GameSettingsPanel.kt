package com.quillandcell.portableden.ui

import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Button
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.RadioButton
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.unit.dp
import com.quillandcell.portableden.data.GamePrefs
import com.quillandcell.portableden.data.ScaleMode
import com.quillandcell.portableden.data.ScreenFilter
import com.quillandcell.portableden.data.ScreenOrientation
import com.quillandcell.portableden.data.TouchVisibility
import com.quillandcell.portableden.emu.CoreSettings
import com.quillandcell.portableden.emu.GraphicsPreset

/** Names used for the screen directions in Game settings and in the pause menu's question. */
fun ScreenOrientation.longLabel() = when (this) {
    ScreenOrientation.LANDSCAPE -> "Sideways (landscape)"
    ScreenOrientation.PORTRAIT -> "Upright (portrait)"
    ScreenOrientation.AUTO -> "Auto-rotate"
}

private fun onOff(v: Boolean) = if (v) "On" else "Off"
private fun times(f: Int) = if (f == 1) "1× original" else "$f×"

/** One setting: its choices as (label, stored value) and the label of what applies now. */
private class Setting(
    val key: String,
    val title: String,
    val current: String,
    val allGames: String,
    val choices: List<Pair<String, String>>,
    val currentValue: String,
)

/**
 * "Game settings": one game's own screen and play choices, the same in the library and in the game.
 * Each row says "This game: X" or "Same as all games: X"; a row opens its choices, the first of which
 * is "Same as all games". [onSet] gets a key from [GamePrefs] and a value, or null for all games.
 * [allGamesOpacity] is the on-screen layout's opacity in percent.
 */
@Composable
fun GameSettingsPanel(
    gameTitle: String,
    prefs: GamePrefs,
    allGamesOpacity: Int,
    onSet: (key: String, value: String?) -> Unit,
    onClearAll: () -> Unit,
    closeLabel: String,
    onClose: () -> Unit,
    modifier: Modifier = Modifier,
) {
    val all = prefs.all
    var open by remember { mutableStateOf<Setting?>(null) }
    val opacity = prefs.buttonOpacity ?: allGamesOpacity

    val screen = listOf(
        Setting(GamePrefs.ORIENTATION, "Screen orientation", prefs.orientation.longLabel(), all.orientation.longLabel(),
            ScreenOrientation.entries.map { it.longLabel() to it.name }, prefs.orientation.name),
        Setting(GamePrefs.SCALE, "Picture size", prefs.scaleMode.label, all.scaleMode.label,
            ScaleMode.entries.map { it.label to it.name }, prefs.scaleMode.name),
        Setting(GamePrefs.FILTER, "Screen filter", prefs.screenFilter.label, all.screenFilter.label,
            ScreenFilter.entries.map { it.label to it.name }, prefs.screenFilter.name),
        Setting(GamePrefs.GRAPHICS, "Graphics", prefs.preset.label, all.preset.label,
            GraphicsPreset.entries.map { it.label to it.name }, prefs.preset.name),
        Setting(GamePrefs.RESOLUTION, "Resolution", times(prefs.resolution), times(prefs.allGamesResolution),
            CoreSettings.UPSCALE_CHOICES.map { times(it) to "$it" }, "${prefs.resolution}"),
    )
    val play = listOf(
        Setting(GamePrefs.FF, "Fast-forward speed", "${prefs.fastForwardSpeed}×", "${all.fastForwardSpeed}×",
            GamePrefs.FF_CHOICES.map { "$it×" to "$it" }, "${prefs.fastForwardSpeed}"),
        Setting(GamePrefs.CONTROLS, "On-screen controls", prefs.touchVisibility.label, all.touchVisibility.label,
            TouchVisibility.entries.map { it.label to it.name }, prefs.touchVisibility.name),
        Setting(GamePrefs.OPACITY, "Button opacity", "$opacity%", "$allGamesOpacity%",
            GamePrefs.OPACITY_CHOICES.map { "$it%" to "$it" }, "$opacity"),
        Setting(GamePrefs.RESUME, "Resume where you left off", onOff(prefs.autoResume), onOff(all.autoResume),
            listOf("On" to "true", "Off" to "false"), "${prefs.autoResume}"),
        Setting(GamePrefs.TILT, "Tilt steering", onOff(prefs.tilt), onOff(all.tilt),
            listOf("On" to "true", "Off" to "false"), "${prefs.tilt}"),
    )

    Column(modifier.verticalScroll(rememberScrollState()), verticalArrangement = Arrangement.spacedBy(4.dp)) {
        Text("Game settings", style = MaterialTheme.typography.titleLarge)
        Text("$gameTitle · changes here apply to this game only", style = MaterialTheme.typography.bodySmall, color = Den.TEXT_DIM)
        Section("Screen", screen, prefs) { open = it }
        Section("Play", play, prefs) { open = it }
        val own = prefs.ownCount()
        if (own > 0) {
            HorizontalDivider(Modifier.padding(vertical = 6.dp))
            Column(
                Modifier.fillMaxWidth().clip(RoundedCornerShape(10.dp)).clickable(onClick = onClearAll).padding(horizontal = 8.dp, vertical = 10.dp),
            ) {
                Text("↺  Use all-games settings", color = Den.DANGER, style = MaterialTheme.typography.bodyLarge)
                Text("Clears this game's $own own setting${if (own == 1) "" else "s"}", color = Den.TEXT_DIM, style = MaterialTheme.typography.bodySmall)
            }
        }
        Button(onClick = onClose, modifier = Modifier.padding(top = 8.dp)) { Text(closeLabel) }
    }

    open?.let { row ->
        val own = prefs.hasOwn(row.key)
        AlertDialog(
            onDismissRequest = { open = null },
            title = { Text(row.title) },
            text = {
                Column(Modifier.verticalScroll(rememberScrollState())) {
                    Choice("Same as all games (${row.allGames})", selected = !own) { onSet(row.key, null); open = null }
                    row.choices.forEach { (label, value) ->
                        Choice(label, selected = own && value == row.currentValue) { onSet(row.key, value); open = null }
                    }
                }
            },
            confirmButton = { TextButton(onClick = { open = null }) { Text("Cancel") } },
        )
    }
}

@Composable
private fun Section(title: String, rows: List<Setting>, prefs: GamePrefs, onOpen: (Setting) -> Unit) {
    Text(title, style = MaterialTheme.typography.titleMedium, color = MaterialTheme.colorScheme.primary,
        modifier = Modifier.padding(top = 10.dp, bottom = 2.dp))
    rows.forEach { r ->
        Column(
            Modifier.fillMaxWidth().clip(RoundedCornerShape(10.dp)).clickable { onOpen(r) }.padding(horizontal = 8.dp, vertical = 8.dp),
        ) {
            Text(r.title, style = MaterialTheme.typography.bodyLarge)
            Text(
                if (prefs.hasOwn(r.key)) "This game: ${r.current}" else "Same as all games: ${r.allGames}",
                style = MaterialTheme.typography.bodySmall,
                color = if (prefs.hasOwn(r.key)) Den.ACCENT else Den.TEXT_DIM,
            )
        }
    }
}

@Composable
private fun Choice(label: String, selected: Boolean, onClick: () -> Unit) {
    Row(
        Modifier.fillMaxWidth().clip(RoundedCornerShape(8.dp)).clickable(onClick = onClick).padding(vertical = 4.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        RadioButton(selected = selected, onClick = onClick)
        Text(label, style = MaterialTheme.typography.bodyLarge)
    }
}
