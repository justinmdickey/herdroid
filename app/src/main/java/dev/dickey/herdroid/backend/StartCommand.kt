package dev.dickey.herdroid.backend

/** How a program is launched so it finds what it needs on a machine whose non-login PATH is short. */
object StartCommand {
    /**
     * The program is always started by the absolute [exe] the probe found when there is one (so the machine's own PATH is never
     * consulted for it). With a login [path] it runs as `env PATH=<path> <exe or name> args...` (env is on every standard PATH), so
     * the program also finds its own runtime (node, bun, python). With neither, [argv] is unchanged.
     */
    fun argv(argv: List<String>, path: String?, exe: String?): List<String> {
        if (argv.isEmpty()) return argv
        val prog = exe?.takeIf { it.startsWith("/") } ?: argv.first()
        if (path.isNullOrEmpty()) return listOf(prog) + argv.drop(1)
        return listOf("env", "PATH=$path", prog) + argv.drop(1)
    }
}

/** Recognises a shell's "not found" line for [program] on a screen. */
object NotFoundOutput {
    fun find(screen: String, program: String): String? {
        val name = Regex.escape(program.substringAfterLast('/'))
        val rx = Regex("(?i)$name\\b.*(command not found|: not found|no such file or directory)|(command not found|no such file or directory).*$name\\b|unknown command.*$name")
        return screen.lines().map { it.trim() }.lastOrNull { it.isNotEmpty() && rx.containsMatchIn(it) }
    }
}
