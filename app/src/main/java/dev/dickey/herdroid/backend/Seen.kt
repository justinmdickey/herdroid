package dev.dickey.herdroid.backend

/** The shared seen/unread rules (herdr-app `docs/labels.md`): what to write, and when. */
object Seen {
    const val LABEL = "herdr.seen"

    /** The turn to write because somebody is looking at [a] now: only to raise it, also when it is missing. Null = nothing to write. */
    fun toWrite(a: Agent): Long? = if (a.seenSync && a.live && (a.seen == null || a.turn > a.seen)) a.turn else null

    /** The value "Mark unread" writes (turn - 1), or null when the action does not apply. */
    fun unreadTarget(a: Agent): Long? = if (a.seenSync && a.live && a.state == AgentState.Idle && a.turn > 0) a.turn - 1 else null
}
