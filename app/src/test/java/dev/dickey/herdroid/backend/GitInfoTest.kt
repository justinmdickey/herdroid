package dev.dickey.herdroid.backend

import kotlinx.coroutines.launch
import kotlinx.coroutines.test.advanceTimeBy
import kotlinx.coroutines.test.runCurrent
import kotlinx.coroutines.test.runTest
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class GitInfoTest {
    @Test fun `branch, changed files and line counts are read`() {
        val g = GitProbe.parse(listOf("## main...origin/main [ahead 1]", " M a.kt", "?? b.kt", "A  c.kt", "---diff---", " 2 files changed, 12 insertions(+), 3 deletions(-)"))!!
        assertEquals(GitInfo("main", 3, 12, 3), g)
        assertTrue(g.changed)
    }

    @Test fun `a clean branch has no changes and a one-sided diff keeps the other at zero`() {
        assertEquals(GitInfo("dev"), GitProbe.parse(listOf("## dev", "---diff---")))
        assertEquals(GitInfo("dev", 1, 0, 4), GitProbe.parse(listOf("## dev", " D x", "---diff---", " 1 file changed, 4 deletions(-)")))
    }

    @Test fun `a new repository and a detached head have a name`() {
        assertEquals("trunk", GitProbe.parse(listOf("## No commits yet on trunk", "---diff---"))!!.branch)
        assertEquals("main", GitProbe.parse(listOf("## Initial commit on main", "---diff---"))!!.branch)
        assertEquals("detached", GitProbe.parse(listOf("## HEAD (no branch)", "---diff---"))!!.branch)
        // A cut answer that still named the head keeps the name, with no numbers.
        assertEquals(GitInfo("detached"), GitProbe.parse(listOf("## HEAD (no branch)")))
    }

    @Test fun `odd branch names come through`() {
        assertEquals("feat/my branch", GitProbe.parse(listOf("## feat/my branch", "---diff---"))!!.branch)
        assertEquals("release/2.1", GitProbe.parse(listOf("## release/2.1...origin/release/2.1", "---diff---"))!!.branch)
        assertEquals("feat/ünïcode–…", GitProbe.parse(listOf("## feat/ünïcode–…", "---diff---"))!!.branch)
        assertEquals("x".repeat(500), GitProbe.parse(listOf("## ${"x".repeat(500)}", "---diff---"))!!.branch)
    }

    @Test fun `nothing printed means not a repository`() {
        assertNull(GitProbe.parse(emptyList()))
        assertNull(GitProbe.parse(listOf("---diff---")))
    }

    @Test fun `the command quotes the folder`() {
        val c = GitProbe.command("/home/me/it's here")
        assertTrue(c.startsWith("sh -c "))
        assertTrue(c.contains("git"))
        assertFalse(c.contains("cd /home/me/it's here "))
    }

    @Test fun `folders are shortened and named`() {
        assertEquals("~/work/app", Folders.short("/home/me/work/app"))
        assertEquals("~", Folders.short("/root"))
        assertEquals("~/x", Folders.short("/Users/me/x/"))
        assertEquals("/srv/data", Folders.short("/srv/data"))
        assertEquals("app", Folders.name("/home/me/work/app"))
        assertEquals("~", Folders.name("/home/me"))
        assertEquals("", Folders.name(""))
    }

    private fun row(id: String, cwd: String, state: AgentState, machine: String = "m1") = AgentRow(Agent(machine, id, id, cwd = cwd, state = state), if (machine == "m1") "Laptop" else "Server")

    @Test fun `folder groups put the most urgent folder first and keep rows together`() {
        val rows = listOf(
            row("a", "/home/me/api", AgentState.Blocked), row("b", "/home/me/web", AgentState.Working),
            row("c", "/home/me/web", AgentState.Idle), row("d", "/home/me/api", AgentState.Working), row("e", "", AgentState.None),
            row("f", "/home/me/api", AgentState.Idle, machine = "m2"),
        )
        val g = FolderGroups.of(rows)
        assertEquals(listOf("api", "web", "api", "No folder"), g.map { it.name })
        assertEquals(listOf("Laptop", "Laptop", "Server", "Laptop"), g.map { it.machineName })
        assertEquals(listOf("a", "d"), g[0].rows.map { it.agent.id })
        assertEquals(1, g[0].needsYou)
        assertEquals("/home/me/api", g[0].dir)
        assertEquals("~/api", g[0].path)
    }

    @Test fun `the cache asks once, remembers a no, and shows the last answer`() = runTest {
        var calls = 0
        var now = 1_000L
        val b = object : HerdrBackend by dev.dickey.herdroid.demo.DemoBackend("demo-a") {
            override suspend fun gitInfo(dir: String): GitInfo? { calls++; return if (dir == "/repo") GitInfo("main", 2, 5, 1) else null }
        }
        val c = GitStatusCache({ b }, { now }, minAgeMs = 10_000)
        c.refresh("m", "/repo"); c.refresh("m", "/repo"); c.refresh("m", "/plain"); c.refresh("m", "/plain")
        assertEquals(2, calls)
        assertEquals(GitInfo("main", 2, 5, 1), c.info("m", "/repo/"))
        assertNull(c.info("m", "/plain"))
        now += 11_000
        c.refresh("m", "/repo")
        assertEquals(3, calls)
        c.refresh("m", "")
        assertEquals(3, calls)
    }

    private fun countingCache(calls: () -> Unit): GitStatusCache =
        GitStatusCache({ object : HerdrBackend by dev.dickey.herdroid.demo.DemoBackend("demo-a") { override suspend fun gitInfo(dir: String): GitInfo? { calls(); return GitInfo("main") } } }, minAgeMs = 0)

    @Test fun `the open agent is asked about at once and every 15 s while the screen is in front`() = runTest {
        var calls = 0
        val cache = countingCache { calls++ }
        var front = true
        val job = launch { pollGit(cache, "m", "/repo") { front } }
        runCurrent(); assertEquals(1, calls)
        advanceTimeBy(14_999); runCurrent(); assertEquals(1, calls)
        advanceTimeBy(1); runCurrent(); assertEquals(2, calls)
        advanceTimeBy(15_000); runCurrent(); assertEquals(3, calls)
        front = false
        advanceTimeBy(60_000); runCurrent()
        assertEquals(3, calls)   // the loop ends on the next front check: the background asks nothing
    }

    @Test fun `nothing is asked while the screen is not in front`() = runTest {
        var calls = 0
        val cache = countingCache { calls++ }
        val job = launch { pollGit(cache, "m", "/repo") { false } }
        runCurrent()
        assertEquals(0, calls)
    }
}
