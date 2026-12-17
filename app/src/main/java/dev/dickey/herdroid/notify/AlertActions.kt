package dev.dickey.herdroid.notify

import dev.dickey.herdroid.backend.AgentRef
import dev.dickey.herdroid.backend.AgentRow
import dev.dickey.herdroid.backend.AgentState
import dev.dickey.herdroid.backend.BackendException
import dev.dickey.herdroid.backend.BlockedKind
import dev.dickey.herdroid.backend.CallTimeout
import dev.dickey.herdroid.backend.HerdrBackend
import dev.dickey.herdroid.backend.LinkLost
import dev.dickey.herdroid.backend.PromptChanged
import dev.dickey.herdroid.backend.SendResult
import dev.dickey.herdroid.backend.approval.Approval
import dev.dickey.herdroid.backend.approval.answerShown
import dev.dickey.herdroid.backend.approval.expectShown

enum class AlertAction { Approve, Deny, Reply, Interrupt, MarkRead }

sealed interface AlertOutcome {
    /** The key or text went out. */
    data class Sent(val action: AlertAction) : AlertOutcome

    /** The agent is no longer blocked on the prompt the notification was about. Nothing was sent. */
    data object Changed : AlertOutcome

    data object NotConnected : AlertOutcome

    /** Sending failed; [message] is plain words for the notification. */
    data class Failed(val message: String) : AlertOutcome
}

/**
 * What a notification button does. It never trusts the notification: before any key goes out it checks that the agent is
 * still blocked, still in the same episode ([BlockToken]), and, for Approve/Deny, still asking a permission question.
 * A prompt that was read off the screen is read again at that moment and must still be the same one ([answerShown]); it takes no Reply.
 * Interrupt takes the same checks, for any prompt. Mark read is for a finished agent: only while it is still on the turn the alert was about.
 * Otherwise it sends nothing and says it changed.
 */
class AlertActions(
    private val rowOf: (AgentRef) -> AgentRow?,
    private val tokenOf: (AgentRef) -> BlockToken?,
    private val backendOf: (machineId: String) -> HerdrBackend?,
    /** Told after an Approve or Deny went out. */
    private val onAnswered: (AgentRef) -> Unit = {},
    /** What the alert says is asked: the screen must still show that. */
    private val shown: (AgentRef) -> Approval? = { null },
) {
    suspend fun perform(action: AlertAction, ref: AgentRef, token: BlockToken, text: String = ""): AlertOutcome {
        val row = rowOf(ref) ?: return AlertOutcome.Changed
        val a = row.agent
        if (action == AlertAction.MarkRead) { if (!a.unread || a.turn != token.turn) return AlertOutcome.Changed }
        else if (a.state != AgentState.Blocked || tokenOf(ref) != token) return AlertOutcome.Changed
        if ((action == AlertAction.Approve || action == AlertAction.Deny) && a.kind != BlockedKind.Permission) return AlertOutcome.Changed
        // The details came in after the alert was drawn: it comes back with Review in the place of Approve.
        if (action == AlertAction.Approve && shown(ref)?.lookFirst == true) return AlertOutcome.Changed
        if (action == AlertAction.Interrupt && !AlertText.canInterrupt(row)) return AlertOutcome.Changed
        if (action == AlertAction.Reply && !AlertText.canReply(row)) return AlertOutcome.Changed
        if (action == AlertAction.Reply && text.isBlank()) return AlertOutcome.Changed
        val b = backendOf(ref.machineId) ?: return AlertOutcome.NotConnected
        return try {
            when (action) {
                AlertAction.Approve -> { b.answerShown(ref.agentId, a, shown(ref), yes = true); onAnswered(ref) }
                AlertAction.Deny -> { b.answerShown(ref.agentId, a, shown(ref), yes = false); onAnswered(ref) }
                AlertAction.Interrupt -> { shown(ref)?.let { b.expectShown(ref.agentId, it) }; b.interrupt(ref.agentId) }
                AlertAction.MarkRead -> b.setSeen(ref.agentId, token.turn)
                // The agent is blocked on purpose and the check above is the guard, so the send is forced.
                AlertAction.Reply -> (b.sendText(ref.agentId, text.trim(), force = true) as? SendResult.Refused)?.let { return AlertOutcome.Failed(it.message) }
            }
            AlertOutcome.Sent(action)
        } catch (e: CallTimeout) {
            AlertOutcome.Failed("No answer yet. It may still go through: open the agent to check.")
        } catch (e: LinkLost) {
            AlertOutcome.NotConnected
        } catch (e: PromptChanged) {
            AlertOutcome.Changed
        } catch (e: BackendException) {
            AlertOutcome.Failed(e.message ?: "Failed")
        } catch (e: kotlinx.coroutines.CancellationException) {
            throw e
        } catch (e: Exception) {
            AlertOutcome.NotConnected
        }
    }
}
