package com.quillandcell.portableden.disc

import org.junit.Assert.*
import org.junit.Test
import java.io.File
import java.io.RandomAccessFile

/** Probes open-source homebrew from pspautotests (see app/src/test/resources/README.txt). */
class DiscProbeTest {
    private fun file(name: String) = File(javaClass.getResource("/$name")!!.toURI())
    private fun <T> open(name: String, block: (DiscReader) -> T): T =
        RandomAccessFile(file(name), "r").use { block(RawReader(it.channel)) }

    @Test fun isoAndCsoLookTheSame() {
        val iso = open("cube.iso") { DiscProbe.probe(it) }!!
        val cso = open("cube.cso") { DiscProbe.probe(it) }!!
        assertEquals(GameContainer.ISO, iso.container)
        assertEquals(GameContainer.CSO, cso.container)
        assertEquals(iso.title, cso.title)
        assertEquals(iso.discId, cso.discId)
        assertTrue(iso.title.isNotEmpty())
    }

    @Test fun csoReadsBackTheIso() {
        val want = file("cube.iso").readBytes()
        open("cube.cso") { raw ->
            val cso = CsoReader(raw)
            for ((pos, len) in listOf(0 to 100, 2040 to 20, 32768 to 2048, 100_001 to 9999)) {
                assertArrayEquals(want.copyOfRange(pos, pos + len), cso.bytes(pos.toLong(), len))
            }
        }
    }

    @Test fun homebrewProgram() {
        val p = open("reflection.pbp") { DiscProbe.probe(it) }!!
        assertEquals(GameContainer.PBP, p.container)
        assertTrue(p.homebrew)
        assertEquals("", p.discId)
        assertTrue(DiscProbe.saveKey(p, "EBOOT.PBP", "reflection").startsWith("HB-"))
    }

    @Test fun rubbishIsRefused() {
        class Bytes(val b: ByteArray) : DiscReader {
            override val size = b.size.toLong()
            override fun read(pos: Long, out: ByteArray, len: Int): Int {
                val n = minOf(len.toLong(), size - pos).coerceAtLeast(0).toInt()
                if (n > 0) System.arraycopy(b, pos.toInt(), out, 0, n); return n
            }
        }
        assertNull(DiscProbe.probe(Bytes(ByteArray(10))))
        assertNull(DiscProbe.probe(Bytes(ByteArray(100_000))))
        assertNull(DiscProbe.probe(Bytes("CISO".toByteArray() + ByteArray(5000) { -1 })))
        assertNull(DiscProbe.probe(Bytes(byteArrayOf(0, 0x50, 0x42, 0x50) + ByteArray(5000) { -1 })))
        val damaged = file("cube.iso").readBytes().copyOf(40_000)
        assertNull(DiscProbe.probe(Bytes(damaged)))
    }

    @Test fun titlesAndRegions() {
        val none = DiscInfo(GameContainer.ELF, "", "", "", null, true)
        assertEquals("My Game", GameTitles.pick(none, "My_Game (USA) [v2].elf", ""))
        assertEquals("Snake", GameTitles.pick(none, "EBOOT.PBP", "Snake"))
        assertEquals(Region.EUROPE, Region.fromDiscId("ABED12345"))
        assertEquals(Region.UNKNOWN, Region.fromDiscId(""))
        assertTrue(DiscProbe.isCandidate("Game.CHD")); assertFalse(DiscProbe.isCandidate(".hidden.iso")); assertFalse(DiscProbe.isCandidate("notes.txt"))
    }
}
