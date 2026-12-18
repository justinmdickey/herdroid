package dev.dickey.herdroid.backend

/**
 * The tab map: one tile per terminal of one tab, in the document's order. A terminal the document lists but that no longer exists
 * ([Tile.row] null) still gets a tile, quiet. Pure, so a JVM test can pin the order and the trimming.
 */
object TabMap {

    /** How many of the terminal's last lines a tile shows. */
    const val LINES = 6

    /** The same escapes [ErrorLine] strips, so a styled read never shows a stray code. */
    private val ANSI = Regex("\u001B\\[[0-9;?]*[ -/]*[@-~]|\u001B\\][^\u0007\u001B]*(\u0007|\u001B\\\\)")

    /** One tile: the agent behind the terminal when it still exists, [Tile.gone] when the document lists a pane nobody runs. */
    data class Tile(val terminalId: String, val row: AgentRow?) {
        val gone: Boolean get() = row == null
    }

    /** The tiles of one tab: the document's terminal ids, in that order, each with the agent it belongs to when there is one. */
    fun tiles(terminals: List<String>, rows: List<AgentRow>): List<Tile> {
        val byId = rows.associateBy { it.agent.id }
        return terminals.map { Tile(it, byId[it]) }
    }

    /**
     * The terminal one pane away from [id] in the tab that holds it: [dir] -1 the one before, +1 the one after. Null when no tab
     * holds [id] (only the document places panes) or when there is nothing on that side.
     */
    fun neighbour(id: String, dir: Int, layout: SpaceLayout?): String? {
        val tab = layout?.spaces.orEmpty().flatMap { it.tabs }.firstOrNull { id in it.terminals } ?: return null
        return tab.terminals.getOrNull(tab.terminals.indexOf(id) + dir)
    }

    /**
     * The last [n] lines of a screen for a tile: ANSI escapes stripped (a styled read carries them), blank lines dropped, trailing
     * whitespace cut, and long lines kept whole (the tile clips them; cutting would change what the words say). An empty screen gives none.
     */
    fun lastLines(screen: String, n: Int = LINES): List<String> =
        screen.lines().map { ANSI.replace(it, "").trimEnd() }.filter { it.isNotBlank() }.takeLast(n)
}