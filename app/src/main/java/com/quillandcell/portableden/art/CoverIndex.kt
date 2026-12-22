package com.quillandcell.portableden.art

import java.text.Normalizer

/**
 * Which box art picture belongs to which game: the names in the libretro-thumbnails collection, paired
 * with disc IDs from the Redump list in libretro-database (assets/covers.tsv, made by tools/covers).
 *
 * The disc ID is written inside every disc and is the same in .iso, .cso, .zso, .chd and .pbp copies, so it
 * identifies the exact release without reading a gigabyte to hash it. The name is the fallback.
 */
class CoverIndex(lines: Sequence<String>) {
    private class Entry(val name: String, val words: List<String>, val region: String)

    private val entries = ArrayList<Entry>()
    private val byId = HashMap<String, String>()
    private val byTitle = HashMap<String, MutableList<Entry>>()

    init {
        for (line in lines) {
            val name = line.substringBefore('\t')
            if (name.isBlank()) continue
            val e = Entry(name, words(name), REGION.find(name)?.groupValues?.get(1).orEmpty())
            entries += e
            byTitle.getOrPut(e.words.joinToString("")) { mutableListOf() } += e
            line.substringAfter('\t', "").split(',').filter { it.isNotBlank() }.forEach { byId.putIfAbsent(it, name) }
        }
    }

    /** @param titles names to try in order (file name without extension, title inside the disc). */
    fun find(discId: String, titles: List<String>): String? {
        val id = discId.uppercase().filter { it.isLetterOrDigit() }
        byId[id]?.let { return it }
        val home = when (id.getOrNull(2)) { 'U' -> "USA"; 'E' -> "Europe"; 'J' -> "Japan"; 'K' -> "Korea"; 'A' -> "Asia"; else -> "" }
        for (t in titles) {
            val key = words(t).joinToString("")
            if (key.length < 2) continue
            val hits = byTitle[key] ?: continue
            // Same region as the disc (or as written in the file name) first, then the usual order.
            val want = REGION.find(t)?.groupValues?.get(1) ?: home
            return hits.minWith(compareBy({ it.region != want }, { ORDER.indexOf(it.region).let { i -> if (i < 0) 99 else i } }, { it.name.length })).name
        }
        return null
    }

    /** For "Find cover…": pictures whose name has every word typed. */
    fun search(query: String, limit: Int = 60): List<String> {
        val q = words(query)
        if (q.isEmpty()) return emptyList()
        return entries.filter { e -> q.all { w -> e.words.any { it.startsWith(w) } } }
            .sortedWith(compareBy({ it.words.size }, { it.name })).take(limit).map { it.name }
    }

    companion object {
        private val REGION = Regex("""\((USA|Europe|Japan|Korea|Asia|World)""")
        private val ORDER = listOf("USA", "World", "Europe", "Japan", "Asia", "Korea")
        private val BRACKETS = Regex("""\([^)]*\)|\[[^]]*]""")
        private val ACCENTS = Regex("""\p{M}+""")
        private val SKIP = setOf("the", "and")

        private const val BASE = "https://raw.githubusercontent.com/libretro-thumbnails/Sony_-_PlayStation_Portable/master/Named_Boxarts/"

        fun address(name: String): String = BASE + java.net.URLEncoder.encode("$name.png", "UTF-8").replace("+", "%20")

        /** "Tale of Two Discs, The (USA) [v1.01]" -> [tale, of, two, discs] */
        fun words(name: String): List<String> =
            ACCENTS.replace(Normalizer.normalize(BRACKETS.replace(name, " "), Normalizer.Form.NFKD), "").lowercase()
                .replace("'", "").replace("’", "").split(Regex("""[^\p{L}\p{N}]+""")).filter { it.isNotEmpty() && it !in SKIP }

        fun plainTitle(title: String): String = BRACKETS.replace(title, " ").replace(Regex("""[_\s]+"""), " ").trim()
    }
}
