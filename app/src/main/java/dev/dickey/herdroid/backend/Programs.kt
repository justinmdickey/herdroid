package dev.dickey.herdroid.backend

import kotlinx.serialization.json.Json
import kotlinx.serialization.json.JsonArray
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.JsonPrimitive
import kotlinx.serialization.json.contentOrNull
import kotlinx.serialization.json.jsonObject

/**
 * What Herdr's own program list (`defaults/programs.json` in the desktop app, Apache-2.0, see NOTICE, bundled unchanged) knows:
 * which processes are shells, which are interpreters or launchers to look through (node, bun, uv, sudo, env ...), which command
 * starts each agent and the other names it runs under, and a plain name for the common non-agent tools.
 */
object Programs {
    private class Entry(val key: String, val name: String, val run: List<String>, val match: List<String>)

    private class Data(val shells: Set<String>, val interpreters: Set<String>, val entries: List<Entry>)

    private val data: Data by lazy {
        val text = Programs::class.java.classLoader?.getResourceAsStream("programs.json")?.use { it.readBytes().toString(Charsets.UTF_8) }
        val root = text?.let { runCatching { Json.parseToJsonElement(it).jsonObject }.getOrNull() }
        if (root == null) Data(emptySet(), emptySet(), emptyList())
        else {
            fun set(k: String) = (root[k] as? JsonArray).orEmpty().mapNotNull { (it as? JsonPrimitive)?.contentOrNull }.toSet()
            fun list(o: JsonObject, k: String) = (o[k] as? JsonArray).orEmpty().mapNotNull { (it as? JsonPrimitive)?.contentOrNull }
            val programs = root["programs"] as? JsonObject ?: JsonObject(emptyMap())
            Data(set("shells"), set("interpreters"), programs.mapNotNull { (k, v) ->
                val o = v as? JsonObject ?: return@mapNotNull null
                Entry(k, (o["name"] as? JsonPrimitive)?.contentOrNull ?: k, list(o, "run"), list(o, "match"))
            })
        }
    }

    private val byName: Map<String, Entry> by lazy {
        buildMap { for (e in data.entries) { put(e.key.lowercase(), e); e.match.forEach { putIfAbsent(it.lowercase(), e) } } }
    }

    fun isShell(process: String) = AgentProgram.normalise(process) in data.shells

    /** A process that only starts another one (node, bun, uv, sudo, env, watch ...). */
    fun isInterpreter(process: String) = AgentProgram.normalise(process) in data.interpreters

    /** The plain name Herdr gives a tool ("Activity" for htop, "Git Changes" for lazygit), or null for a program it does not list. */
    fun friendlyName(process: String): String? = byName[AgentProgram.normalise(process)]?.name

    /**
     * The arguments Herdr puts after [command] when it starts that agent from its menu ("codex" runs `codex --no-daemon`), or empty.
     * Only where Herdr runs the same executable.
     */
    fun launchArgs(command: String): List<String> {
        val e = byName[AgentProgram.normalise(command)] ?: return emptyList()
        return if (e.run.firstOrNull() == AgentProgram.normalise(command)) e.run.drop(1) else emptyList()
    }

    /** The commands Herdr starts an agent with (the first word of each `run`): what the New session probe looks for. */
    fun runCommands(): List<String> = data.entries.mapNotNull { it.run.firstOrNull() }

    /** Every name Herdr lists for an agent that has a launch command ("agent" and "cursor-agent" for Cursor). */
    fun agentNames(): Set<String> = buildSet { for (e in data.entries) if (e.run.isNotEmpty()) { add(e.key); addAll(e.match) } }.map { it.lowercase() }.toSet()

    /**
     * The program a terminal really runs. For a plain process that is [name]; for an interpreter or launcher (node, bun, python, uv,
     * sudo, env ...) the first argument that names a program we know: a script `claude.js`, `bin/codex`, or the package folder under
     * `node_modules` (`@anthropic-ai/claude-code/cli.js`). [argv] is the process's own command line; with none the answer is [name].
     */
    fun seeThrough(name: String, argv: List<String>): String {
        if (!isInterpreter(name) || argv.size < 2) return name
        val valued = VALUE_FLAGS[AgentProgram.normalise(name)].orEmpty()
        var skipNext = false
        var looked = 0
        for (arg in argv.drop(1)) {
            // The word after a flag that takes a value is the value (sudo's user, uv's package), never the program.
            if (skipNext) { skipNext = false; continue }
            if (arg.startsWith("-")) { if (arg in valued) skipNext = true; continue }
            // An environment assignment (`env A=B`, `env PATH=/x`): a value is not a program, whatever follows its slash.
            if (arg.substringBefore('/').contains('=')) continue
            // The script or command comes first; later words are its own arguments ("node server.js --editor vim").
            if (++looked > 3) break
            val segments = arg.split('/', '\\').filter { it.isNotEmpty() }
            val last = segments.lastOrNull() ?: continue
            for (candidate in listOf(last, last.substringBeforeLast('.', last))) {
                val hit = known(candidate)
                if (hit != null) return candidate
            }
            val nm = segments.indexOf("node_modules")
            if (nm >= 0) {
                val pkg = segments.drop(nm + 1).let { s -> if (s.firstOrNull()?.startsWith("@") == true) s.drop(1).firstOrNull() else s.firstOrNull() }
                if (pkg != null && known(pkg) != null) return pkg
            }
        }
        return name
    }

    /**
     * Flags of the wrappers whose next word is a value, not the program (the user of `sudo`, the package of `uv run --with`): a
     * value that happens to be a known program's name is skipped, so a wrapper never resolves to a wrong program.
     */
    private val VALUE_FLAGS: Map<String, Set<String>> = mapOf(
        "sudo" to setOf("-u", "-g", "-h", "-r", "-T", "--user", "--group", "--host", "--type", "--role"),
        "uv" to setOf("--with", "--with-editable", "--with-requirements", "--python", "--directory"),
        "uvx" to setOf("--with", "--with-editable", "--with-requirements", "--python"),
        "nice" to setOf("-n", "--adjustment"),
        "watch" to setOf("-n"),
    )

    private fun known(n: String): AgentProgram? = AgentProgram.fromName(n)?.takeIf { it !in WRAPPERS }

    private val WRAPPERS = setOf(AgentProgram.Node, AgentProgram.Python, AgentProgram.Shell)
}
