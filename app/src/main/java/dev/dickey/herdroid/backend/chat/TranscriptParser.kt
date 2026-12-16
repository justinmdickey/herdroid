package dev.dickey.herdroid.backend.chat

import dev.dickey.herdroid.backend.AgentProgram
import kotlinx.serialization.json.Json
import kotlinx.serialization.json.JsonArray
import kotlinx.serialization.json.JsonElement
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.JsonPrimitive
import kotlinx.serialization.json.contentOrNull

/** What one line was: [Conversation] carries chat, [Noise] is a known type with nothing to show, [Unknown] a type this parser has not seen, [Bad] not JSON. */
enum class LineKind { Conversation, Noise, Unknown, Bad }

data class LineResult(val events: List<ChatEvent> = emptyList(), val kind: LineKind, val type: String? = null) {
    companion object {
        val BAD = LineResult(kind = LineKind.Bad)
        fun noise(type: String? = null) = LineResult(kind = LineKind.Noise, type = type)
        fun unknown(type: String?) = LineResult(kind = LineKind.Unknown, type = type)
        fun chat(vararg e: ChatEvent) = LineResult(e.toList(), LineKind.Conversation)
        fun chat(e: List<ChatEvent>) = LineResult(e, LineKind.Conversation)
    }
}

/**
 * Reads one agent's transcript format, one line at a time, with no Android types (so JVM tests cover it). A new format version is
 * a new parser beside the old one. [verified] is false for a format written from documentation rather than a captured file: such a
 * parser is only ever trusted through [ParseHealth].
 */
interface TranscriptParser {
    val program: AgentProgram
    val version: Int
    val verified: Boolean

    /** True when [lines] (the first complete lines read) have this format's structural markers. */
    fun sniff(lines: List<String>): Boolean

    /** [at] is the byte offset of the line in the file: the fallback for an id the line lacks. */
    fun parse(line: String, at: Long): LineResult
}

enum class Health { Ok, Degraded }

/** Counts over everything one transcript has shown so far; decides when the chat gives way to the screen text. */
class ParseHealth {
    var lines = 0; private set
    var bad = 0; private set
    var conversation = 0; private set
    var unknown = 0; private set
    private val types = sortedSetOf<String>()
    val unknownTypes: Set<String> get() = types

    fun reset() { lines = 0; bad = 0; conversation = 0; unknown = 0; types.clear() }

    fun add(r: LineResult) {
        lines++
        when (r.kind) {
            LineKind.Bad -> bad++
            LineKind.Conversation -> conversation++
            LineKind.Unknown -> { unknown++; if (types.size < 20) types += (r.type ?: "(no type)") }
            LineKind.Noise -> {}
        }
    }

    fun state(): Health = when {
        lines >= 5 && bad * 5 > lines -> Health.Degraded                                  // more than 20% of lines unreadable
        conversation == 0 && lines >= 50 -> Health.Degraded                               // nothing recognised after 50 lines
        conversation == 0 && unknown >= 10 && unknown + bad == lines -> Health.Degraded   // every line is a shape we do not know
        else -> Health.Ok
    }
}

object TranscriptParsers {
    val all: List<TranscriptParser> = listOf(ClaudeParserV1, CodexParserV1, PiParserV1, HermesParserV1)

    fun supports(p: AgentProgram?): Boolean = p != null && all.any { it.program == p }

    /** The parser for [program]: the first whose [TranscriptParser.sniff] accepts [sample], else the first one of that program (health then tells). */
    fun pick(program: AgentProgram?, sample: List<String>): TranscriptParser? {
        val mine = all.filter { it.program == program }
        return mine.firstOrNull { it.sniff(sample) } ?: mine.firstOrNull()
    }
}

/** Shared tolerant JSON reading. Every accessor returns null instead of throwing. */
internal object J {
    val json = Json { ignoreUnknownKeys = true; isLenient = true }

    fun obj(line: String): JsonObject? = runCatching { json.parseToJsonElement(line) as? JsonObject }.getOrNull()
    fun JsonObject.str(k: String): String? = (this[k] as? JsonPrimitive)?.takeIf { it.isString }?.contentOrNull
    fun JsonObject.o(k: String): JsonObject? = this[k] as? JsonObject
    fun JsonObject.a(k: String): JsonArray? = this[k] as? JsonArray
    fun JsonObject.bool(k: String): Boolean? = (this[k] as? JsonPrimitive)?.takeIf { !it.isString }?.contentOrNull?.toBooleanStrictOrNull()
    fun JsonElement?.asObj(): JsonObject? = this as? JsonObject

    /** ISO-8601 instant to epoch ms; null when absent or unreadable. */
    fun time(s: String?): Long? = s?.let { runCatching { java.time.Instant.parse(it).toEpochMilli() }.getOrNull() }
}
