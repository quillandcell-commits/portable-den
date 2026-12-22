package com.quillandcell.portableden.input

import com.quillandcell.portableden.emu.PspButton
import kotlin.math.atan2
import kotlin.math.hypot
import kotlin.math.max
import kotlin.math.min

/** The pieces of the on-screen controller. Sizes are diameters in dp at scale 1. */
enum class TouchElement(val baseSizeDp: Float, val label: String) {
    STICK(140f, ""),
    DPAD(138f, ""),
    /** △ ○ ✕ □ as one cluster: slide from one to the next, or press two between them. */
    FACE(176f, ""),
    L(62f, "L"),
    R(62f, "R"),
    SELECT(46f, "SELECT"),
    START(46f, "START"),
    MENU(40f, "≡"),
    FAST_FORWARD(40f, "▶▶"),
    /** Hold to go back in time (shown only when rewind is on). */
    REWIND(40f, "◀◀"),
    /** Combo buttons: one touch presses several buttons (e.g. L+R). Hidden by default. */
    COMBO1(58f, "L+R"),
    COMBO2(58f, "R+✕"),
    ;

    val isCombo: Boolean get() = this == COMBO1 || this == COMBO2

    /** Single button for simple round buttons (null for stick / pads / menu). */
    val button: PspButton?
        get() = when (this) {
            L -> PspButton.L
            R -> PspButton.R
            START -> PspButton.START
            SELECT -> PspButton.SELECT
            else -> null
        }
}

/** Centre of an element as a fraction of the screen (0..1), plus a size multiplier. */
data class Placement(val x: Float, val y: Float, val scale: Float = 1f)

/** Buttons a combo may hold, in the order they are shown in the editor. */
val COMBO_CHOICES = listOf(PspButton.CROSS, PspButton.CIRCLE, PspButton.SQUARE, PspButton.TRIANGLE, PspButton.L, PspButton.R)

fun comboLabel(buttons: Set<PspButton>): String =
    COMBO_CHOICES.filter { it in buttons }.joinToString("+") { it.label }

/** Which control the left thumb gets: showing only one frees a lot of screen. */
enum class LeftThumb(val label: String) { BOTH("Stick + D-pad"), STICK("Stick only"), DPAD("D-pad only") }

/**
 * "Smart Touch" layout (landscape). Designed around how people hold a phone sideways: thumbs on
 * the stick and the face cluster, D-pad just above the stick, L and R in the top corners.
 */
data class TouchLayout(
    val placements: Map<TouchElement, Placement>,
    val opacity: Float = 0.55f,
    val hidden: Set<TouchElement> = DEFAULT_HIDDEN,
    val combos: Map<TouchElement, Set<PspButton>> = DEFAULT_COMBOS,
    /** On-screen stick: centre deadzone and how far (fraction of its radius) is full tilt. */
    val stickDeadzone: Float = STICK_DEADZONE_DEFAULT,
    val stickReach: Float = STICK_REACH_DEFAULT,
) {

    fun placement(e: TouchElement): Placement =
        placements[e] ?: DEFAULT.placements[e] ?: PORTRAIT_DEFAULT.placements.getValue(e)

    fun with(e: TouchElement, p: Placement) = copy(placements = placements + (e to p.clamped()))

    fun isShown(e: TouchElement) = e !in hidden

    val leftThumb: LeftThumb get() = when {
        !isShown(TouchElement.DPAD) -> LeftThumb.STICK
        !isShown(TouchElement.STICK) -> LeftThumb.DPAD
        else -> LeftThumb.BOTH
    }

    fun withLeftThumb(t: LeftThumb) = withShown(TouchElement.STICK, t != LeftThumb.DPAD).withShown(TouchElement.DPAD, t != LeftThumb.STICK)

    /** Controls that are drawn and touchable in play mode. */
    val shown: List<TouchElement> get() = TouchElement.entries.filter { isShown(it) }

    fun withShown(e: TouchElement, show: Boolean): TouchLayout =
        if (e == TouchElement.MENU) this // the touch menu button is the way out of a game: never hidden
        else copy(hidden = if (show) hidden - e else hidden + e)

    /** Buttons an element presses: one for round buttons, several for a combo, none otherwise. */
    fun buttonsOf(e: TouchElement): Set<PspButton> =
        if (e.isCombo) combos[e] ?: DEFAULT_COMBOS.getValue(e) else setOfNotNull(e.button)

    fun labelOf(e: TouchElement): String = if (e.isCombo) comboLabel(buttonsOf(e)) else e.label

    /** A combo needs 2 or 3 buttons; anything else is ignored. */
    fun withCombo(e: TouchElement, buttons: Set<PspButton>): TouchLayout {
        val b = buttons.filter { it in COMBO_CHOICES }.toSet()
        return if (!e.isCombo || b.size !in 2..3) this else copy(combos = combos + (e to b))
    }

    fun encode(): String = buildString {
        append("v1;op=").append(opacity)
        TouchElement.entries.forEach { e ->
            val p = placement(e)
            append(';').append(e.name).append('=').append(p.x).append(',').append(p.y).append(',').append(p.scale)
        }
        append(";sdz=").append(stickDeadzone).append(";srch=").append(stickReach)
        append(";hide=").append(hidden.joinToString(",") { it.name })
        for (c in listOf(TouchElement.COMBO1, TouchElement.COMBO2)) {
            append(';').append(c.name).append("btn=").append(buttonsOf(c).joinToString(",") { it.name })
        }
    }

    companion object {
        // Declared before DEFAULT / PORTRAIT_DEFAULT: they use these as constructor defaults.
        const val STICK_DEADZONE_DEFAULT = 0.08f
        const val STICK_REACH_DEFAULT = 0.8f
        val STICK_DEADZONE_RANGE = 0f..0.3f
        val STICK_REACH_RANGE = 0.4f..1f
        val DEFAULT_HIDDEN: Set<TouchElement> = setOf(TouchElement.COMBO1, TouchElement.COMBO2)

        val DEFAULT_COMBOS: Map<TouchElement, Set<PspButton>> = mapOf(
            TouchElement.COMBO1 to setOf(PspButton.L, PspButton.R),
            TouchElement.COMBO2 to setOf(PspButton.R, PspButton.CROSS),
        )

        val DEFAULT = TouchLayout(
            mapOf(
                TouchElement.STICK to Placement(0.17f, 0.78f, 0.95f),
                TouchElement.DPAD to Placement(0.10f, 0.42f, 0.95f),
                TouchElement.FACE to Placement(0.885f, 0.60f),
                TouchElement.L to Placement(0.055f, 0.11f),
                TouchElement.R to Placement(0.945f, 0.11f),
                TouchElement.SELECT to Placement(0.44f, 0.92f),
                TouchElement.START to Placement(0.56f, 0.92f),
                TouchElement.REWIND to Placement(0.42f, 0.07f),
                TouchElement.MENU to Placement(0.50f, 0.07f),
                TouchElement.FAST_FORWARD to Placement(0.58f, 0.07f),
                TouchElement.COMBO1 to Placement(0.73f, 0.86f),
                TouchElement.COMBO2 to Placement(0.715f, 0.62f),
            ),
        )

        /**
         * Portrait: the picture sits at the top of the screen and the controls use everything
         * below it (0..1 is that space), so no finger ever covers the game.
         */
        val PORTRAIT_DEFAULT = TouchLayout(
            mapOf(
                TouchElement.L to Placement(0.12f, 0.09f),
                TouchElement.R to Placement(0.88f, 0.09f),
                TouchElement.REWIND to Placement(0.37f, 0.07f),
                TouchElement.MENU to Placement(0.50f, 0.07f),
                TouchElement.FAST_FORWARD to Placement(0.63f, 0.07f),
                TouchElement.DPAD to Placement(0.23f, 0.36f),
                TouchElement.FACE to Placement(0.76f, 0.38f, 0.95f),
                TouchElement.STICK to Placement(0.28f, 0.72f),
                TouchElement.COMBO1 to Placement(0.66f, 0.66f),
                TouchElement.COMBO2 to Placement(0.85f, 0.66f),
                TouchElement.SELECT to Placement(0.60f, 0.86f),
                TouchElement.START to Placement(0.80f, 0.86f),
            ),
        )

        fun decode(text: String?, base: TouchLayout = DEFAULT): TouchLayout {
            if (text.isNullOrBlank()) return base
            var opacity = base.opacity
            var hidden = base.hidden
            var deadzone = base.stickDeadzone
            var reach = base.stickReach
            val combos = base.combos.toMutableMap()
            val map = mutableMapOf<TouchElement, Placement>()
            for (part in text.split(';')) {
                val kv = part.split('=', limit = 2)
                if (kv.size != 2) continue
                if (kv[0] == "op") { kv[1].toFloatOrNull()?.let { opacity = it.coerceIn(0.1f, 1f) }; continue }
                if (kv[0] == "sdz") { kv[1].toFloatOrNull()?.let { deadzone = it.coerceIn(STICK_DEADZONE_RANGE) }; continue }
                if (kv[0] == "srch") { kv[1].toFloatOrNull()?.let { reach = it.coerceIn(STICK_REACH_RANGE) }; continue }
                if (kv[0] == "hide") {
                    hidden = kv[1].split(',').mapNotNull { n -> TouchElement.entries.firstOrNull { it.name == n } }
                        .filter { it != TouchElement.MENU }.toSet()
                    continue
                }
                if (kv[0].endsWith("btn")) {
                    val e = TouchElement.entries.firstOrNull { it.name == kv[0].removeSuffix("btn") && it.isCombo } ?: continue
                    val b = kv[1].split(',').mapNotNull { n -> COMBO_CHOICES.firstOrNull { it.name == n } }.toSet()
                    if (b.size in 2..3) combos[e] = b
                    continue
                }
                val e = runCatching { TouchElement.valueOf(kv[0]) }.getOrNull() ?: continue
                val n = kv[1].split(',').mapNotNull { it.toFloatOrNull() }
                if (n.size == 3) map[e] = Placement(n[0], n[1], n[2]).clamped()
            }
            return TouchLayout(base.placements + map, opacity, hidden, combos, deadzone, reach)
        }

        private fun Placement.clamped() =
            Placement(x.coerceIn(0.02f, 0.98f), y.coerceIn(0.02f, 0.98f), scale.coerceIn(0.5f, 2f))
    }
}

/** Output of the touch controller. */
data class TouchState(val buttons: Set<PspButton> = emptySet(), val stickX: Int = 0, val stickY: Int = 0) {
    fun toPad() = PadState(buttons, stickX, stickY)
}

/**
 * Multi-touch logic, independent of Compose so it can be unit-tested. Feed it pointer
 * events in pixels; read [state]. Behaviour:
 *  * Stick is "floating": touching anywhere empty in the lower-left zone puts the stick
 *    centre under your thumb (no more missing a tiny fixed stick).
 *  * Buttons support sliding: dragging a finger from B onto A releases B and presses A.
 *  * The D-pad is 8-way; the face cluster gives one button, or two when touched right between them.
 *  * MENU fires on release, so a brushed edge doesn't pause the game.
 */
class TouchInputEngine(
    var layout: TouchLayout,
    private var width: Float,
    private var height: Float,
    private val density: Float,
) {
    private sealed interface Grab
    private data class StickGrab(val ox: Float, val oy: Float, var dx: Float = 0f, var dy: Float = 0f) : Grab
    private data class DirGrab(val element: TouchElement, var buttons: Set<PspButton>) : Grab
    private data class ButtonGrab(var element: TouchElement?) : Grab
    private data object RewindGrab : Grab
    /** MENU / FAST_FORWARD: fire on release, only if the finger is still on the button. */
    private data class TapGrab(val element: TouchElement, var inside: Boolean = true) : Grab

    private val grabs = linkedMapOf<Long, Grab>()

    /** Set when MENU is tapped; the caller resets it. */
    var menuRequested = false

    /** REWIND is held down. */
    val rewinding: Boolean get() = grabs.values.any { it is RewindGrab }

    /** Set when the fast-forward button is tapped; the caller resets it. */
    var fastForwardRequested = false

    fun resize(w: Float, h: Float) {
        width = w; height = h
    }

    fun centerOf(e: TouchElement): Pair<Float, Float> {
        val p = layout.placement(e)
        return p.x * width to p.y * height
    }

    fun radiusOf(e: TouchElement): Float = e.baseSizeDp * layout.placement(e).scale * density / 2f

    /**
     * Element under a point (with a little forgiveness), nearest first. Hidden controls are
     * ignored unless [includeHidden] (the layout editor shows them so they can be turned on).
     */
    fun hit(
        x: Float, y: Float,
        candidates: Collection<TouchElement> = TouchElement.entries,
        includeHidden: Boolean = false,
    ): TouchElement? =
        candidates.filter { includeHidden || layout.isShown(it) }.mapNotNull { e ->
            val (cx, cy) = centerOf(e)
            val d = hypot(x - cx, y - cy)
            if (d <= radiusOf(e) * HIT_SLOP) e to d / radiusOf(e) else null
        }.minByOrNull { it.second }?.first

    // Floating-stick area: lower-left. In portrait the picture takes the top of the screen,
    // so the area starts lower.
    private fun inStickZone(x: Float, y: Float) =
        x < width * 0.45f && y > height * (if (height > width) 0.55f else 0.35f)

    fun down(id: Long, x: Float, y: Float) {
        val e = hit(x, y)
        grabs[id] = when {
            e == TouchElement.MENU || e == TouchElement.FAST_FORWARD -> TapGrab(e)
            e == TouchElement.REWIND -> RewindGrab
            e == TouchElement.STICK -> centerOf(TouchElement.STICK).let { (cx, cy) -> StickGrab(cx, cy) }
            e == TouchElement.DPAD || e == TouchElement.FACE -> DirGrab(e, directional(e, x, y))
            e != null -> ButtonGrab(e)
            layout.isShown(TouchElement.STICK) && inStickZone(x, y) && grabs.values.none { it is StickGrab } -> StickGrab(x, y) // floating stick
            else -> return
        }
        move(id, x, y)
    }

    fun move(id: Long, x: Float, y: Float) {
        when (val g = grabs[id] ?: return) {
            is StickGrab -> {
                g.dx = x - g.ox; g.dy = y - g.oy
            }
            is DirGrab -> g.buttons = directional(g.element, x, y)
            is ButtonGrab -> g.element = hit(x, y, SLIDE_TARGETS) ?: g.element.takeIf { it != null && stillNear(it, x, y) }
            is RewindGrab -> Unit
            is TapGrab -> g.inside = hit(x, y, listOf(g.element)) == g.element
        }
    }

    fun up(id: Long) {
        val g = grabs.remove(id)
        if (g is TapGrab && g.inside) {
            if (g.element == TouchElement.MENU) menuRequested = true else fastForwardRequested = true
        }
    }

    fun cancelAll() = grabs.clear()

    fun state(): TouchState {
        val pressed = mutableSetOf<PspButton>()
        var sx = 0; var sy = 0
        for (g in grabs.values) when (g) {
            is StickGrab -> {
                val r = radiusOf(TouchElement.STICK) * layout.stickReach // full tilt before the rim
                val (x, y) = StickMath.radial(g.dx / r, g.dy / r, layout.stickDeadzone)
                sx = x; sy = y
            }
            is DirGrab -> pressed += g.buttons
            is ButtonGrab -> g.element?.let { pressed += layout.buttonsOf(it) }
            is TapGrab, is RewindGrab -> Unit
        }
        return TouchState(pressed, sx, sy)
    }

    /** Stick origin while the floating stick is held (for drawing), else null. */
    fun activeStickOrigin(): Pair<Float, Float>? =
        grabs.values.filterIsInstance<StickGrab>().firstOrNull()?.let { it.ox to it.oy }

    fun stickOffset(): Pair<Float, Float> =
        grabs.values.filterIsInstance<StickGrab>().firstOrNull()?.let { it.dx to it.dy } ?: (0f to 0f)

    private fun stillNear(e: TouchElement, x: Float, y: Float): Boolean {
        val (cx, cy) = centerOf(e)
        return hypot(x - cx, y - cy) <= radiusOf(e) * 1.6f
    }

    /** Direction under the finger for the D-pad (8 even sectors) or the face cluster (mostly 4). */
    private fun directional(e: TouchElement, x: Float, y: Float): Set<PspButton> {
        val (cx, cy) = centerOf(e)
        val dx = x - cx
        val dy = y - cy
        if (hypot(dx, dy) < radiusOf(e) * 0.2f) return emptySet()
        val deg = (Math.toDegrees(atan2(dy.toDouble(), dx.toDouble())) + 360) % 360 // 0 = right, 90 = down
        val names = if (e == TouchElement.DPAD) listOf(PspButton.DPAD_RIGHT, PspButton.DPAD_DOWN, PspButton.DPAD_LEFT, PspButton.DPAD_UP)
        else listOf(PspButton.CIRCLE, PspButton.CROSS, PspButton.SQUARE, PspButton.TRIANGLE)
        val quarter = ((deg + 45) % 360 / 90).toInt()
        val off = (deg - quarter * 90 + 540) % 360 - 180 // -45..45 from the middle of that quarter
        val edge = if (e == TouchElement.DPAD) 22.5 else 36.0
        return when {
            off > edge -> setOf(names[quarter], names[(quarter + 1) % 4])
            off < -edge -> setOf(names[quarter], names[(quarter + 3) % 4])
            else -> setOf(names[quarter])
        }
    }

    companion object {
        const val HIT_SLOP = 1.15f
        const val STICK_DEADZONE = 0.08f
        private val SLIDE_TARGETS = listOf(
            TouchElement.L, TouchElement.R, TouchElement.START, TouchElement.SELECT,
            TouchElement.COMBO1, TouchElement.COMBO2,
        )

        /** Keep an element fully on screen when dragged in edit mode. */
        fun clampCenter(x: Float, y: Float, radiusPx: Float, w: Float, h: Float): Pair<Float, Float> =
            max(radiusPx, min(w - radiusPx, x)) to max(radiusPx, min(h - radiusPx, y))
    }
}
