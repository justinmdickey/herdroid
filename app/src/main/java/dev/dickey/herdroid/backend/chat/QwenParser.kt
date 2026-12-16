package dev.dickey.herdroid.backend.chat

import dev.dickey.herdroid.backend.AgentProgram
import dev.dickey.herdroid.backend.chat.J.a
import dev.dickey.herdroid.backend.chat.J.asObj
import dev.dickey.herdroid.backend.chat.J.bool
import dev.dickey.herdroid.backend.chat.J.o
import dev.dickey.herdroid.backend.chat.J.str
import kotlinx.serialization.json.JsonElement
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.JsonPrimitive

/**
 * Qwen Code's `~/.qwen/projects/<folder with non-alphanumerics as "-">/chats/<session id>.jsonl`: one `ChatRecord` per line, shaped like
 * Claude Code's (`uuid`, `parentUuid`, `sessionId`, `timestamp`, `type`) but carrying a Gemini-style `message` (`role`, `parts`:
 * `text`, `thought`, `functionCall`, `functionResponse`, `inlineData`). Types are user, assistant, tool_result and system (the latter with
 * a `subtype`; only `chat_compression` shows).
 * Verified from source (packages/core/src/services/chatRecordingService.ts, ChatRecord; config/storage.ts getProjectDir; utils/paths.ts
 * sanitizeCwd in QwenLM/qwen-code), not from a captured file.
 */
object QwenParserV1 : TranscriptParser {
    override val program = AgentProgram.Qwen
    override val version = 1
    override val basis = Basis.Source

    override fun sniff(lines: List<String>): Boolean = lines.any { l ->
        val o = J.obj(l) ?: return@any false
        o.str("type") in setOf("user", "assistant", "tool_result", "system") && o["uuid"] != null && (o["sessionId"] != null || o["message"] != null)
    }

    override fun parse(line: String, at: Long): LineResult {
        val o = J.obj(line) ?: return LineResult.BAD
        val type = o.str("type") ?: return LineResult.unknown(null)
        val id = o.str("uuid") ?: "o$at"
        val ms = J.time(o.str("timestamp"))
        if (o.bool("isSidechain") == true) return LineResult.noise(type)
        val parts = o.o("message")?.a("parts")
        return when (type) {
            "user" -> if (o.str("subtype") != null && o.str("subtype") != "mid_turn_user_message") LineResult.noise(type) else user(parts, id, ms)
            "assistant" -> assistant(parts, id, ms, o)
            "tool_result" -> toolResult(parts, o, id)
            "system" -> if (o.str("subtype") == "chat_compression") LineResult.chat(ChatEvent.Note(id, "Conversation compacted", ms)) else LineResult.noise(type)
            else -> LineResult.unknown(type)
        }
    }

    private fun user(parts: kotlinx.serialization.json.JsonArray?, id: String, ms: Long?): LineResult {
        if (parts == null) return LineResult.unknown("user")
        val text = parts.mapNotNull { it.asObj()?.takeIf { p -> p.bool("thought") != true }?.str("text") }.joinToString("\n\n").trim()
        val imgs = GeminiShapes.images(parts)
        if (text.isEmpty() && imgs.isEmpty()) return LineResult.noise("user")
        return LineResult.chat(ChatEvent.Say(id, Speaker.User, text, ms, attachments = imgs.map { "Image" }, images = imgs))
    }

    private fun assistant(parts: kotlinx.serialization.json.JsonArray?, id: String, ms: Long?, o: JsonObject): LineResult {
        if (parts == null) return LineResult.unknown("assistant")
        val ev = ArrayList<ChatEvent>()
        parts.forEachIndexed { i, p ->
            val po = p.asObj() ?: return@forEachIndexed
            val pid = "$id#$i"
            val fc = po.o("functionCall")
            val text = po.str("text")
            when {
                fc != null -> ev += ChatEvent.ToolUse(pid, fc.str("id") ?: pid, fc.str("name") ?: "tool", fc.o("args") ?: JsonObject(emptyMap()), ms)
                text != null -> if (text.isNotBlank()) {
                    if (po.bool("thought") == true) ev += ChatEvent.Think(pid, text.trim(), ms) else ev += ChatEvent.Say(pid, Speaker.Agent, text.trim(), ms, group = id)
                }
                po["inlineData"] != null || po["thoughtSignature"] != null -> {}
                else -> ev += ChatEvent.Unknown(pid, po.keys.firstOrNull() ?: "part", ms)
            }
        }
        return if (ev.isEmpty()) LineResult.noise("assistant") else LineResult.chat(ev)
    }

    private fun toolResult(parts: kotlinx.serialization.json.JsonArray?, o: JsonObject, id: String): LineResult {
        if (parts == null) return LineResult.unknown("tool_result")
        val status = o.o("toolCallResult")?.str("status")
        val ev = parts.mapNotNull { it.asObj()?.o("functionResponse") }.map { fr ->
            val (text, err) = GeminiShapes.response(fr["response"])
            ChatEvent.ToolOut(fr.str("id").orEmpty(), text, err || status == "error" || status == "cancelled")
        }
        return if (ev.isEmpty()) LineResult.noise("tool_result") else LineResult.chat(ev)
    }
}

/** The Gemini `Part` shapes Qwen Code and Gemini CLI share. */
internal object GeminiShapes {
    fun images(parts: kotlinx.serialization.json.JsonArray?): List<ImageRef.Inline> = parts?.mapNotNull { e ->
        val d = e.asObj()?.o("inlineData") ?: return@mapNotNull null
        val data = d.str("data")?.takeIf { it.isNotBlank() && it.length <= ImageRefs.MAX_INLINE_CHARS } ?: return@mapNotNull null
        ImageRef.Inline(d.str("mimeType")?.takeIf { it.startsWith("image/") } ?: return@mapNotNull null, data)
    }?.take(ImageRefs.MAX_PER_ITEM).orEmpty()

    /** A function response: `{output}` or `{error}` normally; anything else is shown as its JSON. Second is true for an error. */
    fun response(e: JsonElement?): Pair<String, Boolean> {
        val r = e as? JsonObject ?: return ((e as? JsonPrimitive)?.content.orEmpty()) to false
        r.str("error")?.let { return it to true }
        r.str("output")?.let { return it to false }
        r.str("content")?.let { return it to false }
        return r.toString() to false
    }
}
