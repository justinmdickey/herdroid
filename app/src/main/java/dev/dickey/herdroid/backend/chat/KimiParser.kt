package dev.dickey.herdroid.backend.chat

import dev.dickey.herdroid.backend.AgentProgram
import dev.dickey.herdroid.backend.chat.J.asObj
import dev.dickey.herdroid.backend.chat.J.o
import dev.dickey.herdroid.backend.chat.J.str
import kotlinx.serialization.json.JsonArray
import kotlinx.serialization.json.JsonElement
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.JsonPrimitive

/**
 * Kimi Code CLI's `~/.kimi/sessions/<md5 of the folder path>/<session id>/context.jsonl` (`KIMI_SHARE_DIR` moves the root): one
 * OpenAI-style message per line, `role` user / assistant / tool, `content` a list of parts (`text`, `think`, `image_url`) and
 * `tool_calls` (`id`, `function.name`, `function.arguments` as a JSON string) or `tool_call_id`. Lines whose role starts with `_`
 * (`_system_prompt`, `_checkpoint`, `_usage`) are bookkeeping. A tool message whose text starts `<system>ERROR` is a failed call;
 * `<system>…</system>` wrappers (also the CHECKPOINT notes the agent sends itself) are not the user's words.
 * Verified from source (kosong/message.py, src/kimi_cli/soul/context.py, metadata.py in MoonshotAI/kimi-cli), not from a captured file.
 */
object KimiParserV1 : TranscriptParser {
    override val program = AgentProgram.Kimi
    override val version = 1
    override val basis = Basis.Source

    override fun sniff(lines: List<String>): Boolean = lines.any { l ->
        val o = J.obj(l) ?: return@any false
        val r = o.str("role")
        r != null && (r.startsWith("_") || (o["content"] is JsonArray && r in setOf("user", "assistant", "tool")))
    }

    private val WRAP = Regex("<system>(.*?)</system>", RegexOption.DOT_MATCHES_ALL)

    override fun parse(line: String, at: Long): LineResult {
        val o = J.obj(line) ?: return LineResult.BAD
        val role = o.str("role") ?: return LineResult.unknown(null)
        if (role.startsWith("_")) return LineResult.noise(role)
        val id = "o$at"
        val content = o["content"]
        return when (role) {
            "user" -> {
                val raw = text(content)
                if (raw.trimStart().startsWith("<system>")) return LineResult.noise("user")
                val imgs = ImageRefs.fromBlocks(content as? JsonArray)
                if (raw.isBlank() && imgs.isEmpty()) LineResult.noise(role)
                else LineResult.chat(ChatEvent.Say(id, Speaker.User, raw.trim(), attachments = imgs.map { "Image" }, images = imgs))
            }
            "assistant" -> {
                val ev = ArrayList<ChatEvent>()
                (content as? JsonArray)?.forEachIndexed { i, b ->
                    val bo = b.asObj() ?: return@forEachIndexed
                    when (val t = bo.str("type")) {
                        "text" -> bo.str("text")?.takeIf { it.isNotBlank() }?.let { ev += ChatEvent.Say("$id:$i", Speaker.Agent, it.trim(), group = id) }
                        "think" -> bo.str("think")?.takeIf { it.isNotBlank() }?.let { ev += ChatEvent.Think("$id:$i", it.trim()) }
                        else -> ev += ChatEvent.Unknown("$id:$i", t ?: "part")
                    }
                } ?: (content as? JsonPrimitive)?.takeIf { it.isString && it.content.isNotBlank() }?.let { ev += ChatEvent.Say(id, Speaker.Agent, it.content.trim(), group = id) }
                (o["tool_calls"] as? JsonArray)?.forEachIndexed { i, c ->
                    val co = c.asObj() ?: return@forEachIndexed
                    val f = co.o("function")
                    val args = f?.str("arguments")?.let { J.obj(it) } ?: f?.o("arguments") ?: JsonObject(emptyMap())
                    ev += ChatEvent.ToolUse("$id:c$i", co.str("id") ?: "$id:c$i", f?.str("name") ?: "tool", args)
                }
                if (ev.isEmpty()) LineResult.noise(role) else LineResult.chat(ev)
            }
            "tool" -> {
                val raw = text(content)
                val err = raw.trimStart().startsWith("<system>ERROR")
                val shown = WRAP.replace(raw) { m -> if (m.groupValues[1].startsWith("ERROR")) m.groupValues[1] else "" }.trim().ifEmpty { WRAP.find(raw)?.groupValues?.get(1).orEmpty() }
                LineResult.chat(ChatEvent.ToolOut(o.str("tool_call_id").orEmpty(), shown, err, ImageRefs.fromBlocks(content as? JsonArray)))
            }
            "system" -> LineResult.noise(role)
            else -> LineResult.unknown("role/$role")
        }
    }

    private fun text(e: JsonElement?): String = when (e) {
        is JsonPrimitive -> if (e.isString) e.content else ""
        is JsonArray -> e.mapNotNull { it.asObj()?.takeIf { p -> p.str("type") == "text" }?.str("text") }.joinToString("\n\n")
        else -> ""
    }
}
