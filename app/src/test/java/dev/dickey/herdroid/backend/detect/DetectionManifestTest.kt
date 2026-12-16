package dev.dickey.herdroid.backend.detect

import dev.dickey.herdroid.backend.detect.DetectionManifest.State
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertThrows
import org.junit.Assert.assertTrue
import org.junit.Test

/** The evaluator against the rule semantics of Herdr's own manifest tests (`src/detect/manifest/tests.rs`), plus every shipped manifest. */
class DetectionManifestTest {
    private fun m(rules: String) = DetectionManifest.parse("id = \"t\"\n$rules")
    private fun eval(man: DetectionManifest, screen: String, title: String = "", progress: String = "") =
        man.evaluate(ScreenRegions.Input(screen, title, progress))

    @Test fun `all bundled manifests parse and every regex compiles`() {
        assertEquals(emptyMap<String, String>(), AgentManifests.failures)
        val ids = AgentManifests.all.keys
        assertEquals(
            setOf("amp", "agy", "claude", "cline", "codex", "cursor", "devin", "droid", "gemini", "grok", "hermes", "kilo", "kimi", "kiro",
                "letta", "maki", "muse", "opencode", "pi", "qodercli", "qwen", "copilot"), ids)
        for ((id, man) in AgentManifests.all) {
            assertEquals(id, man.id); assertTrue("$id has rules", man.rules.isNotEmpty()); assertTrue(man.version.isNotEmpty())
        }
    }

    @Test fun `the highest priority wins and the earlier rule wins a tie`() {
        val man = m("""
            [[rules]]
            id = "low"
            state = "working"
            priority = 10
            contains = ["go"]
            [[rules]]
            id = "high"
            state = "blocked"
            priority = 20
            contains = ["go"]
            [[rules]]
            id = "high-late"
            state = "idle"
            priority = 20
            contains = ["go"]
        """.trimIndent())
        assertEquals("high", eval(man, "Go go go")?.rule?.id)
        assertNull(eval(man, "stop"))
    }

    @Test fun `contains is case blind, regex is not, line_regex needs one line to match`() {
        val man = m("""
            [[rules]]
            id = "c"
            state = "working"
            contains = ["ESC to Interrupt"]
            [[rules]]
            id = "r"
            state = "idle"
            regex = ['^Ready$']
            [[rules]]
            id = "l"
            state = "blocked"
            priority = 5
            line_regex = ['^\s*Proceed\?\s*$']
        """.trimIndent())
        assertEquals("c", eval(man, "x esc to interrupt")?.rule?.id)
        assertNull(eval(man, "ready"))
        assertEquals("l", eval(man, "a\n  Proceed?  \nb")?.rule?.id)
        assertNull(eval(man, "do Proceed? now"))
    }

    @Test fun `all, any and not gates nest`() {
        val man = m("""
            [[rules]]
            id = "g"
            state = "blocked"
            contains = ["approve"]
            any = [{ contains = ["once"] }, { contains = ["session"], not = [{ contains = ["deny"] }] }]
            not = [{ contains = ["done"] }]
            all = [{ contains = ["tool"] }]
        """.trimIndent())
        assertNotNull(eval(man, "approve tool once"))
        assertNotNull(eval(man, "approve tool session"))
        assertNull(eval(man, "approve tool session deny"))
        assertNull(eval(man, "approve tool once done"))
        assertNull(eval(man, "approve once"))
    }

    @Test fun `title and progress rules share the same priority ladder as the screen rules`() {
        val man = m("""
            [[rules]]
            id = "title"
            state = "working"
            priority = 100
            region = "osc_title"
            regex = ['^[⠀-⣿] ']
            [[rules]]
            id = "prog"
            state = "idle"
            priority = 50
            region = "osc_progress"
            regex = ['^4;0']
            [[rules]]
            id = "screen"
            state = "blocked"
            priority = 200
            contains = ["allow?"]
        """.trimIndent())
        assertEquals("title", eval(man, "", "⠋ busy")?.rule?.id)
        assertEquals("prog", eval(man, "", "plain", "4;0;0")?.rule?.id)
        assertEquals("screen", eval(man, "Allow? y/n", "⠋ busy")?.rule?.id)
        assertNull(eval(man, "", "plain"))
    }

    @Test fun `a skip rule says the screen tells nothing`() {
        val man = m("""
            [[rules]]
            id = "viewer"
            state = "unknown"
            priority = 10
            skip_state_update = true
            contains = ["transcript"]
        """.trimIndent())
        val hit = eval(man, "transcript")!!
        assertTrue(hit.skipped); assertEquals(State.Unknown, hit.state)
    }

    @Test fun `regions cut the screen as Herdr's do`() {
        fun r(spec: String, text: String) = ScreenRegions.region(ScreenRegions.Input(text), spec)
        val text = "one\n\ntwo\nthree\n\nfour\n"
        assertEquals("three\n\nfour\n", r("bottom_non_empty_lines(2)", text))
        assertEquals("\nfour\n", r("bottom_lines(2)", text))
        assertEquals("one\n\ntwo\n", r("top_non_empty_lines(2)", text))
        assertEquals(text, r("whole_recent", text))
        assertEquals("", r("bottom_non_empty_lines(2)", ""))
        // Repeated text: the bottom occurrence counts.
        assertEquals("x\ny\n", r("bottom_non_empty_lines(2)", "x\nx\ny\n"))
        val boxed = "above\n──────────\n❯ hi\n──────────\nfooter\n"
        assertEquals("❯ hi\n", r("prompt_box_body", boxed))
        assertEquals("above\n", r("above_prompt_box", boxed))
        assertEquals("above", r("last_non_empty_above_prompt_box", boxed))
        assertEquals("footer\n", r("after_last_horizontal_rule", boxed))
        val codex = "• did a thing\n\n› write tests\n  ? for shortcuts\n"
        assertEquals("  ? for shortcuts\n", r("after_last_prompt_marker", codex))
        assertEquals("• did a thing\n\n", r("before_current_prompt_marker", codex))
        assertEquals("", r("whole_recent_without_current_prompt_marker", codex))
        assertEquals("• did a thing", r("current_prompt_block_marker", codex))
    }

    @Test fun `region names and counts are checked`() {
        assertTrue(ScreenRegions.isValid("bottom_non_empty_lines(12)")); assertTrue(ScreenRegions.isValid("top_non_empty_lines(20)"))
        assertTrue(!ScreenRegions.isValid("top_non_empty_lines(0)")); assertTrue(!ScreenRegions.isValid("bottom_lines(x)")); assertTrue(!ScreenRegions.isValid("nowhere"))
    }

    @Test fun `a manifest this evaluator cannot use is refused with a reason`() {
        assertThrows(IllegalArgumentException::class.java) { DetectionManifest.parse("id = \"t\"\nmin_engine_version = 9\n[[rules]]\nid = \"a\"") }
        assertThrows(IllegalArgumentException::class.java) { m("[[rules]]\nid = \"a\"\nregion = \"nowhere\"") }
        assertThrows(IllegalArgumentException::class.java) { m("[[rules]]\nid = \"a\"\nregex = ['(']") }
        assertThrows(IllegalArgumentException::class.java) { m("[[rules]]\nid = \"a\"\nstate = \"asleep\"") }
        assertThrows(IllegalArgumentException::class.java) { m("[[rules]]\nid = \"a\"\n[[rules]]\nid = \"a\"") }
        assertThrows(IllegalArgumentException::class.java) { DetectionManifest.parse("id = \"t\"") }
    }
}
