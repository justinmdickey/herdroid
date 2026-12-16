package dev.dickey.herdroid.backend

import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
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

    /** A fake host: `pi` exists only in a directory that the user's login shell adds to PATH, like ~/.npm-global/bin. */
    private fun fakeHost(): Triple<java.io.File, java.io.File, Map<String, String>> {
        val root = java.nio.file.Files.createTempDirectory("probe").toFile()
        val home = java.io.File(root, "home").apply { mkdirs() }
        val bin = java.io.File(root, "login-only-bin").apply { mkdirs() }
        java.io.File(bin, "pi").apply { writeText("#!/bin/sh\nexit 0\n"); setExecutable(true) }
        val shell = java.io.File(root, "loginshell").apply { writeText("#!/bin/sh\necho \"${bin.absolutePath}:/usr/bin:/bin\"\n"); setExecutable(true) }
        return Triple(bin, home, mapOf("HOME" to home.absolutePath, "SHELL" to shell.absolutePath, "PATH" to "/usr/bin:/bin"))
    }

    private fun run(cmd: String, env: Map<String, String>): List<String> {
        val pb = ProcessBuilder("sh", "-c", cmd).redirectErrorStream(true)
        pb.environment().clear(); pb.environment().putAll(env)
        val p = pb.start(); val lines = p.inputStream.bufferedReader().readLines(); p.waitFor(); return lines
    }

    @Test fun `a program only on the login shell PATH is found, with its absolute path and that PATH`() {
        val (bin, home, env) = fakeHost()
        // The control: the plain non-login PATH does not have it, which is what the old probe saw.
        assertEquals(emptyList<String>(), run("command -v pi", env).filter { it.isNotBlank() })
        val probe = HostProbe.parse(run(HostProbe.command(listOf("pi", "nope")), env))
        assertEquals(listOf("pi"), probe.commands)
        assertEquals(java.io.File(bin, "pi").absolutePath, probe.paths["pi"])
        assertEquals(home.absolutePath, probe.home)
        assertTrue(probe.path.startsWith(home.absolutePath + "/.local/bin:") && probe.path.contains(bin.absolutePath))
    }

    @Test fun `a login shell that hangs does not hang the probe past its timeout`() {
        val (_, home, env) = fakeHost()
        val hang = java.io.File(home.parentFile, "hang").apply { writeText("#!/bin/sh\nsleep 30\n"); setExecutable(true) }
        val t0 = System.nanoTime()
        val lines = run(HostProbe.command(listOf("sh")), env + ("SHELL" to hang.absolutePath))
        assertTrue("took ${(System.nanoTime() - t0) / 1_000_000} ms", (System.nanoTime() - t0) < 12_000_000_000L)
        assertEquals(listOf("sh"), HostProbe.parse(lines).commands)
    }

    @Test fun `the form hands the probed executable and path to the start`() {
        val probe = HostProbe("/home/me", listOf("pi"), mapOf("pi" to "/home/me/.npm-global/bin/pi"), "/home/me/.npm-global/bin:/usr/bin")
        val spec = NewSessionForm("pi", "").spec(probe)
        assertEquals(StartWhat.Program(listOf("pi")), spec.what)
        assertEquals("/home/me/.npm-global/bin/pi", spec.exe)
        assertEquals("/home/me/.npm-global/bin:/usr/bin", spec.path)
    }

    @Test fun `a failed start with the program's own message is shown as is`() {
        assertEquals("It exited with code 1.", NewSessionForm.describe(RpcFailure("start_failed", "It exited with code 1.")))
    }
}
