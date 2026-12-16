package dev.dickey.herdroid.ui.newsession

import dev.dickey.herdroid.backend.AgentProgram
import dev.dickey.herdroid.backend.PastSession
import dev.dickey.herdroid.backend.ResumeCommands
import dev.dickey.herdroid.backend.ResumeMode

/** What the Continue button next to Start does, as pure functions so a JVM test can pin them. */
object ResumeNow {
    /** The way Continue resumes [p]: its own "last conversation" flag, else its picker; null when the agent cannot resume at all. */
    fun mode(p: AgentProgram?): ResumeMode? = when {
        p == null -> null
        ResumeCommands.supportsLast(p) -> ResumeMode.Last
        ResumeCommands.supportsPicker(p) -> ResumeMode.Picker
        else -> null
    }

    /** Continue is live when the agent can resume and, where the app can read the folder's conversations, there is at least one ([past] null = not read yet). */
    fun canContinue(p: AgentProgram?, past: List<PastSession>?): Boolean =
        mode(p) != null && !(ResumeCommands.canList(p) && past != null && past.isEmpty())
}
