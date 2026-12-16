package dev.dickey.herdroid.backend

import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Test

class StartCommandTest {
    @Test fun `with a path and an absolute exe the exe is what runs`() {
        assertEquals(listOf("env", "PATH=/a:/b", "/h/.local/bin/hermes", "--x"), StartCommand.argv(listOf("hermes", "--x"), "/a:/b", "/h/.local/bin/hermes"))
    }

    @Test fun `an absolute exe is used even when there is no login path`() {
        assertEquals(listOf("/h/.local/bin/hermes", "--x"), StartCommand.argv(listOf("hermes", "--x"), null, "/h/.local/bin/hermes"))
        assertEquals(listOf("/h/bin/hermes"), StartCommand.argv(listOf("hermes"), "", "/h/bin/hermes"))
    }

    @Test fun `a relative exe is never trusted`() {
        assertEquals(listOf("hermes"), StartCommand.argv(listOf("hermes"), null, "bin/hermes"))
    }

    @Test fun `nothing known leaves the argv alone`() {
        assertEquals(listOf("pi", "-c"), StartCommand.argv(listOf("pi", "-c"), null, null))
        assertEquals(emptyList<String>(), StartCommand.argv(emptyList(), "/a", "/x"))
    }

    @Test fun `a path with spaces and quotes stays one word when typed into a shell`() {
        val line = dev.dickey.herdroid.ssh.ShellQuote.join(StartCommand.argv(listOf("hermes"), "/My Apps/bin:/it's/bin", "/My Apps/bin/hermes"))
        assertEquals("env 'PATH=/My Apps/bin:/it'\"'\"'s/bin' '/My Apps/bin/hermes'", line)
    }

    @Test fun `a shell's not-found line is recognised for the program only`() {
        assertEquals("bash: hermes: command not found", NotFoundOutput.find("tester@h:~\$ hermes\nbash: hermes: command not found\n", "hermes"))
        assertEquals("fish: Unknown command: hermes", NotFoundOutput.find("fish: Unknown command: hermes", "hermes"))
        assertEquals("zsh: command not found: hermes", NotFoundOutput.find("zsh: command not found: hermes", "hermes"))
        assertNull(NotFoundOutput.find("bash: pip: command not found", "pi"))
        assertNull(NotFoundOutput.find("hermes 1.0 ready", "hermes"))
    }

    @Test fun `the not-found message says what was tried and when it was not executable`() {
        assertEquals("Couldn't start hermes on this machine: it, or the program it runs with, wasn't found (tried /a:/b).\nLooking again for what is installed.",
            NewSessionForm.describe(NotRunnable("hermes", "/a:/b", 127)))
        assertEquals("Couldn't start hermes on Box: it is not executable (tried /x/hermes).\nLooking again for what is installed.",
            NewSessionForm.describe(NotRunnable("hermes", "/x/hermes", 126), "Box"))
    }
}
