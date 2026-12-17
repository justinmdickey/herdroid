package dev.dickey.herdroid.ui.search

import androidx.activity.ComponentActivity
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import androidx.compose.ui.test.assertIsDisplayed
import androidx.compose.ui.test.assertIsFocused
import androidx.compose.ui.test.junit4.createAndroidComposeRule
import androidx.compose.ui.test.onNodeWithContentDescription
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.performClick
import androidx.compose.ui.test.performTextInput
import dev.dickey.herdroid.backend.Agent
import dev.dickey.herdroid.backend.AgentRow
import dev.dickey.herdroid.data.QuickKeys
import dev.dickey.herdroid.backend.AgentState
import dev.dickey.herdroid.backend.ScreenText
import dev.dickey.herdroid.ui.ComposeRule
import dev.dickey.herdroid.ui.Shots.shot
import dev.dickey.herdroid.ui.agent.AgentCallbacks
import dev.dickey.herdroid.ui.agent.AgentContent
import dev.dickey.herdroid.ui.agent.AgentUi
import dev.dickey.herdroid.ui.reply.ComposerCallbacks
import dev.dickey.herdroid.ui.reply.ComposerUi
import dev.dickey.herdroid.ui.terminal.TermState
import dev.dickey.herdroid.ui.terminal.TerminalCallbacks
import dev.dickey.herdroid.ui.terminal.TerminalContent
import dev.dickey.herdroid.ui.terminal.TerminalUi
import dev.dickey.herdroid.ui.text.ScreenPrep
import dev.dickey.herdroid.ui.theme.TerminalPalette
import org.junit.Assert.assertEquals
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
class SearchScreenTest {
    @get:Rule val rule: ComposeRule = createAndroidComposeRule<ComponentActivity>()

    private val row = AgentRow(Agent("m", "t1", "billing", "Run the tests", state = AgentState.Working, live = true), "Laptop")
    private val output = "● Running the tests\n\n  \u001b[31mTaxTest > rounds half up FAILED\u001b[0m\n    AssertionError: expected 12.35\n    Report: https://example.com/errors/212\n\n● Fixing the rounding\n\n  Edited Tax.kt, 1 error left\n\n> \n"

    private fun log(text: String = output, cut: Boolean = false) = OutputLog(0, ScreenPrep.rows(text, TerminalPalette.ANSI).map(::LogLine), cut)
    private fun ui(words: String, log: OutputLog = log(), step: (Hits) -> Hits = { it }): AgentUi {
        val hits = step(Hits().with(words, log.find(words)))
        return AgentUi(row, output, true, "", search = SearchUi.of(words, hits, if (log.cut) SearchUi.lastLines(1_000) else null), log = log, hits = hits)
    }

    @Test fun matches() = with(rule) { shot("agent-search") { AgentContent(ui("error") { it.previous() }, AgentCallbacks()) } }
    @Test fun noMatch() = with(rule) { shot("agent-search-none") { AgentContent(ui("timeout"), AgentCallbacks()) } }
    @Test fun historyCut() = with(rule) { shot("agent-search-cut") { AgentContent(ui("rounding", log((1..60).joinToString("\n") { "  step $it" } + "\n" + output, cut = true)), AgentCallbacks()) } }
    @Test @Config(qualifiers = "w320dp-h568dp-xhdpi") fun narrow() = with(rule) { shot("agent-search-narrow") { AgentContent(ui("error", log(cut = true)), AgentCallbacks()) } }

    @Test fun `the words of the last search are there, and typing replaces them`() {
        val got = ArrayList<String>()
        rule.setContent { SearchBar(SearchUi("old"), SearchCallbacks(onWords = { got += it })) }
        rule.waitForIdle()
        rule.onNodeWithContentDescription("Search").assertIsFocused().performTextInput("new")
        assertEquals(listOf("new"), got)
    }

    @Test fun `Back and the arrow end the search`() {
        var closed = 0
        rule.setContent { SearchBar(SearchUi("a"), SearchCallbacks(onClose = { closed++ })) }
        rule.runOnIdle { rule.activity.onBackPressedDispatcher.onBackPressed() }
        rule.onNodeWithContentDescription("Close search").performClick()
        assertEquals(2, closed); assertTrue(!rule.activity.isFinishing)
    }

    @Test fun `in the live terminal the words go to the search and to nothing else`() {
        val words = ArrayList<String>(); val other = ArrayList<String>()
        rule.setContent {
            TerminalContent(
                TerminalUi("build", "box", TermState.Live, composer = ComposerUi(), search = SearchUi()),
                TerminalCallbacks(onKey = { other += QuickKeys.label(it) }, search = SearchCallbacks(onWords = { words += it }), composer = ComposerCallbacks(onDraft = { other += it }, onSend = { other += "send" })),
            ) {}
        }
        rule.onNodeWithContentDescription("Search").performTextInput("ls")
        assertEquals(listOf("ls"), words); assertTrue(other.isEmpty())
        rule.onNodeWithText("Esc").assertDoesNotExist(); rule.onNodeWithContentDescription("Send").assertDoesNotExist()
    }

    @Test fun `the live terminal opens it with one tap, the screen text from the menu, the chat does not have it`() {
        var opened = 0
        var chat by mutableStateOf(false); var live by mutableStateOf(true)
        rule.setContent {
            if (live) TerminalContent(TerminalUi("build", "box", TermState.Live), TerminalCallbacks(onSearch = { opened++ })) {}
            else AgentContent(AgentUi(row, output, true, "", chat = if (chat) emptyList() else null), AgentCallbacks(onSearch = { opened++ }))
        }
        rule.onNodeWithContentDescription("Search").performClick()
        live = false
        rule.onNodeWithContentDescription("More").performClick(); rule.onNodeWithText("Search").performClick()
        assertEquals(2, opened)
        chat = true
        rule.onNodeWithContentDescription("More").performClick(); rule.onNodeWithText("Search").assertDoesNotExist()
    }

    @Test fun `5,000 lines - each match comes into view, the history arrives above it, and output leaves it there`() {
        var lines = (1..5_000).map { if (it in listOf(7, 2_500, 4_990)) "needle $it" else "line $it" }
        fun read(n: Int) = ScreenText(lines.takeLast(n).joinToString("\n"), lines.size <= n)
        var screen by mutableStateOf(read(400))
        val f = OutputFinder("needle") { read(it) }
        rule.setContent {
            LaunchedEffect(f) { f.run(400) { screen } }
            AgentContent(AgentUi(row, "", true, "", search = f.ui, log = f.log, hits = f.hits), AgentCallbacks(search = SearchCallbacks(onPrevious = f::previous, onNext = f::next)))
        }
        fun until(count: String) = runCatching { rule.waitUntil(10_000) { rule.waitForIdle(); f.ui.count == count } }.getOrElse { throw AssertionError("wanted $count, got ${f.ui}", it) }
        until("3 of 3"); rule.waitForIdle(); rule.onNodeWithText("needle 4990").assertIsDisplayed()
        rule.onNodeWithContentDescription("Previous match").performClick(); rule.onNodeWithText("needle 2500").assertIsDisplayed()
        lines = lines + (1..100).map { if (it == 50) "needle new" else "more $it" }
        screen = read(400)
        until("2 of 4"); rule.waitForIdle(); rule.onNodeWithText("needle 2500").assertIsDisplayed()
        rule.onNodeWithContentDescription("Previous match").performClick(); rule.onNodeWithText("needle 7").assertIsDisplayed()
        assertEquals(null, f.ui.note)
    }
}
