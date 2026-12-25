package com.quillandcell.portableden.data

import com.quillandcell.portableden.emu.GraphicsPreset
import org.junit.Assert.*
import org.junit.Test

class GamePrefsTest {
    private val all = AllGames(orientation = ScreenOrientation.LANDSCAPE, fastForwardSpeed = 3, autoResume = true, preset = GraphicsPreset.HD)

    @Test fun startsAsSameAsAllGames() {
        val p = GamePrefs(all, null)
        assertEquals(0, p.ownCount())
        assertEquals(ScreenOrientation.LANDSCAPE, p.orientation)
        assertEquals(3, p.fastForwardSpeed)
        assertNull(p.buttonOpacity)
        assertFalse(p.hasOwn(GamePrefs.ORIENTATION))
    }

    @Test fun ownValuesWinAndOnlyThoseAreStored() {
        var s = GameSettings(7)
        s = GamePrefs.with(s, GamePrefs.ORIENTATION, ScreenOrientation.PORTRAIT.name)
        s = GamePrefs.with(s, GamePrefs.OPACITY, "85")
        s = GamePrefs.with(s, GamePrefs.GRAPHICS, GraphicsPreset.entries.last().name)
        s = GamePrefs.with(s, GamePrefs.RESOLUTION, "4")
        val p = GamePrefs(all, s)
        assertEquals(ScreenOrientation.PORTRAIT, p.orientation)
        assertEquals(85, p.buttonOpacity)
        assertEquals(4, p.resolution)
        assertEquals(GraphicsPreset.entries.last(), p.preset)
        assertEquals(3, p.fastForwardSpeed) // still all games
        assertEquals(setOf(GamePrefs.ORIENTATION, GamePrefs.OPACITY, GamePrefs.GRAPHICS, GamePrefs.RESOLUTION), p.ownKeys())
        assertEquals("button_opacity=85\norientation=PORTRAIT", s.overrides)
    }

    @Test fun allGamesChangesReachGamesWithoutTheirOwnValue() {
        val s = GamePrefs.with(GameSettings(1), GamePrefs.TILT, "true")
        val changed = all.copy(orientation = ScreenOrientation.AUTO, fastForwardSpeed = 8)
        val p = GamePrefs(changed, s)
        assertEquals(ScreenOrientation.AUTO, p.orientation)
        assertEquals(8, p.fastForwardSpeed)
        assertTrue(p.tilt)
    }

    @Test fun backToAllGamesOneByOneOrAllAtOnce() {
        var s = GamePrefs.with(GameSettings(1), GamePrefs.FF, "8")
        s = GamePrefs.with(s, GamePrefs.RESUME, "false")
        s = GamePrefs.with(s, GamePrefs.RESOLUTION, "3")
        s = GamePrefs.with(s, GamePrefs.FF, null)
        assertEquals(2, GamePrefs(all, s).ownCount())
        val cleared = GamePrefs.cleared(s.copy(coreOptions = "x=1", buttonMap = "b"))
        assertEquals(0, GamePrefs(all, cleared).ownCount())
        assertNull(cleared.overrides)
        assertEquals("x=1", cleared.coreOptions) // advanced options and button maps are not Game settings
        assertEquals("b", cleared.buttonMap)
    }

    @Test fun rubbishIsIgnored() {
        val s = GameSettings(1, overrides = "orientation=SIDEWAYS\nfast_forward_speed=99\nunknown=1\n=x\nnonsense")
        val p = GamePrefs(all, s)
        assertEquals(ScreenOrientation.LANDSCAPE, p.orientation)
        assertEquals(8, p.fastForwardSpeed)
        assertFalse(p.hasOwn("unknown"))
    }
}
