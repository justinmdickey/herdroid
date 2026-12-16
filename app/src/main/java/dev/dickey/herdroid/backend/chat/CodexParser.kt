package dev.dickey.herdroid.backend.chat

import dev.dickey.herdroid.backend.AgentProgram
import dev.dickey.herdroid.backend.chat.J.a
import dev.dickey.herdroid.backend.chat.J.asObj
import dev.dickey.herdroid.backend.chat.J.o
import dev.dickey.herdroid.backend.chat.J.str
import kotlinx.serialization.json.JsonArray
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.JsonPrimitive

/**
 * Codex's `~/.codex/sessions/YYYY/MM/DD/rollout-<time>-<id>.jsonl`: lines of `{timestamp, type, payload}` where `response_item`
 * carries messages, reasoning and tool calls and `event_msg` repeats them as UI events.
 *
 * NOT VERIFIED against a captured rollout: written from the format as documented, because a real one needs a real login. It only
 * reaches the screen through [ParseHealth]: a file it cannot read gives the screen text, never an error.
 */
object CodexParserV1 : TranscriptParser {
    override val program = AgentProgram.Codex
    override val version = 1
    override val basis = Basis.Docs

    private val NOISE = setOf("session_meta", "turn_context", "compacted")
    private val INJECTED = listOf("<environment_context>", "<user_instructions>", "<user_action>", "# AGENTS.md instructions", "<permissions instructions>")

    override fun sniff(lines: List<String>): Boolean = lines.any { l ->
        val o = J.obj(l) ?: return@any false
        o.str("type") != null && o["payload"] is JsonObject
    }

    override fun parse(line: String, at: Long): LineResult {
        val o = J.obj(line) ?: return LineResult.BAD
        val type = o.str("type") ?: return LineResult.unknown(null)
        val p = o.o("payload")
        val ms = J.time(o.str("timestamp"))
        val id = "o$at"
        return when (type) {
            in NOISE -> LineResult.noise(type)
            "event_msg" -> event(p, id, ms)
            "response_item" -> if (p == null) LineResult.unknown(type) else item(p, id, ms)
            else -> LineResult.unknown(type)
        }
    }

    private fun event(p: JsonObject?, id: String, ms: Long?): LineResult = when (p?.str("type")) {
        // The same words arrive as response_item messages; counted as conversation so a file of only these is not called unreadable.
        "user_message", "agent_message" -> LineResult(kind = LineKind.Conversation)
        "turn_aborted" -> LineResult.chat(ChatEvent.Note(id, "Interrupted", ms))
        "error" -> LineResult.chat(ChatEvent.Note(id, p.str("message").orEmpty().lineSequence().firstOrNull().orEmpty().take(200).ifBlank { "Error" }, ms))
        else -> LineResult.noise("event_msg")
    }

    private fun item(p: JsonObject, id: String, ms: Long?): LineResult {
        when (val t = p.str("type")) {
            "message" -> {
                val role = p.str("role")
                val text = (p["content"] as? JsonArray)?.mapNotNull { it.asObj()?.str("text") }?.joinToString("\n\n")?.trim().orEmpty()
                return when {
                    role == "assistant" -> if (text.isEmpty()) LineResult.noise(t) else LineResult.chat(ChatEvent.Say(id, Speaker.Agent, text, ms, group = id))
                    role == "user" -> if ((text.isEmpty() && (p["content"] as? JsonArray)?.any { it.asObj()?.str("type") == "input_image" } != true) || INJECTED.any { text.startsWith(it) }) LineResult.noise(t) else LineResult.chat(ChatEvent.Say(id, Speaker.User, text, ms, images = ImageRefs.fromBlocks(p["content"] as? JsonArray)))
                    else -> LineResult.noise(t)
                }
            }
            "reasoning" -> {
                val text = (p["summary"] as? JsonArray)?.mapNotNull { it.asObj()?.str("text") }?.joinToString("\n\n")?.trim().orEmpty()
                return if (text.isEmpty()) LineResult.noise(t) else LineResult.chat(ChatEvent.Think(id, text, ms))
            }
            "function_call" -> {
                val args = p.str("arguments")?.let { J.obj(it) } ?: JsonObject(emptyMap())
                return LineResult.chat(ChatEvent.ToolUse(id, p.str("call_id") ?: id, p.str("name") ?: "tool", args, ms))
            }
            "custom_tool_call" -> {
                val args = JsonObject(mapOf("input" to JsonPrimitive(p.str("input").orEmpty())))
                return LineResult.chat(ChatEvent.ToolUse(id, p.str("call_id") ?: id, p.str("name") ?: "tool", args, ms))
            }
            "local_shell_call" -> {
                val cmd = p.o("action")?.get("command") ?: JsonPrimitive("")
                return LineResult.chat(ChatEvent.ToolUse(id, p.str("call_id") ?: id, "shell", JsonObject(mapOf("command" to cmd)), ms))
            }
            "function_call_output", "custom_tool_call_output" -> {
                val raw = (p["output"] as? JsonPrimitive)?.content.orEmpty()
                val inner = J.obj(raw)
                val text = inner?.str("output") ?: raw
                val code = (inner?.o("metadata")?.get("exit_code") as? JsonPrimitive)?.content?.toIntOrNull()
                return LineResult.chat(ChatEvent.ToolOut(p.str("call_id").orEmpty(), text, code != null && code != 0))
            }
            else -> return if (t == null) LineResult.unknown("response_item") else LineResult.unknown("response_item/$t")
        }
    }
}
