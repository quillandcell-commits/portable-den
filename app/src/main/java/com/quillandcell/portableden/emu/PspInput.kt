package com.quillandcell.portableden.emu

import com.quillandcell.portableden.bridge.RetroPad

/** The handheld's inputs, independent of how they are triggered (touch, pad, remap, tilt). */
enum class PspButton(val label: String) {
    CROSS("✕"), CIRCLE("○"), SQUARE("□"), TRIANGLE("△"),
    L("L"), R("R"), START("Start"), SELECT("Select"),
    DPAD_UP("D-pad ↑"), DPAD_DOWN("D-pad ↓"), DPAD_LEFT("D-pad ←"), DPAD_RIGHT("D-pad →"),
}

/** Converts [PspButton]s to the RetroPad bits the core reads (see retro_input in libretro.cpp). */
object PspInput {
    private val bit = mapOf(
        PspButton.CROSS to RetroPad.B,
        PspButton.CIRCLE to RetroPad.A,
        PspButton.SQUARE to RetroPad.Y,
        PspButton.TRIANGLE to RetroPad.X,
        PspButton.L to RetroPad.L,
        PspButton.R to RetroPad.R,
        PspButton.START to RetroPad.START,
        PspButton.SELECT to RetroPad.SELECT,
        PspButton.DPAD_UP to RetroPad.UP,
        PspButton.DPAD_DOWN to RetroPad.DOWN,
        PspButton.DPAD_LEFT to RetroPad.LEFT,
        PspButton.DPAD_RIGHT to RetroPad.RIGHT,
    )

    fun retroPadBit(button: PspButton): Int = bit.getValue(button)

    fun toRetroPadMask(pressed: Collection<PspButton>): Int = pressed.fold(0) { acc, b -> acc or (1 shl bit.getValue(b)) }
}
