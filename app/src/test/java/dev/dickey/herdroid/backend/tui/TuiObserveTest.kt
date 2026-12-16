package dev.dickey.herdroid.backend.tui

import dev.dickey.herdroid.backend.PtyOpener
import dev.dickey.herdroid.testing.MemoryByteLink
import dev.dickey.herdroid.testing.eventually
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.flow.collect
import kotlinx.coroutines.launch
import kotlinx.coroutines.runBlocking
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test
import java.util.Base64
import java.util.Collections

class TuiObserveTest {
    private val scope = CoroutineScope(SupervisorJob() + Dispatchers.Default)
    @After fun tearDown() { scope.coroutineContext[kotlinx.coroutines.Job]!!.cancel() }

    private val links = Collections.synchronizedList(mutableListOf<MemoryByteLink>())
    private val commands = Collections.synchronizedList(mutableListOf<String>())
    private val opener = PtyOpener { cmd, _, _ -> commands += cmd; MemoryByteLink().also { links += it }.client }

    private fun frame(text: String) = ("""{"bytes":"${Base64.getEncoder().encodeToString(text.toByteArray())}","encoding":"ansi","full":true,"height":20,"seq":1,"type":"terminal.frame","width":50}""" + "\n").toByteArray()

    @Test fun `the command watches the pane at the phone's size and takes no ownership`() {
        val c = TuiObserve.command("w1:p2", 50, 20)
        assertTrue(c, c.contains("terminal session observe w1:p2 --cols 50 --rows 20"))
        assertTrue(!c.contains("takeover") && !c.contains("attach"))
    }

    @Test fun `a target that is not a plain id is refused before anything runs`() {
        val e = runCatching { TuiObserve.command("w1:p1; rm -rf /", 50, 20) }.exceptionOrNull()
        assertTrue(e is dev.dickey.herdroid.backend.Unsupported)
    }

    @Test fun `frames are decoded, a frame split across reads is joined, typing is ignored`() = runBlocking {
        val s = TuiObserve.open(opener, "w1:p1", 50, 20)
        val got = Collections.synchronizedList(mutableListOf<String>())
        scope.launch { s.output.collect { got += String(it) } }
        eventually(what = "opened") { links.size == 1 }
        val f = frame("hello \u001b[1mworld")
        links[0].serverWrite(f.copyOfRange(0, 30)); links[0].serverWrite(f.copyOfRange(30, f.size))
        eventually(what = "frame") { got == listOf("hello \u001b[1mworld") }
        s.write("rm -rf /\n".toByteArray())
        assertEquals(0, links[0].written.size())
        s.close()
    }

    @Test fun `a resize starts a new observer at the new size, and the pane is never resized`() = runBlocking {
        val s = TuiObserve.open(opener, "w1:p1", 50, 20)
        scope.launch { s.output.collect { } }
        eventually { links.size == 1 }
        s.resize(50, 12)
        eventually(what = "second observer") { links.size == 2 }
        assertTrue(commands[1].contains("--cols 50 --rows 12"))
        assertTrue(links.all { it.resizes.isEmpty() })
        s.close()
    }

    @Test fun `a closed record ends the stream with its reason`() = runBlocking {
        val s = TuiObserve.open(opener, "w1:p1", 50, 20)
        var done = false
        scope.launch { s.output.collect { }; done = true }
        eventually { links.size == 1 }
        links[0].serverWrite("""{"reason":"terminal target w1:p1 not found","type":"terminal.closed"}
""".toByteArray())
        eventually(what = "end") { done }
        assertEquals("terminal target w1:p1 not found", s.endReason)
    }
}
