package dev.dickey.herdroid.ui.agent

import dev.dickey.herdroid.backend.AgentRef
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Job
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch

/**
 * Swipe-to-end: the row leaves the list at once ([hide]), but the end is only sent after [delayMs]. [undo] within that time cancels
 * the request and brings the row back ([restore]); if the server refuses, the row comes back too, with the reason ([onFailure]).
 * Same hide/restore path as the confirmed End from the long-press menu.
 */
class DelayedEnd(
    private val scope: CoroutineScope,
    private val hide: (AgentRef) -> Unit,
    private val restore: (AgentRef) -> Unit,
    private val perform: suspend (AgentRef) -> ActionResult,
    private val onFailure: (AgentRef, String) -> Unit,
    private val onEnded: (AgentRef) -> Unit = {},
    val delayMs: Long = 4_000,
) {
    private val pending = mutableMapOf<AgentRef, Job>()

    fun isPending(ref: AgentRef) = pending.containsKey(ref)

    fun start(ref: AgentRef) {
        if (pending.containsKey(ref)) return
        hide(ref)
        pending[ref] = scope.launch {
            delay(delayMs)
            val res = perform(ref)
            pending.remove(ref)
            if (res.ok) onEnded(ref) else { restore(ref); onFailure(ref, res.notice ?: "Could not end it") }
        }
    }

    /** Cancels the end if it has not been sent yet; true when it was still pending. */
    fun undo(ref: AgentRef): Boolean {
        val job = pending.remove(ref) ?: return false
        job.cancel()
        restore(ref)
        return true
    }
}
