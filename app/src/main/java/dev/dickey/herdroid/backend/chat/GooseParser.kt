package dev.dickey.herdroid.backend.chat

import dev.dickey.herdroid.backend.AgentProgram
import dev.dickey.herdroid.backend.chat.J.a
import dev.dickey.herdroid.backend.chat.J.asObj
import dev.dickey.herdroid.backend.chat.J.bool
import dev.dickey.herdroid.backend.chat.J.o
import dev.dickey.herdroid.backend.chat.J.str
import kotlinx.serialization.json.JsonArray
import kotlinx.serialization.json.JsonElement
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.JsonPrimitive

/**
 * goose keeps conversations in SQLite (`<data dir>/sessions/sessions.db`: `~/.local/share/goose` on Linux, `GOOSE_PATH_ROOT/data` when
 * set): `sessions` (has `working_dir`) and `messages` (`role`, `content_json`, `created_timestamp`, `metadata_json`). `content_json`
 * is a list of blocks tagged by `type`: text, image, toolRequest (`toolCall` = `{status, value: {name, arguments}}`), toolResponse
 * (`toolResult` = `{status, value: {content: [...]}}` or an error), thinking, systemNotification, error. Tool responses are stored in
 * `user` messages. A short read-only `python3` script on the machine prints the rows after the last id seen (see [TranscriptLocator]).
 * Verified from source (session/session_manager.rs schema; conversation/message.rs and tool_result_serde.rs in aaif-goose/goose),
 * not from a captured database.
 */
object GooseParserV1 : TranscriptParser {
    override val program = AgentProgram.Goose
    override val version = 1
    override val basis = Basis.Source

    override fun sniff(lines: List<String>): Boolean = lines.any { l -> J.obj(l)?.let { it.str("role") != null && it["content_json"] != null } == true }

    override fun parse(line: String, at: Long): LineResult {
        val o = J.obj(line) ?: return LineResult.BAD
        val role = o.str("role") ?: return LineResult.unknown(null)
        val rid = "g" + ((o["id"] as? JsonPrimitive)?.content ?: at.toString())
        val ms = (o["created_timestamp"] as? JsonPrimitive)?.content?.toLongOrNull()?.let { if (it < 100_000_000_000L) it * 1000 else it }
        val blocks = json(o["content_json"]) as? JsonArray ?: return LineResult.unknown("content_json")
        if ((json(o["metadata_json"]) as? JsonObject)?.bool("userVisible") == false) return LineResult.noise(role)
        if (role != "user" && role != "assistant") return LineResult.unknown("role/$role")
        val ev = ArrayList<ChatEvent>()
        val text = StringBuilder(); val imgs = ArrayList<ImageRef>(); val files = ArrayList<String>()
        blocks.forEachIndexed { i, b ->
            val bo = b.asObj() ?: return@forEachIndexed
            val bid = "$rid:$i"
            when (val t = bo.str("type")) {
                "text" -> bo.str("text")?.takeIf { it.isNotBlank() }?.let {
                    if (role == "user") { if (text.isNotEmpty()) text.append("\n\n"); text.append(it) } else ev += ChatEvent.Say(bid, Speaker.Agent, it.trim(), ms, group = rid)
                }
                "image" -> ImageRefs.fromBlock(bo)?.let { imgs += it }
                "document" -> files += "File"
                "thinking" -> bo.str("thinking")?.takeIf { it.isNotBlank() }?.let { ev += ChatEvent.Think(bid, it.trim(), ms) }
                "redactedThinking", "toolConfirmationRequest", "actionRequired" -> {}
                "toolRequest" -> {
                    val call = bo.o("toolCall")
                    val v = call?.o("value")
                    val name = v?.str("name")?.substringAfterLast("__") ?: "tool"
                    ev += ChatEvent.ToolUse(bid, bo.str("id") ?: bid, name, v?.o("arguments") ?: JsonObject(emptyMap()), ms)
                    if (call?.str("status") == "error") ev += ChatEvent.ToolOut(bo.str("id") ?: bid, call.str("error").orEmpty(), true)
                }
                "toolResponse" -> {
                    val r = bo.o("toolResult")
                    val v = r?.get("value")
                    val items = (v as? JsonArray) ?: (v as? JsonObject)?.a("content")
                    val out = items?.mapNotNull { it.asObj() }?.joinToString("\n") { c -> if (c.str("type") == "text") c.str("text").orEmpty() else "[" + (c.str("type") ?: "?") + "]" }
                        ?: r?.str("error").orEmpty()
                    val err = r?.str("status") == "error" || (v as? JsonObject)?.bool("isError") == true
                    ev += ChatEvent.ToolOut(bo.str("id").orEmpty(), out, err, ImageRefs.fromBlocks(items))
                }
                "systemNotification" -> bo.str("msg")?.takeIf { it.isNotBlank() }?.let { ev += ChatEvent.Note(bid, it.lineSequence().first().take(200), ms) }
                "error" -> ev += ChatEvent.Note(bid, bo.str("message").orEmpty().lineSequence().firstOrNull().orEmpty().take(200).ifBlank { "Error" }, ms)
                else -> ev += ChatEvent.Unknown(bid, t ?: "block", ms)
            }
        }
        if (role == "user" && (text.isNotEmpty() || imgs.isNotEmpty() || files.isNotEmpty())) {
            ev.add(0, ChatEvent.Say(rid, Speaker.User, text.toString().trim(), ms, attachments = imgs.map { "Image" } + files, images = imgs.take(ImageRefs.MAX_PER_ITEM)))
        }
        return if (ev.isEmpty()) LineResult.noise(role) else LineResult.chat(ev)
    }

    /** A column holding JSON text (or already decoded JSON). */
    private fun json(e: JsonElement?): JsonElement? = when (e) {
        is JsonPrimitive -> if (e.isString) runCatching { J.json.parseToJsonElement(e.content) }.getOrNull() else null
        else -> e
    }
}
