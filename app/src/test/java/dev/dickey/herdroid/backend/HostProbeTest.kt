package dev.dickey.herdroid.backend

import org.junit.Assert.assertEquals
import org.junit.Test

class HostProbeTest {
    @Test fun `parses the home folder and the commands found`() {
        val p = HostProbe.parse(listOf("home=/home/me", "cmd=claude", "cmd=pi", "noise", ""))
        assertEquals(HostProbe("/home/me", listOf("claude", "pi")), p)
    }

    @Test fun `empty or garbled output is an empty probe, not a crash`() {
        assertEquals(HostProbe(), HostProbe.parse(emptyList()))
        assertEquals(HostProbe(), HostProbe.parse(listOf("bash: sh: not found")))
        assertEquals("", HostProbe.parse(listOf("home=")).home)
    }

    @Test fun `the real command run by a real shell finds what is installed and the home folder`() {
        val cmd = HostProbe.command(listOf("sh", "definitely-not-installed-xyz"))
        val p = ProcessBuilder("sh", "-c", cmd).redirectErrorStream(true).start()
        val lines = p.inputStream.bufferedReader().readLines(); p.waitFor()
        val probe = HostProbe.parse(lines)
        assertEquals(listOf("sh"), probe.commands)
        assertEquals(System.getenv("HOME").orEmpty(), probe.home)
    }
}
