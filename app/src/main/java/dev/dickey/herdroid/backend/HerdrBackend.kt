package dev.dickey.herdroid.backend

import kotlinx.coroutines.flow.StateFlow
import dev.dickey.herdroid.backend.core.DocRefused

private val NONE_PENDING = kotlinx.coroutines.flow.MutableStateFlow<Set<String>>(emptySet())
private val NO_LAYOUT = kotlinx.coroutines.flow.MutableStateFlow<SpaceLayout?>(null)
private val NO_KNOWN = kotlinx.coroutines.flow.MutableStateFlow<List<CoreMachine>>(emptyList())

/**
 * One live connection to one Herdr server, whichever kind. The connection manager makes a fresh instance for every connection
 * attempt and owns reconnecting; an instance never reconnects itself ([CombinedBackend] does the same for its two servers, on one login). Implemented: [dev.dickey.herdroid.backend.core.CoreBackend]
 * (herdr-core over `connect`) and [dev.dickey.herdroid.backend.tui.TuiBackend] (the Herdr TUI's JSON lines over its Unix socket).
 */
interface HerdrBackend {
    val kind: BackendKind

    /** The agents as of now. Empty until [run] has its first snapshot. */
    val agents: StateFlow<List<Agent>>

    /** True once [agents] holds a real first snapshot. Until then an empty list means "not known", not "no agents". */
    val ready: StateFlow<Boolean> get() = kotlinx.coroutines.flow.MutableStateFlow(true)

    /**
     * Id prefixes of servers behind this connection that gave no snapshot yet although [ready] is true (one of two is down). An agent with
     * such an id that is missing from [agents] is not known to be gone. A prefix is taken off only after [agents] holds that server's list.
     */
    val pending: StateFlow<Set<String>> get() = NONE_PENDING

    /**
     * The machine's spaces, kept current. Null where the server keeps none, until the first read, and while it cannot be read. On the
     * Herdr TUI they are its workspaces ([dev.dickey.herdroid.backend.tui.TuiSpaces]), shown read-only: [writesSpaces] is false there.
     */
    val layout: StateFlow<SpaceLayout?> get() = NO_LAYOUT

    /** Whether this machine's spaces can be written: a new space, starting into one, moving to one. False on the Herdr TUI (no document). */
    val writesSpaces: Boolean get() = layout.value != null

    /** Set once the handshake passed; null before. */
    val serverInfo: StateFlow<ServerInfo?>

    /**
     * The machines the server has added itself (`machine.list`, `hc machine add`). Empty unless a herdr-core knows any; the Herdr TUI
     * keeps none. Only the add-machine screen reads it, to suggest the rest of a fleet.
     */
    val knownMachines: StateFlow<List<CoreMachine>> get() = NO_KNOWN

    /** Round trip of the last health check, ms; null before the first. */
    val latencyMs: StateFlow<Long?>

    /**
     * Connect, subscribe and keep [agents] current. Suspends for the life of the connection and ends only by throwing:
     * [LinkLost] when the link dropped or went silent, [Unsupported] for a server this client cannot talk to, [RpcFailure]
     * for a refused handshake. Cancelling it closes the connection.
     */
    suspend fun run()

    /** One cheap round trip (`server.status` / `ping`) that must answer within [timeoutMs]; false when it does not. Used when the app returns to the front. */
    suspend fun probe(timeoutMs: Long = 4_000): Boolean = true

    /**
     * The core's own identity from `server.status`: its process id and how long it has been up. Null when the server cannot
     * answer within [timeoutMs]. A restart gives the new core a different pid and a small uptime, which is how a restart is
     * known to have worked.
     */
    suspend fun coreIdentity(timeoutMs: Long = 5_000): CoreIdentity? = null

    /**
     * Restarts the core (`server.restart`): its programs keep running and the next core adopts them. Only a herdr-core machine can;
     * [TuiBackend] and the demo refuse it. A hung core may never answer, which is [CoreRestart.NoAnswer], not a failure.
     */
    suspend fun restartCore(timeoutMs: Long = 5_000): CoreRestart = throw Unsupported("Restarting is not available on this server")

    suspend fun readScreen(id: String, historyLines: Int = 0): ScreenText

    /** The screen with its colours as ANSI escapes where the server can give them (the Herdr TUI can; herdr-core's read has no such option, so it returns plain text). */
    suspend fun readScreenStyled(id: String, historyLines: Int = 0): ScreenText = readScreen(id, historyLines)

    /**
     * Types [text] and presses Enter. herdr-core refuses a send into a blocked terminal unless [force]; the TUI has no such guard.
     * The client-side guard ([dev.dickey.herdroid.ui.agent.sendGuard]) is what every caller applies for both.
     */
    suspend fun sendText(id: String, text: String, force: Boolean = false): SendResult

    /** Key names as the server spells them: "enter", "esc", "ctrl+c", "up", "1". */
    suspend fun sendKeys(id: String, keys: List<String>)

    suspend fun interrupt(id: String)

    /** The Approve button: answers the agent's permission prompt with a yes. Backends with other prompt shapes override. */
    suspend fun approve(id: String) = answerPrompt(id, yes = true)

    /** The Deny button. */
    suspend fun deny(id: String) = answerPrompt(id, yes = false)

    /** Starts a session (a shell, a program, a template) and returns its id. */
    suspend fun startAgent(spec: StartSpec): String

    /** The templates this server offers. Empty where there are none (the Herdr TUI has no templates). */
    suspend fun templates(): List<StartTemplate> = emptyList()

    /** Every name in the machine's template folder, the ones Herdr cannot run included. Empty where there is no such folder. */
    suspend fun templateNames(): List<String> = emptyList()

    /** The whole text of one template file, or why there is none to read. */
    suspend fun templateText(name: String): TemplateRead = TemplateRead.Failed

    /** Writes the whole template file (a temp file in the same folder, then a rename). */
    suspend fun writeTemplate(name: String, text: String): TemplateSave = TemplateSave.Failed

    /** The home folder and the agent CLIs found on the machine. An empty probe when it cannot be read. */
    suspend fun probeHost(): HostProbe = HostProbe()

    /** What git says about [dir] on the machine (branch, changed files, +N -N); null when it is not a repository, or this connection cannot run commands. */
    suspend fun gitInfo(dir: String): GitInfo? = null

    /** The files that differ from the last commit in the repository that holds [dir]; null when it cannot be read. Read-only ([SafeGit]). */
    suspend fun changes(dir: String): ChangesResult? = null

    /** The diff of one of those files; null when it cannot be read. */
    suspend fun fileDiff(dir: String, file: ChangedFile): DiffResult? = null

    /** Opens [path] under the folder [dir] to look at: a folder, the start of a text file, or why not ([FilesProbe]). Null when it cannot be read. */
    suspend fun files(dir: String, path: String): FilesResult? = null

    /** The worktrees of the repository that holds [dir], each marked with its branch, main checkout, lock and changes ([WorktreesProbe]); null when it cannot be read. */
    suspend fun worktrees(dir: String): WorktreesResult? = null

    /** Whether a local branch with this exact name exists on the machine, for the new-worktree sheet to say which it will make. */
    suspend fun branchExists(dir: String, branch: String): Boolean = false

    /** Adds a worktree for [branch] at [folder] (a leading `~` is the machine's home): the existing branch, else a new one off the main checkout's HEAD. */
    suspend fun addWorktree(dir: String, branch: String, folder: String): WorktreeWrite = throw Unsupported("Worktrees are not available on this server")

    /** Removes the worktree at [path]; [force] also takes uncommitted changes. */
    suspend fun removeWorktree(dir: String, path: String, force: Boolean): WorktreeWrite = throw Unsupported("Worktrees are not available on this server")

    /** CPU, memory, disk and load of the machine, over the connection's own SSH login ([VitalsProbe]); null when it is not a Linux box or the read fails. */
    suspend fun vitals(): Vitals? = null

    /** The custom slash commands and skills [program] has on the machine (user folder and [cwd]'s project folder); read-only. Empty where they cannot be read. */
    suspend fun slashCommands(program: AgentProgram, cwd: String): List<SlashCommand> = emptyList()

    /** The earlier conversations [program] has for [cwd] on the machine (newest first), for the launcher's resume list. Empty where they cannot be read. */
    suspend fun pastSessions(program: AgentProgram, cwd: String): List<PastSession> = emptyList()

    /**
     * Runs a read-only shell command on the machine and returns its standard output, at most [maxBytes]; null when this connection
     * cannot run commands or the command fails to start or times out. The chat view reads agent transcripts with it.
     */
    suspend fun readOutput(command: String, maxBytes: Int = 1_500_000, timeoutMs: Long = 10_000): ByteArray? = null

    /** Ends the agent's terminal. */
    suspend fun kill(id: String)

    /** Copies a file to the machine (SFTP) under [dir] and returns its absolute path there. Only SSH-backed machines can. */
    suspend fun upload(dir: String, name: String, input: java.io.InputStream, onProgress: (Long) -> Unit = {}): String = throw Unsupported("This machine cannot take files from the app")

    /** Whether terminal [id] can be put in a space and moved there: its server keeps a space document this app can write. Never for a terminal of the Herdr TUI (its workspaces are shown, not written). */
    fun keepsSpaces(id: String): Boolean = layout.value != null

    /**
     * Moves agent [id] and [alsoIds] (the helpers under it) into the space [to] of this machine, an existing one or a new one: the panes leave
     * their tabs for a new tab of that space and the terminals' `herdr.space` / `herdr.tab` labels follow. An agent without a pane gets one; a
     * helper with no place of its own gets none, it follows its parent. Throws [DocRefused] when the layout cannot be edited safely,
     * [Unsupported] where there are no spaces.
     */
    suspend fun moveToSpace(id: String, alsoIds: List<String>, to: SpaceTarget): Unit = throw Unsupported("Moving between spaces is not available on this server")

    /**
     * Takes the space [spaceId] of this machine out of its document. Nothing is killed: the terminals of it keep running and belong to no space
     * any more, so their `herdr.space` / `herdr.tab` labels are cleared (an empty value removes one) and they show under "No space". Returns
     * their ids. Throws [DocRefused] when the layout cannot be edited safely, [Unsupported] where there are no spaces.
     */
    suspend fun deleteSpace(spaceId: String): List<String> = throw Unsupported("Spaces are not available on this server")

    /** Takes a finished terminal off the server's list (herdr-core keeps a killed terminal as "finished" until then). */
    suspend fun remove(id: String): Unit = throw Unsupported("Removing is not available on this server")

    /** Gives the terminal a name of the user's choosing. An empty [name] takes it off again. */
    suspend fun rename(id: String, name: String): Unit = throw Unsupported("Renaming is not available on this server")

    /** Writes the shared seen mark: the turn somebody has looked at (herdr-core's `herdr.seen` label). Only where [Agent.seenSync]. */
    suspend fun setSeen(id: String, turn: Long): Unit = throw Unsupported("Seen state is not shared on this server")

    /** Pins or unpins the agent (herdr-core's `herdr.pinned` label). */
    suspend fun setPinned(id: String, pinned: Boolean): Unit = throw Unsupported("Pinning is not available on this server")

    /**
     * Whether a live terminal recovers as a shell after loss (herdr-core's `terminal.keep`). The Herdr TUI has no such setting.
     * Throws [Unsupported] where the server cannot do it.
     */
    suspend fun setKeep(id: String, keep: Boolean): Unit = throw Unsupported("Keeping is not available on this server")

    /** Whether a live terminal attach works on this connection. */
    val canAttach: Boolean get() = false

    /**
     * Opens a live view of agent [id]'s terminal, sized [cols] x [rows] cells. Cancelling the caller or closing the session
     * closes the stream; the agent keeps running. [control] false = view only (see [canView]). Throws [Unsupported] when [canAttach] is false.
     */
    suspend fun attach(id: String, cols: Int, rows: Int, control: Boolean = true): TerminalSession = throw Unsupported("Live terminal is not available on this server")

    /**
     * Whether terminal [id] can be watched without owning its size. A controlling attach resizes the program's terminal to this
     * client and fights with any other client; a view-only attach does not. When false, [attach] ignores `control`.
     */
    fun canView(id: String): Boolean = false

    /** Releases what the connection holds (the SSH session). Called once after [run] ended. */
    fun close() {}
}

/** A core's identity from `server.status`; a null field is one the server did not give. */
data class CoreIdentity(val pid: Long?, val uptimeMs: Long?)

/** What a core's answer to a restart was. Success is decided by the facts (a new [HerdrBackend.coreIdentity]), not by this. */
sealed interface CoreRestart {
    /** The core took the call and answered; the new core adopts the terminals. */
    data object Accepted : CoreRestart

    /** The core said no; [message] is what it said. */
    data class Refused(val message: String) : CoreRestart

    /** No answer in time: the core is hung, or it went away while it answered. Not a failure by itself. */
    data object NoAnswer : CoreRestart
}
