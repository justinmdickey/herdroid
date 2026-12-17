package dev.dickey.herdroid.ssh

import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Test
import java.nio.file.Files
import java.nio.file.Path
import java.nio.file.StandardOpenOption

/**
 * The fallback restart command, really run with `sh` against fake `ps`, `kill`, `sleep` and `hc` programs put first on PATH.
 * The real `ps` and `kill` are never used: the herdr-core of this machine is real and in use, and this runs inside it.
 * What is asserted: the exact signals and pids sent, that the `herdr-core hold` process never gets one, and the fixed word
 * the script prints for each shape of the machine.
 */
class CoreRestartScriptTest {
    private lateinit var dir: Path
    private lateinit var bin: Path
    private lateinit var home: Path
    private lateinit var uid: String

    @Before fun setup() {
        dir = Files.createTempDirectory("herdr-restart")
        bin = Files.createDirectory(dir.resolve("bin"))
        home = Files.createDirectory(dir.resolve("home"))
        uid = ProcessBuilder("id", "-u").start().let { p ->
            val out = p.inputStream.bufferedReader().readText().trim()
            p.waitFor(); out
        }
        fake("ps", """
            n=${'$'}(cat "${'$'}D/psn" 2>/dev/null || echo 0)
            cat "${'$'}D/ps.${'$'}n" 2>/dev/null
            echo ${'$'}((n+1)) > "${'$'}D/psn"
        """)
        // Signals are only written down. The one real use: a bare pid or -0, which the script sends only to the `hc` it started itself.
        fake("fakekill", """
            printf '%s\n' "${'$'}*" >> "${'$'}D/kills"
            case "${'$'}1" in
                -0) kill -0 "${'$'}2" 2>/dev/null; exit ${'$'}? ;;
                -*) exit 0 ;;
                *) kill "${'$'}1" 2>/dev/null ;;
            esac
        """)
        fake("sleep", "exit 0")
        fake("hc", """
            printf '%s\n' "${'$'}*" >> "${'$'}D/hc"
            if [ "${'$'}1" = "server" ] && [ "${'$'}2" = "status" ]; then
                [ -f "${'$'}D/status-answers" ] && exit 0
                while :; do :; done
            fi
            exit 0
        """)
    }

    @After fun cleanup() { dir.toFile().walkBottomUp().forEach { it.delete() } }

    private fun fake(name: String, body: String) {
        val f = bin.resolve(name).toFile()
        f.writeText("#!/bin/sh\nD=\"$dir\"\n$body\n")
        f.setExecutable(true)
    }

    /** One `ps` answer per call, in order; a missing file is an empty answer (the process is gone). */
    private fun ps(vararg lines: String) = lines.forEachIndexed { i, l -> Files.writeString(dir.resolve("ps.$i"), l + "\n") }

    private fun runs(): Triple<String, String, Int> {
        val p = ProcessBuilder("sh", "-c", CoreCommand.serverRestart("fakekill"))
        p.environment()["PATH"] = "$bin:/usr/bin:/bin"
        p.environment()["HOME"] = home.toString()
        val proc = p.start()
        val out = proc.inputStream.bufferedReader().readText()
        val err = proc.errorStream.bufferedReader().readText()
        val code = proc.waitFor()
        return Triple(out, err, code)
    }

    private fun kills() = dir.resolve("kills").toFile().readLines().filter { it.isNotBlank() }
    private fun hcCalls() = dir.resolve("hc").toFile().readLines().filter { it.isNotBlank() }

    /** Every recorded signal whose target is one of [pids]: "-TERM 4242", "-KILL 4242" or a bare pid. */
    private fun sentTo(vararg pids: String) = kills().filter { l -> pids.any { l == it || l.endsWith(" $it") } }

    @Test fun `the script is one sh -c with no quote inside`() {
        val s = CoreCommand.SERVER_RESTART
        assertEquals(2, s.count { it == '\'' })
        assertTrue(s.startsWith("sh -c '") && s.endsWith("'"))
    }

    @Test fun `one core, it dies on TERM, and hold never gets a signal`() {
        ps("$uid 4242 herdr-core serve", "$uid 4300 herdr-core hold --socket /run/herdr.sock")
        val (out, err, code) = runs()
        assertEquals("killed", out.trim())
        assertEquals("", err)
        assertEquals(0, code)
        assertEquals(listOf("-TERM 4242"), sentTo("4242"))
        assertEquals(emptyList<String>(), sentTo("4300"))
        assertEquals(listOf("server status"), hcCalls())
    }

    @Test fun `a core that survives TERM is read again and then KILLed`() {
        ps(
            "$uid 4242 herdr-core serve",
            "$uid 4300 herdr-core hold --socket /run/herdr.sock",
            "$uid 4242 herdr-core serve",
            "$uid 4242 herdr-core serve",
            "$uid 4242 herdr-core serve",
            "$uid 4242 herdr-core serve",
        )
        val (out, _, _) = runs()
        assertEquals("killed", out.trim())
        assertEquals(listOf("-TERM 4242", "-KILL 4242"), sentTo("4242"))
        assertEquals(emptyList<String>(), sentTo("4300"))
    }

    @Test fun `a pid reused by another program between TERM and KILL gets no KILL`() {
        ps("$uid 4242 herdr-core serve", "$uid 4300 herdr-core hold --socket /run/herdr.sock", "$uid 4242 nano herdr-core serve")
        val (out, _, _) = runs()
        assertEquals("killed", out.trim())
        assertEquals(listOf("-TERM 4242"), sentTo("4242"))
    }

    @Test fun `no core says none and signals nothing`() {
        ps("")
        val (out, _, _) = runs()
        assertEquals("none", out.trim())
        assertEquals(emptyList<String>(), sentTo("4242"))
    }

    @Test fun `two cores say several and signal nothing`() {
        ps("$uid 4242 herdr-core serve\n$uid 4243 herdr-core serve")
        val (out, _, _) = runs()
        assertEquals("several", out.trim())
        assertEquals(emptyList<String>(), sentTo("4242", "4243"))
    }

    @Test fun `no holder says noholder and signals nothing`() {
        ps("$uid 4242 herdr-core serve", "")
        val (out, _, _) = runs()
        assertEquals("noholder", out.trim())
        assertEquals(emptyList<String>(), sentTo("4242"))
    }

    @Test fun `another user's core is not this user's`() {
        ps("${uid.toInt() + 1} 4242 herdr-core serve", "${uid.toInt() + 1} 4300 herdr-core hold --socket /x")
        val (out, _, _) = runs()
        assertEquals("none", out.trim())
    }

    @Test fun `an editor or a wrong first argument is not the core`() {
        ps("$uid 4242 vim herdr-core serve note.txt\n$uid 4243 herdr-core server\n$uid 4244 serve")
        val (out, _, _) = runs()
        assertEquals("none", out.trim())
    }

    @Test fun `a core that answers the status gets the normal restart instead`() {
        Files.writeString(dir.resolve("status-answers"), "")
        ps("$uid 4242 herdr-core serve", "$uid 4300 herdr-core hold --socket /x")
        val (out, _, _) = runs()
        assertEquals("restarted", out.trim())
        assertEquals(listOf("server status", "server restart"), hcCalls())
        assertEquals(emptyList<String>(), sentTo("4242", "4300"))
    }

    @Test fun `without hc the core cannot be checked, so it is left alone`() {
        bin.resolve("hc").toFile().delete()
        ps("$uid 4242 herdr-core serve", "$uid 4300 herdr-core hold --socket /x")
        val (out, _, _) = runs()
        assertEquals("nocheck", out.trim())
        assertTrue("nothing is signalled", !dir.resolve("kills").toFile().exists())
    }

    @Test fun `the app's own script is the tested one with the shell's kill`() {
        assertEquals(CoreCommand.SERVER_RESTART, CoreCommand.serverRestart("fakekill").replace("fakekill", "kill"))
    }
}
