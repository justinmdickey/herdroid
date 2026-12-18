package dev.dickey.herdroid.backend

/** What an agent is doing, as the backend reports it. [None] = the terminal never reported a status. */
enum class AgentState { Blocked, Error, Done, Working, Idle, None }

/** Why a blocked agent waits: the program's own words for it. [Other] when it did not say. */
enum class BlockedKind { Permission, Question, Auth, Other }

/** Backend-neutral view of one agent (a terminal in herdr-core, a pane in the Herdr TUI). */
data class Agent(
    val machineId: String,
    /** The id the backend addresses it by ("t7", "box/t7"). Opaque to the UI. */
    val id: String,
    val name: String,
    /** What it is working on: the status title, else the terminal title. May be empty. */
    val task: String = "",
    /** The program's own name for itself ("claude-code"). May be empty. */
    val app: String = "",
    val cwd: String = "",
    val state: AgentState = AgentState.None,
    val kind: BlockedKind? = null,
    /** The blocked or error message, plain text. May be empty. */
    val message: String = "",
    /** When [state] last changed, epoch ms. */
    val sinceMs: Long? = null,
    /** Goes up every time a turn ends. */
    val turn: Long = 0,
    val live: Boolean = true,
    /** When the terminal was created, epoch ms on the machine's own clock (herdr-core `created_ms`). Null where not known. */
    val createdMs: Long? = null,
    /** The exit code of a finished program, where the server says (herdr-core `exit_code`). Null while running or unknown. */
    val exitCode: Int? = null,
    /**
     * Identifies WHICH prompt a blocked agent is on, so a different prompt is told apart from the same one seen again after a reconnect.
     * herdr-core: the status time plus the message. Herdr TUI: its state-change counter plus the question read off the screen.
     * Read off the screen ([inferred]): the words of the prompt ([InferredPrompt]).
     */
    val promptKey: String = "",
    /** herdr-core's shared `herdr.seen` label: the last turn somebody looked at. Null when the terminal has none. */
    val seen: Long? = null,
    /** True where the server keeps the shared seen state (herdr-core, for a terminal that reports a status). */
    val seenSync: Boolean = false,
    /** The shared `herdr.pinned` label is set. */
    val pinned: Boolean = false,
    /** The server keeps a shared `herdr.pinned` label for this terminal (herdr-core), so Pin and Unpin are offered. */
    val pinSync: Boolean = false,
    /** The terminal is kept: it recovers as a shell after a crash or a restart (herdr-core `keep`). */
    val keep: Boolean = false,
    /** The server can keep this terminal (herdr-core only), so "Keep after restart" is offered. */
    val keepSync: Boolean = false,
    /**
     * The terminal that started this one (herdr-core `Terminal.parent`, "set once at start"): its helper, nested under it in the list.
     * Null for a top-level terminal and on the Herdr TUI, which has no such link.
     */
    val parentId: String? = null,
    /** The name of the process in the foreground ("node", "vim"), where the server says (herdr-core). Only used to pick a logo. */
    val program: String = "",
    /** The terminal title exactly as the program set it, status glyph and all ([task] is its cleaned form when it has no status title). */
    val title: String = "",
    /** How far along the program says it is, 0-100 (herdr-core `status.progress`). Null when it did not say. */
    val progress: Int? = null,
    /** The program's own id for its conversation, where the server tells (the Herdr TUI's `agent_session`): picks the transcript file exactly. Empty when unknown. */
    val sessionId: String = "",
    /** herdr-core's `herdr.space` / `herdr.tab` labels: where the terminal was started or placed. Empty when it has none. Where it is really shown is [AgentRow.space]. */
    val spaceId: String = "",
    val tabId: String = "",
    /** The server reported no status: [state] was read off the screen or the title ([InferredStatus]). */
    val inferred: Boolean = false,
) {
    /** Which program this is, for its logo; null when unknown. */
    val programKind: AgentProgram? get() = AgentProgram.of(app, program, name)

    val ref: AgentRef get() = AgentRef(machineId, id)

    /** Finished a turn nobody has looked at yet. Only where [seenSync]: the Herdr TUI has its own idea of "done" that the phone cannot clear. */
    val unread: Boolean get() = seenSync && state == AgentState.Done
}

/** Stable identity of an agent across machines and reconnects: what drafts and navigation key on. */
data class AgentRef(val machineId: String, val agentId: String) {
    /** One string, safe to store: "<machineId>|<agentId>". */
    fun encode(): String = "$machineId|$agentId"

    companion object {
        fun decode(s: String): AgentRef? {
            val i = s.indexOf('|')
            return if (i <= 0 || i == s.lastIndex) null else AgentRef(s.substring(0, i), s.substring(i + 1))
        }
    }
}

/** One row of the inbox: an agent, the name of the machine it runs on and the space it is shown in (null = none, or the server keeps no spaces). */
data class AgentRow(val agent: Agent, val machineName: String, val space: SpacePlace? = null) {
    val ref: AgentRef get() = agent.ref
}

/** The text of an agent's screen, as read just now. */
data class ScreenText(val text: String, val complete: Boolean = true)

/** What the guard says when typing would answer a prompt. The core's own hint is a command-line one, so the app words it itself. */
const val BLOCKED_NOTICE = "It is waiting on a prompt. Typing now would answer it."

/** What a send did. [Refused] is the guard: the program is blocked and [force] was not set. */
sealed interface SendResult {
    data object Sent : SendResult
    data class Refused(val message: String) : SendResult
}

/** Server facts shown on the Machines screen. */
data class ServerInfo(
    val version: String,
    val name: String = "",
    val features: Set<String> = emptySet(),
    /** herdr-core `hello.keeps_running_after_logout`: false = programs stop at the last logout; null = unknown or not applicable. */
    val keepsRunningAfterLogout: Boolean? = null,
    /** herdr-core `hello.logout_linger_user`: the account for `loginctl enable-linger`. */
    val lingerUser: String? = null,
) {
    /** The command that fixes "stops at logout", or null when the server did not say it does (true, null or unknown). */
    val logoutFix: String? get() {
        if (keepsRunningAfterLogout != false) return null
        val u = lingerUser?.takeIf { it.isNotBlank() }
        val who = when {
            u == null -> "\"\$USER\""
            u.all { it.isLetterOrDigit() || it in "_.-" } -> u
            else -> "'" + u.replace("'", "'\\''") + "'"
        }
        return "sudo loginctl enable-linger -- $who"
    }
}

/**
 * Which kind of Herdr server a machine runs. [Auto] is only ever a machine's setting ("find out when connecting"); a live
 * [HerdrBackend.kind] is [Core], [Tui] or [Both] (a host running both servers, shown as one machine).
 */
enum class BackendKind(val label: String) { Auto("Auto"), Core("herdr-core"), Tui("Herdr TUI"), Both("herdr-core + TUI") }

/**
 * Where a new session or a moved agent goes. [spaceId] null = a new space, which [name] names (the backend makes its id; without a name it shows
 * as its first agent's folder); otherwise the existing space with that id.
 * herdr-core only: the terminal starts with the `herdr.space` and `herdr.tab` labels and the machine's `herdr-app` document is written to match.
 */
data class SpaceTarget(val spaceId: String? = null, val name: String = "")

/** What a new session runs. */
sealed interface StartWhat {
    /** The machine's own shell. */
    data object Shell : StartWhat

    /** Text for the machine's shell to run, exactly as typed. */
    data class Line(val text: String) : StartWhat

    /** One program and its arguments, as separate words (nothing is parsed by a shell on the way). */
    data class Program(val argv: List<String>) : StartWhat

    /** A herdr-core template ([name]) and the task it is given (may be empty). */
    data class Template(val name: String, val task: String = "") : StartWhat
}

/** Parameters to start a session. [cwd] null = the server's default folder. [path] and [exe] come from [HostProbe]. */
data class StartSpec(
    val what: StartWhat = StartWhat.Shell, val name: String? = null, val cwd: String? = null,
    /** The user's login PATH on that machine, from the probe: the program starts with it so it finds its own runtime. Null = the server's own. */
    val path: String? = null,
    /** The absolute path of a [StartWhat.Program]'s executable, from the probe. Null = look it up by name. */
    val exe: String? = null,
    /** Start it inside a space (herdr-core). Null = loose, as before. */
    val space: SpaceTarget? = null,
)

/** A herdr-core template offered in the new-session screen. */
data class StartTemplate(val name: String, val description: String = "")

/**
 * One machine a connected herdr-core has added itself (`machine.list`). [target] is how ssh (or, when [via], a command) reaches it;
 * [temporary] marks a short-lived sandbox the core was told about with `--temp`.
 */
data class CoreMachine(val name: String, val target: String, val via: Boolean = false, val temporary: Boolean = false)

/** Backend failures the UI tells apart. */
open class BackendException(message: String, cause: Throwable? = null) : Exception(message, cause)

/**
 * A program the probe offered died at once with 127 (not found, or its interpreter is missing) or 126 (not executable).
 * [tried] is what was run (the absolute path from the probe, else the PATH searched); [output] the first lines it printed.
 */
class NotRunnable(val program: String, val tried: String, val code: Int, val output: String = "") :
    BackendException("$program could not be started (exit code $code)")

/** The link dropped or went silent: the supervisor reconnects. */
class LinkLost(message: String, cause: Throwable? = null) : BackendException(message, cause)

/** A request got no answer in time. The link may be fine and the request may still run on the server: never retry blindly. */
class CallTimeout(message: String) : BackendException(message)

/** The server answered with an error. [kind] is its stable word ("not_found", "blocked", ...). */
class RpcFailure(val kind: String, message: String, val hint: String = "", val code: Int = 0) : BackendException(message)

/** The server is older or newer than this client understands. */
/** An action meant for one prompt found the agent on something else; nothing was sent. */
class PromptChanged(message: String) : BackendException(message)

class Unsupported(message: String) : BackendException(message)
