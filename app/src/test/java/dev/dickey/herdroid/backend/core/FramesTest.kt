package dev.dickey.herdroid.backend.core

import dev.dickey.herdroid.backend.LinkLost
import dev.dickey.herdroid.testing.MemoryByteLink
import kotlinx.coroutines.runBlocking
import org.junit.Assert.assertArrayEquals
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Assert.fail
import org.junit.Test

class FramesTest {
    @Test fun `frame header is channel u32 LE, kind u8, length u32 LE`() {
        val b = Frames.encode(0x01020304, FrameKind.DATA, byteArrayOf(9, 8))
        assertArrayEquals(byteArrayOf(4, 3, 2, 1, 0, 2, 0, 0, 0, 9, 8), b)
    }

    @Test fun `resize payload is u16 LE cols then rows`() {
        assertArrayEquals(byteArrayOf(0x2c, 0x01, 0x28, 0x00), Frames.resizePayload(300, 40))
        assertArrayEquals(byteArrayOf(0x32, 0x00, 0x18, 0x00), Frames.resizePayload(50, 24))
        val f = Frames.encode(7, FrameKind.RESIZE, Frames.resizePayload(80, 24))
        assertEquals(FrameKind.RESIZE, f[4].toInt())
        assertEquals(4, Frames.readU32(f, 5).toInt())
    }

    @Test fun `credit payload is the byte count as u32 LE and focus is one byte`() {
        assertArrayEquals(byteArrayOf(0x00, 0x01, 0, 0), Frames.creditPayload(256))
        assertArrayEquals(byteArrayOf(1), Frames.focusPayload(true))
        assertArrayEquals(byteArrayOf(0), Frames.focusPayload(false))
    }

    @Test fun `reads a line then frames even when the bytes arrive one at a time`() = runBlocking {
        val p = MemoryByteLink()
        val all = "{\"ok\":1}\n".toByteArray() + Frames.encode(5, FrameKind.DATA, "héllo".toByteArray()) + Frames.encode(5, FrameKind.CLOSE, ByteArray(0))
        all.forEach { p.serverWrite(byteArrayOf(it)) }
        p.closeFromServer()
        val inp = FrameInput(p.client)
        assertEquals("{\"ok\":1}", inp.readLine())
        val f = inp.readFrame()!!
        assertEquals(5, f.channel); assertEquals("héllo", f.payload.toString(Charsets.UTF_8))
        assertEquals(FrameKind.CLOSE, inp.readFrame()!!.kind)
        assertNull(inp.readFrame())
    }

    @Test fun `a stream cut inside a frame is a lost link`() = runBlocking {
        val p = MemoryByteLink()
        p.serverWrite(Frames.encode(5, FrameKind.DATA, ByteArray(10)).copyOf(12)); p.closeFromServer()
        try { FrameInput(p.client).readFrame(); fail() } catch (e: LinkLost) { }
    }

    @Test fun `an absurd length is refused rather than allocated`() = runBlocking {
        val p = MemoryByteLink()
        p.serverWrite(byteArrayOf(1, 0, 0, 0, 0, -1, -1, -1, 127))
        try { FrameInput(p.client).readFrame(); fail() } catch (e: LinkLost) { }
    }
}
