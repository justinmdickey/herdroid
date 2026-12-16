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
 * Gemini CLI's `~/.gemini/tmp/<project>/chats/session-<time>-<id8>.jsonl`, where `<project>` is the sha256 of the folder (older
 * versions) or the short name `~/.gemini/projects.json` gives it. The first line is session metadata (`sessionId`, `projectHash`);
 * after it come message records (`id`, `timestamp`, `type` user / gemini / info / error / warning, `content`, and for gemini
 * `thoughts` and `toolCalls` with their `result`) and edit records: `{"$patch": ...}` changes a message or a tool result, `{"$set": ...}`
 * changes metadata, `{"$rewindTo": id}` drops that message and everything after. A message record with an id seen before replaces it.
 * Verified from source (packages/core/src/services/chatRecordingService.ts and chatRecordingTypes.ts in google-gemini/gemini-cli),
 * not from a captured file.
 */
object GeminiParserV1 : TranscriptParser {
    override val program = AgentProgram.Gemini
    override val version = 1
    override val basis = Basis.Source

    override fun sniff(lines: List<String>): Boolean = lines.any { l ->
        val o = J.obj(l) ?: return@any false
        (o["sessionId"] != null && o["projectHash"] != null) || o["\$set"] != null || o["\$patch"] != null || o["\$rewindTo"] != null ||
            (o.str("id") != null && o.str("type") in setOf("user", "gemini"))
    }

    override fun parse(line: String, at: Long): LineResult {
        val o = J.obj(line) ?: return LineResult.BAD
        o.str("\$rewindTo")?.let { return LineResult.chat(ChatEvent.Cut(it, toEnd = true)) }
        o.o("\$patch")?.let { return patch(it) }
        if (o["\$set"] != null) return LineResult.noise("\$set")
        val id = o.str("id")
        val type = o.str("type")
        if (id == null) return if (o["sessionId"] != null) LineResult.noise("session") else LineResult.unknown(type)
        val ms = J.time(o.str("timestamp"))
        return when (type) {
            "user" -> {
                val (text, imgs) = content(o["content"])
                val ev = ArrayList<ChatEvent>(); ev += ChatEvent.Cut(id)
                if (text.isNotBlank() || imgs.isNotEmpty()) ev += ChatEvent.Say(id, Speaker.User, text.trim(), ms, attachments = imgs.map { "Image" }, images = imgs)
                LineResult.chat(ev)
            }
            "gemini" -> gemini(o, id, ms)
            "info", "warning", "error" -> {
                val text = content(o["content"]).first.lineSequence().firstOrNull { it.isNotBlank() }.orEmpty().trim().take(200)
                if (text.isBlank()) LineResult.noise(type) else LineResult.chat(ChatEvent.Cut(id), ChatEvent.Note(id, (if (type == "info") "" else type.replaceFirstChar { it.uppercase() } + ": ") + text, ms))
            }
            else -> LineResult.unknown(type)
        }
    }

    private fun gemini(o: JsonObject, id: String, ms: Long?): LineResult {
        val ev = ArrayList<ChatEvent>(); ev += ChatEvent.Cut(id)
        o.a("thoughts")?.forEachIndexed { i, t ->
            val to = t.asObj() ?: return@forEachIndexed
            val text = listOfNotNull(to.str("subject")?.takeIf { it.isNotBlank() }?.let { "**$it**" }, to.str("description")?.takeIf { it.isNotBlank() }).joinToString("\n\n")
            if (text.isNotBlank()) ev += ChatEvent.Think("$id:t$i", text, J.time(to.str("timestamp")) ?: ms)
        }
        content(o["content"]).first.trim().takeIf { it.isNotEmpty() }?.let { ev += ChatEvent.Say("$id:a", Speaker.Agent, it, ms, group = id) }
        o.a("toolCalls")?.forEachIndexed { i, c ->
            val co = c.asObj() ?: return@forEachIndexed
            val cid = co.str("id") ?: "$id:c$i"
            ev += ChatEvent.ToolUse("$id:c$i", cid, co.str("name") ?: "tool", co.o("args") ?: JsonObject(emptyMap()), ms)
            val status = co.str("status")
            if (status == "success" || status == "error" || status == "cancelled") {
                val res = result(co["result"]) ?: (co["resultDisplay"] as? JsonPrimitive)?.takeIf { it.isString }?.content.orEmpty()
                ev += ChatEvent.ToolOut(cid, res, status != "success")
            }
        }
        return LineResult.chat(ev)
    }

    /** A `$patch`: new tool results, removed messages. A new `content` of an existing message is not redrawn (the message record is rewritten for that). */
    private fun patch(p: JsonObject): LineResult {
        val ev = ArrayList<ChatEvent>()
        fun one(m: JsonObject) {
            m.a("toolCalls")?.forEach { t ->
                val to = t.asObj() ?: return@forEach
                val res = result(to["result"]) ?: return@forEach
                ev += ChatEvent.ToolOut(to.str("id").orEmpty(), res, false)
            }
        }
        one(p)
        p.a("updates")?.forEach { u -> u.asObj()?.let(::one) }
        p.a("removeIds")?.forEach { r -> (r as? JsonPrimitive)?.takeIf { it.isString }?.content?.let { ev += ChatEvent.Cut(it) } }
        return if (ev.isEmpty()) LineResult.noise("\$patch") else LineResult.chat(ev)
    }

    /** A tool call's `result`: parts holding `functionResponse`, or text. Null when absent. */
    private fun result(e: JsonElement?): String? {
        if (e == null || (e is JsonPrimitive && !e.isString)) return null
        val parts = (e as? JsonArray) ?: return when (e) { is JsonPrimitive -> e.content; is JsonObject -> responseOf(e); else -> null }
        return parts.mapNotNull { it.asObj()?.let(::responseOf) }.joinToString("\n").ifEmpty { null }
    }

    private fun responseOf(p: JsonObject): String? = p.o("functionResponse")?.let { GeminiShapes.response(it["response"]).first } ?: p.str("text")

    /** Text and inline images of a `PartListUnion`: a string, one part, or a list of parts. */
    private fun content(e: JsonElement?): Pair<String, List<ImageRef.Inline>> = when (e) {
        is JsonPrimitive -> (if (e.isString) e.content else "") to emptyList()
        is JsonObject -> (e.str("text").orEmpty()) to GeminiShapes.images(JsonArray(listOf(e)))
        is JsonArray -> e.mapNotNull { it.asObj()?.str("text") }.joinToString("") to GeminiShapes.images(e)
        else -> "" to emptyList()
    }
}
