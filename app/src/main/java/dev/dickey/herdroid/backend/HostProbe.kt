package dev.dickey.herdroid.backend

import dev.dickey.herdroid.ssh.ShellQuote

/** What the new-session screen learns about a machine: where home is and which agent CLIs are installed. */
data class HostProbe(val home: String = "", val commands: List<String> = emptyList()) {
    /** The installed agent CLIs, in the order the app lists them. */
    fun quickPicks(): List<String> = KNOWN.filter { it in commands }

    companion object {
        /** The agent CLIs the probe looks for. */
        val KNOWN = listOf("claude", "codex", "pi", "hermes", "opencode", "gemini")

        /** One remote command for any login shell: the script runs under sh and prints `home=...` and a `cmd=<name>` line per command found. */
        fun command(names: List<String> = KNOWN): String {
            val script = "PATH=\"\$HOME/.local/bin:\$HOME/.cargo/bin:/usr/local/bin:\$PATH\"; echo \"home=\$HOME\"; " +
                "for c in ${names.joinToString(" ") { ShellQuote.word(it) }}; do command -v \"\$c\" >/dev/null 2>&1 && echo \"cmd=\$c\"; done; true"
            return "sh -c " + ShellQuote.single(script)
        }

        fun parse(lines: List<String>): HostProbe {
            var home = ""
            val cmds = ArrayList<String>()
            for (l in lines) when {
                l.startsWith("home=") -> home = l.removePrefix("home=").trim()
                l.startsWith("cmd=") -> l.removePrefix("cmd=").trim().takeIf { it.isNotEmpty() }?.let(cmds::add)
            }
            return HostProbe(home, cmds)
        }
    }
}

/** The new-session form as typed, and how it becomes a [StartSpec]. */
data class NewSessionForm(val text: String = "", val cwd: String = "", val template: String? = null) {
    fun spec(probe: HostProbe): StartSpec {
        val t = text.trim()
        val what = when {
            template != null -> StartWhat.Template(template, t)
            t.isEmpty() -> StartWhat.Shell
            t in probe.commands && t in HostProbe.KNOWN -> StartWhat.Program(listOf(t))
            else -> StartWhat.Line(t)
        }
        return StartSpec(what, cwd = folder(probe.home))
    }

    private fun folder(home: String): String? {
        val c = cwd.trim()
        return when {
            c.isEmpty() -> home.ifEmpty { null }
            home.isEmpty() -> c
            c == "~" -> home
            c.startsWith("~/") -> home.trimEnd('/') + c.substring(1)
            else -> c
        }
    }

    companion object {
        /** A failed start in plain words. */
        fun describe(e: Throwable): String = when {
            e is CallTimeout -> "The machine did not answer in time. It may still have started: check the list."
            e is LinkLost -> (listOfNotNull(e.message, e.cause?.message).firstOrNull { it.isNotBlank() && !it.startsWith("Connection lost") })?.let { "Connection lost ($it)." } ?: "Connection lost."
            e is RpcFailure && e.kind == "name_taken" -> "That name is already used on this machine."
            e is RpcFailure && e.kind == "spawn_failed" -> "Could not start it: ${e.message}"
            e is RpcFailure && (e.kind == "not_found" || e.kind == "invalid_template") -> "This machine's Herdr does not have a template with that name."
            else -> e.message?.takeIf { it.isNotBlank() } ?: "Something went wrong."
        }
    }
}
