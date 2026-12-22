package com.quillandcell.portableden.input

import com.quillandcell.portableden.emu.PspButton
import com.quillandcell.portableden.emu.PspInput
import org.junit.Assert.*
import org.junit.Test

class InputTest {
    @Test fun faceButtonsMatchTheCoresOwnMap() {
        // libretro.cpp: X->triangle(9), A->circle(8), B->cross(0), Y->square(1)
        assertEquals(0, PspInput.retroPadBit(PspButton.CROSS)); assertEquals(8, PspInput.retroPadBit(PspButton.CIRCLE))
        assertEquals(1, PspInput.retroPadBit(PspButton.SQUARE)); assertEquals(9, PspInput.retroPadBit(PspButton.TRIANGLE))
        assertEquals(PspButton.entries.size, PspButton.entries.map { PspInput.retroPadBit(it) }.toSet().size)
    }

    @Test fun everyButtonIsReachableOnAController() {
        assertEquals(emptyList<PspButton>(), GamepadProfile().unboundButtons()) // Select is a tap
    }

    @Test fun shortcutsSurviveRemapping() {
        val g = GamepadInput(GamepadProfile().unbind(PspButton.L).unbind(PspButton.START))
        g.onKey(Keys.BUTTON_SELECT, true)
        assertEquals(KeyResult.QUICK_LOAD, g.onKey(Keys.BUTTON_L1, true))
        assertEquals(KeyResult.OPEN_MENU, g.onKey(Keys.BUTTON_START, true))
    }

    @Test fun selectTapsAndShortcuts() {
        val g = GamepadInput(GamepadProfile())
        g.onKey(Keys.BUTTON_SELECT, true)
        assertEquals(KeyResult.SELECT_TAP, g.onKey(Keys.BUTTON_SELECT, false))
        g.onKey(Keys.BUTTON_SELECT, true)
        assertEquals(KeyResult.QUICK_SAVE, g.onKey(Keys.BUTTON_R1, true))
        assertTrue(g.state().buttons.isEmpty())
        g.onKey(Keys.BUTTON_R1, false)
        assertEquals(KeyResult.CONSUMED, g.onKey(Keys.BUTTON_SELECT, false))
        g.onKey(Keys.BUTTON_SELECT, true)
        assertEquals(KeyResult.REWIND, g.onKey(Keys.BUTTON_X, true))
    }

    @Test fun rightStickModes() {
        fun press(mode: RightStick) = GamepadInput(GamepadProfile(rightStick = mode)).apply { onAxes(0f, 0f, 1f, 0f, 0f, 0f, 0f, 0f) }.state().buttons
        assertEquals(setOf(PspButton.DPAD_RIGHT), press(RightStick.DPAD))
        assertEquals(setOf(PspButton.CIRCLE), press(RightStick.FACE))
        assertEquals(setOf(PspButton.R), press(RightStick.SHOULDERS))
        assertTrue(press(RightStick.NOTHING).isEmpty())
    }

    @Test fun profilesRoundTrip() {
        val p = GamepadProfile(rightStick = RightStick.FACE, stickDeadzone = 0.2f).rebind(PspButton.SELECT, Keys.BUTTON_L2)
        assertEquals(p, GamepadProfile.decode(p.encode()))
        assertEquals(GamepadProfile(), GamepadProfile.decode("rubbish"))
    }

    private fun engine(l: TouchLayout = TouchLayout.DEFAULT) = TouchInputEngine(l, 2400f, 1080f, 2.6f)

    @Test fun faceClusterGivesOneOrTwoButtons() {
        val e = engine(); val (cx, cy) = e.centerOf(TouchElement.FACE); val r = e.radiusOf(TouchElement.FACE) * 0.65f
        fun at(dx: Float, dy: Float): Set<PspButton> { e.down(1, cx + dx, cy + dy); return e.state().buttons.also { e.up(1) } }
        assertEquals(setOf(PspButton.CIRCLE), at(r, 0f)); assertEquals(setOf(PspButton.CROSS), at(0f, r))
        assertEquals(setOf(PspButton.SQUARE), at(-r, 0f)); assertEquals(setOf(PspButton.TRIANGLE), at(0f, -r))
        assertEquals(setOf(PspButton.CIRCLE), at(r, r * 0.35f)) // a sloppy press is still one button
        assertEquals(setOf(PspButton.CROSS, PspButton.CIRCLE), at(r * 0.7f, r * 0.7f))
        assertEquals(setOf(PspButton.SQUARE, PspButton.TRIANGLE), at(-r * 0.7f, -r * 0.7f))
    }

    @Test fun dpadHasEvenDiagonals() {
        val e = engine(); val (cx, cy) = e.centerOf(TouchElement.DPAD); val r = e.radiusOf(TouchElement.DPAD) * 0.7f
        for (i in 0 until 8) {
            val a = Math.toRadians(i * 45.0)
            e.down(1, cx + (r * Math.cos(a)).toFloat(), cy + (r * Math.sin(a)).toFloat())
            assertEquals(if (i % 2 == 0) 1 else 2, e.state().buttons.size)
            e.up(1)
        }
    }

    @Test fun stickOnlyAndDpadOnly() {
        val dpad = TouchLayout.DEFAULT.withLeftThumb(LeftThumb.DPAD)
        assertEquals(LeftThumb.DPAD, dpad.leftThumb)
        val e = engine(dpad); e.down(1, 500f, 1000f); e.move(1, 700f, 1000f)
        assertEquals(0, e.state().stickX) // no floating stick when it's switched off
        assertEquals(LeftThumb.BOTH, dpad.withLeftThumb(LeftThumb.BOTH).leftThumb)
    }

    @Test fun rewindIsHeld() {
        val e = engine(); val (x, y) = e.centerOf(TouchElement.REWIND)
        e.down(1, x, y); assertTrue(e.rewinding); assertTrue(e.state().buttons.isEmpty()); e.up(1); assertFalse(e.rewinding)
    }

    /** On a tall, a normal and a 16:9 phone, in both directions: on screen and not on top of each other. */
    @Test fun nothingOverlaps() {
        val density = 2.625f
        val landscape = listOf(2400f to 1080f, 2340f to 1080f, 1920f to 1080f)
        val portrait = listOf(1080f to 2400f - 612f, 1080f to 2340f - 612f, 1080f to 1920f - 612f)
        for ((sizes, layout) in listOf(landscape to TouchLayout.DEFAULT, portrait to TouchLayout.PORTRAIT_DEFAULT)) for ((w, h) in sizes) {
            val e = TouchInputEngine(layout, w, h, density)
            val all = TouchElement.entries
            for (a in all) {
                val (x, y) = e.centerOf(a); val r = e.radiusOf(a)
                assertTrue("$a off screen at ${w}x$h", x - r > -r * 0.25f && x + r < w + r * 0.25f && y - r > -r * 0.25f && y + r < h + r * 0.25f)
                for (b in all) if (a < b) {
                    val (x2, y2) = e.centerOf(b)
                    val gap = Math.hypot((x - x2).toDouble(), (y - y2).toDouble()) - r - e.radiusOf(b)
                    assertTrue("$a and $b overlap by ${-gap.toInt()} px at ${w}x$h", gap > -6)
                }
            }
        }
    }

    @Test fun layoutRoundTrip() {
        val l = TouchLayout.DEFAULT.withCombo(TouchElement.COMBO1, setOf(PspButton.SQUARE, PspButton.CROSS)).withShown(TouchElement.COMBO1, true)
        assertEquals(l, TouchLayout.decode(l.encode()))
        assertEquals("✕+□", l.labelOf(TouchElement.COMBO1))
    }
}
