package dev.dickey.herdroid.ui.approval

import androidx.compose.runtime.Composable
import androidx.compose.ui.platform.LocalConfiguration
import dev.dickey.herdroid.backend.Agent
import dev.dickey.herdroid.backend.AgentState
import dev.dickey.herdroid.backend.BlockedKind
import dev.dickey.herdroid.backend.approval.Approval
import dev.dickey.herdroid.backend.approval.Approvals
import dev.dickey.herdroid.backend.approval.Choice
import dev.dickey.herdroid.backend.approval.choose
import dev.dickey.herdroid.backend.approval.expectShown
import dev.dickey.herdroid.ui.agent.ActionResult
import dev.dickey.herdroid.ui.agent.AgentActions

/**
 * Approve, only while the screen still shows the prompt the user was looking at. [shown] null = nothing was read: the usual guards alone.
 * [agent] as its row showed it, for the guard on a status that was read off the screen ([dev.dickey.herdroid.backend.answer]).
 */
suspend fun AgentActions.approveShown(shown: Approval?, agent: Agent? = null): ActionResult = stillShown(shown) ?: approve(agent)

suspend fun AgentActions.denyShown(shown: Approval?, agent: Agent? = null): ActionResult = stillShown(shown) ?: deny(agent)

/** One of the prompt's own answers. */
suspend fun AgentActions.choose(shown: Approval, choice: Choice): ActionResult = run { b -> b.choose(agentId, shown, choice); ActionResult(true) }

private suspend fun AgentActions.stillShown(shown: Approval?): ActionResult? =
    if (shown?.screenKey == null) null else run { b -> b.expectShown(agentId, shown); ActionResult(true) }.takeIf { !it.ok }

/**
 * What to show above the reply box for [agent]: its open prompt as [read] off the screen, or, until that is there, the program's own message
 * for a permission. Null when it does not wait, or waits for words (a question without answers to pick, a sign-in).
 */
fun openApproval(agent: Agent, read: Approval?): Approval? = when {
    agent.state != AgentState.Blocked -> null
    agent.kind == BlockedKind.Permission -> read ?: Approvals.of(agent)
    else -> read?.takeIf { it.screenKey != null && it.certain && it.choices.size > 1 && !it.pair }
}

/** A small phone or large text. */
@Composable
fun tightScreen(): Boolean = LocalConfiguration.current.let { CardRoom.tight(it.screenHeightDp, it.fontScale) }
