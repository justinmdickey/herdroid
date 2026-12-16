package dev.dickey.herdroid.backend

/**
 * The last error line on an agent's screen, for a card whose agent is in Error but whose server gave no message. Reads the plain
 * screen text from the bottom up and returns the first line that reads like a failure ("Error: ...", "API Error 529", "Traceback",
 * "command failed"), cleaned of colours and box-drawing; empty when none does (then the card just says "Error").
 */
object ErrorLine {
    private const val MAX = 160
    private val ESCAPES = Regex("\u001B\\[[0-9;?]*[ -/]*[@-~]|\u001B\\][^\u0007\u001B]*(\u0007|\u001B\\\\)")
    private val LEAD = Regex("^[\\s│┃|●○•⎿└├─>✗✘×✖⨯!*\\-]+")
    private val FAILURE = Regex(
        "(?i)\\bERR!|\\b(error|errors|failed|failure|exception|fatal|panic|traceback|denied|refused|unauthorized|forbidden|timed out|timeout|" +
            "not found|rate.?limit|overloaded|quota|exceeded|invalid api key|cannot|can't|unable to|ECONN\\w*|ETIMEDOUT|ENOTFOUND)\\b",
    )

    fun of(screen: String): String {
        for (raw in screen.lineSequence().toList().asReversed()) {
            val line = raw.replace(ESCAPES, "").replace(LEAD, "").replace(Regex("\\s+"), " ").trim()
            if (line.length < 4) continue
            if (FAILURE.containsMatchIn(line)) return line.take(MAX)
        }
        return ""
    }

    /** Rows whose agent is in Error with no message of its own get the line read off the screen ([lines], by ref). */
    fun overlay(rows: List<AgentRow>, lines: Map<AgentRef, String>): List<AgentRow> {
        if (lines.isEmpty()) return rows
        return rows.map { r ->
            val l = lines[r.ref]
            if (l.isNullOrBlank() || r.agent.state != AgentState.Error || r.agent.message.isNotBlank()) r else r.copy(agent = r.agent.copy(message = l))
        }
    }
}
