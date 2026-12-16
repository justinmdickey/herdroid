package dev.dickey.herdroid.backend

import dev.dickey.herdroid.ssh.ShellQuote

/** Where a slash command comes from: the program itself, the project folder, or the user's own folder on the machine. */
enum class SlashSource { Builtin, Project, User }

/** One entry of the picker. [name] has no leading slash ("compact", "skill:review"). */
data class SlashCommand(val name: String, val description: String = "", val source: SlashSource = SlashSource.Builtin)

/**
 * The slash commands of each agent CLI: the built-ins the app knows, and the custom commands and skills read from the machine.
 * Reading is read-only and bounded (a few folders, no file contents beyond one description line, nothing is run from the project).
 */
object SlashCommands {
    private fun b(vararg p: Pair<String, String>) = p.map { SlashCommand(it.first, it.second) }

    /** Programs that take slash commands in their input box. A plain shell, an editor or an unknown program gets no picker (a path typed there starts with "/"). */
    private val builtins: Map<AgentProgram, List<SlashCommand>> = mapOf(
        AgentProgram.Claude to b(
            "clear" to "Start a fresh conversation", "compact" to "Summarise the conversation to free context", "resume" to "Pick a past conversation",
            "model" to "Change the model", "context" to "Show what fills the context", "cost" to "Show token use", "status" to "Show version and account",
            "review" to "Review a pull request", "init" to "Create a CLAUDE.md for this folder", "memory" to "Edit memory files", "permissions" to "Change tool permissions",
            "config" to "Open settings", "agents" to "Manage subagents", "mcp" to "Manage MCP servers", "hooks" to "Manage hooks", "add-dir" to "Add a working folder",
            "rewind" to "Go back to an earlier point", "doctor" to "Check the installation", "help" to "Show help", "login" to "Sign in", "logout" to "Sign out", "vim" to "Toggle vim keys",
        ),
        AgentProgram.Codex to b(
            "new" to "Start a new chat", "compact" to "Summarise to free context", "resume" to "Resume a saved chat", "model" to "Change model and reasoning",
            "approvals" to "Change what needs approval", "diff" to "Show the git diff", "review" to "Review the changes", "init" to "Create an AGENTS.md",
            "mention" to "Attach a file", "mcp" to "List MCP tools", "status" to "Show session settings", "logout" to "Sign out", "quit" to "Exit",
        ),
        AgentProgram.Pi to b(
            "model" to "Change the model", "new" to "Start a new session", "resume" to "Resume a past session", "compact" to "Compact the context", "tree" to "Move around the session tree",
            "fork" to "Branch from an earlier message", "session" to "Show session info", "settings" to "Open settings", "export" to "Export to HTML", "copy" to "Copy the last answer",
            "name" to "Name this session", "share" to "Share the session", "reload" to "Reload extensions and skills", "login" to "Sign in", "logout" to "Sign out", "hotkeys" to "Show shortcuts",
        ),
        AgentProgram.Omp to b("model" to "Change the model", "new" to "Start a new session", "resume" to "Resume a past session", "compact" to "Compact the context", "settings" to "Open settings"),
        AgentProgram.Gemini to gemini(),
        AgentProgram.Qwen to gemini(),
        AgentProgram.OpenCode to b(
            "new" to "Start a new session", "sessions" to "Switch session", "models" to "Pick a model", "compact" to "Compact the session", "undo" to "Undo the last message",
            "redo" to "Redo", "share" to "Share the session", "unshare" to "Stop sharing", "export" to "Export the session", "themes" to "Pick a theme", "init" to "Create AGENTS.md",
            "editor" to "Write in your editor", "details" to "Show tool details", "connect" to "Add a provider", "help" to "Show help",
        ),
        AgentProgram.Hermes to b(
            "new" to "Start a new session", "model" to "Change the model", "retry" to "Run the last message again", "undo" to "Remove the last exchange", "compress" to "Compress the context",
            "usage" to "Show token use", "skills" to "List skills", "tools" to "List tools", "personality" to "Change personality", "reset" to "Reset the conversation", "help" to "Show help",
        ),
        AgentProgram.Cursor to b("model" to "Change the model", "compress" to "Summarise the context", "new-chat" to "Start a new chat", "resume-chat" to "Resume a chat", "help" to "Show help", "logout" to "Sign out"),
        AgentProgram.Aider to b(
            "add" to "Add files to the chat", "drop" to "Remove files", "ask" to "Ask without editing", "code" to "Ask for code changes", "architect" to "Plan, then edit",
            "diff" to "Show the last changes", "undo" to "Undo the last commit", "commit" to "Commit the changes", "run" to "Run a command", "test" to "Run the tests",
            "model" to "Change the model", "clear" to "Clear the chat", "tokens" to "Show token use", "help" to "Show help", "exit" to "Exit",
        ),
        AgentProgram.Goose to b("help" to "Show help", "compact" to "Summarise the context", "clear" to "Clear the chat", "mode" to "Change the mode", "extension" to "Add an extension", "prompts" to "List prompts", "t" to "Switch theme"),
        AgentProgram.Copilot to b("help" to "Show help", "clear" to "Clear the chat", "model" to "Change the model", "usage" to "Show usage", "resume" to "Resume a session", "login" to "Sign in", "logout" to "Sign out", "mcp" to "Manage MCP servers", "diff" to "Show changes"),
        AgentProgram.Amp to b("help" to "Show help", "new" to "Start a new thread", "threads" to "Switch thread", "compact" to "Summarise the thread"),
        AgentProgram.Kimi to b("help" to "Show help", "clear" to "Clear the chat", "compact" to "Compact the context", "model" to "Change the model", "login" to "Sign in", "logout" to "Sign out"),
        AgentProgram.Droid to b("help" to "Show help", "clear" to "Clear the chat", "compact" to "Compact the context", "model" to "Change the model", "login" to "Sign in", "logout" to "Sign out"),
        AgentProgram.Cline to b("help" to "Show help", "new" to "Start a new task", "compact" to "Compact the context", "model" to "Change the model"),
        AgentProgram.Kiro to b("help" to "Show help", "clear" to "Clear the chat", "compact" to "Compact the context", "model" to "Change the model", "tools" to "Manage tools", "quit" to "Exit"),
        AgentProgram.Crush to b("help" to "Show help", "new" to "Start a new session", "sessions" to "Switch session", "models" to "Pick a model"),
        AgentProgram.MistralVibe to b(
            "sessions" to "List sessions", "resume" to "Resume a session", "branch" to "Branch the conversation", "rewind" to "Go back to an earlier point", "goal" to "Set a goal",
            "loop" to "Run on a repeat", "skills" to "List skills", "mcp" to "Manage MCP servers", "hooks" to "Manage hooks", "context" to "Show what fills the context",
            "copy" to "Copy the last answer", "cd" to "Change the working folder",
        ),
        AgentProgram.Antigravity to b(
            "agents" to "Manage agents", "changelog" to "Show what changed", "codesearch" to "Search the code", "context" to "Show what fills the context", "credits" to "Show credits",
            "diff" to "Show the changes", "effort" to "Set the reasoning effort", "permissions" to "Change permissions", "resume" to "Resume a conversation", "statusline" to "Edit the status line",
            "title" to "Name this conversation", "usage" to "Show usage", "voice" to "Talk instead of type", "goal" to "Set a goal", "plan" to "Plan before editing", "compact" to "Compact the context", "exit" to "Exit",
        ),
        // Only custom commands: no built-in list was verified for Auggie.
        AgentProgram.Auggie to emptyList(),
    )

    private fun gemini() = b(
        "help" to "Show help", "clear" to "Clear the screen and chat", "compress" to "Summarise the context", "chat" to "Save or resume a chat", "memory" to "Manage memory",
        "mcp" to "List MCP servers", "tools" to "List tools", "settings" to "Open settings", "stats" to "Show usage", "theme" to "Change theme", "auth" to "Change sign-in",
        "copy" to "Copy the last answer", "directory" to "Add a working folder", "extensions" to "List extensions", "restore" to "Undo file changes", "editor" to "Pick an editor", "quit" to "Exit",
    )

    fun supports(p: AgentProgram?): Boolean = p != null && p in builtins

    fun builtinsFor(p: AgentProgram?): List<SlashCommand> = builtins[p].orEmpty()

    /**
     * What the user typed, when it is a slash command being typed: starts with "/" and has no space yet. Null otherwise (so
     * "/etc/hosts is wrong" or "/compact now" never opens the picker). The query is without the slash and in lower case.
     */
    fun query(draft: String): String? {
        if (!draft.startsWith("/") || draft.any { it.isWhitespace() }) return null
        return draft.substring(1).lowercase()
    }

    /** Commands matching [q]: names starting with it first, then names containing it, then descriptions containing it; built-ins before project before user in each group. */
    fun filter(all: List<SlashCommand>, q: String): List<SlashCommand> {
        val seen = HashSet<String>()
        val unique = all.filter { seen.add(it.name) }
        if (q.isEmpty()) return unique
        fun rank(c: SlashCommand) = when {
            c.name.lowercase().startsWith(q) -> 0
            c.name.lowercase().contains(q) -> 1
            c.description.lowercase().contains(q) -> 2
            else -> 3
        }
        return unique.filter { rank(it) < 3 }.sortedWith(compareBy({ rank(it) }, { it.source.ordinal }))
    }

    /** The draft after picking [c]: "/name " with the cursor after the space, nothing sent. */
    fun insert(c: SlashCommand): String = "/${c.name} "

    /** The merged list for a program: built-ins, then what the machine has (a machine entry never hides a built-in of the same name). */
    fun merge(p: AgentProgram?, found: List<SlashCommand>): List<SlashCommand> = builtinsFor(p) + found.sortedWith(compareBy({ it.source.ordinal }, { it.name }))

    /** Where each program keeps custom commands and skills: user folder (relative to home) and project folder (relative to the working folder), the file kind, and a name prefix. */
    private data class Spot(val base: String, val project: Boolean, val kind: String, val prefix: String = "")

    private fun spots(p: AgentProgram): List<Spot> = when (p) {
        AgentProgram.Claude -> listOf(
            Spot(".claude/commands", true, "md"), Spot(".claude/commands", false, "md"),
            Spot(".claude/skills", true, "skill"), Spot(".claude/skills", false, "skill"),
        )
        AgentProgram.Codex -> listOf(Spot(".codex/prompts", false, "md", "prompts:"))
        AgentProgram.Pi, AgentProgram.Omp -> listOf(
            Spot(".pi/prompts", true, "md"), Spot(".pi/agent/prompts", false, "md"),
            Spot(".pi/skills", true, "skill", "skill:"), Spot(".pi/agent/skills", false, "skill", "skill:"),
        )
        AgentProgram.Gemini -> listOf(Spot(".gemini/commands", true, "toml"), Spot(".gemini/commands", false, "toml"))
        AgentProgram.Qwen -> listOf(Spot(".qwen/commands", true, "toml"), Spot(".qwen/commands", false, "toml"))
        AgentProgram.OpenCode -> listOf(
            Spot(".opencode/command", true, "md"), Spot(".opencode/commands", true, "md"),
            Spot(".config/opencode/command", false, "md"), Spot(".config/opencode/commands", false, "md"),
        )
        AgentProgram.Cursor -> listOf(Spot(".cursor/commands", true, "md"), Spot(".cursor/commands", false, "md"))
        AgentProgram.Hermes -> listOf(Spot(".hermes/skills", false, "skill"))
        AgentProgram.Crush -> listOf(
            Spot(".crush/commands", true, "md"), Spot(".config/crush/commands", false, "md"), Spot(".crush/commands", false, "md"),
            Spot(".crush/skills", true, "skill"), Spot(".config/crush/skills", false, "skill"),
        )
        AgentProgram.Kilo -> listOf(Spot(".kilo/command", true, "md"), Spot(".kilo/skills", true, "skill"))
        AgentProgram.Antigravity -> listOf(Spot(".agents/skills", true, "skill"), Spot(".gemini/antigravity-cli/skills", false, "skill"))
        AgentProgram.Auggie -> listOf(Spot(".augment/commands", true, "md"))
        else -> emptyList()
    }

    /** True when the machine has anything worth reading for [p]. */
    fun hasSpots(p: AgentProgram?): Boolean = p != null && spots(p).isNotEmpty()

    private const val DSC_MD = "dsc() { awk 'NR==1&&/^---[ \\t]*\$/{fm=1;next} fm&&/^---[ \\t]*\$/{fm=0;next} fm{if(\$0~/^description:/){sub(/^description:[ \\t]*/,\"\");print;exit} next} /^[ \\t]*\$/{next} {sub(/^#+[ \\t]*/,\"\");print;exit}' \"\$1\" 2>/dev/null | cut -c1-120; }; "
    private const val DSC_TOML = "dsct() { sed -n 's/^description[ \\t]*=[ \\t]*//p' \"\$1\" 2>/dev/null | head -n 1 | cut -c1-120; }; "

    /**
     * One read-only remote script for any login shell. For every folder it prints `S<TAB>u|p<TAB>name<TAB>description`
     * (u = user, p = project). At most 200 entries per folder, three folder levels deep; a missing folder prints nothing.
     */
    fun command(p: AgentProgram, cwd: String): String {
        val dir = cwd.trimEnd('/')
        val sb = StringBuilder()
        sb.append(DSC_MD).append(DSC_TOML)
        sb.append("files() { d=\$1; s=\$2; pre=\$3; ext=\$4; [ -d \"\$d\" ] || return 0; ")
        sb.append("find \"\$d\" -maxdepth 3 -name \"*.\$ext\" -type f 2>/dev/null | head -n 200 | while IFS= read -r f; do ")
        sb.append("n=\${f#\"\$d\"/}; n=\${n%.\$ext}; n=\$(printf %s \"\$n\" | tr / :); ")
        sb.append("if [ \"\$ext\" = toml ]; then t=\$(dsct \"\$f\"); else t=\$(dsc \"\$f\"); fi; ")
        sb.append("printf 'S\\t%s\\t%s%s\\t%s\\n' \"\$s\" \"\$pre\" \"\$n\" \"\$t\"; done; }; ")
        sb.append("skills() { d=\$1; s=\$2; pre=\$3; [ -d \"\$d\" ] || return 0; for f in \"\$d\"/*/SKILL.md; do [ -f \"\$f\" ] || continue; ")
        sb.append("n=\$(basename \"\$(dirname \"\$f\")\"); t=\$(dsc \"\$f\"); printf 'S\\t%s\\t%s%s\\t%s\\n' \"\$s\" \"\$pre\" \"\$n\" \"\$t\"; done | head -n 200; }; ")
        for (s in spots(p)) {
            val root = if (s.project) (if (dir.isEmpty()) continue else ShellQuote.single("$dir/${s.base}")) else "\"\$HOME/${s.base}\""
            val src = if (s.project) "p" else "u"
            val fn = if (s.kind == "skill") "skills $root $src ${ShellQuote.single(s.prefix)}" else "files $root $src ${ShellQuote.single(s.prefix)} ${s.kind}"
            sb.append(fn).append("; ")
        }
        sb.append("true")
        return "sh -c " + ShellQuote.single(sb.toString())
    }

    private val NAME = Regex("[A-Za-z0-9_.:-]{1,60}")

    fun parse(lines: List<String>): List<SlashCommand> = lines.mapNotNull { l ->
        val f = l.split('\t')
        if (f.size < 3 || f[0] != "S") return@mapNotNull null
        val name = f[2].trim().trimStart('/')
        if (!NAME.matches(name)) return@mapNotNull null
        var d = f.getOrElse(3) { "" }.trim().trim('"', '\'')
        if (d == ">" || d == "|" || d == ">-" || d == "|-") d = ""
        SlashCommand(name, d.take(120), if (f[1] == "p") SlashSource.Project else SlashSource.User)
    }.take(400)
}

/**
 * What the machines have, per machine, program and folder, kept for the app. A read is made at most once per [ttlMs]; a failed read
 * counts as "nothing found" and is retried after a short while, so the picker still shows the built-ins at once.
 */
class SlashCatalog(private val backendOf: (String) -> HerdrBackend?, private val clock: () -> Long = System::currentTimeMillis, private val ttlMs: Long = 5 * 60_000) {
    private class Entry(val list: List<SlashCommand>, val at: Long)

    private val entries = HashMap<String, Entry>()
    private val inFlight = HashSet<String>()

    /** What is known now (built-ins plus the last read), never waits. */
    fun now(machineId: String, program: AgentProgram?, cwd: String): List<SlashCommand> =
        SlashCommands.merge(program, synchronized(entries) { entries[key(machineId, program, cwd)]?.list.orEmpty() })

    /** Reads the machine's custom commands unless a fresh read is held. Returns true when the list changed. */
    suspend fun load(machineId: String, program: AgentProgram?, cwd: String): Boolean {
        if (program == null || !SlashCommands.hasSpots(program)) return false
        val k = key(machineId, program, cwd)
        synchronized(entries) {
            val e = entries[k]
            if (e != null && clock() - e.at < ttlMs) return false
            if (!inFlight.add(k)) return false
        }
        val found = try { backendOf(machineId)?.slashCommands(program, cwd) } catch (e: kotlinx.coroutines.CancellationException) { synchronized(entries) { inFlight.remove(k) }; throw e } catch (e: Exception) { null }
        synchronized(entries) {
            inFlight.remove(k)
            // A failed read is kept for a minute only, a good one for the full ttl.
            entries[k] = Entry(found.orEmpty(), if (found == null) clock() - ttlMs + 60_000 else clock())
        }
        return found != null && found.isNotEmpty()
    }

    private fun key(machineId: String, program: AgentProgram?, cwd: String) = "$machineId|${program?.name}|${cwd.trimEnd('/')}"
}
