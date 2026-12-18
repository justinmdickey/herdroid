package dev.dickey.herdroid.backend.tui

import kotlinx.serialization.SerialName
import kotlinx.serialization.Serializable
import kotlinx.serialization.json.Json
import kotlinx.serialization.json.JsonElement
import kotlinx.serialization.json.JsonObject

/** Decoder for what the Herdr TUI sends. Its docs promise only "ignore unknown fields", so everything optional is defaulted. */
val TuiJson = Json { ignoreUnknownKeys = true; explicitNulls = false; coerceInputValues = true; encodeDefaults = false }

/** `agent_status` as the server spells it. Anything this client does not know is treated as [unknown]. */
object TuiStatus {
    const val IDLE = "idle"
    const val WORKING = "working"
    const val BLOCKED = "blocked"
    const val DONE = "done"
    const val UNKNOWN = "unknown"
}

/** One entry of `agent.list` / `session.snapshot.agents` (TUI src/api/schema/agents.rs, AgentInfo). */
@Serializable
data class TuiAgentInfo(
    @SerialName("terminal_id") val terminalId: String = "",
    val name: String? = null,
    val agent: String? = null,
    val title: String? = null,
    @SerialName("terminal_title") val terminalTitle: String? = null,
    @SerialName("terminal_title_stripped") val terminalTitleStripped: String? = null,
    @SerialName("display_agent") val displayAgent: String? = null,
    @SerialName("agent_status") val agentStatus: String = TuiStatus.UNKNOWN,
    @SerialName("state_labels") val stateLabels: Map<String, String> = emptyMap(),
    @SerialName("workspace_id") val workspaceId: String = "",
    @SerialName("tab_id") val tabId: String = "",
    @SerialName("pane_id") val paneId: String,
    @SerialName("state_change_seq") val stateChangeSeq: Long = 0,
    @SerialName("completion_seq") val completionSeq: Long? = null,
    val cwd: String? = null,
    @SerialName("foreground_cwd") val foregroundCwd: String? = null,
    @SerialName("agent_session") val agentSession: TuiAgentSession? = null,
)

/** The program's own conversation reference, when the Herdr TUI has one (`kind` "id" or "path"). Read-only. */
@Serializable
data class TuiAgentSession(val source: String? = null, val agent: String? = null, val kind: String? = null, val value: String? = null)

/** One entry of `session.snapshot.panes` (schema/panes.rs, PaneInfo). A pane with no detected agent is only here, never in `agents`. */
@Serializable
data class TuiPaneInfo(
    @SerialName("pane_id") val paneId: String,
    @SerialName("workspace_id") val workspaceId: String = "",
    @SerialName("tab_id") val tabId: String = "",
    val label: String? = null,
    val agent: String? = null,
    @SerialName("terminal_title") val terminalTitle: String? = null,
    @SerialName("terminal_title_stripped") val terminalTitleStripped: String? = null,
    @SerialName("agent_status") val agentStatus: String = TuiStatus.UNKNOWN,
    val cwd: String? = null,
    @SerialName("foreground_cwd") val foregroundCwd: String? = null,
)

@Serializable
data class TuiWorkspaceInfo(
    @SerialName("workspace_id") val workspaceId: String = "",
    val label: String? = null,
    val worktree: TuiWorkspaceWorktree? = null,
)

/** A workspace's git checkout when it is one (schema/session.rs, WorkspaceWorktreeInfo). Null for a plain folder. */
@Serializable
data class TuiWorkspaceWorktree(
    @SerialName("checkout_path") val checkoutPath: String = "",
    @SerialName("is_linked_worktree") val isLinked: Boolean = false,
)

/** One entry of `session.snapshot.tabs` (schema/session.rs, TabInfo): a tab of a workspace, its panes listed in the snapshot's `panes`. */
@Serializable
data class TuiTabInfo(
    @SerialName("tab_id") val tabId: String = "",
    @SerialName("workspace_id") val workspaceId: String = "",
    val label: String = "",
    val number: Int = 0,
    @SerialName("pane_count") val paneCount: Int = 0,
)

/** `session.snapshot` result body (schema/session.rs). */
@Serializable
data class TuiSnapshot(
    val version: String = "",
    val protocol: Int = 0,
    val workspaces: List<TuiWorkspaceInfo> = emptyList(),
    val tabs: List<TuiTabInfo> = emptyList(),
    val panes: List<TuiPaneInfo> = emptyList(),
    val agents: List<TuiAgentInfo> = emptyList(),
)

/** `pong` result body (schema/response.rs). */
@Serializable
data class TuiPong(val version: String = "", val protocol: Int = 0)

/** `pane_read.read` (schema/panes.rs, PaneReadResult). */
@Serializable
data class TuiRead(val text: String = "", val truncated: Boolean = false)

/** The error object of a failed response. */
class TuiError(val code: String, val message: String)

/** What the reader makes of one line from the socket. */
sealed interface TuiIncoming {
    data class Response(val id: String, val result: JsonObject?, val error: TuiError?) : TuiIncoming
    /** A pushed event line: `{"event":"pane_created","data":{...}}`. */
    data class Event(val name: String, val data: JsonElement?) : TuiIncoming
    data object Ignored : TuiIncoming
}
