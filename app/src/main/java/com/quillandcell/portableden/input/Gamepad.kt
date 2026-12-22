package com.quillandcell.portableden.input

import com.quillandcell.portableden.emu.PspButton
import com.quillandcell.portableden.emu.PspInput
import kotlin.math.abs
import kotlin.math.hypot

/** Android KeyEvent key codes we care about (same values as android.view.KeyEvent). */
object Keys {
    const val DPAD_UP = 19
    const val DPAD_DOWN = 20
    const val DPAD_LEFT = 21
    const val DPAD_RIGHT = 22
    const val BUTTON_A = 96
    const val BUTTON_B = 97
    const val BUTTON_C = 98
    const val BUTTON_X = 99
    const val BUTTON_Y = 100
    const val BUTTON_Z = 101
    const val BUTTON_L1 = 102
    const val BUTTON_R1 = 103
    const val BUTTON_L2 = 104
    const val BUTTON_R2 = 105
    const val BUTTON_THUMBL = 106
    const val BUTTON_THUMBR = 107
    const val BUTTON_START = 108
    const val BUTTON_SELECT = 109
    const val BUTTON_MODE = 110
    const val BUTTON_1 = 188
    const val BUTTON_16 = 203
}

/** What the right stick does. The console had only one stick, so games ignore a second by themselves. */
enum class RightStick(val label: String) { NOTHING("Nothing"), DPAD("D-pad (camera in many games)"), FACE("△ ○ ✕ □"), SHOULDERS("L / R (left / right)") }

/**
 * One controller's settings. The default is the "Modern Gamepad" preset for Xbox / Switch-style
 * pads and Android handhelds (Retroid, Odin, AYN): the four face buttons by position, both
 * shoulder rows as L and R, Start = Start. Select is a game button when tapped and the key for
 * shortcuts when held.
 */
data class GamepadProfile(
    val bindings: Map<Int, PspButton> = MODERN_BINDINGS,
    val leftTrigger: PspButton? = PspButton.L,
    val rightTrigger: PspButton? = PspButton.R,
    val stickDeadzone: Float = 0.15f,
    val rightStick: RightStick = RightStick.DPAD,
    /**
     * Full stick tilt maps to this fraction of the console's range. Lower it if full tilt feels twitchy.
     */
    val stickRange: Float = 1.0f,
) {
    fun encode(): String = buildString {
        append("v1;dz=").append(stickDeadzone)
        append(";rs=").append(rightStick.name)
        append(";rng=").append(stickRange)
        append(";lt=").append(leftTrigger?.name ?: "-")
        append(";rt=").append(rightTrigger?.name ?: "-")
        append(";b=").append(bindings.entries.sortedBy { it.key }.joinToString(",") { "${it.key}:${it.value.name}" })
    }

    // ------------------------------------------------------------------ remapping
    // A physical trigger is one input even though Android reports it twice (a BUTTON_L2/R2 key
    // and an analog LTRIGGER/RTRIGGER axis, depending on the pad), so the key binding and the
    // trigger field always move together. The D-pad hat follows the DPAD_* key bindings.

    /** Physical inputs (key codes) that press [button], in display order. */
    fun inputsFor(button: PspButton): List<Int> = buildList {
        bindings.entries.filter { it.value == button }.sortedBy { it.key }.forEach { add(it.key) }
        if (leftTrigger == button && Keys.BUTTON_L2 !in this) add(Keys.BUTTON_L2)
        if (rightTrigger == button && Keys.BUTTON_R2 !in this) add(Keys.BUTTON_R2)
    }

    /**
     * [keyCode] now presses [button], and only it: whatever [button] was on before is cleared and
     * whatever [keyCode] did before is replaced (so that button may end up unset).
     */
    fun rebind(button: PspButton, keyCode: Int): GamepadProfile {
        require(isBindable(keyCode)) { "Key $keyCode can't be bound" }
        val cleared = unbind(button)
        return cleared.copy(
            bindings = cleared.bindings + (keyCode to button),
            leftTrigger = if (keyCode == Keys.BUTTON_L2) button else cleared.leftTrigger,
            rightTrigger = if (keyCode == Keys.BUTTON_R2) button else cleared.rightTrigger,
        )
    }

    /** No input presses [button] any more. */
    fun unbind(button: PspButton): GamepadProfile = copy(
        bindings = bindings.filterValues { it != button },
        leftTrigger = leftTrigger.takeIf { it != button },
        rightTrigger = rightTrigger.takeIf { it != button },
    )

    /** Buttons nothing presses; a tap on Select always works (shown as a warning in the remap screen). */
    fun unboundButtons(): List<PspButton> = PspButton.entries.filter { it != PspButton.SELECT && inputsFor(it).isEmpty() }

    /**
     * This controller's stick settings (deadzone, range: they depend on the hardware) with the
     * buttons of [layout] (a per-game layout: bindings, triggers, right stick).
     */
    fun withButtonsFrom(layout: GamepadProfile): GamepadProfile = copy(
        bindings = layout.bindings, leftTrigger = layout.leftTrigger, rightTrigger = layout.rightTrigger,
        rightStick = layout.rightStick,
    )

    /** Same stick settings, Modern Gamepad buttons. */
    fun withDefaultButtons(): GamepadProfile = copy(
        bindings = MODERN_BINDINGS, leftTrigger = PspButton.L, rightTrigger = PspButton.R,
    )

    companion object {
        /** Select and Home are kept for the menu and shortcuts so a remap can't lock you out. */
        val RESERVED = setOf(Keys.BUTTON_SELECT, Keys.BUTTON_MODE)

        /** Gamepad buttons (A..Mode, BUTTON_1..16) and the D-pad; not Back/Home/volume. */
        fun isBindable(keyCode: Int): Boolean = keyCode !in RESERVED && (
            keyCode in Keys.DPAD_UP..Keys.DPAD_RIGHT ||
                keyCode in Keys.BUTTON_A..Keys.BUTTON_MODE ||
                keyCode in Keys.BUTTON_1..Keys.BUTTON_16
            )

        /** Short name for a key, e.g. "A", "LB", "D-pad ↑"; null for codes we don't name. */
        fun keyLabel(keyCode: Int): String? = when (keyCode) {
            Keys.BUTTON_A -> "A"
            Keys.BUTTON_B -> "B"
            Keys.BUTTON_C -> "C"
            Keys.BUTTON_X -> "X"
            Keys.BUTTON_Y -> "Y"
            Keys.BUTTON_Z -> "Z"
            Keys.BUTTON_L1 -> "LB"
            Keys.BUTTON_R1 -> "RB"
            Keys.BUTTON_L2 -> "LT"
            Keys.BUTTON_R2 -> "RT"
            Keys.BUTTON_THUMBL -> "L3"
            Keys.BUTTON_THUMBR -> "R3"
            Keys.BUTTON_START -> "Start"
            Keys.BUTTON_SELECT -> "Select"
            Keys.BUTTON_MODE -> "Home"
            Keys.DPAD_UP -> "D-pad ↑"
            Keys.DPAD_DOWN -> "D-pad ↓"
            Keys.DPAD_LEFT -> "D-pad ←"
            Keys.DPAD_RIGHT -> "D-pad →"
            in Keys.BUTTON_1..Keys.BUTTON_16 -> "Button ${keyCode - Keys.BUTTON_1 + 1}"
            else -> null
        }

        val MODERN_BINDINGS: Map<Int, PspButton> = mapOf(
            Keys.BUTTON_A to PspButton.CROSS,
            Keys.BUTTON_B to PspButton.CIRCLE,
            Keys.BUTTON_X to PspButton.SQUARE,
            Keys.BUTTON_Y to PspButton.TRIANGLE,
            Keys.BUTTON_L1 to PspButton.L,
            Keys.BUTTON_L2 to PspButton.L,
            Keys.BUTTON_R1 to PspButton.R,
            Keys.BUTTON_R2 to PspButton.R,
            Keys.BUTTON_START to PspButton.START,
            Keys.DPAD_UP to PspButton.DPAD_UP,
            Keys.DPAD_DOWN to PspButton.DPAD_DOWN,
            Keys.DPAD_LEFT to PspButton.DPAD_LEFT,
            Keys.DPAD_RIGHT to PspButton.DPAD_RIGHT,
        )

        const val MIN_RANGE = 0.7f

        /** Select + one of these = emulator shortcut instead of a game button. */
        val HOTKEYS: Map<Int, KeyResult> = mapOf(
            Keys.BUTTON_R1 to KeyResult.QUICK_SAVE,
            Keys.BUTTON_L1 to KeyResult.QUICK_LOAD,
            Keys.BUTTON_Y to KeyResult.FAST_FORWARD,
            Keys.BUTTON_X to KeyResult.REWIND,
        )

        /** Lenient: unknown or damaged fields fall back to defaults. */
        fun decode(text: String?): GamepadProfile {
            if (text.isNullOrBlank()) return GamepadProfile()
            val f = text.split(';').mapNotNull { part -> part.split('=', limit = 2).takeIf { it.size == 2 } }
                .associate { it[0] to it[1] }
            fun button(s: String?) = if (s == null || s == "-") null else runCatching { PspButton.valueOf(s) }.getOrNull()
            val bindings = f["b"]?.split(',')?.mapNotNull { pair ->
                val (k, v) = pair.split(':').takeIf { it.size == 2 } ?: return@mapNotNull null
                val key = k.toIntOrNull() ?: return@mapNotNull null
                val b = button(v) ?: return@mapNotNull null
                key to b
            }?.toMap()?.takeIf { it.isNotEmpty() } ?: MODERN_BINDINGS
            return GamepadProfile(
                bindings = bindings,
                leftTrigger = if (f["lt"] == "-") null else button(f["lt"]) ?: PspButton.L,
                rightTrigger = if (f["rt"] == "-") null else button(f["rt"]) ?: PspButton.R,
                stickDeadzone = f["dz"]?.toFloatOrNull()?.coerceIn(0f, 0.6f) ?: 0.15f,
                rightStick = RightStick.entries.firstOrNull { it.name == f["rs"] } ?: RightStick.DPAD,
                stickRange = f["rng"]?.toFloatOrNull()?.coerceIn(MIN_RANGE, 1f) ?: 1f,
            )
        }
    }
}

/** The state of the controls, ready for NativeBridge.setInput. */
data class PadState(
    val buttons: Set<PspButton> = emptySet(),
    val stickX: Int = 0,
    val stickY: Int = 0,
    val rightX: Int = 0,
    val rightY: Int = 0,
) {
    val mask: Int get() = PspInput.toRetroPadMask(buttons)

    /** Combine two sources on the same port (e.g. touch + a pad): OR buttons, larger stick wins. */
    fun merge(o: PadState): PadState = PadState(
        buttons + o.buttons,
        if (hypot(stickX.toDouble(), stickY.toDouble()) >= hypot(o.stickX.toDouble(), o.stickY.toDouble())) stickX else o.stickX,
        if (hypot(stickX.toDouble(), stickY.toDouble()) >= hypot(o.stickX.toDouble(), o.stickY.toDouble())) stickY else o.stickY,
        if (abs(rightX) >= abs(o.rightX)) rightX else o.rightX,
        if (abs(rightY) >= abs(o.rightY)) rightY else o.rightY,
    )

    companion object {
        val NEUTRAL = PadState()
    }
}

object StickMath {
    const val MAX = 32767

    /**
     * Radial deadzone: ignores small movement in any direction, then rescales so the rim is
     * still full tilt and diagonals aren't distorted (a per-axis deadzone makes them "snap").
     */
    fun radial(x: Float, y: Float, deadzone: Float): Pair<Int, Int> {
        val mag = hypot(x, y)
        val dz = deadzone.coerceIn(0f, 0.9f)
        if (mag <= dz || mag == 0f) return 0 to 0
        val scaled = ((mag - dz) / (1f - dz)).coerceAtMost(1f)
        return ((x / mag) * scaled * MAX).toInt() to ((y / mag) * scaled * MAX).toInt()
    }
}

/** Result of feeding a key to [GamepadInput]. */
enum class KeyResult { IGNORED, CONSUMED, OPEN_MENU, QUICK_SAVE, QUICK_LOAD, FAST_FORWARD, REWIND, SELECT_TAP }

/** Live state of one physical controller. Not thread-safe: use from the UI thread. */
class GamepadInput(var profile: GamepadProfile) {
    private val held = linkedSetOf<Int>()
    /** Select went down and nothing else happened yet: letting go is a tap for the game. */
    private var selectAlone = false
    private var lx = 0f; private var ly = 0f; private var rx = 0f; private var ry = 0f
    private var lt = 0f; private var rt = 0f; private var hatX = 0f; private var hatY = 0f

    fun onKey(keyCode: Int, down: Boolean): KeyResult {
        val known = keyCode in profile.bindings || keyCode in HANDLED_EXTRA
        if (!known) return KeyResult.IGNORED
        if (down) {
            val firstPress = held.add(keyCode)
            if (firstPress) selectAlone = keyCode == Keys.BUTTON_SELECT
            if (firstPress && keyCode == Keys.BUTTON_MODE) return KeyResult.OPEN_MENU
            if (firstPress && Keys.BUTTON_START in held && Keys.BUTTON_SELECT in held) {
                held.clear() // don't leak Start into the game when opening the menu
                return KeyResult.OPEN_MENU
            }
            if (firstPress && keyCode != Keys.BUTTON_SELECT && Keys.BUTTON_SELECT in held) {
                GamepadProfile.HOTKEYS[keyCode]?.let { hotkey ->
                    held.remove(keyCode) // the shortcut key must not also press its game button
                    return hotkey
                }
            }
        } else {
            held.remove(keyCode)
            if (keyCode == Keys.BUTTON_SELECT && selectAlone) { selectAlone = false; return KeyResult.SELECT_TAP }
        }
        return KeyResult.CONSUMED
    }

    fun onAxes(lx: Float, ly: Float, rx: Float, ry: Float, lt: Float, rt: Float, hatX: Float, hatY: Float) {
        this.lx = lx; this.ly = ly; this.rx = rx; this.ry = ry
        this.lt = lt; this.rt = rt; this.hatX = hatX; this.hatY = hatY
    }

    fun reset() {
        held.clear()
        onAxes(0f, 0f, 0f, 0f, 0f, 0f, 0f, 0f)
    }

    fun state(): PadState {
        val p = profile
        val pressed = mutableSetOf<PspButton>()
        for (key in held) p.bindings[key]?.let { pressed += it }
        if (lt > TRIGGER_THRESHOLD) p.leftTrigger?.let { pressed += it }
        if (rt > TRIGGER_THRESHOLD) p.rightTrigger?.let { pressed += it }
        // Many pads report the D-pad as a hat axis: it follows the D-pad key bindings.
        if (hatX < -0.5f) p.bindings[Keys.DPAD_LEFT]?.let { pressed += it }
        if (hatX > 0.5f) p.bindings[Keys.DPAD_RIGHT]?.let { pressed += it }
        if (hatY < -0.5f) p.bindings[Keys.DPAD_UP]?.let { pressed += it }
        if (hatY > 0.5f) p.bindings[Keys.DPAD_DOWN]?.let { pressed += it }
        val (rawX, rawY) = StickMath.radial(lx, ly, p.stickDeadzone)
        val sx = (rawX * p.stickRange).toInt()
        val sy = (rawY * p.stickRange).toInt()
        val (rightX, rightY) = StickMath.radial(rx, ry, 0.25f)
        val half = StickMath.MAX / 2
        when (p.rightStick) {
            RightStick.NOTHING -> Unit
            RightStick.DPAD -> {
                if (rightX < -half) pressed += PspButton.DPAD_LEFT
                if (rightX > half) pressed += PspButton.DPAD_RIGHT
                if (rightY < -half) pressed += PspButton.DPAD_UP
                if (rightY > half) pressed += PspButton.DPAD_DOWN
            }
            RightStick.FACE -> {
                if (rightX < -half) pressed += PspButton.SQUARE
                if (rightX > half) pressed += PspButton.CIRCLE
                if (rightY < -half) pressed += PspButton.TRIANGLE
                if (rightY > half) pressed += PspButton.CROSS
            }
            RightStick.SHOULDERS -> {
                if (rightX < -half) pressed += PspButton.L
                if (rightX > half) pressed += PspButton.R
            }
        }
        return PadState(pressed, sx, sy, rightX, rightY)
    }

    companion object {
        const val TRIGGER_THRESHOLD = 0.4f

        /**
         * For "press a button" capture: which bindable input a motion event means, if any.
         * Triggers count as their L2/R2 key, the hat as the matching D-pad key.
         */
        fun captureFromAxes(lt: Float, rt: Float, hatX: Float, hatY: Float): Int? = when {
            lt > 0.6f -> Keys.BUTTON_L2
            rt > 0.6f -> Keys.BUTTON_R2
            hatX < -0.5f -> Keys.DPAD_LEFT
            hatX > 0.5f -> Keys.DPAD_RIGHT
            hatY < -0.5f -> Keys.DPAD_UP
            hatY > 0.5f -> Keys.DPAD_DOWN
            else -> null
        }
        private val HANDLED_EXTRA = setOf(
            Keys.BUTTON_SELECT, Keys.BUTTON_MODE, Keys.BUTTON_START, Keys.BUTTON_L1, Keys.BUTTON_R1,
            Keys.BUTTON_A, Keys.BUTTON_B, Keys.BUTTON_X, Keys.BUTTON_Y,
        )
    }
}
