package com.quillandcell.portableden.emu

import org.junit.Assert.*
import org.junit.Test

class CoreOptionsTest {
    /** Extracted from the core's own libretro_core_options.h. */
    private val core = javaClass.getResource("/core-options.txt")!!.readText().lines().filter { '=' in it }
        .associate { it.substringBefore('=') to it.substringAfter('=').split('|') }

    private fun check(options: Map<String, String>) {
        for ((k, v) in options) assertTrue("$k=$v isn't something the core knows", core[k]?.contains(v) == true)
    }

    @Test fun everyChoiceExistsInTheCore() {
        for (s in CoreSettings.ALL) check(s.choices.associate { s.key to it.first }.also { require(s.choices.map { c -> c.first }.toSet().size == s.choices.size) })
        for (s in CoreSettings.ALL) for ((v, _) in s.choices) check(mapOf(s.key to v))
        check(CoreSettings.FIXED)
        for (p in GraphicsPreset.entries) for (f in CoreSettings.UPSCALE_CHOICES)
            check(CoreSettings.build(p, f, emptyMap(), emptyMap(), texturePacks = true, cheats = true))
    }

    @Test fun gameBeatsDefaultsBeatsPreset() {
        val k = "ppsspp_frameskip"
        fun value(defaults: Map<String, String>, game: Map<String, String>) =
            CoreSettings.build(GraphicsPreset.PERFORMANCE, null, defaults, game, false, false)[k]
        assertEquals("2", value(emptyMap(), emptyMap()))
        assertEquals("3", value(mapOf(k to "3"), emptyMap()))
        assertEquals("disabled", value(mapOf(k to "3"), mapOf(k to "disabled")))
    }

    @Test fun savedSettingsSurviveAndRubbishDoesNot() {
        val v = mapOf("ppsspp_frameskip" to "1", "ppsspp_language" to "Chinese Simplified")
        assertEquals(v, CoreSettings.decode(CoreSettings.encode(v)))
        assertEquals(emptyMap<String, String>(), CoreSettings.decode("nonsense;ppsspp_frameskip=99;=;ppsspp_nope=1"))
    }

    @Test fun onlySomeChangesNeedARestart() {
        val a = CoreSettings.build(GraphicsPreset.HD, 2, emptyMap(), emptyMap(), false, false)
        assertFalse(CoreSettings.restartNeeded(a, a + ("ppsspp_internal_resolution" to "1440x816") + ("ppsspp_frameskip" to "1")))
        assertTrue(CoreSettings.restartNeeded(a, a + ("ppsspp_cpu_core" to "Interpreter")))
    }

    @Test fun cheats() {
        val ok = CheatCodes.parse("_L 0x20123456 0x0000270F\n20ABCDEF 00000001 # note\n") as CheatCodes.Result.Ok
        assertEquals("0x20123456 0x0000270F\n0x20ABCDEF 0x00000001", ok.code)
        assertTrue(CheatCodes.parse("8033B177 0020") is CheatCodes.Result.Error)
        val db = "_S AAAA-00001\n_G One\n_C0 Lives\n_L 0x20000001 0x00000009\n_S AAAA-00002\n_G Two\n_C1 Speed\n_L 0x20000002 0x00000001\n_L 0x20000003 0x00000001\n_C0 Broken\n_L zzz"
        assertEquals(listOf("Lives"), CheatCodes.fromFile(db.lineSequence(), "AAAA00001").map { it.name })
        assertEquals(2, CheatCodes.fromFile(db.lineSequence(), "AAAA00002").single().code.lines().size)
        assertTrue(CheatCodes.fromFile(db.lineSequence(), "AAAA00003").isEmpty())
    }
}
