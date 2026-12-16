package dev.dickey.herdroid.data

import dev.dickey.herdroid.backend.NewSessionForm
import dev.dickey.herdroid.ui.newsession.startLabel
import org.junit.Assert.assertEquals
import org.junit.Test

class RecentsTest {
    @Test fun `push moves a folder to the front, without duplicates, capped`() {
        assertEquals(listOf("/b", "/a"), Recents.push(listOf("/a", "/b"), "/b"))
        assertEquals(listOf("/e", "/d", "/c", "/b", "/a"), Recents.push(listOf("/d", "/c", "/b", "/a", "/z"), "/e"))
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
        assertEquals(LaunchMemory("", listOf("/home/me/b", "/home/me/a")), s.launchMemory("m1"))
        assertEquals(LaunchMemory("pi", listOf("/srv")), s.launchMemory("m2"))
    }
}
