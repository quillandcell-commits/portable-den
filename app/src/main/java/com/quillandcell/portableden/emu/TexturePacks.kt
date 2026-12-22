package com.quillandcell.portableden.emu

import com.quillandcell.portableden.disc.GameFiles
import java.io.File

/**
 * Texture packs live where the core looks for them, one folder per game named after its disc ID:
 * PSP/TEXTURES/<disc ID>/textures.ini plus pictures (.png, .zim, .dds, .basis, .ktx2), or the same
 * inside one textures.zip. Packs are the player's own files; nothing is downloaded.
 */
object TexturePacks {
    fun root(filesDir: File) = File(GameFiles.memoryStick(filesDir), "PSP/TEXTURES")

    /**
     * Where one entry of an imported pack goes, or null if it must be skipped: absolute paths,
     * "..", hidden/system junk (__MACOSX, .DS_Store, Thumbs.db) and anything that would land
     * outside the texture folder.
     */
    fun targetFor(root: File, relativePath: String): File? {
        val clean = relativePath.replace('\\', '/').trimStart('/')
        if (clean.isEmpty() || clean.endsWith("/")) return null
        val parts = clean.split('/')
        if (parts.any { it.isEmpty() || it == "." || it == ".." || it == "__MACOSX" || it.startsWith(".") }) return null
        if (parts.last().equals("Thumbs.db", ignoreCase = true)) return null
        val target = File(root, clean).canonicalFile
        val base = root.canonicalFile.path + File.separator
        return target.takeIf { it.path.startsWith(base) }
    }

    /** An import is unpacked here first: a pack is only installed once all of it has arrived. */
    fun staging(filesDir: File) = File(root(filesDir), ".import-${System.nanoTime()}").apply { mkdirs() }

    /** Moves a finished import into place (or drops it if [complete] is false). @return true if it is installed. */
    fun finish(filesDir: File, staged: File, complete: Boolean): Boolean = try {
        complete && staged.walkTopDown().filter { it.isFile }.toList().all { f ->
            val to = File(root(filesDir), f.relativeTo(staged).path)
            to.parentFile?.mkdirs()
            if (to.isDirectory) to.deleteRecursively()
            f.renameTo(to) || runCatching { f.copyTo(to, overwrite = true) }.isSuccess
        }
    } finally {
        staged.deleteRecursively()
    }

    data class Pack(val name: String, val bytes: Long, val files: Int)

    /** Installed packs: one folder per game. */
    fun list(filesDir: File): List<Pack> =
        root(filesDir).listFiles().orEmpty().filter { !it.name.startsWith(".") }.map { f ->
            if (f.isDirectory) {
                val all = f.walkTopDown().filter { it.isFile }.toList()
                Pack(f.name, all.sumOf { it.length() }, all.size)
            } else {
                Pack(f.name, f.length(), 1)
            }
        }.sortedBy { it.name.lowercase() }

    fun delete(filesDir: File, name: String): Boolean {
        val f = targetFor(root(filesDir), name) ?: return false
        return f.deleteRecursively()
    }

    fun hasFor(filesDir: File, discId: String): Boolean = discId.isNotEmpty() && !File(root(filesDir), discId).list().isNullOrEmpty()

    /**
     * Where a file from an imported pack goes: under the disc ID found in its path, or [fallbackId]
     * (the game the player picked) when the pack doesn't say.
     */
    fun placeIn(path: String, fallbackId: String?): String? {
        val parts = path.replace('\\', '/').split('/').filter { it.isNotEmpty() }
        val at = parts.indexOfFirst { DISC_ID.matches(it) }
        if (at >= 0 && at < parts.size - 1) return parts.drop(at).joinToString("/")
        val id = fallbackId?.takeIf { DISC_ID.matches(it) } ?: return null
        return "$id/" + parts.joinToString("/")
    }

    private val DISC_ID = Regex("""[A-Z]{4}\d{5}""")
}
