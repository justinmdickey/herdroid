package dev.dickey.herdroid.backend.core

import dev.dickey.herdroid.backend.Agent
import dev.dickey.herdroid.backend.AgentState
import dev.dickey.herdroid.backend.BlockedKind
import dev.dickey.herdroid.backend.Programs
import dev.dickey.herdroid.backend.TitleText
import dev.dickey.herdroid.backend.Seen
import dev.dickey.herdroid.backend.Spaces
import kotlinx.serialization.builtins.MapSerializer
import kotlinx.serialization.builtins.serializer
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.JsonPrimitive
import kotlinx.serialization.json.booleanOrNull
import kotlinx.serialization.json.contentOrNull
import kotlinx.serialization.json.intOrNull
import kotlinx.serialization.json.longOrNull

/**
 * The client's copy of the server's terminals. Applies the snapshot and events exactly as the schema README says, and drops
 * events at or below the last snapshot's seq (a `missed` snapshot is newer than the events still queued behind it).
 * Methods are synchronized: the event loop feeds it, and rename/remove calls from the UI put their answers in.
 */
class TerminalTable {
    private val map = LinkedHashMap<String, TerminalDto>()
    var seq: Long = 0
        private set

    val terminals: List<TerminalDto> @Synchronized get() = map.values.toList()

    /** Set when an event was not understood or seqs skipped: the owner refetches the list and calls [replaceTerminals]. */
    var needsResync = false
        private set

    /** Replaces the terminals from a fresh `terminal.list`, keeping the seq; clears [needsResync]. */
    @Synchronized
    fun replaceTerminals(list: List<TerminalDto>) {
        map.clear(); list.filter(::isLocal).forEach { map[it.address] = it }; needsResync = false
    }

    /** A full snapshot (the subscribe reply, or `missed`): replace everything, and ignore older events from now on. */
    @Synchronized
    fun reset(snapshot: SnapshotDto) {
        map.clear()
        snapshot.terminals.filter(::isLocal).forEach { map[it.address] = it }
        seq = snapshot.seq
        needsResync = false
    }

    /** Applies one `event` notification. Returns false when it was stale or not understood. */
    @Synchronized
    fun apply(params: JsonObject): Boolean {
        val s = (params["seq"] as? JsonPrimitive)?.longOrNull ?: return false
        if (s <= seq) return false
        if (seq > 0 && s > seq + 1) needsResync = true // seq rises by one per event: a skip means events were lost
        seq = s
        return try { applyEvent(params) } catch (e: Exception) { needsResync = true; false }
    }

    private fun applyEvent(params: JsonObject): Boolean {
        val type = (params["type"] as? JsonPrimitive)?.contentOrNull ?: return true
        val id = (params["terminal"] as? JsonPrimitive)?.contentOrNull
        val data = params["data"] as? JsonObject ?: JsonObject(emptyMap())
        when (type) {
            "created", "restarted" -> decode(data)?.let { map[it.address] = it }
            "removed" -> id?.let { map.remove(it) }
            "status" -> id?.let { a -> map[a]?.let { t ->
                map[a] = t.copy(
                    status = if ("status" in data) data["status"].takeIf { it !is kotlinx.serialization.json.JsonNull }?.let { CoreJson.decodeFromJsonElement(StatusDto.serializer(), it) } else t.status,
                    records = (data["records"] as? JsonObject)?.let { CoreJson.decodeFromJsonElement(MapSerializer(String.serializer(), StatusDto.serializer()), it) } ?: t.records,
                    reported = (data["reported"] as? JsonPrimitive)?.contentOrNull?.toBooleanStrictOrNull() ?: t.reported,
                    statusMs = (data["status_ms"] as? JsonPrimitive)?.longOrNull ?: t.statusMs,
                )
            } }
            "keep" -> id?.let { a -> map[a]?.let { t ->
                // The event carries the whole record; an older core may send only the new value.
                decode(data)?.let { map[a] = it } ?: (data["keep"] as? JsonPrimitive)?.let { k -> k.booleanOrNull?.let { map[a] = t.copy(keep = it) } }
            } }
            "turn" -> id?.let { a -> map[a]?.let { t -> (data["turn"] as? JsonPrimitive)?.longOrNull?.let { map[a] = t.copy(turn = it) } } }
            "title" -> id?.let { a -> map[a]?.let { t -> (data["title"] as? JsonPrimitive)?.contentOrNull?.let { map[a] = t.copy(title = it) } } }
            "finished" -> id?.let { a -> map[a]?.let { map[a] = it.copy(state = "finished", foreground = null, exitCode = (data["exit_code"] as? JsonPrimitive)?.intOrNull ?: it.exitCode) } }
            "lost" -> id?.let { a -> map[a]?.let { map[a] = it.copy(foreground = null) } }
            "foreground" -> id?.let { a -> map[a]?.let { t ->
                map[a] = t.copy(foreground = data.takeIf { it.isNotEmpty() }?.let { runCatching { CoreJson.decodeFromJsonElement(ForegroundDto.serializer(), it) }.getOrNull() })
            } }
            "labels" -> {
                (data["record"] as? JsonObject)?.let { r -> decode(r)?.let { map[it.address] = it } }
                // The event always carries the full label set; the record only comes when the terminal newly matches a filter.
                (data["labels"] as? JsonObject)?.let { l -> id?.let { a -> map[a]?.let { t ->
                    map[a] = t.copy(labels = l.mapNotNull { (k, v) -> (v as? JsonPrimitive)?.contentOrNull?.let { k to it } }.toMap())
                } } }
            }
            else -> Unit
        }
        return true
    }

    /** Takes a terminal the server just returned (a rename answer) into the table. */
    @Synchronized
    fun put(o: JsonObject): Boolean = decode(o)?.let { map[it.address] = it; true } ?: false

    @Synchronized
    fun drop(address: String) { map.remove(address) }

    private fun decode(o: JsonObject): TerminalDto? = runCatching { CoreJson.decodeFromJsonElement(TerminalDto.serializer(), o) }.getOrNull()?.takeIf(::isLocal)


    /** The agents, for the UI. A terminal that never reported shows as [AgentState.None]. */
    @Synchronized
    fun agents(machineId: String): List<Agent> = map.values.map { toAgent(machineId, it) }

    companion object {
        /**
         * A core's stream also carries the terminals of every machine that core has added, addressed `machine/t7` (schema README,
         * "Terminals on machines this core added are in the same stream"). Its own terminals are plain `t7`. Only those belong
         * under this machine: the others live on a machine of their own, which Herdroid shows (once) under its own entry.
         */
        fun isLocal(t: TerminalDto): Boolean = '/' !in t.address

        /** herdr-core has no terminal rename call, so the app keeps the name the user chose as this label. */
        const val NAME_LABEL = "herdroid.name"

        /** Shared with the desktop app and the official mobile app (herdr-app `docs/labels.md`): present and non-empty = pinned. */
        const val PINNED_LABEL = "herdr.pinned"

        /** The effective status: the root record, else a blocked child record (a startup trust dialog before the session reports). */
        fun effective(t: TerminalDto): StatusDto? = t.status ?: t.records.values.firstOrNull { it.state == "blocked" }

        fun toAgent(machineId: String, t: TerminalDto): Agent {
            val s = effective(t)
            // The shared seen mark (docs/labels.md): with the label, everything that is not blocked, error or working is "done" while
            // the turn is past it and "idle" otherwise. Without the label the program's own word stands (a missing label is not 0).
            val seen = t.labels[Seen.LABEL]?.trim()?.toLongOrNull()
            fun settled(own: AgentState) = if (seen == null) own else if (t.turn > seen) AgentState.Done else AgentState.Idle
            val state = when (s?.state) {
                "blocked" -> AgentState.Blocked
                "error" -> AgentState.Error
                "done" -> settled(AgentState.Done)
                "working" -> AgentState.Working
                "idle" -> settled(AgentState.Idle)
                null -> if (t.reported) settled(AgentState.Idle) else AgentState.None
                else -> settled(AgentState.Idle)
            }
            val kind = if (state == AgentState.Blocked) when (s?.kind) {
                "permission" -> BlockedKind.Permission
                "question" -> BlockedKind.Question
                "auth" -> BlockedKind.Auth
                else -> BlockedKind.Other
            } else null
            return Agent(
                machineId = machineId,
                id = t.address,
                name = t.labels[NAME_LABEL]?.takeIf { it.isNotBlank() } ?: t.name?.takeIf { it.isNotBlank() } ?: t.foreground?.name?.takeIf { it.isNotBlank() } ?: t.address,
                task = s?.title?.takeIf { it.isNotBlank() } ?: TitleText.clean(t.title),
                title = t.title,
                app = s?.app.orEmpty(),
                cwd = t.foreground?.cwd?.takeIf { it.isNotBlank() } ?: t.cwd,
                state = state,
                kind = kind,
                message = s?.msg.orEmpty(),
                sinceMs = t.statusMs,
                turn = t.turn,
                live = t.state == "live",
                createdMs = t.createdMs?.takeIf { it > 0 },
                exitCode = if (t.state == "live") null else t.exitCode,
                promptKey = if (state == AgentState.Blocked) "${t.statusMs}|${s?.msg.orEmpty()}" else "",
                seen = seen,
                seenSync = state != AgentState.None,
                pinned = t.labels[PINNED_LABEL]?.isNotEmpty() == true, pinSync = true,
                keep = t.keep, keepSync = true,
                parentId = t.parent?.takeIf { it.isNotBlank() },
                program = t.foreground?.let { Programs.seeThrough(it.name, it.argv) }.orEmpty(),
                spaceId = t.labels[Spaces.SPACE_LABEL].orEmpty(), tabId = t.labels[Spaces.TAB_LABEL].orEmpty(),
                progress = if (state == AgentState.Working || state == AgentState.Blocked) s?.progress?.coerceIn(0, 100) else null,
            )
        }
    }
}
