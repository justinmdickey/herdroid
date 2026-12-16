package dev.dickey.herdroid.ssh

import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

class ShellQuoteTest {
    private val hostile = listOf(
        "plain", "", "two words", "it's", "a'b'c", "x'; rm -rf / #", "\$(id) `id` \${HOME}", "say \"hi\"", "back\\slash", "tail\\", "new\nline",
        "'", "''", "\\'", "\u00e9\u00fc \u2603", "*?[a-z]~ !history",
    )

    private fun viaSh(quotedArgs: String): List<String> {
        // printf prints each argument followed by NUL, so any content survives the round trip.
        val p = ProcessBuilder("sh", "-c", "printf '%s\\0' $quotedArgs").redirectErrorStream(true).start()
        val out = p.inputStream.readBytes().toString(Charsets.UTF_8); p.waitFor()
        return if (out.isEmpty()) emptyList() else out.removeSuffix("\u0000").split('\u0000')
    }

    @Test fun `every hostile string comes back from a real shell unchanged`() {
        for (h in hostile) assertEquals("for <$h>", listOf(h), viaSh(ShellQuote.single(h)))
    }

    @Test fun `a joined command keeps each argument as one word`() {
        val argv = listOf("htop", "--filter", "a b; c", "it's", "\$HOME")
        assertEquals(argv, viaSh(ShellQuote.join(argv)))
    }

    @Test fun `quoted text has no raw backslash-quote pair, so fish reads it the same as sh`() {
        for (h in hostile) assertTrue("<$h> -> ${ShellQuote.single(h)}", !ShellQuote.single(h).contains("\\'"))
    }

    @Test fun `a bare safe word is left readable`() {
        assertEquals("htop", ShellQuote.word("htop"))
        assertEquals("'a b'", ShellQuote.word("a b"))
    }
}
