package dev.dickey.herdroid.ssh

import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotEquals
import org.junit.Assert.assertTrue
import org.junit.Test
import java.io.File
import java.util.concurrent.CountDownLatch
import java.util.concurrent.TimeUnit
import java.util.concurrent.atomic.AtomicReference

/**
 * Issue #59: closing a JSch channel on the Android main thread corrupted the whole SSH login. JSch encrypts the CHANNEL_CLOSE
 * packet (advancing the CTR keystream), then the socket write throws NetworkOnMainThreadException, so the server never sees a
 * packet the client already counted and every later packet from any thread decrypts to garbage ("Bad packet length").
 */
class MainThreadCloseTest {
    private val saved = onMainThread
    @After fun restore() { onMainThread = saved }

    /** Runs [body] on a thread named "main" and treats exactly that thread as the main thread. */
    private fun onFakeMain(body: () -> Unit) {
        val t = Thread(body, "fake-main")
        onMainThread = { Thread.currentThread() === t }
        t.start(); t.join(5_000)
    }

    @Test fun `a close from the main thread runs on another thread`() {
        val ran = AtomicReference<Thread>()
        val done = CountDownLatch(1)
        var caller: Thread? = null
        onFakeMain { caller = Thread.currentThread(); closeOffMain { ran.set(Thread.currentThread()); done.countDown() } }
        assertTrue("the close never ran", done.await(5, TimeUnit.SECONDS))
        assertNotEquals(caller, ran.get())
    }

    @Test fun `a close from any other thread runs right there`() {
        onMainThread = { false }
        var ranOn: Thread? = null
        closeOffMain { ranOn = Thread.currentThread() }
        assertEquals(Thread.currentThread(), ranOn)
    }

    @Test fun `a failing close never reaches the caller`() {
        onMainThread = { false }
        closeOffMain { error("boom") }
        val done = CountDownLatch(1)
        onFakeMain { closeOffMain { done.countDown(); error("boom") } }
        assertTrue(done.await(5, TimeUnit.SECONDS))
    }

    /** A stream that, like JSch's CTR cipher + socket, advances its keystream before the write that may throw. */
    private class CtrWire(val isMain: () -> Boolean) {
        private var sent = 0
        private var received = 0
        var desynced = false
        fun send() {
            val key = sent++                       // encode(): the cipher has moved on
            if (isMain()) throw IllegalStateException("NetworkOnMainThreadException")   // io.put(): nothing reaches the server
            if (key != received++) desynced = true // server decrypts with its own counter
        }
    }

    @Test fun `model - a packet that fails on the main thread desyncs every later packet, routed off main it does not`() {
        val broken = CtrWire { Thread.currentThread().name == "fake-main" }
        val t = Thread({ runCatching { broken.send() } }, "fake-main"); t.start(); t.join()
        broken.send()
        assertTrue("the packet after the failed close should be garbage to the server", broken.desynced)

        val fixed = CtrWire { Thread.currentThread().name == "fake-main" }
        val done = CountDownLatch(1)
        val t2 = Thread({
            onMainThread = { Thread.currentThread().name == "fake-main" }
            closeOffMain { runCatching { fixed.send() }; done.countDown() }
        }, "fake-main"); t2.start(); t2.join()
        assertTrue(done.await(5, TimeUnit.SECONDS))
        fixed.send()
        assertFalse("routed off the main thread the stream stays in step", fixed.desynced)
    }

    /** Every close() in the ssh package that touches a JSch channel or session must go through [closeOffMain]. */
    @Test fun `no close in the ssh package disconnects JSch directly`() {
        val dir = File("src/main/java/dev/dickey/herdroid/ssh").takeIf { it.exists() } ?: File("app/src/main/java/dev/dickey/herdroid/ssh")
        val offenders = dir.listFiles { f -> f.extension == "kt" }.orEmpty().flatMap { f ->
            f.readLines().withIndex().filter { (_, l) -> l.contains("override fun close()") && l.contains("disconnect()") && !l.contains("closeOffMain") }.map { (i, _) -> "${f.name}:${i + 1}" }
        }
        assertTrue("close() disconnects JSch without closeOffMain: $offenders", offenders.isEmpty())
    }
}
