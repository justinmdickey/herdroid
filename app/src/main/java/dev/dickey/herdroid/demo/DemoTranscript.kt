package dev.dickey.herdroid.demo

/** A short invented conversation in Claude Code's transcript format, so demo machines show the chat view. */
object DemoTranscript {
    /** How long a message you send takes to show up in the file. */
    const val DELAY_MS = 1_500L

    private val SESSION = Regex("demo-session-(t\\d+)")
    fun session(agentId: String) = "demo-session-$agentId"
    /** The agent a transcript command is about; null when it names none. */
    fun agentIn(command: String): String? = SESSION.find(command)?.groupValues?.get(1)
    fun path(agentId: String?) = "/home/demo/.claude/projects/demo/" + (agentId?.let(::session) ?: "demo-session") + ".jsonl"

    private val lines = listOf(
        """{"type":"user","uuid":"d1","sessionId":"demo","timestamp":"2026-01-05T09:00:00.000Z","message":{"role":"user","content":"The billing tests fail on the rounding of tax. Can you find out why?"}}""",
        """{"type":"assistant","uuid":"d2","timestamp":"2026-01-05T09:00:04.000Z","message":{"id":"m1","role":"assistant","content":[{"type":"text","text":"I'll start with the tax calculation and the failing test."},{"type":"tool_use","id":"t1","name":"Grep","input":{"pattern":"roundTax"}}]}}""",
        """{"type":"user","uuid":"d3","timestamp":"2026-01-05T09:00:05.000Z","message":{"role":"user","content":[{"type":"tool_result","tool_use_id":"t1","content":"src/billing/Tax.kt:41: fun roundTax(cents: Double): Long"}]}}""",
        """{"type":"assistant","uuid":"d4","timestamp":"2026-01-05T09:00:08.000Z","message":{"id":"m2","role":"assistant","content":[{"type":"tool_use","id":"t2","name":"Read","input":{"file_path":"/home/demo/work/billing/src/billing/Tax.kt"}}]}}""",
        """{"type":"user","uuid":"d5","timestamp":"2026-01-05T09:00:09.000Z","message":{"role":"user","content":[{"type":"tool_result","tool_use_id":"t2","content":"fun roundTax(cents: Double): Long = cents.toLong()"}]}}""",
        """{"type":"user","uuid":"d5b","timestamp":"2026-01-05T09:00:11.000Z","origin":{"kind":"human"},"message":{"role":"user","content":"<hc from=\"t5 changelog\">The release notes are drafted.\nThey mention the tax fix, so tell me if it does not ship.</hc>"}}""",
        """{"type":"assistant","uuid":"d6","timestamp":"2026-01-05T09:00:15.000Z","message":{"id":"m3","role":"assistant","content":[{"type":"text","text":"Found it. `roundTax` **truncates** instead of rounding, so every odd cent is lost.\n\n```kotlin\nfun roundTax(cents: Double): Long = Math.round(cents)\n```\n\nI'll change it and run the tests."},{"type":"tool_use","id":"t3","name":"Bash","input":{"command":"./gradlew test"}}]}}""",
    )

    private val bytes: ByteArray = (lines.joinToString("\n") + "\n").toByteArray()

    /** The file as bytes, with what you [said] (time and text) at the end. */
    fun with(said: List<Pair<Long, String>>): ByteArray = bytes + said.mapIndexed { i, (at, text) ->
        """{"type":"user","uuid":"said-$i","timestamp":"${java.time.Instant.ofEpochMilli(at)}","message":{"role":"user","content":${kotlinx.serialization.json.JsonPrimitive(text)}}}""" + "\n"
    }.joinToString("").toByteArray()
}
