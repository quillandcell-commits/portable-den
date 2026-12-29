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

    private fun backupOf(src: File, name: String): File {
        val z = tmp.newFile(name)
        BackupArchive.writeSafely(src, File(tmp.root, "cache-$name/b.zip"), emptyMap(), emptyMap(), target = { z.outputStream() }, readBack = { z.inputStream() })
        return z
    }

    @Test fun anInterruptedRestoreIsUndoneOnNextStart() {
        val a = phone("r1"); val b = phone("r2")
        put(a, "saves/PSP/SAVEDATA/G/DATA.BIN", "new")
        val z = backupOf(a, "r.zip")
        put(b, "saves/PSP/SAVEDATA/G/DATA.BIN", "original"); put(b, "saves/PSP/SAVEDATA/G/sub/x.bin", "original-sub")
        // The app is killed right after the original folder was moved aside (its record was written first).
        val work = File(b, "restore-1").apply { mkdirs() }
        val live = File(b, "saves/PSP/SAVEDATA/G").canonicalFile; val aside = File(work, "old/0").apply { parentFile!!.mkdirs() }
        BackupArchive.record(File(work, BackupArchive.JOURNAL), "STEP", BackupArchive.enc(live.path), BackupArchive.enc(aside.path))
        assertTrue(live.renameTo(aside))
        BackupArchive.recover(b)
        assertEquals("original", File(live, "DATA.BIN").readText()); assertEquals("original-sub", File(live, "sub/x.bin").readText())
        assertFalse(work.exists())
        z.inputStream().use { BackupArchive.restore(it, b) }
        assertEquals("new", File(live, "DATA.BIN").readText()); assertFalse(File(live, "sub").exists())
        assertTrue(b.listFiles()!!.none { it.name.startsWith("restore-") })
    }

    @Test fun aJournalLineCutShortIsIgnoredAndDeletesNothing() {
        val b = phone("p1")
        put(b, "saves/PSP/SAVEDATA/G/DATA.BIN", "keep")
        val work = File(b, "restore-2").apply { mkdirs() }
        // Killed while writing the record, before any rename: a partial path, no checksum, no line end.
        File(work, BackupArchive.JOURNAL).writeText("STEP\t" + File(b, "saves/PSP/SAVEDATA").canonicalPath)
        BackupArchive.recover(b)
        assertEquals("keep", File(b, "saves/PSP/SAVEDATA/G/DATA.BIN").readText())
    }

    @Test fun aRecordOutsideTheSaveFoldersIsNeverActedOn() {
        val b = phone("p2")
        put(b, "system/important.txt", "keep")
        val work = File(b, "restore-3").apply { mkdirs() }
        BackupArchive.record(File(work, BackupArchive.JOURNAL), "STEP", BackupArchive.enc(File(b, "system").canonicalPath), "-")
        BackupArchive.recover(b)
        assertEquals("keep", File(b, "system/important.txt").readText())
        BackupArchive.recover(b); assertEquals("keep", File(b, "system/important.txt").readText())
    }

    @Test fun startUpNeverOverwritesWhatIsInPlaceAfterDoneThenRollback() {
        val b = phone("p3")
        put(b, "saves/PSP/SAVEDATA/G/DATA.BIN", "new-in-place")
        val work = File(b, "restore-4").apply { mkdirs() }
        val live = File(b, "saves/PSP/SAVEDATA/G").canonicalFile
        val aside = File(work, "old/0").apply { mkdirs(); File(this, "DATA.BIN").writeText("original") }
        val j = File(work, BackupArchive.JOURNAL)
        BackupArchive.record(j, "STEP", BackupArchive.enc(live.path), BackupArchive.enc(aside.path)); BackupArchive.record(j, BackupArchive.DONE); BackupArchive.record(j, "ROLLBACK")
        BackupArchive.recover(b)
        // Something is in place, so it stays; the original waits in the kept folder.
        assertEquals("new-in-place", File(live, "DATA.BIN").readText())
        assertEquals("original", File(b, "kept-4/old/0/DATA.BIN").readText())
    }

    @Test fun aSaveMadeWhereTheRestoreFoundNothingIsNeverDeleted() {
        val b = phone("t11")
        val work = File(b, "restore-12").apply { mkdirs() }
        val live = File(b, "saves/PSP/SAVEDATA/NEW").canonicalFile
        // The step put a new folder where there was none ("-"), then the restore was interrupted.
        BackupArchive.record(File(work, BackupArchive.JOURNAL), "STEP", BackupArchive.enc(live.path), "-")
        put(b, "saves/PSP/SAVEDATA/NEW/DATA.BIN", "player-save") // the player saved there afterwards
        BackupArchive.recover(b)
        assertEquals("player-save", File(live, "DATA.BIN").readText())
    }

    @Test fun aLogThatCantBeReadIsKeptNotReplayed() {
        val b = phone("p4")
        put(b, "saves/PSP/SAVEDATA/G/DATA.BIN", "played-since")
        val work = File(b, "restore-5").apply { mkdirs() }
        File(work, "old/0").apply { mkdirs(); File(this, "DATA.BIN").writeText("original") }
        // A checksummed record whose fields can't be decoded: nothing may be touched.
        BackupArchive.record(File(work, BackupArchive.JOURNAL), "STEP", "not base64 !!", "also bad")
        BackupArchive.recover(b)
        assertEquals("played-since", File(b, "saves/PSP/SAVEDATA/G/DATA.BIN").readText())
        assertEquals("original", File(b, "kept-5/old/0/DATA.BIN").readText())
        BackupArchive.recover(b) // and it is never retried
        assertEquals("played-since", File(b, "saves/PSP/SAVEDATA/G/DATA.BIN").readText())
    }

    @Test fun pathsWithTabsAndLineBreaksSurviveTheJournal() {
        // Android allows these in file names (Windows, where these tests run, does not).
        val odd = "/data/user/0/x/files/saves/PSP/SAVEDATA/A\tB\nC"
        val e = BackupArchive.enc(odd)
        assertFalse('\t' in e || '\n' in e)
        assertEquals(odd, BackupArchive.dec(e))
        val j = File(tmp.newFolder("j"), BackupArchive.JOURNAL)
        BackupArchive.record(j, "STEP", e, "-") // accepted: no raw delimiters reach the file
        assertThrows(IllegalArgumentException::class.java) { BackupArchive.record(j, "STEP", odd, "-") }
    }

    @Test fun aRestoreGivenUpOnIsNeverReplayedEvenIfItCouldNotBeRenamed() {
        val b = phone("p6")
        put(b, "saves/PSP/SAVEDATA/G/DATA.BIN", "played-since")
        val work = File(b, "restore-7").apply { mkdirs() }
        val live = File(b, "saves/PSP/SAVEDATA/G").canonicalFile
        val aside = File(work, "old/0").apply { mkdirs(); File(this, "DATA.BIN").writeText("original") }
        val j = File(work, BackupArchive.JOURNAL)
        BackupArchive.record(j, "STEP", BackupArchive.enc(live.path), BackupArchive.enc(aside.path))
        BackupArchive.record(j, "ABANDON") // marked, but the rename to kept- never happened
        BackupArchive.recover(b)
        assertEquals("played-since", File(live, "DATA.BIN").readText())
        assertEquals("original", File(b, "kept-7/old/0/DATA.BIN").readText())
    }

    @Test fun aTornLastLineDoesNotSwallowTheAbandonMark() {
        val b = phone("t7")
        put(b, "saves/PSP/SAVEDATA/G/DATA.BIN", "played-since")
        val work = File(b, "restore-8").apply { mkdirs() }
        val live = File(b, "saves/PSP/SAVEDATA/G").canonicalFile
        val aside = File(work, "old/0").apply { mkdirs(); File(this, "DATA.BIN").writeText("original") }
        val j = File(work, BackupArchive.JOURNAL)
        BackupArchive.record(j, "STEP", BackupArchive.enc(live.path), BackupArchive.enc(aside.path))
        j.appendText("STEP\tpartial") // a crash mid-line
        BackupArchive.record(j, "ABANDON") // must still be read as its own record
        BackupArchive.recover(b)
        assertEquals("played-since", File(live, "DATA.BIN").readText())
        assertEquals("original", File(b, "kept-8/old/0/DATA.BIN").readText())
    }

    @Test fun aDamagedCompleteLineKeepsEverything() {
        val b = phone("t8")
        put(b, "saves/PSP/SAVEDATA/G/DATA.BIN", "new")
        val work = File(b, "restore-9").apply { mkdirs() }
        val live = File(b, "saves/PSP/SAVEDATA/G").canonicalFile
        val aside = File(work, "old/0").apply { mkdirs(); File(this, "DATA.BIN").writeText("original") }
        File(work, BackupArchive.JOURNAL).writeText("STEP\t${BackupArchive.enc(live.path)}\t${BackupArchive.enc(aside.path)}\tbadcrc\n")
        BackupArchive.recover(b)
        assertEquals("new", File(live, "DATA.BIN").readText())
        assertEquals("original", File(b, "kept-9/old/0/DATA.BIN").readText())
    }

    @Test fun anOriginalNoStepAccountsForIsKept() {
        val b = phone("t9")
        val work = File(b, "restore-10").apply { mkdirs() }
        File(work, "old/5").apply { mkdirs(); File(this, "DATA.BIN").writeText("original") }
        BackupArchive.recover(b)
        assertEquals("original", File(b, "kept-10/old/5/DATA.BIN").readText())
    }

    @Test fun recoveryNeverRollsBackOverASaveMadeSince() {
        val b = phone("t10")
        val work = File(b, "restore-11").apply { mkdirs() }
        val live = File(b, "saves/PSP/SAVEDATA/G").canonicalFile
        val aside = File(work, "old/0").apply { mkdirs(); File(this, "DATA.BIN").writeText("original") }
        val j = File(work, BackupArchive.JOURNAL)
        BackupArchive.record(j, "STEP", BackupArchive.enc(live.path), BackupArchive.enc(aside.path))
        j.setLastModified(1_000_000_000_000)
        put(b, "saves/PSP/SAVEDATA/G/DATA.BIN", "played-since") // written after the restore stopped
        BackupArchive.recover(b)
        assertEquals("played-since", File(live, "DATA.BIN").readText())
        assertEquals("original", File(b, "kept-11/old/0/DATA.BIN").readText())
    }

    @Test fun aPictureAloneNeverRemovesItsSaveState() {
        val a = phone("s1"); val b = phone("s2")
        put(a, "states/KEY/slot1.png", "new-picture")
        File(a, "states/KEY/slot1.png").setLastModified(2_000_000_000_000)
        val z = backupOf(a, "pic.zip")
        put(b, "states/KEY/slot1.state", "my-state"); File(b, "states/KEY/slot1.state").setLastModified(1_000_000_000_000)
        z.inputStream().use { BackupArchive.restore(it, b) }
        assertEquals("my-state", File(b, "states/KEY/slot1.state").readText())
        assertEquals("new-picture", File(b, "states/KEY/slot1.png").readText())
    }

    @Test fun keepNewerGoesByTheStateNotItsPicture() {
        val lite = phone("s3"); val full = phone("s4")
        put(lite, "states/KEY/slot1.state", "lite-state"); File(lite, "states/KEY/slot1.state").setLastModified(1_000_000_000_000)
        put(lite, "states/KEY/slot1.png", "lite-pic"); File(lite, "states/KEY/slot1.png").setLastModified(2_100_000_000_000)
        val z = backupOf(lite, "st.zip")
        put(full, "states/KEY/slot1.state", "full-state"); File(full, "states/KEY/slot1.state").setLastModified(2_000_000_000_000)
        z.inputStream().use { BackupArchive.restore(it, full, keepNewer = true) }
        assertEquals("full-state", File(full, "states/KEY/slot1.state").readText())
    }

    @Test fun anOrphanPictureNeverKeepsOutAState() {
        val lite = phone("s5"); val full = phone("s6")
        put(lite, "states/KEY/slot2.state", "lite-state"); File(lite, "states/KEY/slot2.state").setLastModified(1_000_000_000_000)
        val z = backupOf(lite, "orph.zip")
        put(full, "states/KEY/slot2.png", "old-pic"); File(full, "states/KEY/slot2.png").setLastModified(2_000_000_000_000)
        z.inputStream().use { BackupArchive.restore(it, full, keepNewer = true) }
        assertEquals("lite-state", File(full, "states/KEY/slot2.state").readText())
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
