package dev.dickey.herdroid.notify

import dev.dickey.herdroid.backend.AgentRow
import dev.dickey.herdroid.backend.BlockedKind
import dev.dickey.herdroid.backend.approval.Approval
import dev.dickey.herdroid.ui.Format

/** The words of an alert. Pure, so tests pin them. */
object AlertText {
    /** The agent, and its tab or task when that adds something. */
    fun title(row: AgentRow): String = row.agent.name.ifBlank { row.agent.id }

    /** "<machine> · <why>": the machine, then the question itself when the program said it, else the plain reason. */
    fun body(row: AgentRow): String {
        val a = row.agent
        val why = a.message.takeIf { it.isNotBlank() } ?: Format.stateLabel(a)
        return "${row.machineName} · $why"
    }

    fun finishedBody(row: AgentRow): String = "${row.machineName} · Done"

    /** Approve and Deny only make sense for a permission prompt; a question or a sign-in is answered with Reply. With [asks] known, only where they mean just that and it is certain. */
    fun canApprove(row: AgentRow, asks: Approval? = null): Boolean = row.agent.kind == BlockedKind.Permission && asks?.quick != false

    /** The opened alert: what it asks, why, and some lines of the command or the change, from the marked one on. */
    fun expanded(row: AgentRow, asks: Approval): String {
        val p = asks.preview(EXPANDED_LINES, fromMark = true)
        val lines = p.lines.map { it.text } + p.cut
        return (listOf(body(row), asks.reason, dev.dickey.herdroid.backend.approval.CommandPreview.shortPath(asks.place)) + lines + (if (asks.about.isEmpty()) "" else "Agent says: " + asks.about.lineSequence().first().take(120)) + if (asks.certain) "" else UNSURE).filter { it.isNotBlank() }.joinToString("\n")
    }

    private const val EXPANDED_LINES = 4
    const val UNSURE = "May not be the current request. Open it to check."

    /** A prompt read off the screen takes no typed reply from here: the app cannot be sure what the text would answer. */
    fun canReply(row: AgentRow): Boolean = !row.agent.inferred

    /** What a locked phone shows when "Show details on lock screen" is off: no name, machine, question or output. */
    const val PUBLIC_NEEDS_YOU = "An agent needs you"
    const val PUBLIC_DONE = "An agent finished"
    const val PUBLIC_UPDATED = "An alert was answered"

    const val CHANGED = "Changed. Open the agent to see where it is."
    const val NOT_CONNECTED = "Not connected right now. Open the app to check."

    fun sent(action: AlertAction): String = when (action) {
        AlertAction.Approve -> "Approved"
        AlertAction.Deny -> "Denied"
        AlertAction.Reply -> "Reply sent"
    }

    fun watching(n: Int): String = if (n == 1) "Watching 1 machine" else "Watching $n machines"
}
