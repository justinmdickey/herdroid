package dev.dickey.herdroid.ui.agent

import org.junit.Assert.assertEquals
import org.junit.Test

class NumberedPromptTest {
    @Test fun `Claude Code style choices give 1 2 3`() {
        val s = "Do you want to proceed?\n❯ 1. Yes\n  2. Yes, and don't ask again\n  3. No, tell Claude what to do differently\n\n(esc to cancel)"
        assertEquals(listOf("1", "2", "3"), NumberedPrompt.digits(s))
    }

    @Test fun `two options give two keys`() {
        assertEquals(listOf("1", "2"), NumberedPrompt.digits("Continue?\n 1) Yes\n 2) No\n"))
    }

    @Test fun `a lone number, a plain list not starting at 1 and ordinary text give none`() {
        assertEquals(emptyList<String>(), NumberedPrompt.digits("Step 1. is done\n"))
        assertEquals(emptyList<String>(), NumberedPrompt.digits("3. three\n4. four\n"))
        assertEquals(emptyList<String>(), NumberedPrompt.digits("hello\nworld"))
    }

    @Test fun `an old numbered list far above the prompt does not count`() {
        val old = "1. a\n2. b\n" + (1..30).joinToString("\n") { "line $it" }
        assertEquals(emptyList<String>(), NumberedPrompt.digits(old))
    }

    @Test fun `colour escapes in the screen do not hide the options`() {
        assertEquals(listOf("1", "2"), NumberedPrompt.digits("\u001b[1m❯ 1. Yes\u001b[0m\n  2. No"))
    }
}
