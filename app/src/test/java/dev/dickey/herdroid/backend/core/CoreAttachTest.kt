package dev.dickey.herdroid.backend.core

import dev.dickey.herdroid.backend.LinkLost
import dev.dickey.herdroid.backend.RpcFailure
import dev.dickey.herdroid.backend.Unsupported
import dev.dickey.herdroid.testing.FakeCoreServer
import dev.dickey.herdroid.testing.eventually
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.async
import kotlinx.coroutines.cancelAndJoin
import kotlinx.coroutines.channels.Channel
import kotlinx.coroutines.launch
import kotlinx.coroutines.runBlocking
import kotlinx.coroutines.withTimeout
import kotlinx.serialization.json.int
import kotlinx.serialization.json.jsonObject
import kotlinx.serialization.json.jsonPrimitive
import kotlinx.serialization.json.boolean
import org.junit.After
import org.junit.Assert.assertArrayEquals
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Assert.fail
import org.junit.Test

class CoreAttachTest {
    private val scope = CoroutineScope(SupervisorJob() + Dispatchers.Default)
    private val server = FakeCoreServer(scope)
    @After fun tearDown() { scope.coroutineContext[kotlinx.coroutines.Job]!!.cancel() }

    private val backend get() = CoreBackend("m1", server.opener, byteOpener = server.byteOpener)

    @Test fun `a server that does not confirm framed mode is unsupported`() = runBlocking {
        server.helloFramed = false
        try { backend.attach("t1", 80, 24); fail("expected Unsupported") } catch (e: Unsupported) { }
    }

    @Test fun `hello asks for framed mode then attach carries terminal and the viewer size`() = runBlocking {
        val s = backend.attach("t1", 62, 31)
        val hello = CoreJson.parseToJsonElement(server.framedLines.single()).jsonObject
        assertEquals("hello", hello["method"]!!.jsonPrimitive.content)
        assertTrue(hello["params"]!!.jsonObject["framed"]!!.jsonPrimitive.boolean)
        assertEquals(1, hello["params"]!!.jsonObject["generation"]!!.jsonPrimitive.int)
        val (method, p) = server.calls.single { it.first == "terminal.attach" }
        assertEquals("terminal.attach", method)
        assertEquals("t1", p["terminal"]!!.jsonPrimitive.content)
        assertEquals(62, p["cols"]!!.jsonPrimitive.int); assertEquals(31, p["rows"]!!.jsonPrimitive.int)
        // Without history the phone's scrollback holds only what streamed since attaching: dragging up found nothing (#30).
        assertEquals(2000, p["history"]!!.jsonPrimitive.int)
        s.close()
    }

    @Test fun `first paint then live bytes arrive, each acknowledged with credit`() = runBlocking {
        val s = backend.attach("t1", 80, 24)
        val got = Channel<ByteArray>(Channel.UNLIMITED)
        val job = scope.launch { s.output.collect { got.send(it) } }
        assertEquals("PAINT", String(withTimeout(3000) { got.receive() }))
        server.byteLinks.single().serverWrite(Frames.encode(7, FrameKind.DATA, "live \u001b[31mred".toByteArray()))
        assertEquals("live \u001b[31mred", String(withTimeout(3000) { got.receive() }))
        eventually(what = "credit frames") { server.frames.count { it.kind == FrameKind.CREDIT } == 2 }
        val credits = server.frames.filter { it.kind == FrameKind.CREDIT }
        assertEquals(listOf(5L, 13L), credits.map { Frames.readU32(it.payload, 0) })
        assertTrue(credits.all { it.channel == 7 })
        job.cancelAndJoin()
    }

    @Test fun `typed bytes go out as DATA on the stream channel and resize as RESIZE`() = runBlocking {
        val s = backend.attach("t1", 80, 24)
        s.write("ls\r".toByteArray())
        s.write(byteArrayOf(0x1b))
        s.resize(50, 30)
        eventually(what = "frames") { server.frames.any { it.kind == FrameKind.RESIZE } }
        val onStream = server.frames.filter { it.channel == 7 }
        assertEquals(FrameKind.FOCUS, onStream.first().kind) // claims the grid first
        val data = onStream.filter { it.kind == FrameKind.DATA }
        assertEquals(listOf("ls\r", "\u001b"), data.map { String(it.payload) })
        assertArrayEquals(byteArrayOf(50, 0, 30, 0), onStream.single { it.kind == FrameKind.RESIZE }.payload)
        s.close()
    }

    @Test fun `server CLOSE ends the output and reports why`() = runBlocking {
        val s = backend.attach("t1", 80, 24)
        val job = scope.launch { s.output.collect { } }
        server.byteLinks.single().serverWrite(Frames.encode(7, FrameKind.CLOSE, """{"reason":"exited","exit_code":0,"signal":null}""".toByteArray()))
        withTimeout(3000) { job.join() }
        assertEquals("exited", s.endReason)
        assertTrue(server.byteLinks.single().closed)
    }

    @Test fun `close detaches with a CLOSE frame then closes the link`() = runBlocking {
        val s = backend.attach("t1", 80, 24)
        val job = scope.launch { s.output.collect { } }
        s.close()
        withTimeout(3000) { job.join() }
        eventually(what = "link closed") { server.byteLinks.single().closed }
        assertTrue(server.frames.any { it.kind == FrameKind.CLOSE && it.channel == 7 })
        assertNull(s.endReason)
    }

    @Test fun `cancelling the collector closes the stream even though the read ignores cancellation`() = runBlocking {
        val s = backend.attach("t1", 80, 24)
        val job = scope.launch { s.output.collect { } }
        eventually(what = "collecting") { server.frames.any { it.kind == FrameKind.CREDIT } }
        val link = server.byteLinks.single()
        assertFalse(link.closed)
        withTimeout(3000) { job.cancelAndJoin() }
        assertTrue(link.closed)
    }

    @Test fun `cancelling while the attach reply is pending closes the link`() = runBlocking {
        server.stallAttach = true
        val job = scope.async { runCatching { backend.attach("t1", 80, 24) } }
        eventually(what = "attach request sent") { server.calls.any { it.first == "terminal.attach" } }
        val link = server.byteLinks.single()
        assertFalse(link.closed)
        withTimeout(3000) { job.cancelAndJoin() }
        assertTrue(link.closed)
    }

    @Test fun `a terminal that never answers the attach ends with a clear message instead of waiting for ever`() = runBlocking {
        server.stallAttach = true
        val r = runCatching { CoreAttach.open(server.byteOpener, "t1", 80, 24, replyTimeoutMs = 300) }
        val e = r.exceptionOrNull()
        assertTrue("got $e", e is RpcFailure && e.kind == "attach_timeout")
        assertTrue(server.byteLinks.single().closed)
    }

    @Test fun `an unknown terminal is a plain error and the link is closed`() = runBlocking {
        server.attachError = "not_found"
        try { backend.attach("nope", 80, 24); fail() } catch (e: RpcFailure) { assertEquals("not_found", e.kind) }
        assertTrue(server.byteLinks.single().closed)
    }

    @Test fun `a server that refuses the handshake is unsupported`() = runBlocking {
        server.refuseHello = "unsupported_generation"
        try { backend.attach("t1", 80, 24); fail() } catch (e: Unsupported) { }
        assertTrue(server.byteLinks.single().closed)
    }

    @Test fun `a link that drops mid-stream surfaces as LinkLost`() = runBlocking {
        val s = backend.attach("t1", 80, 24)
        val r = scope.async { runCatching { s.output.collect { } }.exceptionOrNull() }
        eventually(what = "attached") { server.frames.any { it.kind == FrameKind.CREDIT } }
        server.byteLinks.single().serverWrite(Frames.encode(7, FrameKind.DATA, ByteArray(3)).copyOf(5)) // cut inside a frame
        server.byteLinks.single().closeFromServer()
        assertTrue(withTimeout(3000) { r.await() } is LinkLost)
    }

    @Test fun `without a byte opener there is no live terminal`() = runBlocking {
        val b = CoreBackend("m1", server.opener)
        assertFalse(b.canAttach)
        try { b.attach("t1", 80, 24); fail() } catch (e: Unsupported) { }
        assertTrue(backend.canAttach)
    }
}
