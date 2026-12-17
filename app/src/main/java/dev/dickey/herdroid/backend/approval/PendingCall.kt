package dev.dickey.herdroid.backend.approval

import dev.dickey.herdroid.backend.Agent
import dev.dickey.herdroid.backend.HerdrBackend
import dev.dickey.herdroid.backend.chat.ChatEvent
import dev.dickey.herdroid.backend.chat.Speaker
import dev.dickey.herdroid.backend.chat.TranscriptLocator
import dev.dickey.herdroid.backend.chat.TranscriptParser
import dev.dickey.herdroid.backend.chat.TranscriptParsers
import kotlinx.serialization.json.JsonArray
import kotlinx.serialization.json.JsonElement
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.JsonPrimitive

/** A tool the agent called that has no result yet, straight from its transcript. */
data class PendingCall(val name: String, val args: JsonObject)

object PendingCalls {
    /** The waiting call is among the last lines; this much of the file is read to find it. */
    const val TAIL = 256_000L
    private const val SKEW_SEC = 2L

    private fun visible(e: JsonElement): JsonElement = when (e) {
        is JsonObject -> JsonObject(e.entries.associate { PromptDialog.visible(it.key) to visible(it.value) })
        is JsonArray -> JsonArray(e.map(::visible))
        is JsonPrimitive -> if (e.isString) JsonPrimitive(PromptDialog.visible(e.content)) else e
    }

    /** The calls without a result since the user last spoke, oldest first. */
    fun of(lines: List<String>, parser: TranscriptParser): List<PendingCall> {
        val open = LinkedHashMap<String, PendingCall>()
        for ((l, at) in parser.join(lines.map { it to 0L })) {
            if (l.isBlank()) continue
            for (e in parser.parse(l.trimEnd('\r'), at).events) when (e) {
                is ChatEvent.ToolUse -> open[e.callId] = PendingCall(e.name, visible(e.args) as JsonObject)
                is ChatEvent.ToolOut -> open.remove(e.callId)
                // A message typed while the agent is busy is an attachment line: it ends no call, so what waits still waits.
                is ChatEvent.Say -> if (e.who == Speaker.User && "\"type\":\"attachment\"" !in l) open.clear()
                else -> {}
            }
        }
        return open.values.toList()
    }

    /** Reads the end of [agent]'s transcript over the machine's own connection, read-only. Empty when there is none. */
    suspend fun read(b: HerdrBackend, agent: Agent): List<PendingCall> {
        val program = agent.programKind
        if (program == null || !TranscriptParsers.supports(program) || TranscriptLocator.usesRows(program)) return emptyList()
        val session = agent.sessionId.ifBlank { null }
        val since = if (session == null) agent.createdMs?.let { it / 1000 - SKEW_SEC } else null
        val find = TranscriptLocator.command(program, agent.cwd, session, since) ?: return emptyList()
        val ref = b.readOutput(find)?.let { TranscriptLocator.parse(String(it, Charsets.UTF_8).lines()) } ?: return emptyList()
        val chunk = b.readOutput(TranscriptLocator.readCommand(ref.path, (ref.size - TAIL).coerceAtLeast(0)))?.let(TranscriptLocator::parseRead) ?: return emptyList()
        val lines = String(chunk.bytes, Charsets.UTF_8).split('\n').let { if (chunk.start > 0) it.drop(1) else it }.dropLast(1)
        val parser = TranscriptParsers.pick(program, lines.filter { it.isNotBlank() }.take(20)) ?: return emptyList()
        return of(lines, parser)
    }
}
