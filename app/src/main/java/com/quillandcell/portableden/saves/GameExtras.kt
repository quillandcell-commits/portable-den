package com.quillandcell.portableden.saves

import android.net.Uri
import com.quillandcell.portableden.data.AppDatabase
import com.quillandcell.portableden.data.Cheat
import com.quillandcell.portableden.data.ControllerLayout
import com.quillandcell.portableden.data.ControllerProfile
import com.quillandcell.portableden.data.GameSettings
import com.quillandcell.portableden.emu.GraphicsPreset
import org.json.JSONArray
import org.json.JSONObject
import java.io.File

/**
 * What the player set for single games and controllers, as one text file inside a backup: names,
 * favourites, covers, graphics and button settings, cheats. Games are known by their save key. On a new
 * phone the backup is often restored before the games are added, so what doesn't match yet waits in a
 * file and is applied when the game turns up.
 */
class GameExtras(private val db: AppDatabase, private val filesDir: File) {
    private val waiting = File(filesDir, "restore-waiting.json")

    suspend fun export(): String {
        val games = JSONObject()
        for (g in db.games().observeLibraryOnce()) {
            val s = db.gameSettings().get(g.id)
            val cheats = db.cheats().forGame(g.id)
            val cover = g.customArtUri?.let(Uri::parse)?.takeIf { it.scheme == "file" }?.lastPathSegment
            // Two copies of one game share an entry: start from what the first one had.
            val entry = games.optJSONObject(g.saveKey) ?: JSONObject()
            games.put(g.saveKey, entry.apply {
                put("title", g.displayTitle)
                put("favourite", g.isFavorite || optBoolean("favourite"))
                cover?.let { put("cover", it) }
                s?.graphicsPreset?.let { put("graphics", it.name) }
                s?.upscaleFactor?.let { put("resolution", it) }
                s?.coreOptions?.let { put("options", it) }
                s?.buttonMap?.let { put("buttons", it) }
                s?.overrides?.let { put("game_settings", it) }
                if (cheats.isNotEmpty()) put("cheats", JSONArray(cheats.map { c ->
                    JSONObject().put("name", c.name).put("code", c.code).put("on", c.enabled)
                }))
            })
        }
        val pads = JSONArray(db.controllerProfiles().observeAllOnce().filter { !it.isBuiltIn && it.deviceDescriptor != null }.map { p ->
            JSONObject().put("name", p.name).put("device", p.deviceDescriptor).put("map", p.mappingJson).put("deadzone", p.stickDeadzone.toDouble())
        })
        return JSONObject().put("games", games).put("controllers", pads).toString()
    }

    suspend fun restore(text: String) {
        val all = runCatching { JSONObject(text) }.getOrNull() ?: return
        val pads = all.optJSONArray("controllers") ?: JSONArray()
        for (i in 0 until pads.length()) runCatching {
            val p = pads.getJSONObject(i)
            val dao = db.controllerProfiles()
            val old = dao.forDevice(p.getString("device"))
            val zone = p.optDouble("deadzone", 0.15).toFloat()
            dao.upsert(old?.copy(mappingJson = p.getString("map"), stickDeadzone = zone) ?: ControllerProfile(
                name = p.getString("name"), layout = ControllerLayout.MODERN_GAMEPAD, isBuiltIn = false,
                deviceDescriptor = p.getString("device"), mappingJson = p.getString("map"), stickDeadzone = zone,
            ))
        }
        all.optJSONObject("games")?.let { waiting.writeText(it.toString()); applyWaiting() }
    }

    /** Gives newly found games the settings a restored backup had for them. */
    suspend fun applyWaiting() {
        if (!waiting.isFile) return
        val games = runCatching { JSONObject(waiting.readText()) }.getOrNull() ?: run { waiting.delete(); return }
        for (key in games.keys().asSequence().toList()) {
            val found = db.games().bySaveKey(key)
            if (found.isEmpty()) continue
            val j = games.optJSONObject(key)
            if (j != null) for (g in found) runCatching { apply(g.id, j) }
            games.remove(key)
        }
        if (games.length() == 0) waiting.delete() else waiting.writeText(games.toString())
    }

    private suspend fun apply(id: Long, j: JSONObject) {
        fun text(name: String) = if (j.has(name)) j.optString(name).ifEmpty { null } else null
        text("title")?.let { db.games().rename(id, it) }
        db.games().setFavorite(id, j.optBoolean("favourite"))
        text("cover")?.takeIf { '/' !in it && '\\' !in it }?.let { File(filesDir, "covers/$it") }?.takeIf { it.isFile }
            ?.let { db.games().setCustomArt(id, Uri.fromFile(it).toString()) }
        val s = db.gameSettings().get(id) ?: GameSettings(id)
        db.gameSettings().upsert(s.copy(
            graphicsPreset = text("graphics")?.let { n -> GraphicsPreset.entries.firstOrNull { it.name == n } },
            upscaleFactor = j.optInt("resolution").takeIf { it in 1..6 },
            coreOptions = text("options"), buttonMap = text("buttons"), overrides = text("game_settings"),
        ))
        val have = db.cheats().forGame(id).map { it.code }.toSet()
        val cheats = j.optJSONArray("cheats") ?: return
        for (i in 0 until cheats.length()) {
            val c = cheats.optJSONObject(i) ?: continue
            val code = c.optString("code")
            if (code.isNotEmpty() && code !in have) db.cheats().upsert(Cheat(gameId = id, name = c.optString("name"), code = code, enabled = c.optBoolean("on")))
        }
    }
}
