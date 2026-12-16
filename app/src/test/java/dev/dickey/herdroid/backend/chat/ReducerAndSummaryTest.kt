package dev.dickey.herdroid.backend.chat

import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.JsonPrimitive
import kotlinx.serialization.json.buildJsonObject
import kotlinx.serialization.json.put
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

class ReducerAndSummaryTest {
    private fun args(vararg kv: Pair<String, String>) = JsonObject(kv.associate { it.first to JsonPrimitive(it.second) })

    @Test fun `summaries by tool`() {
        assertEquals("git status", ToolSummary.of("Bash", args("command" to "git status\nmore")))
        assertEquals("Config.kt", ToolSummary.of("Read", args("file_path" to "/a/b/Config.kt")))
        assertEquals("Config.kt", ToolSummary.of("Edit", args("file_path" to "/a/b/Config.kt")))
        assertEquals("TODO", ToolSummary.of("Grep", args("pattern" to "TODO")))
        assertEquals("Fix tests", ToolSummary.of("Task", args("description" to "Fix tests", "prompt" to "long")))
        assertEquals("Plan", ToolSummary.of("TodoWrite", JsonObject(emptyMap())))
    }

    @Test fun `an unknown tool gets its first short string argument, else nothing`() {
        assertEquals("hello", ToolSummary.of("mystery", args("x" to "hello")))
        assertEquals("", ToolSummary.of("mystery", JsonObject(emptyMap())))
        assertEquals("", ToolSummary.of("mystery", args("x" to "y".repeat(500))))
    }

    @Test fun `a codex command array shows its script`() {
        val a = buildJsonObject { put("command", kotlinx.serialization.json.JsonArray(listOf("bash", "-lc", "ls -la").map(::JsonPrimitive))) }
        assertEquals("ls -la", ToolSummary.of("shell", a))
    }

    @Test fun `long input and output are clipped`() {
        val r = ChatReducer()
        r.apply(ChatEvent.ToolUse("1", "c", "Bash", args("command" to "x".repeat(10_000))))
        r.apply(ChatEvent.ToolOut("c", "y".repeat(20_000), false))
        val c = r.snapshot().single() as ToolCall
        assertTrue(c.input!!.length < 2_100); assertTrue(c.output!!.length < 4_100)
    }

    @Test fun `a result for a call it never saw is dropped, and the list is capped`() {
        val r = ChatReducer(cap = 5)
        r.apply(ChatEvent.ToolOut("nope", "x", false))
        assertEquals(0, r.snapshot().size)
        repeat(9) { r.apply(ChatEvent.Say("u$it", Speaker.User, "m$it")) }
        assertEquals(listOf("m4", "m5", "m6", "m7", "m8"), r.snapshot().map { (it as UserMsg).text })
    }
}
