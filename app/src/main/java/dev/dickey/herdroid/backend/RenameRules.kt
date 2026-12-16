package dev.dickey.herdroid.backend

/** What a session may be called. The Herdr TUI names agents `[a-z][a-z0-9_-]{0,31}`; everything else takes any text. */
object RenameRules {
    sealed interface Result {
        /** [note] says so when the stored name differs from what was typed. */
        data class Ok(val name: String, val note: String? = null) : Result
        data class Invalid(val why: String) : Result
    }

    private const val MAX_FREE = 40
    private const val MAX_STRICT = 32

    fun check(input: String, strict: Boolean): Result {
        val typed = input.trim()
        if (typed.isEmpty()) return Result.Invalid("Type a name.")
        if (!strict) return Result.Ok(typed.take(MAX_FREE))
        val fitted = typed.lowercase().replace(Regex("\\s+"), "-").filter { it in 'a'..'z' || it in '0'..'9' || it == '_' || it == '-' }
            .dropWhile { it !in 'a'..'z' }.take(MAX_STRICT)
        if (fitted.isEmpty()) return Result.Invalid("An agent name starts with a letter and uses letters, digits, - and _.")
        return Result.Ok(fitted, note = if (fitted == typed) null else "Saved as $fitted")
    }

    /** The strict rule applies to an agent of the Herdr TUI (also inside a machine that runs both servers). */
    fun strictFor(kind: BackendKind, id: String, isAgent: Boolean): Boolean =
        isAgent && (kind == BackendKind.Tui || (kind == BackendKind.Both && id.startsWith(CombinedBackend.TUI)))
}
