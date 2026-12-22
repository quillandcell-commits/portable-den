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
        val s = BackupArchive.writeSafely(a, temp, emptyMap(), mapOf("games.json" to "{}")) { target.outputStream() }
        assertEquals(3, s.files); assertFalse(temp.exists())
        val before = target.readBytes()
        // A disk that fills up while the backup is made: the target must not even be opened.
        val blocked = File(tmp.newFile("notafolder"), "backup.zip")
        assertThrows(IOException::class.java) { BackupArchive.writeSafely(a, blocked, emptyMap(), emptyMap()) { fail("opened"); target.outputStream() } }
        assertArrayEquals(before, target.readBytes())
        val r = target.inputStream().use { BackupArchive.restore(it, b) }
        assertEquals(3, r.files); assertEquals("{}", r.config["games.json"]); assertEquals("picture", File(b, "covers/7-1.jpg").readText())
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
