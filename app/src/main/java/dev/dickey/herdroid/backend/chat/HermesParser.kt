package dev.dickey.herdroid.backend.chat

import dev.dickey.herdroid.backend.AgentProgram
import dev.dickey.herdroid.backend.chat.J.a
import dev.dickey.herdroid.backend.chat.J.asObj
import dev.dickey.herdroid.backend.chat.J.o
import dev.dickey.herdroid.backend.chat.J.str
import kotlinx.serialization.json.JsonArray
import kotlinx.serialization.json.JsonElement
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.JsonPrimitive

/**
 * Hermes keeps its conversations in a SQLite database (`~/.hermes/state.db`, tables `sessions` with a `cwd` and `messages` with
 * `role`, `content`, `tool_calls`, `tool_call_id`, `reasoning`). Nothing there can be tailed as a file, so the locator's row reader
 * (a short python3 script on the machine) prints each message row as one JSON line, and this parses those lines.
 * Verified from source (persistence/sqlite/_schema_ddl.py), not from a captured database.
 */
object HermesParserV1 : TranscriptParser {
    override val program = AgentProgram.Hermes
    override val version = 1
    override val basis = Basis.Source

    override fun sniff(lines: List<String>): Boolean = lines.any { l -> J.obj(l)?.let { it.str("role") != null && it["id"] != null } == true }

    private fun num(e: JsonElement?): String? = (e as? JsonPrimitive)?.content

    override fun parse(line: String, at: Long): LineResult {
        val o = J.obj(line) ?: return LineResult.BAD
        val role = o.str("role") ?: return LineResult.unknown(null)
        val id = "m" + (num(o["id"]) ?: at.toString())
        val ms = (o["timestamp"] as? JsonPrimitive)?.content?.toDoubleOrNull()?.let { (it * 1000).toLong() }
        val text = text(o["content"])
        return when (role) {
            "user" -> if (text.isBlank()) LineResult.noise(role) else LineResult.chat(ChatEvent.Say(id, Speaker.User, text.trim(), ms))
            "assistant" -> {
                val ev = ArrayList<ChatEvent>()
                o.str("reasoning")?.takeIf { it.isNotBlank() }?.let { ev += ChatEvent.Think("$id:r", it, ms) }
                if (text.isNotBlank()) ev += ChatEvent.Say(id, Speaker.Agent, text.trim(), ms, group = id)
                calls(o["tool_calls"]).forEachIndexed { i, c ->
                    val f = c.o("function")
                    val args = (f?.get("arguments") as? JsonPrimitive)?.takeIf { it.isString }?.content?.let { J.obj(it) } ?: f?.o("arguments") ?: JsonObject(emptyMap())
                    ev += ChatEvent.ToolUse("$id:$i", c.str("id") ?: "$id:$i", f?.str("name") ?: c.str("name") ?: "tool", args, ms)
                }
                if (ev.isEmpty()) LineResult.noise(role) else LineResult.chat(ev)
            }
            "tool" -> LineResult.chat(ChatEvent.ToolOut(o.str("tool_call_id").orEmpty(), text, false))
            "system", "session_meta" -> LineResult.noise(role)
            else -> LineResult.unknown("role/$role")
        }
    }

    /** `tool_calls` is stored as a JSON string of OpenAI-style calls; tolerate an already-parsed list too. */
    private fun calls(e: JsonElement?): List<JsonObject> {
        val arr = when (e) {
            is JsonArray -> e
            is JsonPrimitive -> if (e.isString) runCatching { J.json.parseToJsonElement(e.content) as? JsonArray }.getOrNull() else null
            else -> null
        }
        return arr?.mapNotNull { it.asObj() }.orEmpty()
    }

    /** Content is a string, or (multimodal) a JSON string / list of parts with `text`. */
    private fun text(e: JsonElement?): String {
        val p = e as? JsonPrimitive ?: return (e as? JsonArray)?.let { parts(it) }.orEmpty()
        if (!p.isString) return ""
        val s = p.content
        if (s.startsWith("[{")) runCatching { J.json.parseToJsonElement(s) as? JsonArray }.getOrNull()?.let { a -> parts(a).takeIf { it.isNotBlank() }?.let { return it } }
        return s
    }

    private fun parts(a: JsonArray): String = a.mapNotNull { it.asObj()?.str("text") }.joinToString("\n\n")
}
