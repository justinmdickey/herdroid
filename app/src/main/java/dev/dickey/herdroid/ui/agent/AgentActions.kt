package dev.dickey.herdroid.ui.agent

import dev.dickey.herdroid.backend.Agent
import dev.dickey.herdroid.backend.BLOCKED_NOTICE
import dev.dickey.herdroid.backend.BackendException
import dev.dickey.herdroid.backend.CallTimeout
import dev.dickey.herdroid.backend.HerdrBackend
import dev.dickey.herdroid.backend.LinkLost
import dev.dickey.herdroid.backend.RpcFailure
import dev.dickey.herdroid.backend.SendResult
import dev.dickey.herdroid.backend.answer
import dev.dickey.herdroid.ui.Format

/** What one tap did, in words for the notice line. [needsForce] means the guard stopped a send into a blocked agent. */
data class ActionResult(val ok: Boolean, val notice: String? = null, val needsForce: Boolean = false)

/**
 * Client-side half of the send guard. The core refuses a send into a blocked terminal only when the blocked state is on the
 * terminal itself; a prompt reported under a record id (a child record) slips past it, so the app asks too.
 */
fun sendGuard(agentBlocked: Boolean, force: Boolean): ActionResult? =
    if (agentBlocked && !force) ActionResult(false, BLOCKED_NOTICE, needsForce = true) else null

/** What the draft box holds after a send of [sent] succeeded: cleared only if the user did not type more meanwhile. */
fun draftAfterSend(current: String, sent: String): String = if (current.trim() == sent) "" else current

/**
 * The agent screen's actions against whichever backend is live right now. Kept apart from the composables so the guard and the
 * Approve/Deny key mapping are unit tested.
 */
class AgentActions(private val backend: () -> HerdrBackend?, internal val agentId: String) {
    internal suspend fun run(block: suspend (HerdrBackend) -> ActionResult): ActionResult {
        val b = backend() ?: return ActionResult(false, "Not connected")
        return try {
            block(b)
        } catch (e: CallTimeout) {
            ActionResult(false, "No answer yet. It may still go through: check the screen before sending again.")
        } catch (e: LinkLost) {
            ActionResult(false, "Connection lost")
        } catch (e: BackendException) {
            ActionResult(false, e.message ?: "Failed")
        } catch (e: kotlinx.coroutines.CancellationException) {
            throw e
        } catch (e: Exception) {
            // A tap must never crash the app, whatever the transport throws.
            ActionResult(false, "Connection lost")
        }
    }

    /** Sends [text] and Enter. A blocked agent refuses unless [force]: the caller then asks the user for a second tap. */
    suspend fun send(text: String, force: Boolean = false): ActionResult = run { b ->
        when (val r = b.sendText(agentId, text, force)) {
            SendResult.Sent -> ActionResult(true)
            is SendResult.Refused -> ActionResult(false, r.message, needsForce = true)
        }
    }

    suspend fun keys(vararg keys: String): ActionResult = run { b -> b.sendKeys(agentId, keys.toList()); ActionResult(true) }

    /** Approves what [agent]'s row showed (see [answer]). Null = whatever the server says it asks. */
    suspend fun approve(agent: Agent? = null): ActionResult = run { b -> if (agent != null) b.answer(agent, true) else b.approve(agentId); ActionResult(true) }

    suspend fun deny(agent: Agent? = null): ActionResult = run { b -> if (agent != null) b.answer(agent, false) else b.deny(agentId); ActionResult(true) }

    suspend fun interrupt(): ActionResult = run { b -> b.interrupt(agentId); ActionResult(true) }

    suspend fun close(): ActionResult = run { b -> b.kill(agentId); ActionResult(true) }

    /**
     * Ends the session and clears it from the list. A live one is killed first. herdr-core keeps a killed terminal as "finished"
     * until it is removed, so the remove follows; one that is already gone, or that the core has not finished stopping yet, is fine.
     * For a [finished] one, which is only a list entry, a refused remove is the error.
     */
    suspend fun end(finished: Boolean): ActionResult = run { b ->
        if (!finished) try { b.kill(agentId) } catch (e: RpcFailure) { if (!e.kind.endsWith("not_found")) throw e }   // already gone is what we wanted
        try {
            b.remove(agentId)
        } catch (e: BackendException) {
            // After a successful kill the core ends the terminal a moment later, so a slow or refused remove is not an error for a live one.
            if (finished && !(e is RpcFailure && e.kind.endsWith("not_found"))) throw e
        }
        ActionResult(true)
    }

    /** Writes the shared seen mark ("Mark unread" writes the turn before the current one). */
    suspend fun setSeen(turn: Long): ActionResult = run { b -> b.setSeen(agentId, turn); ActionResult(true) }

    suspend fun setPinned(pinned: Boolean): ActionResult = run { b -> b.setPinned(agentId, pinned); ActionResult(true) }

    /** Keeps the terminal after loss: it comes back as a shell after a crash or a restart (herdr-core only). */
    suspend fun setKeep(keep: Boolean): ActionResult = run { b -> b.setKeep(agentId, keep); ActionResult(true) }

    suspend fun rename(name: String): ActionResult {
        val n = name.trim()
        if (n.isEmpty()) return ActionResult(false, "Type a name.")
        return run { b -> b.rename(agentId, n); ActionResult(true) }
    }
}
