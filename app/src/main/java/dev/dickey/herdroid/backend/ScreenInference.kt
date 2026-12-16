package dev.dickey.herdroid.backend

/**
 * Status for agent CLIs that report none, read off their screen. A FALLBACK: where the server reports a status it is used and this
 * never runs. Patterns are the program's own footer and prompt wording, written to survive version changes (a few words, case
 * blind, only the bottom of the screen). A screen that matches nothing gives null: no status beats a wrong one.
 * Every harness has fixture screens in `src/test/resources/screens` and a row in docs/HARNESSES.md.
 */
object ScreenInference {
    /** What the screen says: [state] and, for a prompt, the line that asked ([message]). */
    data class Inferred(val state: AgentState, val message: String = "")

    private class Rules(val blocked: List<String>, val working: List<String>, val idle: List<String>)

    private fun r(blocked: List<String>, working: List<String>, idle: List<String>) = Rules(blocked, working, idle)

    private val rules: Map<AgentProgram, Rules> = mapOf(
        AgentProgram.Claude to r(
            listOf("Do you want to (proceed|make this edit|create|allow)", "❯\\s*1\\.\\s*Yes"),
            listOf("esc to interrupt"), listOf("\\? for shortcuts", "bypass permissions|auto-accept edits")),
        AgentProgram.Codex to r(
            listOf("Would you like to run the following command", "Yes, proceed \\(y\\)", "Allow Codex to"),
            listOf("esc to interrupt"), listOf("\\d+% context left", "⏎ send")),
        AgentProgram.Gemini to r(
            listOf("Allow execution of", "Apply this change\\?", "Waiting for user confirmation"),
            listOf("esc to cancel"), listOf("Type your message or @path")),
        AgentProgram.OpenCode to r(
            listOf("Permission required", "Allow once"),
            listOf("esc interrupt"), listOf("ctrl\\+p commands", "tab agents", "Ask anything")),
        AgentProgram.Pi to r(
            listOf("Allow (this )?(tool|command)\\?", "\\[y/n\\]"),
            listOf("Working\\.\\.\\.", "esc to interrupt"), listOf("ctrl\\+c to clear", "/ for commands")),
        AgentProgram.Cursor to r(
            listOf("Run this command\\?", "\\(y\\) Run", "Allow .*\\(y\\)"),
            listOf("ctrl\\+c to stop"), listOf("Add a follow-up")),
        AgentProgram.Aider to r(
            listOf("\\(Y\\)es/\\(N\\)o", "\\(D\\)on't ask again", "\\[Yes\\]:"),
            listOf("(?m)^\\s*Waiting for \\S+", "Thinking\\.\\.\\."), listOf("(?m)^(architect|ask|code|help)?>\\s*$")),
        AgentProgram.Goose to r(
            listOf("Goose would like to call the above tool", "Allow tool"),
            listOf("Goose is working", "esc to interrupt"), listOf("\\( O\\)>")),
        AgentProgram.Amp to r(
            listOf("Waiting for approval", "Approve\\?"),
            listOf("Running tools", "esc to cancel"), listOf("Ctrl\\+O for help")),
        AgentProgram.Qwen to r(
            listOf("Allow execution of", "Apply this change\\?"),
            listOf("esc to cancel"), listOf("Type your message or @path")),
        AgentProgram.Kimi to r(
            listOf("requires approval", "Approve (this )?action"),
            listOf("ctrl-c to interrupt", "Thinking\\.\\.\\."), listOf("Send a message")),
        AgentProgram.Hermes to r(
            listOf("Dangerous command", "Allow once"),
            listOf("esc to interrupt", "thinking\\.\\.\\."), listOf("type your message", "Hermes Agent")),
        AgentProgram.Copilot to r(
            listOf("Do you want to run this command", "Allow Copilot"),
            listOf("Esc to cancel"), listOf("Type @ to mention files")),
        AgentProgram.Droid to r(
            listOf("Execute this command", "Allow\\? \\(y"),
            listOf("esc to stop"), listOf("\\? for help")),
        AgentProgram.Cline to r(
            listOf("Let Cline use", "Approve this action"),
            listOf("Cline is thinking", "esc to cancel"), listOf("Type a message")),
        AgentProgram.Kiro to r(
            listOf("Allow this action\\? \\[y/n/t\\]"),
            listOf("Thinking\\.\\.\\."), listOf("ask a question or describe a task")),
        // Wording below is read from each program's own source (file:line in docs/HARNESSES.md); a state with no verified wording has no pattern.
        AgentProgram.Crush to r(
            listOf("Permission Required", "Allow for Session"),
            listOf("Working[.!]", "Brrrr+\\.\\.\\.", "Prrrr+\\.\\.\\.", "Processing\\.\\.\\.", "Thinking\\.\\.\\.", "press again to cancel"),
            listOf("Ready[.!?]", "Ready for instructions")),
        AgentProgram.Kilo to r(
            listOf("Permission required", "Allow once", "Allow always"),
            listOf("esc\\s+(again to )?interrupt"), listOf("Ask anything")),
        AgentProgram.OpenHands to r(
            listOf("Confirm \\d+ action\\(?s?\\)?\\?"),
            listOf("Working \\(\\d+s"), emptyList()),
        AgentProgram.MistralVibe to r(
            listOf("Waiting for approval", "Allow for remainder of this session"),
            listOf("Send a message to steer"), emptyList()),
        AgentProgram.Grok to r(
            listOf("Yes, proceed", "No, reject \\(type to add feedback\\)"),
            listOf("(Thinking|Running|Waiting for response|Waiting for subagent)\u2026", "send a message to interrupt"), listOf("Type a message\\.\\.\\.")),
        AgentProgram.Antigravity to r(
            listOf("Do you trust the contents of this project\\?", "Yes, I trust this folder"),
            emptyList(), emptyList()),
        AgentProgram.Continue to r(
            listOf("Allow this tool call\\?"),
            listOf("esc to interrupt"), listOf("Ask anything, (@ for context, )?/ for slash commands")),
    ).mapValues { (_, v) -> v }

    private val compiled: Map<AgentProgram, Triple<List<Regex>, List<Regex>, List<Regex>>> = rules.mapValues { (_, v) ->
        fun c(l: List<String>) = l.map { Regex(it, setOf(RegexOption.IGNORE_CASE)) }
        Triple(c(v.blocked), c(v.working), c(v.idle))
    }

    /** The programs this can read. */
    val supported: Set<AgentProgram> get() = rules.keys

    /** How many lines from the bottom count: a prompt that scrolled away is not a prompt. */
    private const val TAIL_LINES = 30

    private fun tail(screen: String): String = screen.lines().filter { it.isNotBlank() }.takeLast(TAIL_LINES).joinToString("\n")

    /** The state of [program] as its [screen] shows it, or null when nothing on it is recognised. */
    fun infer(program: AgentProgram?, screen: String): Inferred? {
        val (blocked, working, idle) = compiled[program ?: return null] ?: return null
        val t = tail(screen)
        if (t.isBlank()) return null
        blocked.firstNotNullOfOrNull { it.find(t) }?.let { m ->
            val line = t.lines().firstOrNull { m.value in it }?.trim().orEmpty()
            return Inferred(AgentState.Blocked, line)
        }
        if (working.any { it.containsMatchIn(t) }) return Inferred(AgentState.Working)
        if (idle.any { it.containsMatchIn(t) }) return Inferred(AgentState.Idle)
        return null
    }

    /**
     * For a terminal that did not say what program it runs (a node or bun process, a wrapper): the harness whose footer is on the
     * screen, only for wording no other program here uses.
     */
    fun detect(screen: String): AgentProgram? {
        val t = tail(screen)
        return when {
            Regex("esc interrupt", RegexOption.IGNORE_CASE).containsMatchIn(t) || Regex("ctrl\\+p commands.*tab agents|Allow once", RegexOption.IGNORE_CASE).containsMatchIn(t) && Regex("opencode", RegexOption.IGNORE_CASE).containsMatchIn(t) -> AgentProgram.OpenCode
            Regex("Type your message or @path").containsMatchIn(t) -> AgentProgram.Gemini
            Regex("\\? for shortcuts").containsMatchIn(t) && Regex("esc to interrupt|bypass permissions|auto-accept", RegexOption.IGNORE_CASE).containsMatchIn(t) -> AgentProgram.Claude
            Regex("Goose is working|\\( O\\)>").containsMatchIn(t) -> AgentProgram.Goose
            else -> null
        }
    }
}

/** Rows of terminals that reported no status, with what [ScreenInference] read off their screens laid over them. */
object InferredStatus {
    /** A row worth reading the screen of: running, no status from the server. */
    fun wantsScreen(r: AgentRow) = r.agent.live && r.agent.state == AgentState.None

    /** The program to read [screen] as: what the terminal says it is, else what its footer gives away (for node/python/unknown wrappers). */
    fun programFor(a: Agent, screen: String): AgentProgram? {
        val p = a.programKind
        return if (p == null || p == AgentProgram.Node || p == AgentProgram.Python || p == AgentProgram.Shell) ScreenInference.detect(screen) ?: p?.takeIf { it in ScreenInference.supported } else p
    }

    /** One reading: the program and its state, or null when the screen showed nothing. */
    fun read(a: Agent, screen: String): Pair<AgentProgram, ScreenInference.Inferred>? {
        val p = programFor(a, screen) ?: return null
        val i = ScreenInference.infer(p, screen) ?: return null
        return p to i
    }

    fun overlay(rows: List<AgentRow>, readings: Map<AgentRef, Pair<AgentProgram, ScreenInference.Inferred>>): List<AgentRow> {
        if (readings.isEmpty()) return rows
        return rows.map { r ->
            val x = readings[r.ref]
            if (x == null || !wantsScreen(r)) r
            else r.copy(agent = r.agent.copy(
                state = x.second.state, message = x.second.message.ifEmpty { r.agent.message },
                kind = if (x.second.state == AgentState.Blocked) BlockedKind.Permission else r.agent.kind,
                app = r.agent.app.ifBlank { x.first.label.lowercase() },
            ))
        }
    }
}
