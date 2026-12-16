package dev.dickey.herdroid.backend

import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class RenameRulesTest {
    @Test fun `herdr-core and plain panes take any name, trimmed and capped`() {
        assertEquals(RenameRules.Result.Ok("Build box"), RenameRules.check("  Build box ", strict = false))
        assertEquals(RenameRules.Result.Ok("a".repeat(40)), RenameRules.check("a".repeat(60), strict = false))
        assertTrue(RenameRules.check("   ", strict = false) is RenameRules.Result.Invalid)
    }

    @Test fun `a Herdr TUI agent name is made to fit its rule and the change is said out loud`() {
        assertEquals(RenameRules.Result.Ok("build-box", note = "Saved as build-box"), RenameRules.check("Build box", strict = true))
        assertEquals(RenameRules.Result.Ok("api", note = null), RenameRules.check("api", strict = true))
        assertEquals(RenameRules.Result.Ok("x-1", note = "Saved as x-1"), RenameRules.check("1x 1", strict = true)) // must start with a letter
        assertEquals("a".repeat(32), (RenameRules.check("a".repeat(50), strict = true) as RenameRules.Result.Ok).name)
    }

    @Test fun `nothing usable left is refused with a reason`() {
        val r = RenameRules.check("123 !!!", strict = true)
        assertTrue(r is RenameRules.Result.Invalid)
        assertTrue((r as RenameRules.Result.Invalid).why.contains("letter"))
    }

    @Test fun `the name rule applies to a TUI agent only`() {
        assertTrue(RenameRules.strictFor(BackendKind.Tui, "w1:p1", isAgent = true))
        assertTrue(!RenameRules.strictFor(BackendKind.Tui, "w1:p1", isAgent = false))
        assertTrue(!RenameRules.strictFor(BackendKind.Core, "t1", isAgent = true))
        assertTrue(RenameRules.strictFor(BackendKind.Both, "tui:w1:p1", isAgent = true))
        assertTrue(!RenameRules.strictFor(BackendKind.Both, "core:t1", isAgent = true))
    }
}
