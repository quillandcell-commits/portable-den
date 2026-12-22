package com.quillandcell.portableden.art

import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test
import java.io.File

/** Uses made-up games, plus a sanity check of the real list. */
class CoverIndexTest {
    private val index = CoverIndex(sequenceOf(
        "Sky Courier (Europe) (En,Fr)\tULES90001",
        "Sky Courier (USA)\tULUS90001,ULUS90002",
        "Sky Courier (Japan)\t",
        "Lantern Keep, The - Night _ Day (USA) (v1.01)\t",
        "Café Drift 2 (Europe)\t",
    ))

    @Test fun discIdWins() = assertEquals("Sky Courier (Europe) (En,Fr)", index.find("ULES-90001", listOf("Lantern Keep")))
    @Test fun nameFallsBackToTheDiscsRegion() = assertEquals("Sky Courier (Japan)", index.find("ULJM12345", listOf("Sky Courier")))
    @Test fun regionInTheFileNameWins() = assertEquals("Sky Courier (Europe) (En,Fr)", index.find("", listOf("sky_courier (Europe) [v1.00]")))
    @Test fun untidyNames() {
        assertEquals("Lantern Keep, The - Night _ Day (USA) (v1.01)", index.find("", listOf("The Lantern Keep Night & Day")))
        assertEquals("Café Drift 2 (Europe)", index.find("", listOf("", "CAFE DRIFT 2")))
    }
    @Test fun noGuessing() {
        assertNull(index.find("", listOf("Sky Courier 2")))
        assertNull(index.find("", listOf("(USA)", "")))
    }
    @Test fun search() {
        assertEquals(3, index.search("courier sk").size)
        assertEquals(0, index.search(" ").size)
    }
    @Test fun addressIsPlainHttpsAndEscaped() {
        val a = CoverIndex.address("Café Drift #2 (Europe) + B")
        assertTrue(a, a.startsWith("https://raw.githubusercontent.com/libretro-thumbnails/"))
        assertTrue(a, a.endsWith("Named_Boxarts/Caf%C3%A9%20Drift%20%232%20%28Europe%29%20%2B%20B.png"))
    }
    @Test fun realListLoads() {
        val f = listOf(File("src/main/assets/covers.tsv"), File("app/src/main/assets/covers.tsv")).first { it.isFile }
        val real = f.useLines { CoverIndex(it) }
        assertTrue(f.readLines().size > 1000)
        assertEquals("Black Rock Shooter - The Game (Japan)", real.find("ULJM-05859", emptyList()))
    }
}
