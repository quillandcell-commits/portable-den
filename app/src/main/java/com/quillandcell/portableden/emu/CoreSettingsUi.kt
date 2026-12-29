package com.quillandcell.portableden.emu

import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.rememberScrollState
import androidx.compose.material3.FilterChip
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.unit.dp

/**
 * The advanced settings, folded away behind their group names.
 * [values] = what is set here; [inherited] = what applies otherwise (null on the app-wide screen,
 * where picking the default simply clears the choice).
 */
@Composable
fun CoreSettingsList(
    values: Map<String, String>, inherited: Map<String, String>?,
    /** Lite: settings that are full-edition (texture upscaling). Their other choices show a lock. */
    locked: Set<String> = emptySet(), onLocked: () -> Unit = {},
    onChange: (key: String, value: String?) -> Unit,
) {
    var open by remember { mutableStateOf<String?>(null) }
    Column(verticalArrangement = Arrangement.spacedBy(6.dp)) {
        for ((group, settings) in CoreSettings.ALL.groupBy { it.group }) {
            val changed = settings.count { it.key in values }
            TextButton(onClick = { open = if (open == group) null else group }) {
                Text((if (open == group) "▾ " else "▸ ") + group + if (changed > 0) "  ($changed changed)" else "")
            }
            if (open != group) continue
            for (s in settings) {
                Text(s.label, style = MaterialTheme.typography.bodyMedium)
                s.help?.let { Text(it, style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant) }
                Row(Modifier.fillMaxWidth().horizontalScroll(rememberScrollState()), horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                    if (inherited != null) {
                        FilterChip(selected = s.key !in values, onClick = { onChange(s.key, null) },
                            label = { Text("Default (${s.labelOf(inherited[s.key] ?: s.default)})") })
                    }
                    for ((value, label) in s.choices) {
                        if (s.key in locked && value != s.default) { com.quillandcell.portableden.edition.LockedChip(label, onLocked); continue }
                        val selected = if (inherited != null) values[s.key] == value else (values[s.key] ?: s.default) == value
                        FilterChip(selected = selected, label = { Text(label) },
                            onClick = { onChange(s.key, if (inherited == null && value == s.default) null else value) })
                    }
                }
                if (s.needsRestart) Text("Takes effect when the game starts.", style = MaterialTheme.typography.bodySmall)
            }
        }
    }
}
