package dev.dickey.herdroid.ui.links

import dev.dickey.herdroid.backend.Agent
import dev.dickey.herdroid.backend.AgentRef
import dev.dickey.herdroid.backend.AgentRow
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class LinkFinderTest {
    private fun urls(text: String) = LinkFinder.find(text).map { text.substring(it.start, it.end) }
    private fun web(text: String) = LinkFinder.find(text).single() as FoundLink.Web
    private fun asks(text: String) = web(text).let { it.unsure || it.address.ask }

    @Test fun `punctuation and closing brackets around an address are not part of it`() {
        val u = "https://example.com/a"
        for (t in listOf("See $u.", "($u)", "[docs]($u)", "<$u>", "\"$u\"", "'$u', next", "$u, and", "$u!?", "**$u**", "`$u`", "[$u]", "│ $u │", "$u: done", "$u\tx", "见$u。"))
            assertEquals(t, listOf(u), urls(t))
    }

    @Test fun `brackets that belong to the address stay`() {
        assertEquals(listOf("https://example.com/wiki/A_(b)"), urls("(https://example.com/wiki/A_(b))"))
        assertEquals(listOf("http://[::1]:3000/x"), urls("on http://[::1]:3000/x."))
    }

    @Test fun `two addresses with only a comma between them are two`() {
        assertEquals(listOf("https://a.example/1", "https://b.example/2"), urls("https://a.example/1,https://b.example/2"))
        assertEquals(listOf("https://a.example/go?to=https://b.example/2"), urls("https://a.example/go?to=https://b.example/2"))
    }

    @Test fun `only http and https are found`() {
        for (t in listOf("javascript:alert(1)", "intent://x#Intent;end", "file:///etc/hosts", "tel:123", "ftp://example.com", "example.com", "xhttp://example.com", "http:", "https://", "https://...", "https://\$HOST/x", "https://%61.example"))
            assertEquals(t, emptyList<String>(), urls(t))
    }

    @Test fun `an ordinary https address opens at once, plain http asks`() {
        assertFalse(asks("https://example.com/a?b=c#d"))
        assertFalse(asks("https://10.0.2.2:8443/x"))
        assertTrue(asks("http://example.com"))
    }

    @Test fun `tricks ask and show where it really goes`() {
        val user = web("https://example.com@evil.example/x")
        assertTrue(user.address.ask); assertEquals("evil.example", user.address.host)
        val twice = web("https://a@b.example:pw@evil.example/@good.example")
        assertEquals("evil.example", twice.address.host)
        val cyrillic = web("https://ex\u0430mple.com/")
        assertTrue(cyrillic.address.ask); assertTrue(cyrillic.address.url, cyrillic.address.host.startsWith("xn--"))
        assertTrue(asks("https://3232235777/")); assertTrue(asks("https://0x7f.1/"))
        assertTrue("right-to-left mark", asks("go \u202Ehttps://example.com/a"))
        assertTrue("invisible mark", asks("https://example.com\u200B.evil.example/"))
        assertTrue("slash look-alike", asks("https://example.com\u2215x.evil.example/"))
        assertTrue("backslash", asks("https://evil.example\\@example.com/"))
        assertFalse("a mark on another line", asks("\u202Eabc\nhttps://example.com/a"))
    }

    @Test fun `an address the program cut short asks`() {
        assertTrue(asks("https://example.com/long...")); assertTrue(asks("https://example.com/long\u2026")); assertTrue(asks("https://example.com/users/{id}"))
    }

    @Test fun `what is opened is plain ASCII`() {
        val a = WebAddress.parse("https://example.com/a b\u202E\u00E9|\\")!!
        assertEquals("https://example.com/a%20b%E2%80%AE%C3%A9%7C%5C", a.url)
        assertEquals("https://example.com/X", WebAddress.parse("HTTPS://Example.COM/X")!!.url)
    }

    @Test fun `what is no web address is refused`() {
        for (t in listOf("intent:x", "file:///x", "javascript:https://x", "https:/x", "https://evil.example\\@example.com", "https://a b.example", "https://x:99999/", "https://x:8a/", "https://a..b/", "https://\u2100.example/", "https://-.-@/", "https://[zz]/", " https://x", "https://" + "a".repeat(300)))
            assertNull(t, WebAddress.parse(t))
    }

    @Test fun `words that are not the address are noticed`() {
        val a = WebAddress.parse("https://example.com/")!!
        for (t in listOf("https://example.com", "https://EXAMPLE.com/", " example.com ")) assertTrue(t, a.shownAs(t))
        for (t in listOf("the docs", "https://example.org", "http://example.com", "https://example.com/x", "https://example.com\u200B", "")) assertFalse(t, a.shownAs(t))
    }

    @Test(timeout = 10_000) fun `very long hostile lines stay fast`() {
        val n = 400_000
        for (t in listOf("(".repeat(n), "http".repeat(n / 4), "https://".repeat(n / 8), "https://a.example/" + ")".repeat(n), "https://a.example/" + "(".repeat(n), "https://a.example/" + ".".repeat(n),
            "https://a.example/ ".repeat(n / 19), "\u202E" + "https://a.example/ ".repeat(n / 19), "https://a" + "@".repeat(n), "t7/".repeat(n / 3), "box/t7 ".repeat(n / 7), "t" + "1".repeat(n), "https://" + "a.".repeat(4000)))
            LinkFinder.find(t, addresses)
    }

    // Terminal addresses

    private fun row(machine: String, name: String, id: String) = AgentRow(Agent(machine, id, id), name)
    private val self = AgentRef("m1", "t1")
    private val rows = listOf(row("m1", "Laptop", "t1"), row("m1", "Laptop", "t7"), row("m2", "box", "t7"), row("m2", "box", "core:t8"), row("m2", "box", "tui:t9"), row("m3", "Work Mac", "t2"), row("m4", "twin", "t3"), row("m5", "twin", "t3"))
    private val addresses = AgentAddresses.of(rows, self)
    private fun jumps(text: String) = LinkFinder.find(text, addresses).map { text.substring(it.start, it.end) to (it as FoundLink.Terminal).ref }

    @Test fun `an address in the list jumps to its agent`() {
        assertEquals(listOf("t7" to AgentRef("m1", "t7")), jumps("Ask t7."))
        assertEquals(listOf("box/t7" to AgentRef("m2", "t7"), "t7" to AgentRef("m1", "t7")), jumps("box/t7, (t7)"))
        assertEquals(listOf("Laptop/t7" to AgentRef("m1", "t7")), jumps("from=\"Laptop/t7\""))
        assertEquals(listOf("Work Mac/t2" to AgentRef("m3", "t2")), jumps("see Work Mac/t2: done"))
        assertEquals("a machine with both servers", listOf("box/t8" to AgentRef("m2", "core:t8")), jumps("box/t8"))
    }

    @Test fun `everything else stays text`() {
        for (t in listOf("t1", "t2", "t99", "box/t1", "box/t9", "other/t7", "twin/t3", "src/box/t7", "box/t7/x", "xbox/t7", "at7", "T7", "t7x", "t7.micro", "t7:3", "t7-large", "t7_a", "/t7", "t07", "t7(x)", "\$t7", "t7=1", "test", "t", "box", "box/"))
            assertEquals(t, emptyList<Any>(), jumps(t))
        assertEquals("inside a web address", 1, LinkFinder.find("https://example.com/box/t7 x", addresses).size)
    }

    @Test fun `words in look-alike letters are never the address`() {
        val fake = WebAddress.parse("https://xn--ggle-55da.com")!!
        assertFalse("the address alone is plain", fake.ask)
        for (t in listOf("https://g\u043E\u043Egle.com", "g\u043E\u043Egle.com", "https://\uFF47oogle.com")) assertFalse(t, fake.shownAs(t))
        assertFalse(WebAddress.parse("https://google.com")!!.shownAs("https://\uFF47oogle.com"))
        assertTrue(fake.shownAs("https://xn--ggle-55da.com"))
    }

    @Test(timeout = 20_000) fun `a text full of short links stays fast`() { assertEquals(500_000, LinkFinder.find("http://a ".repeat(500_000)).size) }

    @Test fun `text close to the colour behind it is hard to see`() {
        val black = 0xFF000000.toInt()
        for (c in listOf(0xFF000000, 0xFF010101, 0xFF1E1E1E, 0xFF333333)) assertTrue(c.toString(16), hardToSee(c.toInt(), black))
        for (c in listOf(0xFFE6E6E6, 0xFF6B6B6B, 0xFF8A8A8A, 0xFF6CA8F0, 0xFFE06C75)) assertFalse(c.toString(16), hardToSee(c.toInt(), black))
        assertTrue(hardToSee(0xFFFFFFFF.toInt(), 0xFFF0F0F0.toInt())); assertFalse(hardToSee(black, 0xFFFFFFFF.toInt()))
    }
}
