package dev.dickey.herdroid.backend

import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Test

class NewSessionFormTest {
    private val installed = listOf("claude", "pi")

    @Test fun `nothing typed starts the machine's shell in the home folder`() {
        val s = NewSessionForm().spec(HostProbe(home = "/home/me", commands = installed))
        assertEquals(StartSpec(StartWhat.Shell, cwd = "/home/me"), s)
    }

    @Test fun `unknown home leaves the folder to the server`() {
        assertNull(NewSessionForm().spec(HostProbe()).cwd)
    }

    @Test fun `a bare installed agent name is a program, not a shell line`() {
        val s = NewSessionForm(text = " claude ").spec(HostProbe("/h", installed))
        assertEquals(StartWhat.Program(listOf("claude")), s.what)
    }

    @Test fun `anything else typed is a line for the machine's shell, kept exactly`() {
        val hostile = "echo 'a'; rm -rf / # \$(id) \"q\" \\"
        assertEquals(StartWhat.Line(hostile), NewSessionForm(text = hostile).spec(HostProbe("/h", installed)).what)
        assertEquals(StartWhat.Line("claude --resume"), NewSessionForm(text = "claude --resume").spec(HostProbe("/h", installed)).what)
        assertEquals(StartWhat.Line("htop"), NewSessionForm(text = "htop").spec(HostProbe("/h", installed)).what) // not on the quick list: let the shell find it
    }

    @Test fun `a template carries the typed text as its task`() {
        val s = NewSessionForm(text = "Review src/x.rs", template = "reviewer").spec(HostProbe("/h"))
        assertEquals(StartWhat.Template("reviewer", "Review src/x.rs"), s.what)
        assertEquals(StartWhat.Template("reviewer", ""), NewSessionForm(template = "reviewer").spec(HostProbe("/h")).what)
    }

    @Test fun `folder - typed path wins, tilde means home, blank means home`() {
        val p = HostProbe("/home/me")
        assertEquals("/srv/app", NewSessionForm(cwd = " /srv/app ").spec(p).cwd)
        assertEquals("/home/me/src", NewSessionForm(cwd = "~/src").spec(p).cwd)
        assertEquals("/home/me", NewSessionForm(cwd = "~").spec(p).cwd)
        assertEquals("/home/me", NewSessionForm(cwd = "  ").spec(p).cwd)
        assertEquals("~/src", NewSessionForm(cwd = "~/src").spec(HostProbe()).cwd) // home unknown: pass it on as typed
        assertEquals("src/x", NewSessionForm(cwd = "src/x").spec(p).cwd)
    }

    @Test fun `quick picks are the known agent commands that are installed, in the usual order`() {
        val p = HostProbe("/h", listOf("hermes", "zsh", "claude", "gemini"))
        assertEquals(listOf("claude", "hermes", "gemini"), p.quickPicks())
    }

    @Test fun `failures are described in plain words`() {
        assertEquals("The machine did not answer in time. It may still have started: check the list.", NewSessionForm.describe(CallTimeout("x")))
        assertEquals("Connection lost (x).", NewSessionForm.describe(LinkLost("x")))
        assertEquals("Connection lost.", NewSessionForm.describe(LinkLost("Connection lost")))
        assertEquals("That name is already used on this machine.", NewSessionForm.describe(RpcFailure("name_taken", "name_taken")))
        assertEquals("Could not start it: no such file", NewSessionForm.describe(RpcFailure("spawn_failed", "no such file")))
        assertEquals("This machine's Herdr does not have a template with that name.", NewSessionForm.describe(RpcFailure("not_found", "nf")))
        assertEquals("boom", NewSessionForm.describe(RuntimeException("boom")))
    }

    @Test fun `Start launches a fresh claude with no resume flag, Continue passes --continue`() {
        val p = HostProbe("/h", listOf("claude"), mapOf("claude" to "/h/.local/bin/claude"), "/h/.local/bin:/usr/bin")
        val fresh = NewSessionForm(text = "claude", cwd = "~").spec(p)
        assertEquals(StartWhat.Program(listOf("claude")), fresh.what)
        assertEquals("/h", fresh.cwd)
        assertEquals(listOf("env", "PATH=/h/.local/bin:/usr/bin", "/h/.local/bin/claude"), StartCommand.argv((fresh.what as StartWhat.Program).argv, fresh.path, fresh.exe))
        val cont = NewSessionForm(text = "claude", cwd = "~", resume = ResumeMode.Last).spec(p)
        assertEquals(StartWhat.Program(listOf("claude", "--continue")), cont.what)
    }
}
