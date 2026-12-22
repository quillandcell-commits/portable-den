package com.quillandcell.portableden.emu

import java.io.File

/**
 * CWCheat codes as players paste them: one "0xXXXXXXXX 0xYYYYYYYY" per line, with or without the
 * leading "_L" and "0x". A whole cheat file (cheat.db, or one game's .ini) can be imported too.
 */
object CheatCodes {
    const val MAX_LINES = 512
    private val LINE = Regex("""^(?:_L\s*)?(?:0x)?([0-9A-Fa-f]{8})\s+(?:0x)?([0-9A-Fa-f]{8})$""", RegexOption.IGNORE_CASE)

    sealed interface Result {
        /** Cleaned-up code, one "0xXXXXXXXX 0xYYYYYYYY" per line. */
        data class Ok(val code: String, val lines: Int) : Result
        data class Error(val message: String) : Result
    }

    fun parse(text: String): Result {
        val lines = text.lines().map { it.substringBefore('#').substringBefore("//").trim() }
            .filter { it.isNotEmpty() && !it.startsWith("_S") && !it.startsWith("_G") && !it.startsWith("_C") }
        if (lines.isEmpty()) return Result.Error("Enter at least one code line, like 0x20123456 0x0000270F.")
        if (lines.size > MAX_LINES) return Result.Error("That's more than $MAX_LINES lines. Split it into several cheats.")
        val out = ArrayList<String>(lines.size)
        lines.forEachIndexed { i, line ->
            val m = LINE.matchEntire(line)
                ?: return Result.Error("Line ${i + 1} (“${line.take(28)}”) isn't a code. Each line needs two 8-digit numbers, like 0x20123456 0x0000270F.")
            out += "0x${m.groupValues[1].uppercase()} 0x${m.groupValues[2].uppercase()}"
        }
        return Result.Ok(out.joinToString("\n"), out.size)
    }

    data class Imported(val name: String, val code: String)

    /** The cheats for [discId] in a cheat file. A file for a single game may leave the ID out. */
    fun fromFile(lines: Sequence<String>, discId: String): List<Imported> {
        val out = mutableListOf<Imported>()
        var mine = true
        var name: String? = null
        val code = StringBuilder()
        fun flush() {
            val n = name
            if (n != null && code.isNotEmpty()) (parse(code.toString()) as? Result.Ok)?.let { out += Imported(n.ifBlank { "Cheat ${out.size + 1}" }.take(60), it.code) }
            name = null; code.setLength(0)
        }
        for (raw in lines) {
            val l = raw.trim().trimStart('\uFEFF')
            when {
                l.startsWith("_S") -> { flush(); mine = l.drop(2).filter { it.isLetterOrDigit() }.equals(discId, ignoreCase = true) }
                !mine -> Unit
                l.startsWith("_C") -> { flush(); name = l.drop(3).trim() }
                l.startsWith("_L") -> code.append(l).append('\n')
            }
            if (out.size >= 1000) break
        }
        flush()
        return out
    }

    /** Writes the file the core reads for this game (only the cheats that are on). */
    fun writeFile(memoryStick: File, discId: String, cheats: List<Pair<String, String>>) {
        val f = File(memoryStick, "PSP/Cheats/$discId.ini")
        f.parentFile?.mkdirs()
        f.writeText(buildString {
            append("_S ").append(discId).append('\n')
            for ((name, code) in cheats) {
                append("_C1 ").append(name.replace('\n', ' ')).append('\n')
                code.lines().forEach { append("_L ").append(it).append('\n') }
            }
        })
    }
}
