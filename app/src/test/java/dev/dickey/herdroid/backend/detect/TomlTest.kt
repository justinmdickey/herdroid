package dev.dickey.herdroid.backend.detect

import org.junit.Assert.assertEquals
import org.junit.Assert.assertThrows
import org.junit.Test

class TomlTest {
    @Test fun `reads keys, strings, numbers, booleans and tables`() {
        val d = Toml.parse(
            """
            # a comment
            id = "claude"   # trailing
            version = "2026.10.11.1"
            min_engine_version = 3
            skip = true
            lit = 'a\d+\s'
            esc = "tab\there é \"q\""

            [[rules]]
            id = "one"
            priority = -10

            [[rules]]
            id = "two"
            """.trimIndent(),
        )
        assertEquals("claude", d["id"]); assertEquals(3L, d["min_engine_version"]); assertEquals(true, d["skip"])
        assertEquals("a\\d+\\s", d["lit"]); assertEquals("tab\there é \"q\"", d["esc"])
        val rules = d["rules"] as List<*>
        assertEquals(2, rules.size)
        assertEquals(-10L, (rules[0] as Map<*, *>)["priority"])
        assertEquals("two", (rules[1] as Map<*, *>)["id"])
    }

    @Test fun `reads arrays and inline tables that span lines, with comments and trailing commas`() {
        val d = Toml.parse(
            """
            any = [
              { contains = ["a", "b"] },   # first
              { contains = ["c"], any = [
                { contains = ["d"] },
              ] },
            ]
            empty = []
            """.trimIndent(),
        )
        val any = d["any"] as List<*>
        assertEquals(2, any.size)
        assertEquals(listOf("a", "b"), (any[0] as Map<*, *>)["contains"])
        assertEquals(1, ((any[1] as Map<*, *>)["any"] as List<*>).size)
        assertEquals(emptyList<Any>(), d["empty"])
    }

    @Test fun `reads triple-quoted strings`() {
        val d = Toml.parse("re = '''\n(?x) a \\s b\n  c\n'''\nb = \"\"\"x\\ny\"\"\"\n")
        assertEquals("(?x) a \\s b\n  c\n", d["re"]); assertEquals("x\ny", d["b"])
    }

    @Test fun `refuses what it does not read instead of guessing`() {
        assertThrows(Toml.TomlException::class.java) { Toml.parse("x = 1.5") }
        assertThrows(Toml.TomlException::class.java) { Toml.parse("x = 2026-01-01") }
        assertThrows(Toml.TomlException::class.java) { Toml.parse("x = \"unterminated") }
        assertThrows(Toml.TomlException::class.java) { Toml.parse("x = 1\nx = 2") }
        assertThrows(Toml.TomlException::class.java) { Toml.parse("x = [1, 2") }
    }
}
