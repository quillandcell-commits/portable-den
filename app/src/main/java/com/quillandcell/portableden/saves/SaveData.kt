package com.quillandcell.portableden.saves

import com.quillandcell.portableden.disc.GameFiles
import java.io.File
import java.io.InputStream
import java.io.OutputStream
import java.util.zip.ZipEntry
import java.util.zip.ZipOutputStream

/**
 * The games' own saves, in the console's standard layout (SAVEDATA/<save folder>/PARAM.SFO + data),
 * so they can move to and from a real memory stick or another emulator.
 */
object SaveData {
    /**
     * "PSP/SAVEDATA/ABCD12345DATA00/DATA.BIN" -> "ABCD12345DATA00/DATA.BIN"; null if it isn't part of a save.
     * Everything inside a SAVEDATA folder counts. Without one, the save folder is known by its name.
     */
    fun relativePath(path: String): String? {
        val parts = path.replace('\\', '/').split('/').filter { it.isNotEmpty() && it != "." }
        if (parts.any { it == ".." || it.startsWith(".") || it == "__MACOSX" }) return null
        val root = parts.indexOfLast { it.equals("SAVEDATA", ignoreCase = true) }
        val save = if (root >= 0) root + 1 else parts.dropLast(1).indexOfLast { SAVE_FOLDER.matches(it) }
        if (save < 0 || save >= parts.size - 1) return null
        return parts.drop(save).joinToString("/")
    }

    /** Save folders start with the game's disc ID (four letters, five digits); homebrew uses other names. */
    private val SAVE_FOLDER = Regex("""[A-Z]{4}\d{5}[\w\-]*""", RegexOption.IGNORE_CASE)

    fun write(filesDir: File, relative: String, input: InputStream) {
        val target = File(GameFiles.saveDataDir(filesDir), relative)
        target.parentFile?.mkdirs()
        val tmp = File(target.path + ".tmp")
        tmp.outputStream().use { input.copyTo(it) }
        if (!tmp.renameTo(target)) { target.delete(); tmp.renameTo(target) }
    }

    /** @return number of save folders written. [discId]: only that game's saves. */
    fun exportZip(out: OutputStream, filesDir: File, discId: String? = null): Int {
        val base = GameFiles.saveDataDir(filesDir)
        val folders = base.listFiles { f -> f.isDirectory && (discId == null || f.name.startsWith(discId)) }.orEmpty().sortedBy { it.name }
        ZipOutputStream(out.buffered()).use { zip ->
            for (folder in folders) folder.walkTopDown().filter { it.isFile && !it.name.endsWith(".tmp") }.forEach { f ->
                zip.putNextEntry(ZipEntry("PSP/SAVEDATA/${f.relativeTo(base).invariantSeparatorsPath}").apply { time = f.lastModified() })
                f.inputStream().use { it.copyTo(zip) }
                zip.closeEntry()
            }
        }
        return folders.size
    }
}
