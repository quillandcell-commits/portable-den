package com.quillandcell.portableden.emu

import android.view.HapticFeedbackConstants
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.background
import androidx.compose.foundation.gestures.detectDragGestures
import androidx.compose.foundation.gestures.detectTapGestures
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.Button
import androidx.compose.material3.FilterChip
import androidx.compose.material3.Switch
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.Slider
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.Path
import androidx.compose.ui.graphics.drawscope.DrawScope
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.platform.LocalView
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.drawText
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.rememberTextMeasurer
import androidx.compose.ui.platform.LocalConfiguration
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.quillandcell.portableden.input.COMBO_CHOICES
import com.quillandcell.portableden.input.Placement
import com.quillandcell.portableden.input.TouchElement
import com.quillandcell.portableden.input.TouchInputEngine
import com.quillandcell.portableden.input.TouchLayout
import com.quillandcell.portableden.input.TouchState

private val Neutral = Color(0xFFDDDDDD)
/** Under every control, so the white outlines stay readable over bright pictures. */
private val Shade = Color.Black
private val Gold = Color(0xFFE8B24A)

/**
 * Smart Touch overlay. Play mode: multi-touch via [TouchInputEngine] (floating stick,
 * slide between buttons, 8-way pads). Edit mode: drag any control, resize the selected one,
 * change opacity; the game is paused meanwhile.
 */
@Composable
fun TouchControls(
    layout: TouchLayout,
    editing: Boolean,
    haptics: Boolean,
    onState: (TouchState) -> Unit,
    onMenu: () -> Unit,
    onLayoutChange: (TouchLayout) -> Unit,
    onEditDone: () -> Unit,
    onEditReset: () -> Unit,
    fastForwardActive: Boolean = false,
    onFastForward: () -> Unit = {},
    rewindOn: Boolean = false,
    onRewind: (Boolean) -> Unit = {},
    /** Lite: full-edition controls. ▶▶ is drawn with a lock; combo buttons stay off and say why in the editor. */
    lockedElements: Set<TouchElement> = emptySet(),
    onLocked: () -> Unit = {},
) {
    val density = LocalDensity.current.density
    val view = LocalView.current
    val measurer = rememberTextMeasurer()
    BoxWithConstraints(Modifier.fillMaxSize()) {
        val w = constraints.maxWidth.toFloat()
        val h = constraints.maxHeight.toFloat()
        val engine = remember(layout, w, h) { TouchInputEngine(layout, w, h, density) }
        var touch by remember { mutableStateOf(TouchState()) }
        var stickOrigin by remember { mutableStateOf<Pair<Float, Float>?>(null) }
        var stickOffset by remember { mutableStateOf(0f to 0f) }
        var selected by remember { mutableStateOf<TouchElement?>(null) }
        val currentLayout by rememberUpdatedState(layout)
        val currentOnState by rememberUpdatedState(onState)
        val currentOnMenu by rememberUpdatedState(onMenu)
        val currentOnFastForward by rememberUpdatedState(onFastForward)
        val currentOnRewind by rememberUpdatedState(onRewind)
        var rewinding by remember { mutableStateOf(false) }
        val currentOnLayoutChange by rememberUpdatedState(onLayoutChange)
        val currentEngine by rememberUpdatedState(engine)
        val currentHaptics by rememberUpdatedState(haptics)

        val input = if (!editing) {
            Modifier.pointerInput(engine) {
                awaitPointerEventScope {
                    while (true) {
                        val event = awaitPointerEvent()
                        for (c in event.changes) {
                            val id = c.id.value
                            when {
                                c.pressed && !c.previousPressed -> engine.down(id, c.position.x, c.position.y)
                                c.pressed -> engine.move(id, c.position.x, c.position.y)
                                c.previousPressed -> engine.up(id)
                            }
                            c.consume()
                        }
                        val s = engine.state()
                        if (currentHaptics && (s.buttons - touch.buttons).isNotEmpty()) {
                            view.performHapticFeedback(HapticFeedbackConstants.VIRTUAL_KEY)
                        }
                        touch = s
                        stickOrigin = engine.activeStickOrigin()
                        stickOffset = engine.stickOffset()
                        currentOnState(s)
                        if (engine.rewinding != rewinding) { rewinding = engine.rewinding; currentOnRewind(rewinding) }
                        if (engine.fastForwardRequested) {
                            engine.fastForwardRequested = false
                            currentOnFastForward()
                        }
                        if (engine.menuRequested) {
                            engine.menuRequested = false
                            engine.cancelAll()
                            touch = TouchState()
                            currentOnState(TouchState())
                            currentOnMenu()
                        }
                    }
                }
            }
        } else {
            // Keyed on the size only: every drag step changes the layout (and the engine), and
            // restarting the gesture detector on each step would drop the drag.
            Modifier
                .pointerInput(w, h, "tap") {
                    detectTapGestures(onTap = { pos -> selected = currentEngine.hit(pos.x, pos.y, includeHidden = true) })
                }
                .pointerInput(w, h, "drag") {
                    detectDragGestures(
                        onDragStart = { pos -> selected = currentEngine.hit(pos.x, pos.y, includeHidden = true) ?: selected },
                        onDrag = { change, delta ->
                            change.consume()
                            val e = selected ?: return@detectDragGestures
                            val p = currentLayout.placement(e)
                            val (cx, cy) = TouchInputEngine.clampCenter(
                                p.x * w + delta.x, p.y * h + delta.y, currentEngine.radiusOf(e), w, h,
                            )
                            currentOnLayoutChange(currentLayout.with(e, Placement(cx / w, cy / h, p.scale)))
                        },
                    )
                }
        }

        Canvas(Modifier.fillMaxSize().then(input)) {
            for (e in TouchElement.entries) {
                val shown = layout.isShown(e)
                if (!shown && !editing) continue
                if (e == TouchElement.REWIND && !rewindOn) continue
                if (e.isCombo && e in lockedElements && !editing) continue
                // In the editor, hidden controls are drawn faintly so they can be picked and turned on.
                val alpha = if (editing) (if (shown) 0.85f else 0.3f) else layout.opacity
                val (cx, cy) = engine.centerOf(e)
                val r = engine.radiusOf(e)
                val pressed = when (e) {
                    TouchElement.FAST_FORWARD -> fastForwardActive
                    TouchElement.REWIND -> rewinding
                    TouchElement.FACE, TouchElement.DPAD, TouchElement.STICK, TouchElement.MENU -> false
                    else -> layout.buttonsOf(e).let { it.isNotEmpty() && touch.buttons.containsAll(it) }
                }
                when (e) {
                    TouchElement.STICK -> drawStick(cx, cy, r, stickOrigin, stickOffset, alpha)
                    TouchElement.DPAD -> drawDpad(cx, cy, r, touch, alpha)
                    TouchElement.FACE -> drawFace(cx, cy, r, touch, alpha)
                    else -> {
                        val c = if (e == TouchElement.L || e == TouchElement.R) Gold else Neutral
                        drawCircle(Shade.copy(alpha = alpha * 0.4f), r, Offset(cx, cy))
                        drawCircle(c.copy(alpha = alpha * (if (pressed) 0.9f else 0.35f)), r, Offset(cx, cy))
                        drawCircle(Color.White.copy(alpha = alpha), r, Offset(cx, cy), style = Stroke(2.dp.toPx()))
                        val text = layout.labelOf(e)
                        val label = measurer.measure(
                            text,
                            TextStyle(color = Color.White.copy(alpha = minOf(1f, alpha + 0.3f)), fontWeight = FontWeight.Bold,
                                // Sized like the button itself: the phone's text size setting must not push labels out of their circles.
                                fontSize = (if (text.length > 3) 10.dp else if (text.length > 2) 12.dp else 20.dp).toSp()),
                        )
                        drawText(label, topLeft = Offset(cx - label.size.width / 2f, cy - label.size.height / 2f))
                        if (e in lockedElements) {
                            val lock = measurer.measure("🔒", TextStyle(fontSize = 9.dp.toSp()))
                            drawText(lock, topLeft = Offset(cx + r * 0.35f, cy - r - lock.size.height * 0.2f))
                        }
                    }
                }
                if (editing && e == selected) {
                    drawCircle(Color.Yellow, r + 6.dp.toPx(), Offset(cx, cy), style = Stroke(3.dp.toPx()))
                }
            }
        }

        if (editing) {
            EditToolbar(
                selected = selected,
                layout = layout,
                lockedCombos = TouchElement.COMBO1 in lockedElements,
                onLocked = onLocked,
                onScale = { s -> selected?.let { e -> onLayoutChange(layout.with(e, layout.placement(e).copy(scale = s))) } },
                onOpacity = { o -> onLayoutChange(layout.copy(opacity = o)) },
                onShown = { show -> selected?.let { e -> onLayoutChange(layout.withShown(e, show)) } },
                onCombo = { buttons -> selected?.let { e -> onLayoutChange(layout.withCombo(e, buttons)) } },
                onStick = { dz, reach -> onLayoutChange(layout.copy(stickDeadzone = dz, stickReach = reach)) },
                onReset = { selected = null; onEditReset() },
                onDone = { selected = null; onEditDone() },
                modifier = Modifier.align(Alignment.TopCenter).padding(top = 12.dp),
            )
        }
    }
}

@Composable
private fun SliderRow(content: @Composable () -> Unit) {
    Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(8.dp)) { content() }
}

@Composable
private fun EditToolbar(
    selected: TouchElement?,
    layout: TouchLayout,
    lockedCombos: Boolean,
    onLocked: () -> Unit,
    onScale: (Float) -> Unit,
    onOpacity: (Float) -> Unit,
    onShown: (Boolean) -> Unit,
    onCombo: (Set<PspButton>) -> Unit,
    onStick: (deadzone: Float, reach: Float) -> Unit,
    onReset: () -> Unit,
    onDone: () -> Unit,
    modifier: Modifier,
) {
    Column(
        modifier.background(Color(0xE0101418), RoundedCornerShape(16.dp)).padding(12.dp),
        horizontalAlignment = Alignment.CenterHorizontally,
        verticalArrangement = Arrangement.spacedBy(4.dp),
    ) {
        Text(
            when {
                selected == null -> "Drag a control to move it · tap one to resize or hide it · faint ones are off"
                selected.isCombo -> "Combo button: one touch presses ${layout.labelOf(selected)}"
                else -> "Selected: ${selected.name.replace('_', ' ').lowercase().let { if (it == "face") "face buttons" else it }}"
            },
            color = Color.White, style = MaterialTheme.typography.labelLarge,
        )
        if (selected != null && selected.isCombo && lockedCombos) {
            Text("Combo buttons are in Portable Den.", color = Color.White.copy(alpha = 0.85f), style = MaterialTheme.typography.bodySmall)
            OutlinedButton(onClick = onLocked) { Text("🔒  See what Portable Den adds", color = Color.White) }
        } else if (selected != null && selected != TouchElement.MENU) {
            Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                Text("Show this control", color = Color.White)
                Switch(checked = layout.isShown(selected), onCheckedChange = onShown)
            }
        }
        if (selected == TouchElement.STICK) {
            Row(
                Modifier.horizontalScroll(rememberScrollState()),
                verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(8.dp),
            ) {
                Text("Deadzone ${(layout.stickDeadzone * 100).toInt()}%", color = Color.White)
                Slider(
                    value = layout.stickDeadzone, onValueChange = { onStick(it, layout.stickReach) },
                    valueRange = TouchLayout.STICK_DEADZONE_RANGE, modifier = Modifier.width(140.dp),
                )
                Text("Full tilt at ${(layout.stickReach * 100).toInt()}%", color = Color.White)
                Slider(
                    value = layout.stickReach, onValueChange = { onStick(layout.stickDeadzone, it) },
                    valueRange = TouchLayout.STICK_REACH_RANGE, modifier = Modifier.width(140.dp),
                )
            }
            Text("Lower “full tilt” = less thumb travel to run; raise the deadzone if you drift.",
                color = Color.White.copy(alpha = 0.8f), style = MaterialTheme.typography.bodySmall)
        }
        if (selected != null && selected.isCombo && !lockedCombos) {
            val current = layout.buttonsOf(selected)
            Row(Modifier.horizontalScroll(rememberScrollState()), horizontalArrangement = Arrangement.spacedBy(4.dp)) {
                for (b in COMBO_CHOICES) {
                    val on = b in current
                    FilterChip(
                        selected = on,
                        // 2-3 buttons: a chip that would break that rule does nothing.
                        onClick = { onCombo(if (on) current - b else current + b) },
                        label = { Text(b.label) },
                    )
                }
            }
        }
        val size = @Composable {
            Text("Size", color = Color.White)
            Slider(
                value = selected?.let { layout.placement(it).scale } ?: 1f,
                onValueChange = onScale, valueRange = 0.5f..2f, enabled = selected != null,
                modifier = Modifier.width(150.dp),
            )
        }
        val opacity = @Composable {
            Text("Opacity", color = Color.White)
            Slider(value = layout.opacity, onValueChange = onOpacity, valueRange = 0.1f..1f, modifier = Modifier.width(150.dp))
        }
        // Side by side when there's room, else (portrait, large text) one under the other.
        val config = LocalConfiguration.current
        if (config.screenWidthDp / config.fontScale >= 520) SliderRow { size(); opacity() }
        else { SliderRow { size() }; SliderRow { opacity() } }
        Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
            OutlinedButton(onClick = onReset) { Text("Reset layout", color = Color.White) }
            Button(onClick = onDone) { Text("Done") }
        }
    }
}

private fun DrawScope.drawStick(
    cx: Float, cy: Float, r: Float, origin: Pair<Float, Float>?, offset: Pair<Float, Float>, alpha: Float,
) {
    val (ox, oy) = origin ?: (cx to cy)
    val base = Offset(ox, oy)
    drawCircle(Shade.copy(alpha = alpha * 0.4f), r, base)
    drawCircle(Neutral.copy(alpha = alpha * 0.25f), r, base)
    drawCircle(Color.White.copy(alpha = alpha), r, base, style = Stroke(2.dp.toPx()))
    // knob follows the thumb, clamped to the rim
    val (dx, dy) = offset
    val len = kotlin.math.hypot(dx, dy)
    val k = if (len > r * 0.8f) (r * 0.8f) / len else 1f
    drawCircle(Color.White.copy(alpha = alpha * 0.8f), r * 0.42f, Offset(ox + dx * k, oy + dy * k))
}

private fun DrawScope.drawDpad(cx: Float, cy: Float, r: Float, t: TouchState, alpha: Float) {
    val arm = r * 0.36f
    val path = Path().apply {
        moveTo(cx - arm, cy - r); lineTo(cx + arm, cy - r); lineTo(cx + arm, cy - arm); lineTo(cx + r, cy - arm)
        lineTo(cx + r, cy + arm); lineTo(cx + arm, cy + arm); lineTo(cx + arm, cy + r); lineTo(cx - arm, cy + r)
        lineTo(cx - arm, cy + arm); lineTo(cx - r, cy + arm); lineTo(cx - r, cy - arm); lineTo(cx - arm, cy - arm); close()
    }
    drawPath(path, Shade.copy(alpha = alpha * 0.4f))
    drawPath(path, Neutral.copy(alpha = alpha * 0.3f))
    drawPath(path, Color.White.copy(alpha = alpha), style = Stroke(2.dp.toPx()))
    val hi = Color.White.copy(alpha = alpha * 0.8f)
    if (PspButton.DPAD_UP in t.buttons) drawCircle(hi, arm * 0.7f, Offset(cx, cy - r + arm))
    if (PspButton.DPAD_DOWN in t.buttons) drawCircle(hi, arm * 0.7f, Offset(cx, cy + r - arm))
    if (PspButton.DPAD_LEFT in t.buttons) drawCircle(hi, arm * 0.7f, Offset(cx - r + arm, cy))
    if (PspButton.DPAD_RIGHT in t.buttons) drawCircle(hi, arm * 0.7f, Offset(cx + r - arm, cy))
}

/** The four face buttons, drawn as plain outlines so they stay readable over any game. */
private fun DrawScope.drawFace(cx: Float, cy: Float, r: Float, t: TouchState, alpha: Float) {
    val br = r * 0.35f
    val d = r - br
    val line = Stroke(2.5.dp.toPx())
    for ((b, o) in listOf(
        PspButton.TRIANGLE to Offset(cx, cy - d), PspButton.CROSS to Offset(cx, cy + d),
        PspButton.SQUARE to Offset(cx - d, cy), PspButton.CIRCLE to Offset(cx + d, cy),
    )) {
        val pressed = b in t.buttons
        drawCircle(Shade.copy(alpha = alpha * 0.4f), br, o)
        drawCircle((if (pressed) Gold else Neutral).copy(alpha = alpha * (if (pressed) 0.9f else 0.3f)), br, o)
        drawCircle(Color.White.copy(alpha = alpha), br, o, style = Stroke(2.dp.toPx()))
        val ink = Color.White.copy(alpha = minOf(1f, alpha + 0.3f))
        val g = br * 0.42f
        when (b) {
            PspButton.CIRCLE -> drawCircle(ink, g, o, style = line)
            PspButton.SQUARE -> drawRect(ink, Offset(o.x - g, o.y - g), Size(g * 2, g * 2), style = line)
            PspButton.CROSS -> {
                drawLine(ink, Offset(o.x - g, o.y - g), Offset(o.x + g, o.y + g), line.width)
                drawLine(ink, Offset(o.x - g, o.y + g), Offset(o.x + g, o.y - g), line.width)
            }
            else -> drawPath(Path().apply {
                moveTo(o.x, o.y - g * 1.1f); lineTo(o.x + g * 1.1f, o.y + g * 0.8f); lineTo(o.x - g * 1.1f, o.y + g * 0.8f); close()
            }, ink, style = line)
        }
    }
}
