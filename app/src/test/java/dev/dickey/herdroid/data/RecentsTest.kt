package dev.dickey.herdroid.data

import dev.dickey.herdroid.backend.NewSessionForm
import dev.dickey.herdroid.ui.newsession.ResumeNow
import dev.dickey.herdroid.ui.newsession.startLabel
import org.junit.Assert.assertEquals
import org.junit.Test

class RecentsTest {
    @Test fun `push moves a folder to the front, without duplicates, capped`() {
        assertEquals(listOf("/b", "/a"), Recents.push(listOf("/a", "/b"), "/b"))
        assertEquals(listOf("/e", "/d", "/c", "/b", "/a"), Recents.push(listOf("/d", "/c", "/b", "/a", "/z"), "/e", max = 5))
        assertEquals(Recents.MAX, Recents.push((1..30).map { "/p$it" }, "/new").size)
        assertEquals(listOf("/a"), Recents.push(listOf("/a"), "   "))
        assertEquals(listOf("/a"), Recents.push(emptyList(), "/a/"))
    }

    @Test fun `offer lists remembered folders first, then the folders of running sessions`() {
        assertEquals(listOf("/a", "/b", "/c"), Recents.offer(listOf("/a", "/b"), listOf("/b", "/c/", "")))
    }

    @Test fun `short folders use a tilde for home`() {
        assertEquals("~", Recents.short("/home/me", "/home/me"))
        assertEquals("~", Recents.short("", "/home/me"))
        assertEquals("~/work/app", Recents.short("/home/me/work/app", "/home/me/"))
        assertEquals("/srv/app", Recents.short("/srv/app", "/home/me"))
        assertEquals("/home/mentor", Recents.short("/home/mentor", "/home/me"))
    }

    @Test fun `start label names what and where`() {
        assertEquals("Start shell in ~", startLabel(NewSessionForm(), false, "/home/me"))
        assertEquals("Start claude in ~/work/billing", startLabel(NewSessionForm("claude", "/home/me/work/billing"), false, "/home/me"))
        assertEquals("Start reviewer in ~", startLabel(NewSessionForm("", "", "reviewer"), false, "/home/me"))
        assertEquals("Start htop in /srv", startLabel(NewSessionForm("htop -d 5", "/srv"), true, "/home/me"))
        assertEquals("Start command in ~", startLabel(NewSessionForm(), true, "/home/me"))
    }

    @Test fun `the launcher remembers the last agent, machine and folders per machine`() = kotlinx.coroutines.test.runTest {
        val s = Settings(MemoryKv())
        s.rememberLaunch("m1", "claude", "/home/me/a")
        s.rememberLaunch("m1", "", "/home/me/b")
        s.rememberLaunch("m2", "pi", "/srv")
        assertEquals("m2", s.lastLaunchMachine())
        assertEquals(LaunchMemory("", listOf("/home/me/b", "/home/me/a"), mapOf("claude" to 1)), s.launchMemory("m1"))
        assertEquals(LaunchMemory("pi", listOf("/srv"), mapOf("pi" to 1)), s.launchMemory("m2"))
    }

    @Test fun `agent use counts and pins are kept per machine`() = kotlinx.coroutines.test.runTest {
        val s = Settings(MemoryKv())
        repeat(3) { s.rememberLaunch("m1", "pi", "/a") }
        s.rememberLaunch("m1", "claude", "/a")
        s.rememberLaunch("m2", "claude", "/a")
        assertEquals(mapOf("pi" to 3, "claude" to 1), s.launchMemory("m1").uses)
        assertEquals(mapOf("claude" to 1), s.launchMemory("m2").uses)
        s.setPinned("m1", "/srv/x/", true); s.setPinned("m1", "/a", true); s.setPinned("m1", "/srv/x", true)
        assertEquals(listOf("/a", "/srv/x"), s.launchMemory("m1").pins)
        s.setPinned("m1", "/a", false)
        assertEquals(listOf("/srv/x"), s.launchMemory("m1").pins)
        assertEquals(emptyList<String>(), s.launchMemory("m2").pins)
    }

    @Test fun `agents are sorted by use, ties keep the app order`() {
        val names = listOf("claude", "codex", "pi", "hermes")
        assertEquals(names, AgentUse.sorted(names, emptyMap()))
        assertEquals(listOf("pi", "hermes", "claude", "codex"), AgentUse.sorted(names, mapOf("pi" to 5, "hermes" to 2)))
        assertEquals(listOf("codex", "pi", "claude", "hermes"), AgentUse.sorted(listOf("claude", "codex", "pi", "hermes"), mapOf("codex" to 2, "pi" to 2, "gone" to 99)))
    }

    @Test fun `use counts round trip and ignore junk`() {
        val m = mapOf("pi" to 3, "claude" to 1)
        assertEquals(m, AgentUse.decode(AgentUse.encode(m)))
        assertEquals(mapOf("a" to 1), AgentUse.decode("a=1\nbroken\nb=x\n=4"))
        assertEquals(mapOf("pi" to 1), AgentUse.bump(emptyMap(), "pi"))
        assertEquals(emptyMap<String, Int>(), AgentUse.bump(emptyMap(), " "))
    }

    @Test fun `pinned folders lead and are never cut by the cap`() {
        assertEquals(listOf("/p", "/a", "/b"), Recents.offer(listOf("/a", "/b", "/p"), emptyList(), pinned = listOf("/p")))
        assertEquals(listOf("/z", "/a"), Recents.offer(listOf("/a", "/b"), emptyList(), max = 2, pinned = listOf("/z")))
        assertEquals(listOf("/y", "/z"), Recents.offer(listOf("/a"), emptyList(), max = 1, pinned = listOf("/y", "/z")))
        assertEquals(12, Recents.offer((1..20).map { "/p$it" }, emptyList()).size)
    }

    @Test fun `past conversations are searched by title, and only long lists get a search box`() {
        val past = (1..9).map { dev.dickey.herdroid.backend.PastSession("id$it", if (it == 3) "Fix the Billing export" else "Task $it", it.toLong()) }
        assertEquals(false, ResumeNow.needsSearch(past.take(8)))
        assertEquals(true, ResumeNow.needsSearch(past))
        assertEquals(past, ResumeNow.filter(past, "  "))
        assertEquals(listOf("id3"), ResumeNow.filter(past, "billing").map { it.id })
        assertEquals(emptyList<String>(), ResumeNow.filter(past, "zzz").map { it.id })
    }

    @Test fun `continue follows the agent and the folder`() {
        val past = listOf(dev.dickey.herdroid.backend.PastSession("id", "t", 1L))
        assertEquals(dev.dickey.herdroid.backend.ResumeMode.Last, ResumeNow.mode(dev.dickey.herdroid.backend.AgentProgram.Claude))
        assertEquals(null, ResumeNow.mode(null))
        assertEquals(null, ResumeNow.mode(dev.dickey.herdroid.backend.AgentProgram.Shell))
        assertEquals(true, ResumeNow.canContinue(dev.dickey.herdroid.backend.AgentProgram.Claude, null))
        assertEquals(true, ResumeNow.canContinue(dev.dickey.herdroid.backend.AgentProgram.Claude, past))
        assertEquals(false, ResumeNow.canContinue(dev.dickey.herdroid.backend.AgentProgram.Claude, emptyList()))
        assertEquals(false, ResumeNow.canContinue(null, past))
    }

    @Test fun `each session remembers the view it was last used in`() = kotlinx.coroutines.test.runTest {
        val kv = MemoryKv()
        val s = Settings(kv)
        assertEquals(null, s.sessionView("m1|t1"))
        s.setSessionView("m1|t1", SessionView.Terminal)
        s.setSessionView("m1|t2", SessionView.Agent)
        assertEquals(SessionView.Terminal, s.sessionView("m1|t1"))
        assertEquals(SessionView.Agent, s.sessionView("m1|t2"))
        assertEquals(null, s.sessionView("m2|t1"))
        s.setSessionView("m1|t1", SessionView.Agent)
        assertEquals(SessionView.Agent, s.sessionView("m1|t1"))
        // a new Settings over the same store (a restarted process) still knows
        assertEquals(SessionView.Agent, Settings(kv).sessionView("m1|t1"))
    }

    @Test fun `opening goes to the remembered view, else the old default, and never to a terminal that cannot attach`() {
        val t = SessionView.Terminal; val a = SessionView.Agent
        assertEquals(t, ViewRoute.pick(null, true, t))       // list, never opened: terminal as before
        assertEquals(a, ViewRoute.pick(null, true, a))       // notification, never opened: agent screen as before
        assertEquals(t, ViewRoute.pick(t, true, a))          // notification after the terminal was last used
        assertEquals(a, ViewRoute.pick(a, true, t))          // list after the agent screen was last used
        assertEquals(a, ViewRoute.pick(t, false, t))         // no live terminal on this server
        assertEquals("terminal:m|t", ViewRoute.route(t, "m|t"))
        assertEquals("agent:m|t", ViewRoute.route(a, "m|t"))
        assertEquals(null, SessionView.of("bogus"))
    }
}
