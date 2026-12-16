package dev.dickey.herdroid.ui.agents

/** The one line a quiet terminal shows in the list: the last line of its screen that has any text. */
object LastLine {
    private const val MAX = 120
    private val ESCAPES = Regex("\u001B\\[[0-9;?]*[ -/]*[@-~]|\u001B\\][^\u0007\u001B]*(\u0007|\u001B\\\\)")

    fun of(screen: String): String {
        val line = screen.lineSequence().map { it.replace(ESCAPES, "").replace(Regex("\\s+"), " ").trim() }.lastOrNull { it.isNotEmpty() }.orEmpty()
        return line.take(MAX)
    }
}
