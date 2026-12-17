package dev.dickey.herdroid.ui.changes

import androidx.activity.ComponentActivity
import androidx.compose.ui.test.assertCountEquals
import androidx.compose.ui.test.assertIsDisplayed
import androidx.compose.ui.test.junit4.createAndroidComposeRule
import androidx.compose.ui.test.onNodeWithContentDescription
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.performClick
import androidx.compose.runtime.getValue
import androidx.compose.runtime.setValue
import dev.dickey.herdroid.backend.AgentRow
import dev.dickey.herdroid.backend.ChangedFile
import dev.dickey.herdroid.backend.ChangesResult
import dev.dickey.herdroid.backend.DiffKind
import dev.dickey.herdroid.backend.DiffLine
import dev.dickey.herdroid.backend.DiffResult
import dev.dickey.herdroid.backend.FileMark
import dev.dickey.herdroid.backend.GitInfo
import dev.dickey.herdroid.backend.LastCommit
import dev.dickey.herdroid.backend.NoChanges
import dev.dickey.herdroid.demo.DemoBackend
import dev.dickey.herdroid.demo.DemoChanges
import dev.dickey.herdroid.ui.ComposeRule
import dev.dickey.herdroid.ui.Shots.shot
import dev.dickey.herdroid.ui.agent.AgentCallbacks
import dev.dickey.herdroid.ui.agent.AgentContent
import dev.dickey.herdroid.ui.agent.AgentUi
import dev.dickey.herdroid.ui.theme.HerdroidTheme
import kotlinx.coroutines.test.runTest
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config
import org.robolectric.annotation.GraphicsMode

@RunWith(RobolectricTestRunner::class)
@GraphicsMode(GraphicsMode.Mode.NATIVE)
@Config(sdk = [36], qualifiers = "w393dp-h851dp-xxhdpi")
class ChangesScreenTest {
    @get:Rule val rule: ComposeRule = createAndroidComposeRule<ComponentActivity>()

    private val billing = "~/work/billing"
    private fun files(dir: String) = (DemoChanges.list(dir) as ChangesResult.Files).files
    private fun ComposeRule.list(name: String, dir: String, r: ChangesResult?) = shot(name) { ChangesContent(dir, r, {}, {}, {}) }

    @Test fun list() = with(rule) { list("changes-list", "~/work/app", DemoChanges.list("~/work/app")) }

    @Test fun listWithLongNamesAndLimit() = with(rule) {
        val f = listOf(
            ChangedFile("app/src/main/java/org/example/application/feature/settings/presentation/AccountSettingsViewModelFactoryProvider.kt", FileMark.Changed, added = 1204, removed = 1187),
            ChangedFile("line\nbreak \u202Etxt.exe", FileMark.New, untracked = true), ChangedFile("src/Both.kt", FileMark.Conflict, added = 4, removed = 0), ChangedFile("vendor/lib/", FileMark.New, untracked = true),
        )
        list("changes-long-names", billing, ChangesResult.Files("feature/a-long-branch-name", f, cut = true))
    }

    @Test fun `two names that look the same are two rows`() {
        // a\xff.sh and a\xfe.sh: neither is UTF-8, so both come out with the same replacement character.
        val f = List(2) { ChangedFile("a\uFFFD.sh", FileMark.New, untracked = true) }
        rule.setContent { HerdroidTheme { ChangesContent(billing, ChangesResult.Files("main", f), {}, {}, {}) } }
        rule.onAllNodes(androidx.compose.ui.test.hasText("a\uFFFD.sh", substring = true)).assertCountEquals(2)
    }

    @Test fun diff() = with(rule) { val f = files(billing).first { it.path.endsWith("/Tax.kt") }; shot("changes-diff") { DiffContent(f, DemoChanges.diff(billing, f), {}, {}) } }

    @Test @Config(qualifiers = "w320dp-h568dp-xhdpi") fun diffOnANarrowPhone() = with(rule) { val f = files(billing).first { it.path.endsWith("/Tax.kt") }; shot("changes-diff-narrow") { DiffContent(f, DemoChanges.diff(billing, f), {}, {}) } }

    @Test fun diffThatIsCut() = with(rule) {
        val lines = listOf(DiffLine(DiffKind.Note, "Permissions: 644 to 755"), DiffLine(DiffKind.Gap, "")) + (998..1004).map { DiffLine(DiffKind.Added, "line $it", new = it) } + DiffLine(DiffKind.Note, "No line break at the end")
        shot("changes-diff-cut") { DiffContent(ChangedFile("run.sh", FileMark.Changed, added = 9000, removed = 0), DiffResult.Lines(lines, cut = true), {}, {}) }
    }

    @Test fun notARepository() = with(rule) { list("changes-not-a-repo", "~", ChangesResult.Nothing(NoChanges.NotARepo)) }

    @Test fun noChanges() = with(rule) { list("changes-none", "~/infra", DemoChanges.list("~/infra")) }

    @Test fun failed() = with(rule) { list("changes-failed", billing, ChangesResult.Nothing(NoChanges.Failed)) }

    @Test fun binaryFile() = with(rule) { val f = files("~/work/app").first { it.path.endsWith(".png") }; shot("changes-binary") { DiffContent(f, DemoChanges.diff("~/work/app", f), {}, {}) } }

    @Test fun agentShowsTheWayToItsChanges() = with(rule) {
        val a = DemoBackend("demo-a") { 1_800_000_000_000L }.agents.value.first()
        shot("agent-changes") { AgentContent(AgentUi(AgentRow(a, "Laptop"), "● Working\n", true, "", nowMs = 1_800_000_060_000L, canChanges = true, git = GitInfo("main", 3, 61, 9)), AgentCallbacks()) }
    }

    @Test fun `taps open the changes, a file, and try again`() {
        val got = ArrayList<String>()
        val a = DemoBackend("demo-a").agents.value.first()
        var screen by androidx.compose.runtime.mutableStateOf(0)
        rule.setContent {
            HerdroidTheme {
                when (screen) {
                    0 -> AgentContent(AgentUi(AgentRow(a, "Laptop"), "", true, "", canChanges = true), AgentCallbacks(onChanges = { got += "changes" }))
                    1 -> ChangesContent(billing, DemoChanges.list(billing), {}, { got += it.path }, {})
                    else -> ChangesContent(billing, ChangesResult.Nothing(NoChanges.Failed), {}, {}, { got += "again" })
                }
            }
        }
        rule.onNodeWithText("Changes").performClick()
        screen = 1; rule.waitForIdle()
        rule.onNodeWithText("Tax.kt").performClick()
        screen = 2; rule.waitForIdle()
        rule.onNodeWithText("Try again").performClick()
        assertEquals(listOf("changes", "src/billing/Tax.kt", "again"), got)
    }

    @Test fun `a removed line is said aloud as removed`() {
        val f = files(billing).first { it.path.endsWith("LegacyTax.kt") }
        rule.setContent { HerdroidTheme { DiffContent(f, DemoChanges.diff(billing, f), {}, {}) } }
        rule.onNodeWithContentDescription("Removed: package billing").assertIsDisplayed()
    }

    @Test fun `names are split and made safe`() {
        assertEquals("Tax.kt" to "src/billing", nameAndFolder("src/billing/Tax.kt"))
        assertEquals("README" to "", nameAndFolder("README"))
        assertEquals("lib/" to "vendor", nameAndFolder("vendor/lib/"))
        assertEquals("a\\u202Eb" to "", nameAndFolder("a\u202Eb"))
    }

    @Test fun `the demo's numbers agree with its diffs`() = runTest {
        val b = DemoBackend("demo-a")
        for (dir in listOf("~/work/app", billing, "~/work/docs", "~/infra")) {
            val l = b.changes(dir) as ChangesResult.Files
            val g = b.gitInfo(dir)!!
            assertEquals(GitInfo(l.branch, l.files.size, l.files.sumOf { it.added ?: 0 }, l.files.sumOf { it.removed ?: 0 }), g)
            l.files.forEach { f -> if (f.added != null) { assertTrue(f.path, f.added + f.removed!! > 0); assertNull(f.path, words(b.fileDiff(dir, f))) } }
        }
        assertEquals(ChangesResult.Nothing(NoChanges.NotARepo), b.changes("~"))
    }

    private fun onScreen(text: String) = rule.onNodeWithText(text, substring = true).assertIsDisplayed()

    @Test fun `a cut list and a cut diff say so at the top`() {
        val many = (0 until 500).map { ChangedFile("f%03d".format(it), FileMark.New, untracked = true) }
        var screen by androidx.compose.runtime.mutableStateOf(0)
        rule.setContent {
            HerdroidTheme {
                if (screen == 0) ChangesContent(billing, ChangesResult.Files("main", many, cut = true), {}, {}, {})
                else DiffContent(many[0], DiffResult.Lines((1..4000).map { DiffLine(DiffKind.Added, "x$it", new = it) }, cut = true), {}, {})
            }
        }
        onScreen("Only the first 500 files")
        screen = 1; rule.waitForIdle()
        onScreen("Too long to show in full")
    }

    @Test fun `what git hides is said in one line, with and without changes`() {
        fun f(hidden: Int?, inner: Int) = ChangesResult.Files("main", emptyList(), hidden = hidden, inner = inner)
        assertNull(notShown(f(0, 0)))
        assertEquals("Not shown: 1 file hidden from git", notShown(f(1, 0)))
        assertEquals("Not shown: 3 files hidden from git, 2 inner repositories", notShown(f(3, 2)))
        assertEquals("Not shown: 1000+ files hidden from git", notShown(f(1000, 0)))
        assertEquals("Not shown: 1 inner repository", notShown(f(0, 1)))
        assertEquals("Couldn't check for hidden files", notShown(f(null, 0)))
        rule.setContent { HerdroidTheme { ChangesContent(billing, f(3, 0), {}, {}, {}) } }
        onScreen("No changes"); onScreen("Not shown: 3 files hidden from git")
    }

    @Test fun listWithHiddenFiles() = with(rule) {
        val now = 1_800_000_000_000L
        val r = (DemoChanges.list(billing) as ChangesResult.Files).copy(cut = true, hidden = 3, inner = 1, commit = LastCommit("1a2b3c4", now - 300_000))
        shot("changes-hidden") { ChangesContent(billing, r, {}, {}, {}, nowMs = now) }
    }

    @Test fun `the end of a very long name is on the screen`() {
        val name = "notes.txt" + "a".repeat(230) + ".sh"
        val folder = "x/".repeat(500) + "last"
        assertTrue(middle(folder).let { it.length <= 201 && it.endsWith("/last") && '…' in it })
        assertEquals("short/one", middle("short/one"))
        val f = ChangedFile("$folder/$name", FileMark.New, untracked = true)
        rule.setContent { HerdroidTheme { ChangesContent(billing, ChangesResult.Files("main", listOf(f)), {}, {}, {}) } }
        val layouts = mutableListOf<androidx.compose.ui.text.TextLayoutResult>()
        for (t in listOf(".sh", "/last")) {
            layouts.clear()
            rule.onNodeWithText(t, substring = true).fetchSemanticsNode()
            rule.onAllNodes(androidx.compose.ui.test.hasText(t, substring = true), useUnmergedTree = true).fetchSemanticsNodes().forEach { it.config[androidx.compose.ui.semantics.SemanticsActions.GetTextLayoutResult].action!!(layouts) }
            assertTrue(t, layouts.isNotEmpty() && layouts.none { it.hasVisualOverflow })
        }
    }

    @Test fun diffOfAVeryLongName() = with(rule) {
        val f = ChangedFile("src/main/a-folder-with-a-long-name/another-folder-with-a-long-name/notes.txt" + "-and-more".repeat(12) + ".sh", FileMark.New, untracked = true)
        shot("changes-diff-long-name") { DiffContent(f, DiffResult.Lines(listOf(DiffLine(DiffKind.Note, "New file, can be run"), DiffLine(DiffKind.Gap, ""), DiffLine(DiffKind.Added, "#!/bin/sh", new = 1))), {}, {}) }
    }
}
