package dev.dickey.herdroid.backend

import dev.dickey.herdroid.ssh.ShellQuote

/**
 * What the new-session screen learns about a machine: where home is, which agent CLIs are installed, the absolute path each was
 * found at, and the PATH the user's login shell has ([path]) so a started program finds its own runtime (node, bun, python).
 */
data class HostProbe(
    val home: String = "",
    val commands: List<String> = emptyList(),
    val paths: Map<String, String> = emptyMap(),
    val path: String = "",
) {
    /** The installed agent CLIs, in the order the app lists them. */
    fun quickPicks(): List<String> = KNOWN.filter { it in commands }

    companion object {
        /**
         * The agent CLIs the probe looks for, in the order the New session tiles show them: the ones Herdr integrates first, then the
         * other well-known coding agents (each found on the machine's PATH only; nothing is started or installed). Every command
         * Herdr's own program list can start is here (`Programs.runCommands`), except `agent`: that is Cursor again, which installs both names.
         */
        val KNOWN = listOf(
            "claude", "codex", "pi", "hermes", "opencode", "gemini",
            "agy", "copilot", "cursor-agent", "aider", "goose", "amp", "droid", "cline", "qwen", "kimi", "crush", "kilo", "kilocode",
            "grok", "vibe", "auggie", "omp", "openhands", "cn", "kiro-cli",
            "devin", "qodercli", "mastracode", "letta", "maki", "muse", "pig", "dsh-tui",
        )

        /**
         * One remote command for any login shell. An SSH exec runs a non-login shell whose PATH lacks the user's own directories
         * (~/.npm-global/bin, nvm, bun, cargo), so the script asks the user's login shell for its PATH (`$SHELL -ilc 'printenv PATH'`,
         * five seconds at most, works for bash, zsh and fish) and adds the usual user directories as a fallback. It prints `home=...`,
         * `path=...`, and for each command found `cmd=<name>` and `bin=<name>=<absolute path>`.
         */
        fun command(names: List<String> = KNOWN): String {
            val script = SCRIPT.replace('§', '$').replace("@NAMES@", names.joinToString(" ") { ShellQuote.word(it) })
            return "sh -c " + ShellQuote.single(script)
        }

        /**
         * `§` stands for a dollar sign (so the Kotlin string stays readable). `ok` is "this file would really start": a regular
         * executable file whose `#!` interpreter exists (for `#!/usr/bin/env x`, `x` must be found on PATH). `command -v` alone says
         * yes to a script whose interpreter is gone (a moved venv, a removed node), which then dies with exit code 127 when launched.
         *
         * Nothing may reach stderr: the SSH channel reader treats any stderr text at the end of the output as a failed command and throws the
         * whole answer away. Where `sh` is bash (Arch, Fedora, Nix), `§(head -n 1 <native binary>)` printed "warning: command substitution:
         * ignored null byte in input", so a machine with a native agent (claude, codex) showed no agents at all. Hence `exec 2>/dev/null` first,
         * and the NUL bytes are removed (`tr -d '\000'`) before the substitution sees them; `head -c 256` keeps a binary without newlines cheap.
         */
        private val SCRIPT = """
            exec 2>/dev/null;
            T=; command -v timeout >/dev/null 2>&1 && T='timeout 5';
            LP=§(§T "§{SHELL:-sh}" -ilc 'printenv PATH' </dev/null 2>/dev/null | tail -n 1);
            [ -n "§LP" ] && PATH="§LP:§PATH";
            PATH="§HOME/.local/bin:§HOME/.npm-global/bin:§HOME/.bun/bin:§HOME/.cargo/bin:/usr/local/bin:§PATH";
            for d in "§HOME"/.nvm/versions/node/*/bin; do [ -d "§d" ] && PATH="§PATH:§d"; done;
            ok() { f=§1; [ -f "§f" ] && [ -x "§f" ] || return 1;
              l=§(head -c 256 "§f" | head -n 1 | tr -d '\000\r'); case "§l" in '#!'*) ;; *) return 0;; esac;
              set -- §{l#??}; i=§1; shift;
              case "§i" in
                */env) while [ §# -gt 0 ]; do case "§1" in -*|*=*) shift;; *) break;; esac; done;
                  [ -n "§1" ] || return 1; q=§(command -v "§1" 2>/dev/null); case "§q" in /*) return 0;; *) return 1;; esac;;
                *) [ -n "§i" ] && [ -x "§i" ];;
              esac; };
            echo "home=§HOME"; echo "path=§PATH";
            for c in @NAMES@; do p=§(command -v "§c" 2>/dev/null) && case "§p" in /*) ok "§p" && { echo "cmd=§c"; echo "bin=§c=§p"; };; esac; done; true
        """.trimIndent().lines().joinToString(" ") { it.trim() }

        fun parse(lines: List<String>): HostProbe {
            var home = ""
            var path = ""
            val cmds = ArrayList<String>()
            val bins = LinkedHashMap<String, String>()
            for (l in lines) when {
                l.startsWith("home=") -> home = l.removePrefix("home=").trim()
                l.startsWith("path=") -> path = l.removePrefix("path=").trim()
                l.startsWith("cmd=") -> l.removePrefix("cmd=").trim().takeIf { it.isNotEmpty() }?.let(cmds::add)
                l.startsWith("bin=") -> l.removePrefix("bin=").trim().split("=", limit = 2).takeIf { it.size == 2 && it[1].startsWith("/") }?.let { bins[it[0]] = it[1] }
            }
            return HostProbe(home, cmds, bins, path)
        }
    }
}

/** The new-session form as typed, and how it becomes a [StartSpec]. */
data class NewSessionForm(val text: String = "", val cwd: String = "", val template: String? = null, val resume: ResumeMode = ResumeMode.New) {
    fun spec(probe: HostProbe): StartSpec {
        val t = text.trim()
        val what = when {
            template != null -> StartWhat.Template(template, t)
            t.isEmpty() -> StartWhat.Shell
            t in probe.commands && t in HostProbe.KNOWN -> StartWhat.Program(listOf(t) + (if (resume == ResumeMode.New) Programs.launchArgs(t) else ResumeCommands.args(AgentProgram.fromName(t), resume)))
            else -> StartWhat.Line(t)
        }
        val exe = (what as? StartWhat.Program)?.argv?.firstOrNull()?.let { probe.paths[it] }
        return StartSpec(what, cwd = folder(probe.home), path = probe.path.ifEmpty { null }, exe = exe)
    }

    /** The folder the session will start in, absolute (a leading "~" resolved against [home]). */
    fun folderFor(home: String): String? = folder(home)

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
        fun describe(e: Throwable, machine: String? = null): String = when {
            e is NotRunnable -> {
                val machineName = machine?.takeIf { it.isNotBlank() } ?: "this machine"
                val head = if (e.code == 126) "Couldn't start ${e.program} on $machineName: it is not executable"
                else "Couldn't start ${e.program} on $machineName: it, or the program it runs with, wasn't found"
                head + (if (e.tried.isNotBlank()) " (tried ${e.tried})" else "") + "." +
                    (e.output.lines().firstOrNull { it.isNotBlank() }?.let { "\n$it" } ?: "") + "\nLooking again for what is installed."
            }
            e is CallTimeout -> "The machine did not answer in time. It may still have started: check the list."
            e is LinkLost -> (listOfNotNull(e.message, e.cause?.message).firstOrNull { it.isNotBlank() && !it.startsWith("Connection lost") })?.let { "Connection lost ($it)." } ?: "Connection lost."
            e is RpcFailure && e.kind == "name_taken" -> "That name is already used on this machine."
            e is RpcFailure && e.kind == "start_failed" -> e.message.orEmpty()
            e is RpcFailure && e.kind == "spawn_failed" -> "Could not start it: ${e.message}"
            e is RpcFailure && (e.kind == "not_found" || e.kind == "invalid_template") -> "This machine's Herdr does not have a template with that name."
            else -> e.message?.takeIf { it.isNotBlank() } ?: "Something went wrong."
        }
    }
}
