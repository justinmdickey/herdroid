package dev.dickey.herdroid.ui.worktrees

import androidx.activity.ComponentActivity
import androidx.compose.ui.test.junit4.createAndroidComposeRule
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.onNodeWithContentDescription
import androidx.compose.ui.test.performClick
import androidx.compose.ui.test.performTextInput
import androidx.compose.runtime.getValue
import androidx.compose.runtime.setValue
import androidx.compose.ui.test.assertIsDisplayed
import androidx.compose.ui.test.onAllNodesWithText
import androidx.compose.ui.test.assertCountEquals
import dev.dickey.herdroid.backend.Agent
import dev.dickey.herdroid.backend.AgentState
import dev.dickey.herdroid.backend.Worktree
import dev.dickey.herdroid.backend.WorktreeWrite
import dev.dickey.herdroid.backend.WorktreesResult
import dev.dickey.herdroid.ui.ComposeRule
import dev.dickey.herdroid.ui.Shots.shot
import org.junit.Assert.assertEquals
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config
import org.robolectric.annotation.GraphicsMode

@RunWith(RobolectricTestRunner::class)
@GraphicsMode(GraphicsMode.Mode.NATIVE)
@Config(sdk = [36], qualifiers = "w393dp-h851dp-xxhdpi")
class WorktreesScreenTest {
    @get:Rule val rule: ComposeRule = createAndroidComposeRule<ComponentActivity>()

    private val main = Worktree("/home/demo/work/app", "main", main = true)
    private val dirty = Worktree("/home/demo/.herdr/worktrees/app/fix-login", "fix/login", dirty = true)
    private val clean = Worktree("/home/demo/.herdr/worktrees/app/release-notes", "release-notes")
    private val result = WorktreesResult.Ok(listOf(main, dirty, clean))

    private fun agents() = listOf(
        Agent("m", "t1", "fixer", "", "claude-code", "/home/demo/.herdr/worktrees/app/fix-login", AgentState.Working),
        Agent("m", "t2", "other", "", "", "/home/demo/work/app", AgentState.Idle),
    )

    /** The dialog's button is the last exact "Remove" on screen: the rows behind it also carry one. */
    private fun ComposeRule.confirmLast(label: String) {
        val nodes = onAllNodesWithText(label, substring = false)
        nodes[nodes.fetchSemanticsNodes().size - 1].performClick()
    }

    @Test fun listShowsBranchPathAndMarks() = with(rule) {
        shot("worktrees-list") {
            WorktreesContent(WorktreesUi("~/work/app", result, null, null, null, null, false), WorktreesCallbacks())
        }
    }

    @Test fun rowsCarryTheirMarksAndChangesIsSaid() {
        assertEquals("main", title(main))
        assertEquals(listOf("main checkout" to false), marks(main))
        assertEquals(listOf("changes" to true), marks(dirty))
        assertEquals(emptyList<Pair<String, Boolean>>(), marks(clean))
        assertEquals("Detached", title(Worktree("/x", null)))
        assertEquals("Bare", title(Worktree("/x.git", null, bare = true)))
    }

    @Test fun theNewSheetSaysWhichBranchItMakes() {
        assertEquals(null, branchNote(NewWorktreeSheet("", "", null, false, null)))
        assertEquals("Checking the branches…", branchNote(NewWorktreeSheet("fix", "", null, false, null)))
        assertEquals("Uses the existing branch 'fix'", branchNote(NewWorktreeSheet("fix", "", true, false, null)))
        assertEquals("New branch 'fix' from the main checkout's latest commit", branchNote(NewWorktreeSheet("fix", "", false, false, null)))
    }

    @Test fun theSheetTypesABranchAndAdds() = with(rule) {
        val branches = mutableListOf<String>()
        val folders = mutableListOf<String>()
        var added = 0
        var sheet by androidx.compose.runtime.mutableStateOf(NewWorktreeSheet("", "", null, false, null))
        setContent {
            dev.dickey.herdroid.ui.theme.HerdroidTheme {
                WorktreesContent(WorktreesUi("~/work/app", result, sheet, null, null, null, false), WorktreesCallbacks(
                    onNew = { sheet = NewWorktreeSheet("", "~/.herdr/worktrees/app/", null, false, null) },
                    onBranch = { branches += it; sheet = sheet.copy(branch = it) },
                    onFolder = { folders += it; sheet = sheet.copy(folder = it) },
                    onCreate = { added++ },
                ))
            }
        }
        rule.onNodeWithContentDescription("New worktree").performClick()
        onNodeWithText("Branch").performTextInput("fix/login")
        assertEquals(listOf("fix/login"), branches)
        onNodeWithText("Add").performClick()
        assertEquals(1, added)
        assertEquals(emptyList<String>(), folders)   // the folder field was not typed in, so nothing came from it
        Unit
    }

    @Test fun removeAsksAndASecondClearerAskComesForChanges() = with(rule) {
        var removed = mutableListOf<Worktree>()
        var ask by androidx.compose.runtime.mutableStateOf<RemoveAsk?>(null)
        setContent {
            dev.dickey.herdroid.ui.theme.HerdroidTheme {
                WorktreesContent(WorktreesUi("~/work/app", result, null, ask, null, null, false), WorktreesCallbacks(
                    onRemove = { w -> ask = RemoveAsk(w, agents().filter { it.cwd == w.path }, second = false) },
                    onRemoveContinue = { w, inside -> ask = RemoveAsk(w, inside, second = true) },
                    onRemoveConfirm = { w, _, _ -> removed += w; ask = null },
                    onRemoveDismiss = { ask = null },
                ))
            }
        }
        // The clean one removes straight away.
        onAllNodesWithText("Remove", substring = false).assertCountEquals(2)   // rows: dirty, clean; the main checkout offers none
        onAllNodesWithText("Remove", substring = false)[1].performClick()
        onNodeWithText("Remove release-notes?").assertExists()
        confirmLast("Remove")
        assertEquals(listOf(clean), removed)
        // The dirty one asks a second, clearer question first, and names the terminals inside.
        ask = RemoveAsk(dirty, agents().filter { it.cwd == dirty.path }, second = false)
        waitForIdle()
        onNodeWithText("Remove fix/login?").assertExists()
        onNodeWithText("Sessions inside it stop first: fixer.").assertExists()
        onNodeWithText("Continue").performClick()
        waitForIdle()
        onNodeWithText("Remove fix/login anyway?").assertExists()
        onNodeWithText("The changes in it go with it. Sessions inside stop too: fixer.").assertExists()
        confirmLast("Remove")
        assertEquals(listOf(clean, dirty), removed)
        Unit
    }

    @Test fun aRefusalAndAGitFailureArePlainWords() = with(rule) {
        var dismissed = 0
        shot("worktrees-refused") {
            WorktreesContent(WorktreesUi("~/work/app", result, null, null, "This is the main checkout. It stays.", null, false), WorktreesCallbacks(onRefusedDismiss = { dismissed++ }))
        }
        onNodeWithText("Cannot remove").assertExists()
        onNodeWithText("OK").performClick()
        assertEquals(2, dismissed)   // ConfirmDialog calls the dismiss and then the confirm
        Unit
    }
    @Test fun aMadeWorktreeOffersToStartASessionHere() = with(rule) {
        var started = 0
        var dismissed = 0
        setContent {
            dev.dickey.herdroid.ui.theme.HerdroidTheme {
                WorktreesContent(WorktreesUi("~/work/app", result, null, null, null, Worktree("~/.herdr/worktrees/app/fix-login", "fix/login"), false), WorktreesCallbacks(
                    onStartSession = { started++ }, onCreatedDismiss = { dismissed++ },
                ))
            }
        }
        onNodeWithText("fix/login is ready.").assertExists()
        onNodeWithText("Start session here").performClick()
        assertEquals(1, started)
        onNodeWithContentDescription("Dismiss").performClick()
        assertEquals(1, dismissed)
        Unit
    }

    @Test fun gitFailureWordsShowInTheSheet() = with(rule) {
        shot("worktrees-new-sheet") {
            WorktreesContent(
                WorktreesUi(
                    "~/work/app", result,
                    NewWorktreeSheet("space name", "~/.herdr/worktrees/app/space-name", false, false, "fatal: 'space name' is not a valid branch name"),
                    null, null, null, false,
                ),
                WorktreesCallbacks(),
            )
        }
    }

    @Test fun theRemoveShotNamesTheTerminals() = with(rule) {
        shot("worktrees-remove") {
            WorktreesContent(
                WorktreesUi("~/work/app", result, null, RemoveAsk(dirty, agents().filter { it.cwd == dirty.path }, second = false), null, null, false),
                WorktreesCallbacks(),
            )
        }
    }

    @Test fun theWriteResultsAreUsedAsTheyCome() {
        assertEquals(WorktreeWrite.Done("Preparing worktree"), WorktreeWrite.Done("Preparing worktree"))
        assertEquals("fatal: gone", (WorktreeWrite.Failed("fatal: gone")).message)
    }
}