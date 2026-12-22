package com.quillandcell.portableden.disc

import java.io.IOException
import java.util.zip.CRC32

/** How a game is stored on disk. Persisted by name in Room. */
enum class GameContainer(val label: String) { ISO("ISO"), CSO("CSO"), ZSO("ZSO"), CHD("CHD"), PBP("PBP"), ELF("Homebrew") }

/** What the library knows about a file after looking inside it. */
class DiscInfo(
    val container: GameContainer,
    /** Title stored in the file ("" if none). */
    val title: String,
    /** e.g. "ABCD12345", or "" for homebrew (its built-in IDs are shared placeholders). */
    val discId: String,
    val version: String,
    /** The game's own PNG icon, or null. */
    val icon: ByteArray?,
    val homebrew: Boolean,
    /** Tells apart files that carry no title or ID of their own ("" when they do). */
    val fingerprint: String = "",
)

/** PARAM.SFO: the small key/value table every game carries. */
object ParamSfo {
    fun parse(b: ByteArray): Map<String, String> {
        if (b.size < 20 || le32(b, 0) != 0x46535000) return emptyMap()
        val keys = le32(b, 8); val data = le32(b, 12); val n = le32(b, 16)
        if (n !in 0..256) return emptyMap()
        val out = LinkedHashMap<String, String>()
        for (i in 0 until n) {
            val e = 20 + i * 16
            if (e + 16 > b.size) break
            val k = keys + le16(b, e); val type = le16(b, e + 2); val len = le32(b, e + 4); val d = data + le32(b, e + 12)
            if (k !in b.indices || d !in b.indices || len < 0 || len > b.size - d) continue
            var kEnd = k
            while (kEnd < b.size && b[kEnd] != 0.toByte()) kEnd++
            val key = String(b, k, kEnd - k, Charsets.UTF_8)
            out[key] = if (type == 0x0404) (if (len >= 4) le32(b, d).toString() else "")
            else String(b, d, len, Charsets.UTF_8).substringBefore('\u0000')
        }
        return out
    }
}

/** Just enough ISO 9660 to find a file by path. */
object Iso9660 {
    private const val SECTOR = 2048

    fun file(disc: DiscReader, path: String, maxBytes: Int): ByteArray? {
        val pvd = disc.bytes(16L * SECTOR, SECTOR)
        if (String(pvd, 1, 5, Charsets.ISO_8859_1) != "CD001") return null
        var lba = u32(pvd, 156 + 2); var len = le32(pvd, 156 + 10); var isDir = true
        for (name in path.split('/')) {
            if (!isDir || len !in 1..(4 shl 20)) return null
            val dir = ByteArray(len)
            if (disc.read(lba * SECTOR, dir) != len) return null
            var o = 0; var found = false
            while (o < len) {
                val rec = dir[o].toInt() and 0xFF
                if (rec == 0) { o = (o / SECTOR + 1) * SECTOR; continue } // records never cross a sector
                if (o + rec > len || rec < 34) break
                val nameLen = dir[o + 32].toInt() and 0xFF
                if (33 + nameLen <= rec) {
                    val entry = String(dir, o + 33, nameLen, Charsets.ISO_8859_1).substringBefore(';')
                    if (entry.equals(name, ignoreCase = true)) {
                        lba = u32(dir, o + 2); len = le32(dir, o + 10); isDir = dir[o + 25].toInt() and 2 != 0
                        found = true; break
                    }
                }
                o += rec
            }
            if (!found) return null
        }
        if (isDir || len < 0 || len > maxBytes) return null
        return disc.bytes(lba * SECTOR, len)
    }
}

/** Recognises a game from its contents. Reads a few KB, never the whole disc. */
object DiscProbe {
    val EXTENSIONS = setOf("iso", "cso", "zso", "chd", "pbp", "elf", "prx")
    private const val MAX_ICON = 1 shl 20
    private val SAMPLE_IDS = setOf("UCJS10041", "NPUG80000")
    private val PRODUCT_CODE = Regex("""[UN][A-Z]{3}\d{5}""")
    private val PNG = byteArrayOf(0x89.toByte(), 0x50, 0x4E, 0x47)

    fun isCandidate(fileName: String): Boolean =
        !fileName.startsWith(".") && fileName.substringAfterLast('.', "").lowercase() in EXTENSIONS

    /** @return null if [file] isn't something the core can play. [chd] opens a .chd (needs native code). */
    fun probe(file: DiscReader, chd: () -> DiscReader? = { null }): DiscInfo? {
        // Damaged files can hold any number anywhere: whatever that trips over means "not a game".
        val info = try { look(file, chd) } catch (_: RuntimeException) { null } ?: return null
        if (info.discId.isNotEmpty() || info.title.isNotEmpty()) return info
        val start = ByteArray(minOf(file.size, 64L * 1024).toInt())
        val n = file.read(0, start)
        val crc = CRC32().apply { update(start, 0, n) }.value
        return DiscInfo(info.container, "", "", info.version, info.icon, info.homebrew, "%08x-%d".format(crc, file.size))
    }

    private fun look(file: DiscReader, chd: () -> DiscReader?): DiscInfo? {
        if (file.size < 64) return null
        val head = file.bytes(0, 8)
        val magic = String(head, 0, 4, Charsets.ISO_8859_1)
        return when {
            magic == "CISO" -> runCatching { disc(CsoReader(file), GameContainer.CSO) }.getOrNull()
            magic == "ZISO" -> runCatching { disc(CsoReader(file), GameContainer.ZSO) }.getOrNull()
            String(head, Charsets.ISO_8859_1) == "MComprHD" -> chd()?.use { r -> runCatching { disc(r, GameContainer.CHD) }.getOrNull() }
            le32(head, 0) == 0x50425000 -> pbp(file)
            magic == "\u007FELF" -> DiscInfo(GameContainer.ELF, "", "", "", null, homebrew = true)
            magic == "~PSP" -> DiscInfo(GameContainer.ELF, "", "", "", null, homebrew = true)
            else -> disc(file, GameContainer.ISO)
        }
    }

    private fun disc(d: DiscReader, container: GameContainer): DiscInfo? {
        if (d.size < 17 * 2048) return null
        val sfo = try { Iso9660.file(d, "PSP_GAME/PARAM.SFO", 64 * 1024) } catch (_: IOException) { null } ?: return null
        val icon = runCatching { Iso9660.file(d, "PSP_GAME/ICON0.PNG", MAX_ICON) }.getOrNull()
        return info(container, ParamSfo.parse(sfo), icon)
    }

    private fun pbp(f: DiscReader): DiscInfo? {
        val h = f.bytes(0, 40)
        val sfoAt = u32(h, 8); val iconAt = u32(h, 12); val pmfAt = u32(h, 16)
        if (sfoAt < 40 || iconAt < sfoAt || pmfAt < iconAt || pmfAt > f.size) return null
        val sfo = if (iconAt - sfoAt in 20..65536) f.bytes(sfoAt, (iconAt - sfoAt).toInt()) else ByteArray(0)
        val icon = if (pmfAt - iconAt in 8..MAX_ICON) f.bytes(iconAt, (pmfAt - iconAt).toInt()) else null
        val values = ParamSfo.parse(sfo)
        // "ME" = a repackaged game of the older console, which needs the real firmware: not playable here.
        if (values["CATEGORY"] == "ME") return null
        return info(GameContainer.PBP, values, icon)
    }

    private fun info(container: GameContainer, v: Map<String, String>, icon: ByteArray?): DiscInfo {
        val category = v["CATEGORY"].orEmpty()
        val id = v["DISC_ID"].orEmpty().uppercase().filter { it.isLetterOrDigit() }
        // "MG" (memory stick game) is what homebrew uses, nearly always with the toolchain's sample ID. Some
        // downloaded games use it too, with a real product code.
        val homebrew = id.length != 9 || id in SAMPLE_IDS || (category == "MG" && !PRODUCT_CODE.matches(id))
        return DiscInfo(
            container, v["TITLE"].orEmpty().replace('\n', ' ').trim(), if (homebrew) "" else id,
            v["DISC_VERSION"].orEmpty(), icon?.takeIf { it.size > 8 && it.copyOf(4).contentEquals(PNG) }, homebrew,
        )
    }

    /** Names a game's saves, states, icon and settings. Stable when the file moves or is converted. */
    fun saveKey(info: DiscInfo, fileName: String, parentFolder: String): String {
        if (info.discId.isNotEmpty()) return info.discId
        val seed = info.title.ifEmpty { info.fingerprint }.ifEmpty { if (fileName.equals("EBOOT.PBP", true)) parentFolder else fileName }
        return "HB-%08X".format(CRC32().apply { update(seed.lowercase().toByteArray()) }.value)
    }
}

/** Turns "Some Game (USA) (v1.01).iso" into "Some Game". */
object GameTitles {
    private val tags = Regex("""\s*[\(\[][^\)\]]*[\)\]]""")

    /** The title inside the file is the best one; EBOOT.PBP falls back to its folder's name. */
    fun pick(info: DiscInfo, fileName: String, parentFolder: String): String {
        if (info.title.length >= 2) return info.title.filter { it != '™' && it != '®' }.replace(Regex("\\s+"), " ").trim()
        val base = (if (fileName.equals("EBOOT.PBP", true)) parentFolder else fileName.substringBeforeLast('.')).ifEmpty { fileName }
        return base.replace(tags, "").replace('_', ' ').replace(Regex("\\s+"), " ").trim().ifEmpty { base }
    }
}

enum class Region(val label: String, val badge: String) {
    USA("USA", "USA"), EUROPE("Europe", "EUR"), JAPAN("Japan", "JPN"), ASIA("Asia", "ASIA"), KOREA("Korea", "KOR"), UNKNOWN("", "");

    companion object {
        /** Third letter of the disc ID. */
        fun fromDiscId(id: String) = when (id.getOrNull(2)) {
            'U' -> USA; 'E' -> EUROPE; 'J' -> JAPAN; 'A', 'H' -> ASIA; 'K' -> KOREA; else -> UNKNOWN
        }
    }
}
