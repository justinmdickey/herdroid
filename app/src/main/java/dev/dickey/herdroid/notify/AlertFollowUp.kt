package dev.dickey.herdroid.notify

import dev.dickey.herdroid.backend.AgentRef
import dev.dickey.herdroid.backend.AgentRow
import dev.dickey.herdroid.backend.AgentState

/** What the notification becomes after a button was handled. */
sealed interface FollowUp {
    /** A one-line outcome without buttons. */
    data class Result(val line: String) : FollowUp

    /** The agent is still blocked and the action did not go through: put the actionable alert back (for the CURRENT prompt), with [note] on it. */
    data class Repost(val row: AgentRow, val token: BlockToken, val note: String) : FollowUp
}

object AlertFollowUp {
    /** [line] is the plain-words result for [outcome] (null outcome = timed out). Only a sent action ends the alert for good. */
    fun after(outcome: AlertOutcome?, line: String, ref: AgentRef, rowOf: (AgentRef) -> AgentRow?, tokenOf: (AgentRef) -> BlockToken?): FollowUp {
        if (outcome is AlertOutcome.Sent) return FollowUp.Result(line)
        val row = rowOf(ref)
        val token = tokenOf(ref)
        return if (row != null && token != null && row.agent.state == AgentState.Blocked) FollowUp.Repost(row, token, line) else FollowUp.Result(line)
    }
}
