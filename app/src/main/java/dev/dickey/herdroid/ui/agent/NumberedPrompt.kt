package dev.dickey.herdroid.ui.agent

/** Finds the digit choices of a numbered prompt ("1. Yes", "2) No", "❯ 1. Yes") near the bottom of the screen. */
object NumberedPrompt {
    private val OPTION = Regex("^[\\s>❯›»*■●○·▸▶→-]*([1-9])[.)]\\s+\\S")

    /** The digits offered, in order, only when a run of consecutive options starting at 1 is on screen (at least two). */
    fun digits(screen: String, lookBack: Int = 14): List<String> {
        val tail = screen.lines().filter { it.isNotBlank() }.takeLast(lookBack)
        var best: List<String> = emptyList()
        var run = ArrayList<Int>()
        for (line in tail) {
            val d = OPTION.find(stripAnsi(line))?.groupValues?.get(1)?.toInt()
            if (d == null) continue // wrapped text under an option does not end the list
            if (d == 1) run = arrayListOf(1) else if (run.isNotEmpty() && d == run.last() + 1) run.add(d) else run = ArrayList()
            if (run.size >= 2) best = run.map { it.toString() }
        }
        return best
    }

    private fun stripAnsi(s: String) = s.replace(Regex("\\u001B\\[[0-9;:]*[A-Za-z]"), "")
}
