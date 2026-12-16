package dev.dickey.herdroid.backend.chat

import dev.dickey.herdroid.backend.AgentProgram
import dev.dickey.herdroid.backend.chat.J.a
import dev.dickey.herdroid.backend.chat.J.asObj
import dev.dickey.herdroid.backend.chat.J.bool
import dev.dickey.herdroid.backend.chat.J.o
import dev.dickey.herdroid.backend.chat.J.str
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.JsonPrimitive

/**
 * Claude Code's `~/.claude/projects/<folder>/<session>.jsonl`: one JSON object per line, `type` user / assistant / system plus many
 * bookkeeping types. `message.content` is a string or a list of blocks (text, thinking, tool_use, tool_result, image).
 */
object ClaudeParserV1 : TranscriptParser {
    override val program = AgentProgram.Claude
    override val version = 1
    override val basis = Basis.Captured

    private val NOISE = setOf(
        "summary", "queue-operation", "file-history-snapshot", "last-prompt", "attachment", "progress", "cost-state", "ai-title", "custom-title",
        "mode", "permission-mode", "pr-link", "agent-name", "tag", "saved_hook_context",
    )

    override fun sniff(lines: List<String>): Boolean = lines.any { l ->
        val o = J.obj(l) ?: return@any false
        o.str("type") != null && (o["sessionId"] != null || o["message"] != null || o["uuid"] != null)
    }

    override fun parse(line: String, at: Long): LineResult {
        val o = J.obj(line) ?: return LineResult.BAD
        val type = o.str("type") ?: return LineResult.unknown(null)
        val id = o.str("uuid") ?: "o$at"
        val ms = J.time(o.str("timestamp"))
        if (o.bool("isSidechain") == true) return LineResult.noise(type)
        return when (type) {
            "user" -> user(o, id, ms)
            "assistant" -> assistant(o, id, ms)
            "system" -> if (o.str("subtype") == "compact_boundary") LineResult.chat(ChatEvent.Note(id, "Conversation compacted", ms)) else LineResult.noise(type)
            in NOISE -> LineResult.noise(type)
            else -> LineResult.unknown(type)
        }
    }

    private fun user(o: JsonObject, id: String, ms: Long?): LineResult {
        if (o.bool("isMeta") == true) return LineResult.noise("user")
        val content = o.o("message")?.get("content")
        val events = ArrayList<ChatEvent>()
        when (content) {
            is JsonPrimitive -> if (content.isString) userText(content.content, id, ms, emptyList(), events)
            is kotlinx.serialization.json.JsonArray -> {
                val text = StringBuilder(); val attach = ArrayList<String>(); val imgs = ArrayList<ImageRef>()
                content.forEachIndexed { i, b ->
                    val bo = b.asObj() ?: return@forEachIndexed
                    when (bo.str("type")) {
                        "text" -> bo.str("text")?.let { if (text.isNotEmpty()) text.append("\n\n"); text.append(it) }
                        "image" -> { attach += "Image"; ImageRefs.fromBlock(bo)?.let { imgs += it } }
                        "document" -> attach += "File"
                        "tool_result" -> events += ChatEvent.ToolOut(bo.str("tool_use_id").orEmpty(), resultText(bo), bo.bool("is_error") == true, ImageRefs.fromBlocks(bo["content"] as? kotlinx.serialization.json.JsonArray))
                        else -> events += ChatEvent.Unknown("$id#$i", "user block " + (bo.str("type") ?: "?"), ms)
                    }
                }
                if (text.isNotEmpty() || attach.isNotEmpty()) {
                    val before = ArrayList<ChatEvent>()
                    userText(text.toString(), id, ms, attach, before, imgs)
                    events.addAll(0, before)
                }
            }
            else -> return LineResult.unknown("user")
        }
        return LineResult.chat(events)
    }

    private val COMMAND = Regex("<command-name>\\s*(.*?)\\s*</command-name>", RegexOption.DOT_MATCHES_ALL)
    private val COMMAND_ARGS = Regex("<command-args>\\s*(.*?)\\s*</command-args>", RegexOption.DOT_MATCHES_ALL)
    private val STDOUT = Regex("<local-command-stdout>\\s*(.*?)\\s*</local-command-stdout>", RegexOption.DOT_MATCHES_ALL)

    private fun userText(raw: String, id: String, ms: Long?, attach: List<String>, out: MutableList<ChatEvent>, images: List<ImageRef> = emptyList()) {
        val t = raw.trim()
        if (t.isEmpty() && attach.isEmpty()) return
        when {
            t.startsWith("[Request interrupted by user") -> out += ChatEvent.Note(id, "Interrupted", ms)
            t.startsWith("<command-name>") || t.startsWith("<command-message>") -> {
                val name = COMMAND.find(t)?.groupValues?.get(1).orEmpty()
                val args = COMMAND_ARGS.find(t)?.groupValues?.get(1).orEmpty()
                if (name.isNotEmpty()) out += ChatEvent.Say(id, Speaker.User, (name + " " + args).trim(), ms)
            }
            t.startsWith("<local-command-stdout>") -> STDOUT.find(t)?.groupValues?.get(1)?.takeIf { it.isNotBlank() }?.let { out += ChatEvent.Note(id, it.lineSequence().first().take(200), ms) }
            t.startsWith("<local-command-caveat>") || t.startsWith("<system-reminder>") -> {}
            else -> out += ChatEvent.Say(id, Speaker.User, t, ms, attachments = attach, images = images)
        }
    }

    private fun resultText(b: JsonObject): String {
        val c = b["content"]
        if (c is JsonPrimitive) return c.content
        val arr = c as? kotlinx.serialization.json.JsonArray ?: return ""
        return arr.joinToString("\n") { x -> val xo = x.asObj(); if (xo?.str("type") == "text") xo.str("text").orEmpty() else "[" + (xo?.str("type") ?: "?") + "]" }
    }

    private fun assistant(o: JsonObject, id: String, ms: Long?): LineResult {
        val msg = o.o("message") ?: return LineResult.unknown("assistant")
        val group = msg.str("id") ?: id
        val content = msg["content"]
        val events = ArrayList<ChatEvent>()
        if (content is JsonPrimitive && content.isString) {
            if (content.content.isNotBlank()) events += ChatEvent.Say(id, Speaker.Agent, content.content.trim(), ms, group)
            return LineResult.chat(events)
        }
        val arr = (content as? kotlinx.serialization.json.JsonArray) ?: return LineResult.unknown("assistant")
        arr.forEachIndexed { i, b ->
            val bo = b.asObj() ?: return@forEachIndexed
            val bid = if (arr.size == 1) id else "$id#$i"
            when (val t = bo.str("type")) {
                "text" -> bo.str("text")?.takeIf { it.isNotBlank() }?.let { events += ChatEvent.Say(bid, Speaker.Agent, it.trim(), ms, group) }
                "thinking" -> bo.str("thinking")?.takeIf { it.isNotBlank() }?.let { events += ChatEvent.Think(bid, it.trim(), ms) }
                "redacted_thinking" -> {}
                "tool_use" -> events += ChatEvent.ToolUse(bid, bo.str("id") ?: bid, bo.str("name") ?: "tool", bo.o("input") ?: JsonObject(emptyMap()), ms)
                else -> events += ChatEvent.Unknown(bid, t ?: "?", ms)
            }
        }
        return LineResult.chat(events)
    }
}
