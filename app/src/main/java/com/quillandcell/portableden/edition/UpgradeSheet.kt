package com.quillandcell.portableden.edition

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.ExperimentalLayoutApi
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.Button
import androidx.compose.material3.Card
import androidx.compose.material3.CardDefaults
import androidx.compose.material3.FilterChip
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.remember
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.focus.FocusRequester
import androidx.compose.ui.focus.focusRequester
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import androidx.compose.ui.window.Dialog
import com.quillandcell.portableden.R
import com.quillandcell.portableden.ui.Den

/** What Portable Den adds to Lite, in the order players care about. */
val FULL_FEATURES = listOf(
    "HD picture up to 6×, plus texture upscaling and texture packs",
    "8 more save-state slots, crash recovery and “undo load”",
    "Fast-forward and rewind",
    "Screen filters: sharpen, LCD, scanlines, CRT and more",
    "Cheats",
    "Settings for each game",
    "Button remapping, combo buttons, right-stick setup and tilt steering",
    "Backup, restore and automatic backup",
)

/**
 * The one upgrade screen. Shown only when the player taps a locked feature, never on its own.
 * [fullInstalled]: Portable Den is already on this phone (normally Lite is then unlocked already).
 */
@OptIn(ExperimentalLayoutApi::class)
@Composable
fun UpgradeContent(fullInstalled: Boolean, onGet: () -> Unit, onNotNow: () -> Unit, modifier: Modifier = Modifier) {
    val focus = remember { FocusRequester() }
    LaunchedEffect(Unit) { runCatching { focus.requestFocus() } } // controller / TV remote
    // The buttons stay in view (landscape phones are short); the list above them scrolls.
    Column(modifier) {
        Column(
            Modifier.weight(1f, fill = false).verticalScroll(rememberScrollState()),
            verticalArrangement = Arrangement.spacedBy(10.dp),
        ) {
            Row(verticalAlignment = Alignment.CenterVertically) {
                LockIcon(20.dp, Den.ACCENT)
                Spacer(Modifier.width(8.dp))
                Text("That's in ${Edition.FULL_NAME}", style = MaterialTheme.typography.titleLarge)
            }
            Text("Your saves come with you.", style = MaterialTheme.typography.titleMedium, fontWeight = FontWeight.Bold, color = Den.ACCENT)
            Text("${Edition.LITE_NAME} plays every game, free. ${Edition.FULL_NAME} adds:", style = MaterialTheme.typography.bodyMedium)
            FULL_FEATURES.forEach { f ->
                Row { Text("•  ", color = Den.ACCENT); Text(f, style = MaterialTheme.typography.bodyMedium) }
            }
            Text(
                "One purchase on Google Play, no subscription, no ads. With ${Edition.FULL_NAME} on this phone, " +
                    "Lite unlocks everything by itself, and ${Edition.FULL_NAME} offers to bring over your saves " +
                    "and save states. Bought it before? Google Play lets you install it again at no cost.",
                style = MaterialTheme.typography.bodySmall, color = Den.TEXT_DIM,
            )
        }
        Spacer(Modifier.height(12.dp))
        // Side by side when they fit; at large text sizes "Not now" wraps under the main button.
        FlowRow(horizontalArrangement = Arrangement.spacedBy(8.dp), verticalArrangement = Arrangement.spacedBy(4.dp)) {
            Button(onClick = onGet, modifier = Modifier.widthIn(min = 220.dp).focusRequester(focus)) {
                Text(if (fullInstalled) "Open ${Edition.FULL_NAME}" else "Get ${Edition.FULL_NAME} on Google Play")
            }
            TextButton(onClick = onNotNow) { Text("Not now") }
        }
    }
}

/** [UpgradeContent] as a dialog, for the library and settings screens. */
@Composable
fun UpgradeDialog(onDismiss: () -> Unit) {
    val context = LocalContext.current
    val installed = remember { Edition.fullInstalled(context) }
    Dialog(onDismissRequest = onDismiss) {
        Card(
            Modifier.widthIn(max = 520.dp),
            colors = CardDefaults.cardColors(containerColor = Den.SURFACE, contentColor = Den.TEXT),
        ) {
            UpgradeContent(installed, onGet = { onDismiss(); Edition.openFull(context) }, onNotNow = onDismiss, modifier = Modifier.padding(20.dp))
        }
    }
}

@Composable
fun LockIcon(size: Dp = 16.dp, tint: androidx.compose.ui.graphics.Color = Den.TEXT_DIM) =
    Icon(painterResource(R.drawable.ic_lock), contentDescription = "In ${Edition.FULL_NAME}", modifier = Modifier.size(size), tint = tint)

/** A choice that's in the full edition: looks like its neighbours, with a small lock. */
@Composable
fun LockedChip(label: String, onLocked: () -> Unit) =
    FilterChip(selected = false, onClick = onLocked, label = { Text(label) }, leadingIcon = { LockIcon() })

@Composable
fun LockedButton(label: String, onLocked: () -> Unit, modifier: Modifier = Modifier) =
    OutlinedButton(onClick = onLocked, modifier = modifier) {
        LockIcon()
        Spacer(Modifier.width(6.dp))
        Text(label)
    }

/** A toggle row that's in the full edition. */
@Composable
fun LockedToggle(label: String, onLocked: () -> Unit) =
    TextButton(onClick = onLocked, modifier = Modifier.fillMaxWidth()) {
        Text(label, Modifier.weight(1f), color = Den.TEXT)
        LockIcon()
    }
