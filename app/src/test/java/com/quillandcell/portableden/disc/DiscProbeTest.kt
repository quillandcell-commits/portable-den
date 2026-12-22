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

    private class Bytes(val b: ByteArray) : DiscReader {
        override val size = b.size.toLong()
        override fun read(pos: Long, out: ByteArray, len: Int): Int {
            require(pos >= 0) // like FileChannel
            val n = minOf(len.toLong(), size - pos).coerceAtLeast(0).toInt()
            if (n > 0) System.arraycopy(b, pos.toInt(), out, 0, n); return n
        }
    }

    private fun put(b: ByteArray, at: Int, v: Int) { for (i in 0..3) b[at + i] = (v shr (8 * i)).toByte() }

    /** A program file holding just an information table with these texts. */
    private fun pbp(values: Map<String, String>, badLength: Int? = null): ByteArray {
        val keys = values.keys.joinToString("") { it + "\u0000" }.toByteArray(); val data = values.values.joinToString("") { it + "\u0000" }.toByteArray()
        val table = 20 + 16 * values.size
        val sfo = ByteArray(table + keys.size + data.size)
        put(sfo, 0, 0x46535000); put(sfo, 8, table); put(sfo, 12, table + keys.size); put(sfo, 16, values.size)
        var k = 0; var d = 0
        values.entries.forEachIndexed { i, (key, v) ->
            val e = 20 + 16 * i
            put(sfo, e, k or (0x0204 shl 16)); put(sfo, e + 4, badLength ?: (v.length + 1)); put(sfo, e + 12, d)
            k += key.length + 1; d += v.length + 1
        }
        keys.copyInto(sfo, table); data.copyInto(sfo, table + keys.size)
        val head = ByteArray(40); put(head, 0, 0x50425000); put(head, 8, 40)
        for (o in 12..36 step 4) put(head, o, 40 + sfo.size)
        return head + sfo + ByteArray(100)
    }

    @Test fun hugeNumbersInDamagedFilesDoNotCrash() {
        assertEquals("", DiscProbe.probe(Bytes(pbp(mapOf("CATEGORY" to "MG", "TITLE" to "Abc"), 0x7FFFFF00)))!!.title)
        val iso = file("cube.iso").readBytes()
        put(iso, 16 * 2048 + 158, 0x80000001.toInt())
        assertNull(DiscProbe.probe(Bytes(iso)))
        // Any four bytes of the headers replaced by a nasty number: refused or read, never an exception.
        for (name in listOf("cube.iso", "cube.cso", "reflection.pbp")) {
            val good = file(name).readBytes()
            for (bad in listOf(-1, Int.MAX_VALUE, Int.MIN_VALUE, 0x7FFFFF00)) for (at in (0..60 step 4) + (32768 + 150..32768 + 190 step 2)) {
                if (at + 4 > good.size) continue
                val b = good.copyOf(); put(b, at, bad)
                DiscProbe.probe(Bytes(b))
            }
        }
    }

    @Test fun downloadedGamesKeepTheirIdAndHomebrewDoesNot() {
        fun of(id: String) = DiscProbe.probe(Bytes(pbp(mapOf("CATEGORY" to "MG", "DISC_ID" to id, "TITLE" to "Some Title"))))!!
        assertEquals("NPUH10001", of("NPUH10001").discId); assertFalse(of("NPUH10001").homebrew)
        assertTrue(of("UCJS10041").homebrew); assertTrue(of("HOME00001").homebrew)
    }

    @Test fun untitledProgramsWithTheSameNameStayApart() {
        fun elf(x: Byte) = DiscProbe.probe(Bytes("\u007FELF".toByteArray() + ByteArray(5000) { x }))!!
        val a = DiscProbe.saveKey(elf(1), "game.elf", ""); val b = DiscProbe.saveKey(elf(2), "game.elf", "")
        assertNotEquals(a, b)
        assertEquals(a, DiscProbe.saveKey(elf(1), "renamed.elf", "elsewhere"))
    }

    @Test fun rubbishIsRefused() {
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
