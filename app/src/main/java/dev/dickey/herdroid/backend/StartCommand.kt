package dev.dickey.herdroid.backend

/** How a program is launched so it finds what it needs on a machine whose non-login PATH is short. */
object StartCommand {
    /** [argv] unchanged without a login [path]; with one, `env PATH=<path> <exe or name> args...` (env is on every standard PATH). */
    fun argv(argv: List<String>, path: String?, exe: String?): List<String> {
        if (path.isNullOrEmpty() || argv.isEmpty()) return argv
        return listOf("env", "PATH=$path", exe ?: argv.first()) + argv.drop(1)
    }
}
