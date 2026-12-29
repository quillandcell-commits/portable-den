package com.quillandcell.portableden.saves

import com.quillandcell.portableden.emu.TexturePacks
import org.junit.Assert.*
import org.junit.Rule
import org.junit.Test
import org.junit.rules.TemporaryFolder
import java.io.File
import java.io.IOException

class SavesTest {
    @get:Rule val tmp = TemporaryFolder()

    private fun phone(name: String) = tmp.newFolder(name)
    private fun put(root: File, path: String, text: String) = File(root, path).apply { parentFile!!.mkdirs(); writeText(text) }

    @Test fun savePaths() {
        assertEquals("ABCD12345DATA00/DATA.BIN", SaveData.relativePath("PSP/SAVEDATA/ABCD12345DATA00/DATA.BIN"))
        assertEquals("MyHomebrew/a/b.bin", SaveData.relativePath("PSP/SAVEDATA/MyHomebrew/a/b.bin"))
        assertEquals("ABCD12345DATA00/sub/x", SaveData.relativePath("backup/ABCD12345DATA00/sub/x"))
        assertEquals("abcd12345x/x", SaveData.relativePath("abcd12345x/x"))
        for (bad in listOf("PSP/SAVEDATA/loose.bin", "photos/cat.jpg", "PSP/SAVEDATA/../x/y", "__MACOSX/ABCD12345/x", "PSP/SAVEDATA/ABCD12345/.DS_Store"))
            assertNull(bad, SaveData.relativePath(bad))
    }

    @Test fun exportedSavesAllComeBack() {
        val a = phone("a"); val b = phone("b")
        val paths = listOf("ABCD12345DATA00/DATA.BIN", "HomebrewSave/save.dat", "ABCD12345DATA00/sub/deep.bin")
        paths.forEach { put(a, "saves/PSP/SAVEDATA/$it", it) }
        val zip = tmp.newFile("s.zip"); zip.outputStream().use { SaveData.exportZip(it, a) }
        java.util.zip.ZipFile(zip).use { z -> z.entries().asSequence().forEach { e -> SaveData.write(b, SaveData.relativePath(e.name)!!, z.getInputStream(e)) } }
        paths.forEach { assertEquals(it, File(b, "saves/PSP/SAVEDATA/$it").readText()) }
    }

    @Test fun backupRoundTripAndAFailureNeverTouchesTheOldBackup() {
        val a = phone("c"); val b = phone("d"); val target = tmp.newFile("backup.zip"); val temp = File(tmp.root, "cache/backup.zip")
        put(a, "states/KEY/slot1.state", "state"); put(a, "covers/7-1.jpg", "picture"); put(a, "saves/PSP/SAVEDATA/X/y", "save"); put(a, "covers/half.jpg.part", "no")
        val s = BackupArchive.writeSafely(a, temp, emptyMap(), mapOf("games.json" to "{}"), target = { target.outputStream() }, readBack = { target.inputStream() })
        assertEquals(3, s.files); assertFalse(temp.exists())
        val before = target.readBytes()
        // A disk that fills up while the backup is made: the target must not even be opened.
        val blocked = File(tmp.newFile("notafolder"), "backup.zip")
        assertThrows(IOException::class.java) { BackupArchive.writeSafely(a, blocked, emptyMap(), emptyMap(), target = { fail("opened"); target.outputStream() }, readBack = { target.inputStream() }) }
        assertArrayEquals(before, target.readBytes())
        val r = target.inputStream().use { BackupArchive.restore(it, b) }
        assertEquals(3, r.files); assertEquals("{}", r.config["games.json"]); assertEquals("picture", File(b, "covers/7-1.jpg").readText())
    }

    @Test fun aWriteThatDropsOutIsRetriedThenReported() {
        val a = phone("w"); put(a, "saves/PSP/SAVEDATA/X/y", "save")
        val target = tmp.newFile("cloud.zip"); var tries = 0
        // First copy is cut short (cloud folder dropped out), the second arrives whole.
        val s = BackupArchive.writeSafely(a, File(tmp.root, "cache2/b.zip"), emptyMap(), emptyMap(),
            target = { tries++; if (tries == 1) object : java.io.OutputStream() {
                val real = target.outputStream(); var n = 0
                override fun write(b: Int) { if (n++ < 20) real.write(b) else { real.close(); throw IOException("gone") } }
                override fun close() = real.close()
            } else target.outputStream() },
            readBack = { target.inputStream() })
        assertEquals(2, tries); assertEquals(1, s.files)
        // Never arrives whole: an error, not a silent "done".
        assertThrows(IllegalStateException::class.java) {
            BackupArchive.writeSafely(a, File(tmp.root, "cache3/b.zip"), emptyMap(), emptyMap(),
                target = { java.io.ByteArrayOutputStream() }, readBack = { "nope".byteInputStream() })
        }
    }

    @Test fun aCutShortBackupChangesNothing() {
        val a = phone("t1"); val b = phone("t2")
        put(a, "saves/PSP/SAVEDATA/GAME1/DATA.BIN", "new1"); put(a, "saves/PSP/SAVEDATA/GAME2/DATA.BIN", "new2")
        val full = tmp.newFile("full.zip")
        BackupArchive.writeSafely(a, File(tmp.root, "cache4/b.zip"), emptyMap(), emptyMap(), target = { full.outputStream() }, readBack = { full.inputStream() })
        put(b, "saves/PSP/SAVEDATA/GAME1/DATA.BIN", "old1")
        val bytes = full.readBytes()
        assertThrows(IllegalStateException::class.java) { BackupArchive.restore(bytes.copyOf(bytes.size - 30).inputStream(), b) }
        assertEquals("old1", File(b, "saves/PSP/SAVEDATA/GAME1/DATA.BIN").readText())
        assertFalse(File(b, "saves/PSP/SAVEDATA/GAME2/DATA.BIN").exists())
        assertTrue(b.listFiles()!!.none { it.name.startsWith("restore-") })
    }

    @Test fun keepNewerReplacesASaveFolderAsOneUnit() {
        val lite = phone("k1"); val full = phone("k2")
        put(lite, "saves/PSP/SAVEDATA/G/DATA.BIN", "lite-data"); put(lite, "saves/PSP/SAVEDATA/G/PARAM.SFO", "lite-param")
        File(lite, "saves/PSP/SAVEDATA/G").listFiles()!!.forEach { it.setLastModified(2_000_000_000_000) }
        put(full, "saves/PSP/SAVEDATA/G/DATA.BIN", "full-data"); put(full, "saves/PSP/SAVEDATA/G/OLDEXTRA.BIN", "x")
        File(full, "saves/PSP/SAVEDATA/G").listFiles()!!.forEach { it.setLastModified(1_000_000_000_000) }
        val z = tmp.newFile("lite.zip")
        BackupArchive.writeSafely(lite, File(tmp.root, "cache5/b.zip"), emptyMap(), emptyMap(), target = { z.outputStream() }, readBack = { z.inputStream() })
        z.inputStream().use { BackupArchive.restore(it, full, keepNewer = true) }
        val dir = File(full, "saves/PSP/SAVEDATA/G")
        assertEquals("lite-data", File(dir, "DATA.BIN").readText()); assertEquals("lite-param", File(dir, "PARAM.SFO").readText())
        assertFalse(File(dir, "OLDEXTRA.BIN").exists()) // never a mix of two saves
        // And an older copy never replaces a newer one.
        dir.listFiles()!!.forEach { it.setLastModified(2_100_000_000_000); it.writeText("newest") }
        File(dir, "DATA.BIN").setLastModified(2_100_000_000_000)
        z.inputStream().use { BackupArchive.restore(it, full, keepNewer = true) }
        assertEquals("newest", File(dir, "DATA.BIN").readText())
    }

    @Test fun anInterruptedRestoreIsUndoneOnNextStart() {
        val a = phone("r1"); val b = phone("r2")
        put(a, "saves/PSP/SAVEDATA/G/DATA.BIN", "new")
        val z = tmp.newFile("r.zip")
        BackupArchive.writeSafely(a, File(tmp.root, "cache6/b.zip"), emptyMap(), emptyMap(), target = { z.outputStream() }, readBack = { z.inputStream() })
        put(b, "saves/PSP/SAVEDATA/G/DATA.BIN", "original"); put(b, "saves/PSP/SAVEDATA/G/sub/x.bin", "original-sub")
        // Simulate the app being killed right after the original folder was moved aside.
        val work = File(b, "restore-1").apply { mkdirs() }
        val live = File(b, "saves/PSP/SAVEDATA/G"); val aside = File(work, "old/0").apply { parentFile!!.mkdirs() }
        File(work, "journal.txt").writeText("${live.path}\t${aside.path}\n")
        assertTrue(live.renameTo(aside))
        BackupArchive.recover(b)
        assertEquals("original", File(live, "DATA.BIN").readText()); assertEquals("original-sub", File(live, "sub/x.bin").readText())
        assertFalse(work.exists())
        // A normal restore after that works and leaves no work folder behind.
        z.inputStream().use { BackupArchive.restore(it, b) }
        assertEquals("new", File(live, "DATA.BIN").readText()); assertFalse(File(live, "sub").exists())
        assertTrue(b.listFiles()!!.none { it.name.startsWith("restore-") })
    }

    @Test fun aBrokenTexturePackLeavesNothingBehind() {
        val a = phone("e")
        val half = TexturePacks.staging(a); put(half, "ABCD12345/one.png", "1")
        assertFalse(TexturePacks.finish(a, half, false)); assertTrue(TexturePacks.list(a).isEmpty())
        val whole = TexturePacks.staging(a); put(whole, "ABCD12345/one.png", "1"); put(whole, "ABCD12345/sub/two.png", "2")
        assertTrue(TexturePacks.finish(a, whole, true)); assertEquals(2, TexturePacks.list(a).single().files)
        assertFalse(whole.exists())
    }
}
