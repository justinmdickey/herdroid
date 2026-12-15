package dev.dickey.herdroid.ui.agent

import dev.dickey.herdroid.backend.BackendException
import dev.dickey.herdroid.backend.HerdrBackend
import dev.dickey.herdroid.backend.LinkLost
import dev.dickey.herdroid.backend.SendResult
import dev.dickey.herdroid.ui.Format

/** What one tap did, in words for the notice line. [needsForce] means the guard stopped a send into a blocked agent. */
data class ActionResult(val ok: Boolean, val notice: String? = null, val needsForce: Boolean = false)

/**
 * The agent screen's actions against whichever backend is live right now. Kept apart from the composables so the guard and the
 * Approve/Deny key mapping are unit tested.
 */
class AgentActions(private val backend: () -> HerdrBackend?, private val agentId: String) {
    private suspend fun run(block: suspend (HerdrBackend) -> ActionResult): ActionResult {
        val b = backend() ?: return ActionResult(false, "Not connected")
        return try {
            block(b)
        } catch (e: LinkLost) {
            ActionResult(false, "Connection lost")
        } catch (e: BackendException) {
            ActionResult(false, e.message ?: "Failed")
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

    suspend fun approve(): ActionResult = run { b -> b.approve(agentId); ActionResult(true) }

    suspend fun deny(): ActionResult = run { b -> b.deny(agentId); ActionResult(true) }

    suspend fun interrupt(): ActionResult = run { b -> b.interrupt(agentId); ActionResult(true) }

    suspend fun close(): ActionResult = run { b -> b.kill(agentId); ActionResult(true) }
}
