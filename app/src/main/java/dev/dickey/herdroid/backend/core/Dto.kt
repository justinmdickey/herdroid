package dev.dickey.herdroid.backend.core

import kotlinx.serialization.SerialName
import kotlinx.serialization.Serializable
import kotlinx.serialization.json.Json
import kotlinx.serialization.json.JsonElement
import kotlinx.serialization.json.JsonObject

/** Decoder for everything herdr-core sends: it only grows, so unknown fields are ignored and null stands in for absent. */
val CoreJson = Json { ignoreUnknownKeys = true; explicitNulls = false; coerceInputValues = true; encodeDefaults = false }

/** One OSC 7501 record, in the program's own words. */
@Serializable
data class StatusDto(
    val state: String = "",
    val kind: String? = null,
    val progress: Int? = null,
    val app: String = "",
    val title: String = "",
    val msg: String = "",
)

@Serializable
data class ForegroundDto(val name: String = "", val cwd: String = "", val argv: List<String> = emptyList())

@Serializable
data class TerminalDto(
    val address: String,
    val name: String? = null,
    val title: String = "",
    val cwd: String = "",
    val state: String = "live",
    @SerialName("exit_code") val exitCode: Int? = null,
    val status: StatusDto? = null,
    val records: Map<String, StatusDto> = emptyMap(),
    val reported: Boolean = false,
    @SerialName("status_ms") val statusMs: Long? = null,
    val turn: Long = 0,
    val foreground: ForegroundDto? = null,
    val labels: Map<String, String> = emptyMap(),
    /** The terminal recovers as a shell after loss (`hc keep`); false unless the user or a launcher asked for it. */
    val keep: Boolean = false,
    /** The terminal that started this one (`hc run`, set once at start); null when none. */
    val parent: String? = null,
    @SerialName("created_ms") val createdMs: Long? = null,
)

@Serializable
data class HelloResult(
    val generation: Int = 0,
    val version: String = "",
    val features: List<String> = emptyList(),
    val core: CoreInfoDto? = null,
    @SerialName("keeps_running_after_logout") val keepsRunningAfterLogout: Boolean? = null,
    @SerialName("logout_linger_user") val lingerUser: String? = null,
)

@Serializable
data class CoreInfoDto(val id: String = "", val name: String = "")

/** One entry of `machine.list`: a machine the core itself has added (`hc machine add`). */
@Serializable
data class MachineDto(
    val name: String,
    val id: String = "",
    /** How ssh reaches it: "user@host[:port]", a Host from the core's ssh config, or the command when [via]. */
    val target: String = "",
    val via: Boolean = false,
    val temporary: Boolean = false,
)

@Serializable
data class SnapshotDto(val seq: Long = 0, val terminals: List<TerminalDto> = emptyList())

@Serializable
data class ListDto(val terminals: List<TerminalDto> = emptyList())

@Serializable
data class ReadDto(val text: String = "", val complete: Boolean = true)

@Serializable
data class RunDto(val address: String)

/** A line from the server that is not a response: an event, heartbeat or missed. */
data class Notification(val method: String, val params: JsonObject)

/** The JSON-RPC error object. */
class RpcError(val code: Int, val message: String, val kind: String, val hint: String)

/** What the reader makes of one line. */
sealed interface Incoming {
    data class Response(val id: Long, val result: JsonElement?, val error: RpcError?) : Incoming
    data class Note(val notification: Notification) : Incoming
    data object Ignored : Incoming
}

/** Decodes a snapshot terminal by terminal: one entry this client cannot read is skipped, it never costs the whole inbox. */
fun decodeSnapshot(e: JsonElement): SnapshotDto {
    val o = e as? JsonObject ?: return SnapshotDto()
    return SnapshotDto(
        seq = (o["seq"] as? kotlinx.serialization.json.JsonPrimitive)?.content?.toLongOrNull() ?: 0,
        terminals = decodeTerminals(o["terminals"]),
    )
}

fun decodeTerminals(e: JsonElement?): List<TerminalDto> =
    (e as? kotlinx.serialization.json.JsonArray).orEmpty().mapNotNull {
        runCatching { CoreJson.decodeFromJsonElement(TerminalDto.serializer(), it) }.getOrNull()
    }
