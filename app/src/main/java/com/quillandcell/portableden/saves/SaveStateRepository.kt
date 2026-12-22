package com.quillandcell.portableden.saves

import android.content.Context
import android.graphics.Bitmap
import com.quillandcell.portableden.bridge.NativeBridge
import com.quillandcell.portableden.data.AppDatabase
import com.quillandcell.portableden.data.Game
import com.quillandcell.portableden.data.SaveStateSlot
import java.io.File

/**
 * Save states for the running game. Files are the source of truth (see [SaveSlots]); Room
 * keeps a row per slot for the library to query. Call from a background dispatcher: a state
 * is ~40 MB before compression and the native calls block until the emulation thread has finished.
 */
class SaveStateRepository(context: Context, private val db: AppDatabase) {
    private val filesDir = context.filesDir

    fun has(game: Game, slot: Int) = SaveSlots.stateFile(filesDir, game.saveKey, slot).exists()

    fun list(game: Game): List<SaveSlots.Info> = SaveSlots.list(filesDir, game.saveKey)

    @Synchronized
    fun save(game: Game, slot: Int): Boolean {
        val state = SaveSlots.stateFile(filesDir, game.saveKey, slot)
        state.parentFile?.mkdirs()
        if (!NativeBridge.saveState(state.absolutePath)) return false
        val thumb = SaveSlots.thumbFile(filesDir, game.saveKey, slot)
        runCatching { NativeBridge.captureFrame()?.let { writeThumbnail(it.argb, it.width, it.height, thumb) } }
        return true
    }

    /**
     * The Recovery slot is written while playing, so a crash mid-write must never leave a broken
     * file behind: write next to it, then swap it in.
     */
    @Synchronized
    fun saveRecovery(game: Game): Boolean {
        val state = SaveSlots.stateFile(filesDir, game.saveKey, SaveSlots.RECOVERY)
        state.parentFile?.mkdirs()
        val tmp = File(state.path + ".tmp")
        if (!NativeBridge.saveState(tmp.absolutePath)) { tmp.delete(); return false }
        if (!tmp.renameTo(state)) { state.delete(); if (!tmp.renameTo(state)) return false }
        val thumb = SaveSlots.thumbFile(filesDir, game.saveKey, SaveSlots.RECOVERY)
        runCatching { NativeBridge.captureFrame()?.let { writeThumbnail(it.argb, it.width, it.height, thumb) } }
        return true
    }

    /** Room bookkeeping, kept separate so callers can run it as a suspend function. */
    suspend fun record(game: Game, slot: Int) {
        val dao = db.saveStates()
        val existing = dao.get(game.id, slot)
        val thumb = SaveSlots.thumbFile(filesDir, game.saveKey, slot)
        dao.upsert(
            SaveStateSlot(
                id = existing?.id ?: 0,
                gameId = game.id,
                slot = slot,
                statePath = SaveSlots.stateFile(filesDir, game.saveKey, slot).absolutePath,
                thumbnailPath = thumb.takeIf { it.exists() }?.absolutePath,
                createdAt = System.currentTimeMillis(),
                coreVersion = runCatching { NativeBridge.coreName() }.getOrDefault(""),
            ),
        )
    }

    fun load(game: Game, slot: Int): Boolean {
        val state = SaveSlots.stateFile(filesDir, game.saveKey, slot)
        return state.exists() && NativeBridge.loadState(state.absolutePath)
    }

    suspend fun delete(game: Game, slot: Int) {
        SaveSlots.stateFile(filesDir, game.saveKey, slot).delete()
        SaveSlots.thumbFile(filesDir, game.saveKey, slot).delete()
        db.saveStates().delete(game.id, slot)
    }

    private fun writeThumbnail(argb: IntArray, w: Int, h: Int, out: File) {
        val full = Bitmap.createBitmap(argb, w, h, Bitmap.Config.ARGB_8888)
        val scaled = Bitmap.createScaledBitmap(full, 480, 272, true)
        val tmp = File(out.path + ".tmp")
        tmp.outputStream().use { scaled.compress(Bitmap.CompressFormat.PNG, 100, it) }
        tmp.renameTo(out)
        if (scaled !== full) scaled.recycle()
        full.recycle()
    }
}
