package dev.dickey.herdroid.ui.links

import androidx.activity.ComponentActivity
import androidx.compose.runtime.Composable
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.semantics.SemanticsActions
import androidx.compose.ui.test.isDialog
import androidx.compose.ui.test.junit4.createAndroidComposeRule
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.performClick
import androidx.compose.ui.test.performTouchInput
import androidx.compose.ui.text.AnnotatedString
import androidx.compose.ui.text.TextLayoutResult
import com.github.takahirom.roborazzi.captureRoboImage
import dev.dickey.herdroid.backend.Agent
import dev.dickey.herdroid.backend.AgentRef
import dev.dickey.herdroid.backend.AgentRow
import dev.dickey.herdroid.ui.ComposeRule
import dev.dickey.herdroid.ui.Shots
import dev.dickey.herdroid.ui.Shots.shot
import dev.dickey.herdroid.ui.agent.chat.ChatMarkdown
import dev.dickey.herdroid.ui.text.FittedScreen
import dev.dickey.herdroid.ui.theme.HerdroidTheme
import dev.dickey.herdroid.ui.theme.ThemeMode
import dev.dickey.herdroid.ui.theme.ThemeState
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.Shadows.shadowOf
import org.robolectric.annotation.Config
import org.robolectric.annotation.GraphicsMode

@RunWith(RobolectricTestRunner::class)
@GraphicsMode(GraphicsMode.Mode.NATIVE)
@Config(sdk = [36], qualifiers = "w393dp-h851dp-xxhdpi")
class LinksUiTest {
    @get:Rule val rule: ComposeRule = createAndroidComposeRule<ComponentActivity>()
    private val did = mutableListOf<String>()
    private val rows = listOf(AgentRow(Agent("m", "t1", "me"), "Laptop"), AgentRow(Agent("m", "t7", "x"), "Laptop"), AgentRow(Agent("n", "t7", "y"), "box"))
    private val links = Links(AgentAddresses.of(rows, AgentRef("m", "t1")), { a, ask -> did += (if (ask) "ask " else "open ") + a.url }, { did += "agent " + it.encode() })

    private fun show(content: @Composable () -> Unit) {
        rule.setContent { CompositionLocalProvider(LocalLinks provides links, content = content) }
        repeat(4) { Thread.sleep(100); rule.waitForIdle() }
    }

    /** Taps a [letter] of [words] in the text that has them, as a finger would. */
    private fun tap(words: String, letter: Int = 0): List<String> {
        did.clear()
        val node = rule.onNodeWithText(words, substring = true)
        val layouts = mutableListOf<TextLayoutResult>()
        node.fetchSemanticsNode().config[SemanticsActions.GetTextLayoutResult].action!!(layouts)
        val at = layouts.single().let { it.getBoundingBox(it.layoutInput.text.text.indexOf(words) + letter) }.center
        node.performTouchInput { down(Offset(at.x, at.y)); up() }
        rule.waitForIdle()
        return did.toList()
    }

    @Test fun `links in a chat message open, ask or stay text`() {
        show {
            ChatMarkdown(
                "Plain https://example.com/a here. [the wiki](https://example.com/wiki) and [https://good.example](https://evil.example/x).\n\n" +
                    "Files: [Tax.kt](src/Tax.kt) and [run](intent://x).\n\n\n\n# A\n\n# B\n\nCode `http://localhost:3000` and `box/t7`. Ask t7 now.\n\nBy [ref] too.\n\n[ref]: https://example.com/ref",
            )
        }
        assertEquals(listOf("open https://example.com/a"), tap("https://example.com/a"))
        assertEquals(listOf("ask https://example.com/wiki"), tap("the wiki"))
        assertEquals(listOf("ask https://evil.example/x"), tap("https://good.example"))
        assertEquals(emptyList<String>(), tap("Tax.kt")); assertEquals(emptyList<String>(), tap("run"))
        assertEquals(listOf("ask http://localhost:3000"), tap("http://localhost"))
        assertEquals(listOf("agent n|t7"), tap("box/t7"))
        assertEquals(listOf("agent m|t7"), tap("t7 now"))
        assertEquals(listOf("ask https://example.com/ref"), tap("ref"))
    }

    @Test fun `a code block has working links`() {
        show { ChatMarkdown("```\ncurl https://example.com/api\n```") }
        assertEquals(listOf("open https://example.com/api"), tap("https://example.com/api", letter = 8))
    }

    @Test fun `links in the screen text work, an address that may go on in the next line asks`() {
        show { FittedScreen("\u001b[32mRun\u001b[0m https://example.com/a and box/t7\n" + "https://example.com/" + "b".repeat(40) + "\nccc") }
        assertEquals(listOf("open https://example.com/a"), tap("https://example.com/a"))
        assertEquals(listOf("agent n|t7"), tap("box/t7"))
        assertEquals(listOf("ask https://example.com/" + "b".repeat(40)), tap("https://example.com/b"))
    }

    @Test fun `text without links is left alone`() {
        val t = AnnotatedString("nothing here")
        assertTrue(links.mark(t) === t)
    }

    @Test fun `the host asks first, then opens the browser`() {
        rule.setContent { LinkHost(AgentRef("m", "t1"), rows, {}) { FittedScreen("http://example.com/a") } }
        rule.waitForIdle()
        tap("http://example.com/a")
        val app = shadowOf(rule.activity.application)
        assertFalse(app.nextStartedActivity?.dataString == "http://example.com/a")
        rule.onNodeWithText("Cancel").performClick()
        tap("http://example.com/a")
        rule.onNodeWithText("Open").performClick()
        rule.waitForIdle()
        val started = generateSequence { shadowOf(rule.activity).nextStartedActivity ?: app.nextStartedActivity }.map { it.dataString }.toList()
        assertEquals(listOf("http://example.com/a"), started)
    }

    @Test fun openLinkDialog() {
        val a = WebAddress.parse("http://example.com@login.evil.example:8080/account?next=/home")!!
        ThemeState.set(ThemeMode.Dark)
        rule.setContent { HerdroidTheme { OpenLinkDialog(a, {}, {}) } }
        // A dialog is a window of its own, so it is not in the root that shot() takes.
        for (dark in listOf(true, false)) {
            ThemeState.set(if (dark) ThemeMode.Dark else ThemeMode.Light)
            rule.waitForIdle()
            rule.onNode(isDialog()).captureRoboImage("${Shots.DIR}/open-link-${if (dark) "dark" else "light"}.png")
        }
        ThemeState.set(ThemeMode.Dark)
    }

    @Test fun screenLinks() = with(rule) {
        shot("screen-links") { CompositionLocalProvider(LocalLinks provides links) { FittedScreen("● All tests pass\n\n  Report: https://example.com/runs/212\n  Next: box/t7 can deploy, t7 has the notes.\n\n> ") } }
    }

    @Test fun `a label in look-alike letters asks`() {
        show { ChatMarkdown("[https://g\u043E\u043Egle.com](https://xn--ggle-55da.com) and [g\u043E\u043Egle.com][r]\n\n[r]: https://xn--ggle-55da.com") }
        assertEquals(listOf("ask https://xn--ggle-55da.com"), tap("https://g"))
        assertEquals(listOf("ask https://xn--ggle-55da.com"), tap("g\u043E\u043Egle.com", letter = 2))
    }

    @Test fun `an address with a part one cannot see asks, coloured and dim ones do not`() {
        show { FittedScreen("https://a.example\u001b[30m.evil.example/x\u001b[0m\nhttps://b.example\u001b[38;2;9;9;9m.evil.example\u001b[0m\nhttps://c.example\u001b[31;41m.evil.example\u001b[0m\nhttps://d.example\u001b[7;38;2;0;0;0m.evil.example\u001b[0m\n" +
            "\u001b[34mhttps://ok.example/\u001b[1mbold\u001b[0m \u001b[2mhttps://dim.example\u001b[0m \u001b[30mhid\u001b[0m https://next.example") }
        for (h in listOf("a", "b", "c", "d")) assertTrue(h, tap("https://$h.example").single().startsWith("ask "))
        assertEquals(listOf("open https://ok.example/bold"), tap("https://ok"))
        assertEquals(listOf("open https://dim.example"), tap("https://dim"))
        assertEquals(listOf("open https://next.example"), tap("https://next"))
    }
}
