package dev.dickey.herdroid.backend.chat

import dev.dickey.herdroid.backend.AgentProgram
import dev.dickey.herdroid.backend.chat.J.a
import dev.dickey.herdroid.backend.chat.J.asObj
import dev.dickey.herdroid.backend.chat.J.bool
import dev.dickey.herdroid.backend.chat.J.o
import dev.dickey.herdroid.backend.chat.J.str
import kotlinx.serialization.json.JsonArray
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.JsonPrimitive

/**
 * Pi's `~/.pi/agent/sessions/--<folder>--/<time>_<id>.jsonl` (session format v3): a `session` header line, then one tree entry per
 * line (`id`, `parentId`, `timestamp`, `type`). `message` entries hold a user, assistant (text, thinking, toolCall blocks),
 * toolResult, bashExecution or custom message. Verified from source (session-manager.ts, ai/types.ts), not from a captured file.
 * Entries of an abandoned branch are shown too: the file is append-only and this reads it top to bottom.
 */
object PiParserV1 : TranscriptParser {
    override val program = AgentProgram.Pi
    override val version = 1
    override val basis = Basis.Source

    private val NOISE = setOf("session", "thinking_level_change", "model_change", "usage", "custom", "label", "session_info", "context_edit")

    override fun sniff(lines: List<String>): Boolean = lines.any { l ->
        val o = J.obj(l) ?: return@any false
        (o.str("type") == "session" && o["cwd"] != null) || (o["parentId"] != null && o.str("type") != null)
    }

    override fun parse(line: String, at: Long): LineResult {
        val o = J.obj(line) ?: return LineResult.BAD
        val type = o.str("type") ?: return LineResult.unknown(null)
        val id = o.str("id") ?: "o$at"
        val ms = J.time(o.str("timestamp"))
        return when (type) {
            in NOISE -> LineResult.noise(type)
            "message" -> message(o.o("message"), id, ms)
            "compaction" -> LineResult.chat(ChatEvent.Note(id, "Conversation compacted", ms))
            "branch_summary" -> LineResult.chat(ChatEvent.Note(id, "Branch summarised", ms))
            "custom_message" -> {
                val text = blocks(o["content"]).first
                if (o.bool("display") == true && text.isNotBlank()) LineResult.chat(ChatEvent.Note(id, text.lineSequence().first().take(200), ms)) else LineResult.noise(type)
            }
            else -> LineResult.unknown(type)
        }
    }

    /** Text and attachment chips of a content value: a string, or a list of text / image blocks. */
    private fun blocks(c: kotlinx.serialization.json.JsonElement?): Pair<String, List<String>> = when (c) {
        is JsonPrimitive -> (if (c.isString) c.content else "") to emptyList()
        is JsonArray -> {
            val text = c.mapNotNull { it.asObj()?.takeIf { b -> b.str("type") == "text" }?.str("text") }.joinToString("\n\n")
            text to c.mapNotNull { it.asObj()?.takeIf { b -> b.str("type") == "image" }?.let { "Image" } }
        }
        else -> "" to emptyList()
    }

    private fun message(m: JsonObject?, id: String, ms: Long?): LineResult {
        if (m == null) return LineResult.unknown("message")
        return when (val role = m.str("role")) {
            "user" -> {
                val (text, att) = blocks(m["content"])
                if (text.isBlank() && att.isEmpty()) LineResult.noise(role) else LineResult.chat(ChatEvent.Say(id, Speaker.User, text.trim(), ms, attachments = att, images = ImageRefs.fromBlocks(m["content"] as? JsonArray)))
            }
            "assistant" -> assistant(m, id, ms)
            "toolResult" -> LineResult.chat(ChatEvent.ToolOut(m.str("toolCallId").orEmpty(), blocks(m["content"]).first, m.bool("isError") == true, ImageRefs.fromBlocks(m["content"] as? JsonArray)))
            "bashExecution" -> {
                val code = (m["exitCode"] as? JsonPrimitive)?.content?.toIntOrNull()
                val cancelled = m.bool("cancelled") == true
                LineResult.chat(
                    ChatEvent.ToolUse(id, id, "bash", JsonObject(mapOf("command" to JsonPrimitive(m.str("command").orEmpty()))), ms),
                    ChatEvent.ToolOut(id, m.str("output").orEmpty() + if (cancelled) "\n(cancelled)" else "", cancelled || (code != null && code != 0)),
                )
            }
            "compactionSummary" -> LineResult.chat(ChatEvent.Note(id, "Conversation compacted", ms))
            "branchSummary" -> LineResult.chat(ChatEvent.Note(id, "Branch summarised", ms))
            "custom" -> if (m.bool("display") == true) blocks(m["content"]).first.takeIf { it.isNotBlank() }?.let { LineResult.chat(ChatEvent.Note(id, it.lineSequence().first().take(200), ms)) } ?: LineResult.noise(role) else LineResult.noise(role)
            "system" -> LineResult.noise(role)
            else -> LineResult.unknown("message/$role")
        }
    }

    private fun assistant(m: JsonObject, id: String, ms: Long?): LineResult {
        val events = ArrayList<ChatEvent>()
        m.a("content")?.forEachIndexed { i, b ->
            val bo = b.asObj() ?: return@forEachIndexed
            val bid = "$id:$i"
            when (val t = bo.str("type")) {
                "text" -> bo.str("text")?.takeIf { it.isNotBlank() }?.let { events += ChatEvent.Say(bid, Speaker.Agent, it, ms, group = id) }
                "thinking" -> if (bo.bool("redacted") != true) bo.str("thinking")?.takeIf { it.isNotBlank() }?.let { events += ChatEvent.Think(bid, it, ms) }
                "toolCall" -> events += ChatEvent.ToolUse(bid, bo.str("id") ?: bid, bo.str("name") ?: "tool", bo.o("arguments") ?: JsonObject(emptyMap()), ms)
                else -> events += ChatEvent.Unknown(bid, t ?: "block", ms)
            }
        }
        if (m.str("stopReason") == "error") events += ChatEvent.Note("$id:err", m.str("errorMessage").orEmpty().lineSequence().firstOrNull().orEmpty().take(200).ifBlank { "Error" }, ms)
        return if (events.isEmpty()) LineResult.noise("assistant") else LineResult.chat(events)
    }
}
