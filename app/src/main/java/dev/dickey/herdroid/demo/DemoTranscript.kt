package dev.dickey.herdroid.demo

import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.JsonPrimitive

/** A short invented conversation in Claude Code's transcript format, so demo machines show the chat view. */
object DemoTranscript {
    const val PATH = "/home/demo/.claude/projects/demo/demo-session.jsonl"

    /** The call that waits: the one [DemoPrompts.script] asks about. */
    private val input = JsonObject(mapOf("command" to JsonPrimitive(DemoPrompts.SCRIPT), "description" to JsonPrimitive(DemoPrompts.ABOUT))).toString()

    private val lines = listOf(
        """{"type":"user","uuid":"d1","sessionId":"demo","timestamp":"2026-01-05T09:00:00.000Z","message":{"role":"user","content":"The billing tests fail on the rounding of tax. Can you find out why?"}}""",
        """{"type":"assistant","uuid":"d2","timestamp":"2026-01-05T09:00:04.000Z","message":{"id":"m1","role":"assistant","content":[{"type":"text","text":"I'll start with the tax calculation and the failing test."},{"type":"tool_use","id":"t1","name":"Grep","input":{"pattern":"roundTax"}}]}}""",
        """{"type":"user","uuid":"d3","timestamp":"2026-01-05T09:00:05.000Z","message":{"role":"user","content":[{"type":"tool_result","tool_use_id":"t1","content":"src/billing/Tax.kt:41: fun roundTax(cents: Double): Long"}]}}""",
        """{"type":"assistant","uuid":"d4","timestamp":"2026-01-05T09:00:08.000Z","message":{"id":"m2","role":"assistant","content":[{"type":"tool_use","id":"t2","name":"Read","input":{"file_path":"/home/demo/work/billing/src/billing/Tax.kt"}}]}}""",
        """{"type":"user","uuid":"d5","timestamp":"2026-01-05T09:00:09.000Z","message":{"role":"user","content":[{"type":"tool_result","tool_use_id":"t2","content":"fun roundTax(cents: Double): Long = cents.toLong()"}]}}""",
        """{"type":"assistant","uuid":"d6","timestamp":"2026-01-05T09:00:15.000Z","message":{"id":"m3","role":"assistant","content":[{"type":"text","text":"Found it. `roundTax` **truncates** instead of rounding, so every odd cent is lost.\n\n```kotlin\nfun roundTax(cents: Double): Long = Math.round(cents)\n```\n\nI'll change it and run the tests."},{"type":"tool_use","id":"t3","name":"Bash","input":""" + input + "}]}}",
    )

    /** The conversation of the release helper: its waiting call is the one [DemoPrompts.push] asks about. */
    const val PUSH_PATH = "/home/demo/.claude/projects/demo/demo-push.jsonl"
    private val pushInput = JsonObject(mapOf("command" to JsonPrimitive(DemoPrompts.PUSH), "description" to JsonPrimitive(DemoPrompts.PUSH_ABOUT))).toString()
    val pushBytes: ByteArray = (listOf(
        """{"type":"user","uuid":"p1","sessionId":"demo2","timestamp":"2026-01-05T09:00:00.000Z","message":{"role":"user","content":"Cut the 2.1 release."}}""",
        """{"type":"assistant","uuid":"p2","timestamp":"2026-01-05T09:00:09.000Z","message":{"id":"p1","role":"assistant","content":[{"type":"text","text":"The notes are written and the tag is ready. Next I'll push it."},{"type":"tool_use","id":"p1","name":"Bash","input":""" + pushInput + "}]}}",
    ).joinToString("\n") + "\n").toByteArray()

    /** The file as bytes. */
    val bytes: ByteArray = (lines.joinToString("\n") + "\n").toByteArray()
}
