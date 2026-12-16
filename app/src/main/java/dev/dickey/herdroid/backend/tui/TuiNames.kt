package dev.dickey.herdroid.backend.tui

/** Names the Herdr TUI accepts for an agent: `[a-z][a-z0-9_-]{0,31}` (checked live against `agent.start` and `agent.rename`). */
object TuiNames {
    private val RULE = Regex("[a-z][a-z0-9_-]{0,31}")

    /** The agent kinds `agent.start` takes (the Herdr TUI's own list). */
    val KINDS = setOf(
        "pi", "claude", "codex", "gemini", "cursor", "devin", "agy", "cline", "omp", "mastracode", "opencode", "copilot", "kimi", "kiro",
        "droid", "amp", "grok", "hermes", "kilo", "qodercli", "qwen", "letta", "maki", "muse",
    )

    fun valid(name: String) = RULE.matches(name)

    /** A fresh valid name such as "claude-k3x9a". */
    fun forKind(kind: String, seed: Long): String {
        val base = kind.lowercase().filter { it in 'a'..'z' || it in '0'..'9' || it == '_' || it == '-' }.trimStart('-', '_', '0', '1', '2', '3', '4', '5', '6', '7', '8', '9').take(24).ifEmpty { "agent" }
        val suffix = java.lang.Long.toString(seed.mod(36L * 36 * 36 * 36 * 36), 36).padStart(5, '0')
        return "$base-$suffix"
    }
}
