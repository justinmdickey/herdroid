package dev.dickey.herdroid.backend

import dev.dickey.herdroid.ssh.ShellQuote

/** How a new session relates to an earlier conversation. */
sealed interface ResumeMode {
    /** A fresh conversation (what starting always did). */
    data object New : ResumeMode

    /** The harness's own "continue the last conversation in this folder". */
    data object Last : ResumeMode

    /** Start the harness's own picker in the terminal. */
    data object Picker : ResumeMode

    /** Looking through the list of past conversations in the launcher; nothing to start until one is chosen. */
    data object Browse : ResumeMode

    /** One past conversation, by the harness's id for it. */
    data class Session(val id: String, val title: String = "") : ResumeMode
}

/** One earlier conversation found on the machine for a folder. [atMs] is when it was last written. */
data class PastSession(val id: String, val title: String, val atMs: Long)

/**
 * The resume flags of each harness, one command string per known program (arguments after the program's own name). Only the
 * harnesses the launcher can start are here; a harness with no flag for something simply has no entry for it.
 */
object ResumeCommands {
    private data class Flags(val last: List<String>? = null, val pick: List<String>? = null, val id: ((String) -> List<String>)? = null)

    private val table: Map<AgentProgram, Flags> = mapOf(
        AgentProgram.Claude to Flags(last = listOf("--continue"), pick = listOf("--resume"), id = { listOf("--resume", it) }),
        AgentProgram.Codex to Flags(last = listOf("resume", "--last"), pick = listOf("resume"), id = { listOf("resume", it) }),
        AgentProgram.Pi to Flags(last = listOf("--continue"), pick = listOf("--resume"), id = { listOf("--session", it) }),
        AgentProgram.OpenCode to Flags(last = listOf("--continue"), id = { listOf("--session", it) }),
        AgentProgram.Gemini to Flags(last = listOf("--resume")),
        AgentProgram.Hermes to Flags(last = listOf("--continue"), id = { listOf("--resume", it) }),
        AgentProgram.Crush to Flags(last = listOf("--continue"), id = { listOf("--session", it) }),
        AgentProgram.Kilo to Flags(last = listOf("--continue"), id = { listOf("--session", it) }),
        AgentProgram.OpenHands to Flags(last = listOf("--resume", "--last"), pick = listOf("--resume"), id = { listOf("--resume", it) }),
        AgentProgram.MistralVibe to Flags(last = listOf("--continue"), pick = listOf("--resume"), id = { listOf("--resume", it) }),
        AgentProgram.Grok to Flags(last = listOf("--continue"), pick = listOf("--resume"), id = { listOf("--resume", it) }),
        AgentProgram.Antigravity to Flags(last = listOf("--continue"), id = { listOf("--conversation", it) }),
        AgentProgram.Continue to Flags(last = listOf("--resume")),
        // By id only, from Herdr's own resume table (herdr `src/agent_resume.rs` at commit fc0f99a, Apache-2.0, see NOTICE). No "last" or picker flag
        // is known for these, so the launcher shows no resume row for them; [args] still builds the command for a known id.
        AgentProgram.Copilot to Flags(id = { listOf("--resume=$it") }),
        AgentProgram.Devin to Flags(id = { listOf("--resume", it) }),
        AgentProgram.Droid to Flags(id = { listOf("--resume", it) }),
        AgentProgram.Kimi to Flags(id = { listOf("--session", it) }),
        AgentProgram.Mastra to Flags(id = { listOf("--thread", it) }),
        AgentProgram.Omp to Flags(id = { listOf("--resume=$it") }),
        AgentProgram.Qoder to Flags(id = { listOf("--resume", it) }),
        AgentProgram.Qwen to Flags(id = { listOf("--resume", it) }),
        AgentProgram.Cursor to Flags(id = { listOf("--resume", it) }),
        // Letta: "default:<agent id>" is the default conversation of one agent.
        AgentProgram.Letta to Flags(id = { id ->
            if (id.startsWith("default:")) id.removePrefix("default:").takeIf { it.isNotEmpty() }?.let { listOf("--conversation", "default", "--agent", it) }.orEmpty()
            else listOf("--conversation", id)
        }),
    )

    /** An id worth putting on a command line: not empty, at most 512 characters, no control characters (Herdr's `valid_session_id`). */
    fun validId(id: String) = id.isNotEmpty() && id.length <= 512 && id.none { it.isISOControl() }

    fun supportsLast(p: AgentProgram?): Boolean = table[p]?.last != null
    fun supportsPicker(p: AgentProgram?): Boolean = table[p]?.pick != null

    /** The app can list the conversations itself (read from the machine) and resume one by id. */
    fun canList(p: AgentProgram?): Boolean = p == AgentProgram.Claude && table[p]?.id != null

    /** Any resume choice at all for [p]: the launcher shows the row only then. */
    fun any(p: AgentProgram?): Boolean = p != null && table[p] != null && (supportsLast(p) || supportsPicker(p) || canList(p))

    /** The arguments to add after the program for [mode]; empty for a fresh session (and for a mode this harness lacks). */
    fun args(p: AgentProgram?, mode: ResumeMode): List<String> {
        val f = table[p] ?: return emptyList()
        return when (mode) {
            ResumeMode.Last -> f.last.orEmpty()
            ResumeMode.Picker -> f.pick.orEmpty()
            is ResumeMode.Session -> if (validId(mode.id)) f.id?.invoke(mode.id).orEmpty() else emptyList()
            ResumeMode.New, ResumeMode.Browse -> emptyList()
        }
    }

    /** A session id the program prints is only ever letters, digits, dashes and underscores: anything else never reaches a command line. */
    private val ID = Regex("[A-Za-z0-9_-]{8,80}")

    /**
     * The past conversations for [cwd]. Claude Code keeps one `.jsonl` per conversation under `~/.claude/projects/<folder>`, the folder
     * path with every character that is not a letter or digit turned into a dash. Read-only: newest 12, a title cut from the first
     * message, no file is read beyond one line.
     * Output: `P<TAB>id<TAB>epoch<TAB>title`.
     */
    fun listCommand(p: AgentProgram, cwd: String): String? {
        if (p != AgentProgram.Claude || cwd.isBlank()) return null
        val d = ShellQuote.single(cwd.trimEnd('/'))
        val script = "e=\$(printf %s $d | sed 's/[^A-Za-z0-9]/-/g'); dir=\"\$HOME/.claude/projects/\$e\"; [ -d \"\$dir\" ] || exit 0; " +
            "ls -t \"\$dir\"/*.jsonl 2>/dev/null | head -n 12 | while IFS= read -r f; do " +
            "id=\$(basename \"\$f\" .jsonl); t=\$(stat -c %Y \"\$f\" 2>/dev/null || stat -f %m \"\$f\" 2>/dev/null); " +
            "m=\$(grep -m1 '\"type\":\"user\"' \"\$f\" 2>/dev/null | sed -n 's/.*\"content\":\"\\([^\"]*\\)\".*/\\1/p' | cut -c1-90); " +
            "printf 'P\\t%s\\t%s\\t%s\\n' \"\$id\" \"\$t\" \"\$m\"; done; true"
        return "sh -c " + ShellQuote.single(script)
    }

    fun parseList(lines: List<String>): List<PastSession> = lines.mapNotNull { l ->
        val f = l.split('\t')
        if (f.size < 3 || f[0] != "P" || !ID.matches(f[1])) return@mapNotNull null
        val at = (f[2].trim().toLongOrNull() ?: return@mapNotNull null) * 1000
        PastSession(f[1], f.getOrElse(3) { "" }.trim().replace("\\n", " ").replace("\\\"", "\"").take(90), at)
    }.take(12)

    /** "Continue", "Resume" or "Start" for the button. */
    fun verb(mode: ResumeMode): String = when (mode) {
        ResumeMode.Last -> "Continue"
        ResumeMode.Picker, is ResumeMode.Session -> "Resume"
        else -> "Start"
    }
}
