package dev.dickey.herdroid.backend

import dev.dickey.herdroid.ssh.ShellQuote
import kotlinx.coroutines.test.runTest
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

/**
 * The porcelain blocks and git's own answers are copied from the throwaway test host (git 2.47) running the exact commands
 * [WorktreesTest.theCommandsForTheTestHost] builds; the edge cases (detached, locked with a reason, prunable, bare) follow the same format.
 */
class WorktreesTest {
    /** The host's `git worktree list --porcelain`: a main checkout, a clean, a dirty and a locked worktree. */
    private val main = """
        worktree /home/tester/wt-scratch/repo
        HEAD 24fd42a8b86ab29606c828517767c63ef9e431ec
        branch refs/heads/main

        worktree /home/tester/wt-scratch/wt/clean
        HEAD 24fd42a8b86ab29606c828517767c63ef9e431ec
        branch refs/heads/clean-branch

        worktree /home/tester/wt-scratch/wt/dirty
        HEAD 24fd42a8b86ab29606c828517767c63ef9e431ec
        branch refs/heads/dirty-branch

        worktree /home/tester/wt-scratch/wt/locked
        HEAD 24fd42a8b86ab29606c828517767c63ef9e431ec
        branch refs/heads/locked-branch
        locked
    """.trimIndent()

    @Test fun porcelainListsBranchPathsAndMarksTheMainCheckout() {
        val wts = WorktreesProbe.parsePorcelain(main)
        assertEquals(listOf("/home/tester/wt-scratch/repo", "/home/tester/wt-scratch/wt/clean", "/home/tester/wt-scratch/wt/dirty", "/home/tester/wt-scratch/wt/locked"), wts.map { it.path })
        assertEquals(listOf("main", "clean-branch", "dirty-branch", "locked-branch"), wts.map { it.branch })
        assertEquals(listOf(true, false, false, false), wts.map { it.main })
        assertEquals(listOf(false, false, false, true), wts.map { it.locked })
        assertTrue(wts.all { !it.prunable && !it.bare && !it.dirty })
    }

    @Test fun porcelainReadsDetachedLockedAndPrunable() {
        val one = """
            worktree /r
            HEAD 24fd42a8b86ab29606c828517767c63ef9e431ec
            branch refs/heads/main
        """.trimIndent()
        val wts = WorktreesProbe.parsePorcelain(one + "\n\n" + """
            worktree /r/lock-me
            HEAD 2222222222222222222222222222222222222222
            branch refs/heads/keep
            locked hold this one

            worktree /r/gone
            HEAD 3333333333333333333333333333333333333333
            branch refs/heads/gone
            prunable gitdir file points to non-existent location

            worktree /r/free
            HEAD 4444444444444444444444444444444444444444
            detached
        """.trimIndent())
        assertEquals(4, wts.size)
        val lock = wts[1]
        assertTrue(lock.locked); assertEquals("keep", lock.branch)
        val gone = wts[2]
        assertTrue(gone.prunable); assertEquals("gone", gone.branch)
        val free = wts[3]
        assertNull(free.branch); assertFalse(free.prunable)
        assertTrue(wts.all { it.main == (it === wts[0]) })
    }

    @Test fun porcelainReadsBare() {
        val wts = WorktreesProbe.parsePorcelain(
            """
            worktree /r.git
            HEAD 5555555555555555555555555555555555555555
            bare
            """.trimIndent(),
        )
        assertEquals(1, wts.size)
        assertTrue(wts[0].bare); assertTrue(wts[0].main); assertNull(wts[0].branch)
    }

    @Test fun theListKeepsGitOutOfTheAnswerAndTheDirtyMarkSplitsIt() {
        val lines = (main + "\nrc=0\n---dirty---\n/home/tester/wt-scratch/wt/dirty").lines()
        val r = WorktreesProbe.parse(lines) as WorktreesResult.Ok
        assertEquals(4, r.worktrees.size)
        assertTrue(r.worktrees[0].main); assertFalse(r.worktrees[0].dirty)
        assertTrue(r.worktrees[2].dirty); assertFalse(r.worktrees[1].dirty); assertFalse(r.worktrees[3].dirty)
        val cmd = WorktreesProbe.listCommand("/r")
        assertTrue(cmd.contains("worktree list --porcelain"))
        assertTrue(cmd.contains("status --porcelain"))
        assertTrue(cmd.contains("core.fsmonitor=false"))   // the SafeGit prelude keeps the read read-only
        assertTrue(cmd.contains(ShellQuote.single("/r")))
    }

    @Test fun theListSaysWhyThereAreNone() {
        val r = WorktreesProbe.parse(listOf("no-repo", "\u0000"))
        assertEquals(WorktreesResult.Nothing(NoChanges.NotARepo), r)
        assertEquals(WorktreesResult.Nothing(NoChanges.NoGit), WorktreesProbe.parse(listOf("no-git")))
        assertEquals(WorktreesResult.Nothing(NoChanges.NoFolder), WorktreesProbe.parse(listOf("no-folder")))
    }

    @Test fun writeResultsCarryGitOwnWords() {
        // The host's own words for each outcome it produced.
        val ok = WorktreesProbe.parseWrite(listOf("Preparing worktree (new branch 'docs-pass')", "HEAD is now at 24fd42a init", "rc=0"))
        assertEquals(WorktreeWrite.Done("Preparing worktree (new branch 'docs-pass')"), ok)
        val spaceName = WorktreesProbe.parseWrite(listOf("Preparing worktree (new branch 'space name')", "fatal: 'space name' is not a valid branch name", "hint: See `man git check-ref-format`", "hint: Disable this message with `git config advice.refSyntax false`", "rc=255"))
        assertEquals(WorktreeWrite.Failed("Preparing worktree (new branch 'space name')\nfatal: 'space name' is not a valid branch name\nhint: See `man git check-ref-format`\nhint: Disable this message with `git config advice.refSyntax false`"), spaceName)
        val dirty = WorktreesProbe.parseWrite(listOf("fatal: '/home/tester/wt-scratch/wt/dirty' contains modified or untracked files, use --force to delete it", "rc=128"))
        assertEquals(WorktreeWrite.Failed("fatal: '/home/tester/wt-scratch/wt/dirty' contains modified or untracked files, use --force to delete it"), dirty)
        val locked = WorktreesProbe.parseWrite(listOf("fatal: cannot remove a locked working tree;", "use 'remove -f -f' to override or unlock first", "rc=128"))
        assertEquals(WorktreeWrite.Failed("fatal: cannot remove a locked working tree;\nuse 'remove -f -f' to override or unlock first"), locked)
        val taken = WorktreesProbe.parseWrite(listOf("Preparing worktree (checking out 'docs-pass')", "fatal: 'docs-pass' is already used by worktree at '/home/tester/wt-scratch/wt/docs-pass'", "rc=128"))
        assertEquals(WorktreeWrite.Failed("Preparing worktree (checking out 'docs-pass')\nfatal: 'docs-pass' is already used by worktree at '/home/tester/wt-scratch/wt/docs-pass'"), taken)
        assertNull(WorktreesProbe.parseWrite(listOf("nothing here")))
    }

    @Test fun slugRules() {
        assertEquals("fix-login", WorktreeSlugs.of("fix/login"))
        assertEquals("my-feature", WorktreeSlugs.of("My Feature"))
        assertEquals("fix-login", WorktreeSlugs.of("  FIX//Login  "))
        assertEquals("a-b-c", WorktreeSlugs.of("a/b c"))
        assertEquals("fix_login.v2-1", WorktreeSlugs.of("fix_login.v2-1"))
        assertEquals("echo", WorktreeSlugs.of("\$(echo)"))
        assertEquals("branch", WorktreeSlugs.of("///"))
        assertEquals("~/.herdr/worktrees/app/fix-login", WorktreeSlugs.folder("/home/x/work/app", "fix/login"))
        assertEquals("~/.herdr/worktrees/repo/branch", WorktreeSlugs.folder("", "///"))
    }

    @Test fun hostileNamesAreQuotedNotPasted() {
        // A branch with a single quote, a command substitution and a semicolon stays one word of the script.
        val cmd = WorktreesProbe.addCommand("/r", "fix'; rm -rf \$(whoami);", "~/.herdr/worktrees/r/x")
        assertTrue(cmd.contains(ShellQuote.single("fix'; rm -rf \$(whoami);")))
        assertTrue(cmd.contains(ShellQuote.single("/r")))
        assertTrue(cmd.contains(ShellQuote.single("~/.herdr/worktrees/r/x")))
        assertFalse(cmd.contains("fix'; rm -rf \$(whoami);"))   // never unquoted
        val rem = WorktreesProbe.removeCommand("/r", "/r/a b", force = true)
        assertTrue(rem.contains(ShellQuote.single("--force")))
        assertTrue(rem.contains(ShellQuote.single("/r/a b")))
        assertFalse(WorktreesProbe.removeCommand("/r", "/p", force = false).contains("--force"))
        assertTrue(WorktreesProbe.branchCommand("/r", "a'b").contains(ShellQuote.single("a'b")))
    }

    @Test fun writesRunPlainGitSoFiltersAndHooksWork() {
        // The read-only safe options blank every checkout filter (Git LFS would leave pointer files) and the hooks; writes must not use them.
        for (cmd in listOf(WorktreesProbe.addCommand("/r", "b", "/w"), WorktreesProbe.removeCommand("/r", "/w", force = false))) {
            assertFalse(cmd.contains("g \"\$@\" worktree"))
            assertTrue(cmd.contains("git worktree "))
            assertTrue(cmd.contains("tail -n 20; echo rc="))
        }
        assertTrue(WorktreesProbe.addCommand("/r", "b", "/w").contains("git show-ref"))
    }

    @Test fun theFolderFollowsTheBranchWhileTypingUntilTheUserEditsIt() {
        // Typed one letter at a time, as a keyboard does: the default folder follows every letter, not only the first.
        var folder = WorktreeSlugs.folder("/r/app", "")
        var branch = ""
        for (ch in "gate-wt") { val next = branch + ch; folder = WorktreeSlugs.follow("/r/app", branch, next, folder); branch = next }
        assertEquals("~/.herdr/worktrees/app/gate-wt", folder)
        // A folder the user typed stays when the branch changes again.
        assertEquals("~/elsewhere", WorktreeSlugs.follow("/r/app", "gate-wt", "gate-wt2", "~/elsewhere"))
        assertEquals("~/.herdr/worktrees/app/x", WorktreeSlugs.follow("/r/app", "gate-wt", "x", ""))
    }

    @Test fun refusalsSayWhyInPlainWords() {
        assertEquals("This is the main checkout. It stays.", WorktreesLogic.refusal(Worktree("/r", "main", main = true)))
        assertEquals("It is locked. Unlock it on the computer first.", WorktreesLogic.refusal(Worktree("/r/l", "k", locked = true)))
        assertNull(WorktreesLogic.refusal(Worktree("/r/l", "k")))
        assertNull(WorktreesLogic.refusal(Worktree("/r/l", "k", dirty = true)))
    }

    @Test fun terminalsInsideAreThoseInOrUnderThePath() {
        val wt = Worktree("/r/wt", "x")
        val inIt = Agent("m", "t1", "a", "", "", "/r/wt", AgentState.Idle)
        val under = Agent("m", "t2", "b", "", "", "/r/wt/sub", AgentState.Idle)
        val outside = Agent("m", "t3", "c", "", "", "/r/wt2", AgentState.Idle)
        val none = Agent("m", "t4", "d", "", "", "", AgentState.Idle)
        assertEquals(listOf("t1", "t2"), WorktreesLogic.terminalsInside(wt, listOf(inIt, under, outside, none)).map { it.id })
    }

    @Test fun removalStopsTheTerminalsBeforeRemoving() = runTest {
        val order = mutableListOf<String>()
        val backend = object : HerdrBackend by dev.dickey.herdroid.demo.DemoBackend("m") {
            override suspend fun kill(id: String) { order += "kill:$id" }
            override suspend fun removeWorktree(dir: String, path: String, force: Boolean): WorktreeWrite {
                order += "remove:$path:" + if (force) "force" else "plain"
                return WorktreeWrite.Done(null)
            }
        }
        val wt = Worktree("/r/wt", "x", dirty = true)
        val inside = listOf(Agent("m", "t1", "a", "", "", "/r/wt", AgentState.Idle), Agent("m", "t2", "b", "", "", "/r/wt", AgentState.Idle))
        WorktreesLogic.remove(backend, "/r", wt, inside, force = true)
        assertEquals(listOf("kill:t1", "kill:t2", "remove:/r/wt:force"), order)
        WorktreesLogic.remove(backend, "/r", Worktree("/r/c", "c"), emptyList(), force = false)
        assertEquals(listOf("kill:t1", "kill:t2", "remove:/r/wt:force", "remove:/r/c:plain"), order)
    }

    /** Writes the exact commands the code builds so the test host can run them (their answers become the fixtures above). */
    @Test fun theCommandsForTheTestHost() {
        val f = java.io.File("build/wt-commands.txt")
        f.parentFile?.mkdirs()
        f.writeText(
            listOf(
                WorktreesProbe.listCommand("/home/tester/wt-scratch/repo"),
                WorktreesProbe.branchCommand("/home/tester/wt-scratch/repo", "docs-pass"),
                WorktreesProbe.addCommand("/home/tester/wt-scratch/repo", "docs-pass", "~/wt-scratch/wt/docs-pass"),
                WorktreesProbe.addCommand("/home/tester/wt-scratch/repo", "release/notes", "~/wt-scratch/wt/notes"),
                WorktreesProbe.addCommand("/home/tester/wt-scratch/repo", "space name", "~/wt-scratch/wt/sn"),
                WorktreesProbe.addCommand("/home/tester/wt-scratch/repo", "fix/login", "~/wt-scratch/wt/fix-login"),
                WorktreesProbe.removeCommand("/home/tester/wt-scratch/repo", "~/wt-scratch/wt/clean", force = false),
                WorktreesProbe.removeCommand("/home/tester/wt-scratch/repo", "~/wt-scratch/wt/dirty", force = false),
                WorktreesProbe.removeCommand("/home/tester/wt-scratch/repo", "~/wt-scratch/wt/dirty", force = true),
                WorktreesProbe.removeCommand("/home/tester/wt-scratch/repo", "/home/tester/wt-scratch/repo", force = false),
                WorktreesProbe.removeCommand("/home/tester/wt-scratch/repo", "~/wt-scratch/wt/locked", force = false),
            ).joinToString("\n") + "\n",
        )
    }
}