package com.quillandcell.portableden.bridge

import android.view.Surface

/**
 * Thin Kotlin face of libpocketbridge.so. One emulation session per process (libretro cores
 * are process-global), so the emulator screen runs in its own `:emu` process and simply
 * exits when the player leaves. All calls are thread-safe; the heavy work happens on the
 * native emulation thread.
 */
object NativeBridge {
    /** Shared-object name of the core built by :pspcore. */
    const val CORE_LIBRARY = "libpspcore.so"

    @Volatile private var loaded = false

    fun ensureLoaded() {
        if (loaded) return
        synchronized(this) {
            if (loaded) return
            System.loadLibrary("c++_shared")
            System.loadLibrary("pspcore") // core first, so dlopen() finds it
            System.loadLibrary("pocketbridge")
            loaded = true
        }
    }

    /** @return null on success, otherwise an error message. */
    fun start(systemDir: String, saveDir: String): String? {
        ensureLoaded()
        return nativeStart(CORE_LIBRARY, systemDir, saveDir)
    }

    fun stop() {
        if (loaded) nativeStop()
    }

    /**
     * Starts the game at [path] (a real path, or one from [SafVfs]) and waits until it has booted.
     * @return null on success, otherwise an error message.
     */
    fun loadGame(path: String): String? = nativeLoadGame(path)

    fun setOption(key: String, value: String) = nativeSetOption(key, value)
    fun setOptions(options: Map<String, String>) = options.forEach { (k, v) -> nativeSetOption(k, v) }
    fun setSurface(surface: Surface?) = nativeSetSurface(surface)
    fun setPaused(paused: Boolean) = nativeSetPaused(paused)
    /** The game window changed size: draw the paused picture again to fit it. */
    fun redraw() = nativeRedraw()
    fun reset() = nativeReset()

    /** 1 = normal speed; 2-8 = fast-forward (audio is muted while fast-forwarding). */
    fun setFastForward(speed: Int) = nativeSetFastForward(speed)

    /** [buttons] uses RetroPad bit positions (see [RetroPad]); axes are -32768..32767. */
    fun setInput(port: Int, buttons: Int, lx: Int, ly: Int, rx: Int, ry: Int) =
        nativeSetInput(port, buttons, lx, ly, rx, ry)

    fun saveState(path: String): Boolean = nativeSaveState(path)
    fun loadState(path: String): Boolean = nativeLoadState(path)
    /** Keep a rewind snapshot every [intervalMs] of play (0 = off). */
    fun setRewind(intervalMs: Int) = nativeSetRewind(intervalMs)

    /** One snapshot back. @return snapshots left, 0 at the oldest, -1 if there are none. */
    fun rewindStep(): Int = nativeRewindStep()

    /** 0 = fit, 1 = stretch, 2 = zoom, 3 = whole pixels. */
    fun setScaleMode(mode: Int) = nativeSetScaleMode(mode)
    fun rumble(port: Int): Int = nativeGetRumble(port)
    fun coreName(): String = nativeCoreName()

    /** See ScreenFilter. Display only: thumbnails and screenshots stay clean. */
    fun setScreenFilter(filter: Int) = nativeSetScreenFilter(filter)

    /** Game volume, 0..1 (on top of the phone's media volume). Kept across games. */
    fun setVolume(volume: Float) { if (loaded) nativeSetVolume(volume) }

    /** The cheat file for this game changed: read it again. */
    fun reloadCheats(): Boolean = nativeReloadCheats()

    /** True after a graphics driver reset: only a fresh process can draw again. */
    fun contextLost(): Boolean = nativeContextLost()

    fun stats(): EmuStats = EmuStats.from(nativeGetStats())

    /** Latest frame as ARGB pixels (top row first), or null before the first frame. */
    fun captureFrame(): CapturedFrame? {
        val raw = nativeCaptureFrame() ?: return null
        val w = raw[0]
        val h = raw[1]
        return CapturedFrame(w, h, raw.copyOfRange(2, 2 + w * h))
    }

    @JvmStatic private external fun nativeStart(coreLib: String, systemDir: String, saveDir: String): String?
    @JvmStatic private external fun nativeStop()
    @JvmStatic private external fun nativeLoadGame(path: String): String?
    @JvmStatic private external fun nativeSetOption(key: String, value: String)
    @JvmStatic private external fun nativeSetSurface(surface: Surface?)
    @JvmStatic private external fun nativeSetPaused(paused: Boolean)
    @JvmStatic private external fun nativeRedraw()
    @JvmStatic private external fun nativeReset()
    @JvmStatic private external fun nativeSetFastForward(speed: Int)
    @JvmStatic private external fun nativeSetInput(port: Int, buttons: Int, lx: Int, ly: Int, rx: Int, ry: Int)
    @JvmStatic private external fun nativeSaveState(path: String): Boolean
    @JvmStatic private external fun nativeLoadState(path: String): Boolean
    @JvmStatic private external fun nativeSetRewind(intervalMs: Int)
    @JvmStatic private external fun nativeRewindStep(): Int
    @JvmStatic private external fun nativeSetScaleMode(mode: Int)
    @JvmStatic private external fun nativeReloadCheats(): Boolean
    @JvmStatic private external fun nativeContextLost(): Boolean
    @JvmStatic private external fun nativeCaptureFrame(): IntArray?
    @JvmStatic private external fun nativeGetStats(): LongArray
    @JvmStatic private external fun nativeGetRumble(port: Int): Int
    @JvmStatic private external fun nativeCoreName(): String
    @JvmStatic private external fun nativeSetScreenFilter(filter: Int)
    @JvmStatic private external fun nativeSetVolume(volume: Float)
}

data class CapturedFrame(val width: Int, val height: Int, val argb: IntArray) {
    fun pixel(x: Int, y: Int): Int = argb[y * width + x]
    override fun equals(other: Any?) = this === other
    override fun hashCode() = System.identityHashCode(this)
}

data class EmuStats(
    val framesRun: Long,
    val videoFrames: Long,
    val hardwareFrames: Long,
    val softwareFrames: Long,
    val dupeFrames: Long,
    val audioFrames: Long,
    val audioNonSilentFrames: Long,
    val width: Int,
    val height: Int,
) {
    companion object {
        fun from(a: LongArray) = EmuStats(a[0], a[1], a[2], a[3], a[4], a[5], a[6], a[7].toInt(), a[8].toInt())
    }
}
