package com.quillandcell.portableden.bridge

/** Reads sectors out of a .chd disc (libdendisc.so), for titles and icons in the library. */
class ChdDisc private constructor(private var handle: Long) : AutoCloseable {
    fun read(pos: Long, out: ByteArray, len: Int): Int = if (handle == 0L) -1 else nativeRead(handle, pos, out, len)

    override fun close() {
        if (handle != 0L) nativeClose(handle)
        handle = 0L
    }

    companion object {
        private val available by lazy { runCatching { System.loadLibrary("dendisc") }.isSuccess }

        /** @return null if [fd] isn't a readable .chd. The descriptor stays the caller's to close. */
        fun open(fd: Int): ChdDisc? {
            if (!available) return null
            val h = nativeOpen(fd)
            return if (h == 0L) null else ChdDisc(h)
        }

        @JvmStatic private external fun nativeOpen(fd: Int): Long
        @JvmStatic private external fun nativeRead(handle: Long, pos: Long, out: ByteArray, len: Int): Int
        @JvmStatic private external fun nativeClose(handle: Long)
    }
}
