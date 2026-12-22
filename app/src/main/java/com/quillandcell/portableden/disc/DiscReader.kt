package com.quillandcell.portableden.disc

import java.io.Closeable
import java.io.IOException
import java.nio.ByteBuffer
import java.nio.channels.FileChannel
import java.util.zip.Inflater

/** Random access to the uncompressed contents of a disc image, whatever it is stored as. */
interface DiscReader : Closeable {
    val size: Long
    /** Reads up to [len] bytes at [pos]; returns how many were read (short only at the end). */
    fun read(pos: Long, out: ByteArray, len: Int = out.size): Int

    fun bytes(pos: Long, len: Int): ByteArray {
        val b = ByteArray(len)
        if (read(pos, b, len) != len) throw IOException("Unexpected end of file")
        return b
    }

    override fun close() = Unit
}

/** A plain file (.iso, .pbp, .elf). The channel stays the caller's to close. */
class RawReader(private val channel: FileChannel) : DiscReader {
    override val size: Long = channel.size()
    override fun read(pos: Long, out: ByteArray, len: Int): Int {
        val buf = ByteBuffer.wrap(out, 0, len)
        while (buf.hasRemaining()) if (channel.read(buf, pos + buf.position()) <= 0) break
        return buf.position()
    }
}

/** .cso (CISO) and .zso (ZISO): an ISO cut into blocks, each stored raw, or packed with deflate or LZ4. */
class CsoReader(private val file: DiscReader) : DiscReader {
    override val size: Long
    private val blockSize: Int
    private val shift: Int
    private val lz4: Boolean
    private var cachedBlock = -1L
    private val cache: ByteArray

    init {
        val h = file.bytes(0, 24)
        val magic = String(h, 0, 4, Charsets.ISO_8859_1)
        lz4 = magic == "ZISO"
        if (magic != "CISO" && !lz4) throw IOException("Not a CSO file")
        size = le64(h, 8)
        blockSize = le32(h, 16)
        shift = h[21].toInt() and 0xFF
        if ((h[20].toInt() and 0xFF) > 1 || shift > 16 || blockSize !in 2048..(1 shl 20) || Integer.bitCount(blockSize) != 1 ||
            size <= 0 || size / blockSize > 4_000_000
        ) throw IOException("Unsupported CSO file")
        cache = ByteArray(blockSize)
    }

    private fun load(block: Long) {
        if (block == cachedBlock) return
        cachedBlock = -1
        val entries = file.bytes(24 + block * 4, 8)
        val a = le32(entries, 0)
        val from = (a.toLong() and 0x7FFFFFFF) shl shift
        val to = (le32(entries, 4).toLong() and 0x7FFFFFFF) shl shift
        val want = minOf(blockSize.toLong(), size - block * blockSize).toInt()
        if (a < 0) { // top bit: stored raw
            if (file.read(from, cache, want) != want) throw IOException("Damaged CSO file")
        } else {
            if (to - from !in 1L..blockSize * 2L + 64) throw IOException("Damaged CSO file")
            val len = (to - from).toInt()
            val packed = ByteArray(len)
            val got = file.read(from, packed, len)
            if (lz4) {
                if (Lz4.decode(packed, got, cache, want) != want) throw IOException("Damaged ZSO file")
                cachedBlock = block
                return
            }
            val inflater = Inflater(true)
            try {
                inflater.setInput(packed, 0, got)
                var done = 0
                while (done < want) {
                    val n = inflater.inflate(cache, done, want - done)
                    if (n == 0) throw IOException("Damaged CSO file")
                    done += n
                }
            } catch (e: java.util.zip.DataFormatException) {
                throw IOException("Damaged CSO file", e)
            } finally {
                inflater.end()
            }
        }
        cachedBlock = block
    }

    override fun read(pos: Long, out: ByteArray, len: Int): Int {
        var done = 0
        while (done < len && pos + done < size) {
            val at = pos + done
            load(at / blockSize)
            val off = (at % blockSize).toInt()
            val n = minOf(blockSize - off, len - done, (size - at).coerceAtMost(Int.MAX_VALUE.toLong()).toInt())
            System.arraycopy(cache, off, out, done, n)
            done += n
        }
        return done
    }
}

/** One raw LZ4 block. Stops when [want] bytes are out: the index may round a block's length up. */
internal object Lz4 {
    fun decode(src: ByteArray, srcLen: Int, out: ByteArray, want: Int): Int {
        var i = 0; var o = 0
        fun more(start: Int): Int {
            var n = start
            if (start == 15) while (true) { if (i >= srcLen) return -1; val b = src[i++].toInt() and 0xFF; n += b; if (b != 255) break }
            return n
        }
        while (i < srcLen && o < want) {
            val token = src[i++].toInt() and 0xFF
            val lit = more(token shr 4)
            if (lit < 0 || lit > srcLen - i || lit > want - o) return -1
            System.arraycopy(src, i, out, o, lit); i += lit; o += lit
            if (o == want || i >= srcLen) break
            if (srcLen - i < 2) return -1
            val back = le16(src, i); i += 2
            if (back == 0 || back > o) return -1
            val m = more(token and 15)
            if (m < 0 || m + 4 > want - o) return -1
            repeat(m + 4) { out[o] = out[o - back]; o++ } // copies may overlap
        }
        return o
    }
}

internal fun le16(b: ByteArray, o: Int) = (b[o].toInt() and 0xFF) or ((b[o + 1].toInt() and 0xFF) shl 8)
internal fun le32(b: ByteArray, o: Int) = le16(b, o) or (le16(b, o + 2) shl 16)
internal fun u32(b: ByteArray, o: Int) = le32(b, o).toLong() and 0xFFFFFFFFL
internal fun le64(b: ByteArray, o: Int) = (le32(b, o).toLong() and 0xFFFFFFFFL) or (le32(b, o + 4).toLong() shl 32)
