package dev.dickey.herdroid.backend

import dev.dickey.herdroid.ssh.ShellQuote
import java.io.File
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

    /**
     * Where `sh` is bash (Arch, Fedora, Nix) reading the first line of a native binary printed "warning: command substitution: ignored null byte
     * in input" on stderr, and the SSH exec reader turns any stderr at the end into a failed command: every agent vanished from New session.
     */
    @Test fun `a native binary on a machine where sh is bash gives no stderr and is still found`() {
        val bash = listOf("/bin/bash", "/usr/bin/bash").map(::File).firstOrNull { it.canExecute() }
        org.junit.Assume.assumeTrue("needs bash", bash != null)
        val (_, home, env) = fakeHost()
        val local = File(home, ".local/bin").apply { mkdirs() }
        File(local, "claude").apply { writeBytes(byteArrayOf(0x7f, 'E'.code.toByte(), 'L'.code.toByte(), 'F'.code.toByte(), 2, 1, 1, 0, 0, 0, 0, 0, 10, 1, 2, 3)); setExecutable(true) }
        val shDir = File(home.parentFile, "sh-is-bash").apply { mkdirs() }
        java.nio.file.Files.createSymbolicLink(File(shDir, "sh").toPath(), bash!!.toPath())
        val pb = ProcessBuilder(bash.path, "-c", HostProbe.command(listOf("claude", "nope")))
        pb.environment().clear(); pb.environment().putAll(env + ("PATH" to shDir.absolutePath + ":/usr/bin:/bin"))
        val p = pb.start()
        val out = p.inputStream.bufferedReader().readLines(); val err = p.errorStream.bufferedReader().readText(); p.waitFor()
        assertEquals("stderr must stay empty", "", err)
        assertEquals(listOf("claude"), HostProbe.parse(out).commands)
    }

    @Test fun `a login shell that hangs does not hang the probe past its timeout`() {
        val (_, home, env) = fakeHost()
        val hang = java.io.File(home.parentFile, "hang").apply { writeText("#!/bin/sh\nsleep 30\n"); setExecutable(true) }
        val t0 = System.nanoTime()
        val lines = run(HostProbe.command(listOf("sh")), env + ("SHELL" to hang.absolutePath))
        assertTrue("took ${(System.nanoTime() - t0) / 1_000_000} ms", (System.nanoTime() - t0) < 12_000_000_000L)
        assertEquals(listOf("sh"), HostProbe.parse(lines).commands)
    }

    @Test fun `every command Herdr's program list can start is probed, and no wrapper ever is`() {
        // "agent" is Cursor's second name: looking for both would offer Cursor twice.
        for (c in Programs.runCommands() - "agent") assertTrue(c, c in HostProbe.KNOWN)
        // The launchers that only start another program (sudo, env, node ...) are not agents: nothing offers them.
        assertTrue(HostProbe.KNOWN.none { Programs.isInterpreter(it) })
        assertTrue("sudo" !in HostProbe.KNOWN)
        assertTrue("agent" !in HostProbe.KNOWN); assertTrue("cursor-agent" in HostProbe.KNOWN); assertTrue("pig" in HostProbe.KNOWN); assertTrue("dsh-tui" in HostProbe.KNOWN)
    }

    @Test fun `the probe stays one shell command whatever the list`() {
        val cmd = HostProbe.command()
        assertTrue(cmd.startsWith("sh -c '"))
        for (c in Programs.runCommands() - "agent") assertTrue(c, ShellQuote.word(c) in cmd)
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

    private fun script(dir: java.io.File, name: String, body: String) = java.io.File(dir, name).apply { writeText(body); setExecutable(true) }

    @Test fun `a script whose interpreter is gone is not offered, but working ones are`() {
        val (bin, home, env) = fakeHost()
        script(bin, "good-env-tool", "#!/usr/bin/env sh\nexit 0\n")
        script(bin, "good-abs-tool", "#!/bin/sh\nexit 0\n")
        script(bin, "env-flag-tool", "#!/usr/bin/env -S sh -e\nexit 0\n")
        script(bin, "gone-abs-tool", "#!/home/nobody/venv/bin/python\nprint(1)\n")
        script(bin, "gone-env-tool", "#!/usr/bin/env no-such-runtime-xyz\n")
        script(bin, "crlf-tool", "#!/bin/sh\r\nexit 0\n")
        java.io.File(bin, "not-exec-tool").apply { writeText("#!/bin/sh\n") }
        java.io.File(bin, "dir-tool").mkdirs()
        val names = listOf("good-env-tool", "good-abs-tool", "env-flag-tool", "gone-abs-tool", "gone-env-tool", "crlf-tool", "not-exec-tool", "dir-tool")
        val probe = HostProbe.parse(run(HostProbe.command(names), env))
        assertEquals(listOf("good-env-tool", "good-abs-tool", "env-flag-tool", "crlf-tool"), probe.commands)
        assertEquals(java.io.File(bin, "good-env-tool").absolutePath, probe.paths["good-env-tool"])
        assertEquals(home.absolutePath, probe.home)
    }

    @Test fun `a program found only through its interpreter that lives in the login-only directory is offered`() {
        val (bin, _, env) = fakeHost()
        script(bin, "my-runtime", "#!/bin/sh\nexit 0\n")
        script(bin, "pi", "#!/usr/bin/env my-runtime\n")
        assertEquals(listOf("pi"), HostProbe.parse(run(HostProbe.command(listOf("pi")), env)).commands)
    }

    @Test fun `an offered program starts with exactly the command the app launches`() {
        val (bin, _, env) = fakeHost()
        script(bin, "my-runtime", "#!/bin/sh\necho started\n")
        script(bin, "pi", "#!/usr/bin/env my-runtime\n")
        val probe = HostProbe.parse(run(HostProbe.command(listOf("pi")), env))
        val argv = NewSessionForm(text = "pi").spec(probe.copy(commands = listOf("pi"))).let { s ->
            StartCommand.argv((s.what as StartWhat.Program).argv, s.path, s.exe)
        }
        // Launch env = the bare non-login one: only `env PATH=... /abs/tool` can find the runtime.
        val pb = ProcessBuilder(argv).redirectErrorStream(true)
        pb.environment().clear(); pb.environment().put("PATH", "/usr/bin:/bin")
        val p = pb.start(); val out = p.inputStream.bufferedReader().readText(); p.waitFor()
        assertEquals(0, p.exitValue()); assertEquals("started\n", out)
    }
}
