package dev.dickey.herdroid.notify

import dev.dickey.herdroid.backend.AgentRef
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow

/**
 * The session in front of the user right now: its chat, screen text or live terminal is the top screen and the app is in front with
 * the display on. Null on a list, in another app and on a locked phone. [AlertTracker] keeps that session quiet.
 */
class OpenSession {
    private var shown: AgentRef? = null
    private var front = false
    private val _ref = MutableStateFlow<AgentRef?>(null)
    val ref: StateFlow<AgentRef?> = _ref.asStateFlow()

    /** [ref]'s screen came up, or the pager turned to it. */
    @Synchronized fun show(ref: AgentRef) { shown = ref; update() }

    /** [ref]'s screen went away. Does nothing once another session is shown. */
    @Synchronized fun hide(ref: AgentRef) { if (shown == ref) { shown = null; update() } }

    /** The activity was resumed or paused (Android pauses it when the display goes off). */
    @Synchronized fun inFront(yes: Boolean) { front = yes; update() }

    private fun update() { _ref.value = shown.takeIf { front } }
}
