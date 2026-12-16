package dev.dickey.herdroid.backend.chat

import dev.dickey.herdroid.backend.AgentProgram
import dev.dickey.herdroid.backend.chat.J.asObj
import dev.dickey.herdroid.backend.chat.J.bool
import dev.dickey.herdroid.backend.chat.J.o
import dev.dickey.herdroid.backend.chat.J.str
import kotlinx.serialization.json.JsonArray
import kotlinx.serialization.json.JsonElement
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.JsonPrimitive

/**
 * Crush keeps each project's conversations in `<folder>/.crush/crush.db` (SQLite): `sessions`, and `messages` with `role` (user,
 * assistant, tool, system), `created_at` and `parts`, a JSON list of `{type, data}` where type is text, reasoning, tool_call,
 * tool_result, image_url, binary, finish, shell_command or sub_agent_report. A database cannot be tailed by bytes, so a short read-only
 * `python3` script on the machine prints message rows as JSON lines (see [TranscriptLocator]). Crush rewrites a row while its reply
 * streams, so a row that was shown before is replaced (each row starts with a [ChatEvent.Cut] of its own id).
 * Verified from source (internal/db/migrations, internal/message/message.go and content.go in charmbracelet/crush), not from a captured database.
 */
object CrushParserV1 : TranscriptParser {
    override val program = AgentProgram.Crush
    override val version = 1
    override val basis = Basis.Source

    override fun sniff(lines: List<String>): Boolean = lines.any { l -> J.obj(l)?.let { it.str("role") != null && it["parts"] != null } == true }

    override fun parse(line: String, at: Long): LineResult {
        val o = J.obj(line) ?: return LineResult.BAD
        val role = o.str("role") ?: return LineResult.unknown(null)
        val rid = "c" + ((o["id"] as? JsonPrimitive)?.content ?: at.toString())
        val ms = (o["created_at"] as? JsonPrimitive)?.content?.toLongOrNull()?.let { if (it < 100_000_000_000L) it * 1000 else it }
        val parts = parts(o["parts"]) ?: return LineResult.unknown("parts")
        if (role == "system") return LineResult.noise(role)
        if (role != "user" && role != "assistant" && role != "tool") return LineResult.unknown("role/$role")
        val ev = ArrayList<ChatEvent>()
        val text = StringBuilder(); val imgs = ArrayList<ImageRef>()
        parts.forEachIndexed { i, p ->
            val po = p.asObj() ?: return@forEachIndexed
            val d = po.o("data") ?: JsonObject(emptyMap())
            val pid = "$rid:$i"
            when (val t = po.str("type")) {
                "text" -> if (d.bool("hidden") != true) d.str("text")?.takeIf { it.isNotBlank() }?.let {
                    if (role == "user") { if (text.isNotEmpty()) text.append("\n\n"); text.append(it) } else ev += ChatEvent.Say(pid, Speaker.Agent, it.trim(), ms, group = rid)
                }
                "reasoning" -> d.str("thinking")?.takeIf { it.isNotBlank() }?.let { ev += ChatEvent.Think(pid, it.trim(), ms) }
                "tool_call" -> ev += ChatEvent.ToolUse(pid, d.str("id") ?: pid, d.str("name") ?: "tool", d.str("input")?.let { J.obj(it) } ?: JsonObject(emptyMap()), ms)
                "tool_result" -> {
                    val img = d.str("data")?.takeIf { it.isNotBlank() && it.length <= ImageRefs.MAX_INLINE_CHARS && d.str("mime_type")?.startsWith("image/") == true }?.let { ImageRef.Inline(d.str("mime_type")!!, it) }
                    ev += ChatEvent.ToolOut(d.str("tool_call_id").orEmpty(), d.str("content").orEmpty(), d.bool("is_error") == true, listOfNotNull(img))
                }
                "image_url" -> ImageRefs.fromBlock(JsonObject(mapOf("url" to (d["url"] ?: JsonPrimitive(""))))) ?.let { imgs += it }
                "binary" -> d.str("Data")?.takeIf { it.isNotBlank() && it.length <= ImageRefs.MAX_INLINE_CHARS && d.str("MIMEType")?.startsWith("image/") == true }?.let { imgs += ImageRef.Inline(d.str("MIMEType")!!, it) }
                "finish" -> if (d.str("reason") == "error") ev += ChatEvent.Note("$pid", d.str("message").orEmpty().lineSequence().firstOrNull().orEmpty().take(200).ifBlank { "Error" }, ms)
                "shell_command" -> {
                    val code = (d["exit_code"] as? JsonPrimitive)?.content?.toIntOrNull()
                    ev += ChatEvent.ToolUse(pid, pid, "bash", JsonObject(mapOf("command" to JsonPrimitive(d.str("command").orEmpty()))), ms)
                    ev += ChatEvent.ToolOut(pid, d.str("output").orEmpty(), code != null && code != 0)
                }
                "sub_agent_report" -> ev += ChatEvent.Note(pid, "Sub-agent finished", ms)
                else -> ev += ChatEvent.Unknown(pid, t ?: "part", ms)
            }
        }
        if (role == "user" && (text.isNotEmpty() || imgs.isNotEmpty())) ev.add(0, ChatEvent.Say(rid, Speaker.User, text.toString().trim(), ms, attachments = imgs.map { "Image" }, images = imgs.take(ImageRefs.MAX_PER_ITEM)))
        if (ev.isEmpty()) return LineResult.noise(role)
        return LineResult.chat(listOf<ChatEvent>(ChatEvent.Cut(rid)) + ev)
    }

    /** `parts` arrives as the JSON text the database stores; tolerate an already-decoded list. */
    private fun parts(e: JsonElement?): JsonArray? = when (e) {
        is JsonArray -> e
        is JsonPrimitive -> if (e.isString) runCatching { J.json.parseToJsonElement(e.content) as? JsonArray }.getOrNull() else null
        else -> null
    }
}
