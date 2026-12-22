package com.quillandcell.portableden.disc

import org.junit.Assert.*
import org.junit.Test
import java.io.File
import java.io.RandomAccessFile

/** Packed games and .zso discs, checked against the plain open-source demo they were made from. */
class ArchiveTest {
    private fun file(name: String) = File(javaClass.getResource("/$name")!!.toURI())
    private val iso by lazy { file("cube.iso").readBytes() }
    private fun title() = RandomAccessFile(file("cube.iso"), "r").use { DiscProbe.probe(RawReader(it.channel))!!.title }

    @Test fun zsoReadsBackTheIso() = RandomAccessFile(file("cube.zso"), "r").use { f ->
        val raw = RawReader(f.channel)
        val zso = CsoReader(raw)
        assertEquals(iso.size.toLong(), zso.size)
        assertArrayEquals(iso, zso.bytes(0, iso.size))
        val info = DiscProbe.probe(raw)!!
        assertEquals(GameContainer.ZSO, info.container)
        assertEquals(title(), info.title)
    }

    @Test fun packedDiscs() {
        for (name in listOf("disc.zip", "disc.7z")) RandomAccessFile(file(name), "r").use { f ->
            Archive.open(f.channel, name).use { a ->
                val g = ArchiveProbe.probe(a)!!
                assertFalse(g.isProgram)
                assertEquals(title(), g.info.title)
                assertArrayEquals(iso, a.open(g.entry).use { it.readBytes() })
            }
        }
    }

    @Test fun titleBeyondTheFirstPartFallsBackToTheFileName() = RandomAccessFile(file("disc.zip"), "r").use { f ->
        Archive.open(f.channel, "disc.zip").use { a ->
            val g = ArchiveProbe.probe(a, prefix = 40_000)!!
            assertEquals(GameContainer.ISO, g.info.container)
            assertEquals("", g.info.title)
        }
    }

    @Test fun packedProgram() = RandomAccessFile(file("hb.7z"), "r").use { f ->
        Archive.open(f.channel, "hb.7z").use { a ->
            val g = ArchiveProbe.probe(a)!!
            assertTrue(g.isProgram)
            assertEquals("PSP/GAME/refl/EBOOT.PBP", g.entry.name)
            val seen = mutableListOf<String>()
            a.forEach({ true }) { e, input -> assertEquals(e.size, input.readBytes().size.toLong()); seen += e.name }
            assertEquals(2, seen.size)
        }
    }

    @Test fun namesCannotLeaveTheFolder() {
        assertFalse(Archive.isSafe("../x.iso")); assertFalse(Archive.isSafe("a/../../x")); assertTrue(Archive.isSafe("a/b..c.iso"))
        assertTrue(Archive.isArchive("Game.7Z")); assertFalse(Archive.isArchive(".hidden.zip"))
    }
}
