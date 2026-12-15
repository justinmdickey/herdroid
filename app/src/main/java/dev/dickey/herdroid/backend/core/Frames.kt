package dev.dickey.herdroid.backend.core

import dev.dickey.herdroid.backend.ByteLink
import dev.dickey.herdroid.backend.LinkLost

/** Framed-mode frame kinds of herdr-core (schema README, "Framed mode"). */
object FrameKind {
    const val DATA = 0
    const val CREDIT = 1
    const val CLOSE = 2
    const val RESIZE = 3
    const val FOCUS = 4
    const val FACTS = 5
    const val AUTOMATIC_INPUT = 6
    const val SIZE_CONTROL = 7
}

class Frame(val channel: Int, val kind: Int, val payload: ByteArray)

/** `[channel u32 LE][kind u8][len u32 LE][payload]`. Pure, so tests pin the exact bytes. */
object Frames {
    const val MAX_PAYLOAD = 16 * 1024 * 1024
    const val HEADER = 9

    fun encode(channel: Int, kind: Int, payload: ByteArray = ByteArray(0)): ByteArray {
        val out = ByteArray(HEADER + payload.size)
        u32(out, 0, channel.toLong())
        out[4] = kind.toByte()
        u32(out, 5, payload.size.toLong())
        payload.copyInto(out, HEADER)
        return out
    }

    /** RESIZE payload: u16 LE cols, u16 LE rows. */
    fun resizePayload(cols: Int, rows: Int): ByteArray {
        val b = ByteArray(4)
        b[0] = cols.toByte(); b[1] = (cols shr 8).toByte(); b[2] = rows.toByte(); b[3] = (rows shr 8).toByte()
        return b
    }

    /** CREDIT payload: u32 LE bytes consumed. */
    fun creditPayload(bytes: Int): ByteArray = ByteArray(4).also { u32(it, 0, bytes.toLong()) }

    fun focusPayload(gained: Boolean): ByteArray = byteArrayOf(if (gained) 1 else 0)

    private fun u32(b: ByteArray, at: Int, v: Long) {
        b[at] = v.toByte(); b[at + 1] = (v shr 8).toByte(); b[at + 2] = (v shr 16).toByte(); b[at + 3] = (v shr 24).toByte()
    }

    fun readU32(b: ByteArray, at: Int): Long =
        (b[at].toLong() and 0xff) or ((b[at + 1].toLong() and 0xff) shl 8) or ((b[at + 2].toLong() and 0xff) shl 16) or ((b[at + 3].toLong() and 0xff) shl 24)
}

/** Reads one JSON line (plain mode, until the framed switch) and then frames off the same byte stream without losing bytes in between. */
class FrameInput(private val link: ByteLink) {
    private val buf = ByteArray(16 * 1024)
    private var pos = 0
    private var lim = 0

    private suspend fun fill(): Boolean {
        while (true) {
            val n = link.read(buf)
            if (n < 0) return false
            if (n > 0) { pos = 0; lim = n; return true }
        }
    }

    suspend fun readLine(): String? {
        val line = java.io.ByteArrayOutputStream()
        while (true) {
            if (pos == lim && !fill()) return if (line.size() == 0) null else line.toString(Charsets.UTF_8)
            val b = buf[pos++]
            if (b == '\n'.code.toByte()) return line.toString(Charsets.UTF_8).trimEnd('\r')
            line.write(b.toInt())
        }
    }

    private suspend fun readExactly(n: Int, atFrameStart: Boolean): ByteArray? {
        val out = ByteArray(n)
        var got = 0
        while (got < n) {
            if (pos == lim && !fill()) {
                if (got == 0 && atFrameStart) return null
                throw LinkLost("connection closed in the middle of a frame")
            }
            val take = minOf(n - got, lim - pos)
            buf.copyInto(out, got, pos, pos + take)
            pos += take; got += take
        }
        return out
    }

    /** The next frame, or null when the stream ended between frames. */
    suspend fun readFrame(): Frame? {
        val h = readExactly(Frames.HEADER, true) ?: return null
        val len = Frames.readU32(h, 5)
        if (len > Frames.MAX_PAYLOAD) throw LinkLost("oversized frame ($len bytes)")
        val payload = if (len == 0L) ByteArray(0) else readExactly(len.toInt(), false)!!
        return Frame(Frames.readU32(h, 0).toInt(), h[4].toInt() and 0xff, payload)
    }
}
