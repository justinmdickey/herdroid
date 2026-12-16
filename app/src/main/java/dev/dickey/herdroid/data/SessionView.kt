package dev.dickey.herdroid.data

/** The two ways to look at one session: the live terminal, or the agent screen (text and prompts). */
enum class SessionView(val key: String) {
    Terminal("terminal"), Agent("agent");

    companion object {
        fun of(key: String?): SessionView? = entries.firstOrNull { it.key == key }
    }
}

/** Which view opens when a session is opened from a notification, the list or a hop. Pure, so a JVM test can pin it. */
object ViewRoute {
    /**
     * The view to open: what the user last used for this session ([remembered]), else [fallback] (the terminal from the list, the
     * agent screen from a notification: what the app did before it remembered). A server that cannot attach has no live terminal.
     */
    fun pick(remembered: SessionView?, canAttach: Boolean, fallback: SessionView): SessionView =
        if (!canAttach) SessionView.Agent else remembered ?: fallback

    /**
     * The view a session never opened before starts in: the agent screen (Chat, with the screen text under its toggle) for a program
     * that has a chat parser, the live terminal for the rest. [default] is the terminal's own answer for those, so callers keep what
     * they did before (a notification: the agent screen).
     */
    fun firstView(program: dev.dickey.herdroid.backend.AgentProgram?, default: SessionView = SessionView.Terminal): SessionView =
        if (dev.dickey.herdroid.backend.chat.TranscriptParsers.supports(program)) SessionView.Agent else default

    /** The pushed-screen route for [view] of the session encoded as [ref]. */
    fun route(view: SessionView, ref: String): String = view.key + ":" + ref
}
