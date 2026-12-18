package dev.dickey.herdroid.backend.tui

import dev.dickey.herdroid.backend.Agent
import dev.dickey.herdroid.backend.AgentState
import dev.dickey.herdroid.backend.TitleText
import dev.dickey.herdroid.backend.BlockedKind

/**
 * Turns a `session.snapshot` into the shared [Agent] model. The TUI has no clock for state changes (only an ordering number,
 * `state_change_seq`), so [Agent.sinceMs] is when this client first saw the state: null for what was already there.
 */
internal class TuiAgents(private val machineId: String, private val nowMs: () -> Long = System::currentTimeMillis) {
    private data class Seen(val status: String, val seq: Long, val sinceMs: Long?)

    private val seen = HashMap<String, Seen>()

    fun map(snap: TuiSnapshot, prompts: Map<String, PromptShape>, rules: Map<String, String> = emptyMap()): List<Agent> {
        val labels = snap.workspaces.associate { it.workspaceId to it.label.orEmpty() }
        val paneLabels = snap.panes.associate { it.paneId to it.label.orEmpty() }
        val live = snap.agents.map { it.paneId }.toSet()
        seen.keys.retainAll(live)
        val withAgent = snap.agents.map { a ->
            val prev = seen[a.paneId]
            val since = when {
                prev == null -> null
                prev.status == a.agentStatus && prev.seq == a.stateChangeSeq -> prev.sinceMs
                else -> nowMs()
            }
            seen[a.paneId] = Seen(a.agentStatus, a.stateChangeSeq, since)
            val state = state(a.agentStatus)
            val shape = if (state == AgentState.Blocked) prompts[a.paneId] else null
            Agent(
                machineId = machineId,
                id = a.paneId,
                name = paneLabels[a.paneId]?.takeIf { it.isNotBlank() } ?: a.name?.takeIf { it.isNotBlank() } ?: labels[a.workspaceId]?.takeIf { it.isNotBlank() } ?: a.agent ?: a.paneId,
                task = a.title ?: a.stateLabels[a.agentStatus] ?: a.terminalTitleStripped ?: TitleText.clean(a.terminalTitle.orEmpty()),
                app = a.agent ?: a.displayAgent.orEmpty(),
                cwd = a.foregroundCwd ?: a.cwd.orEmpty(),
                state = state,
                kind = if (state == AgentState.Blocked) kind(shape, rules[a.paneId]) else null,
                message = when (shape) { is PromptShape.YesNo -> shape.question; is PromptShape.Numbered -> shape.question; is PromptShape.Menu -> shape.question; else -> "" },
                sinceMs = since,
                turn = a.completionSeq ?: 0,
                sessionId = a.agentSession?.takeIf { it.kind == "id" }?.value.orEmpty(),
                promptKey = if (state == AgentState.Blocked) "${a.stateChangeSeq}|${when (shape) { is PromptShape.YesNo -> shape.question; is PromptShape.Numbered -> shape.question; is PromptShape.Menu -> shape.question; else -> "" }}" else "",
            )
        }
        // A pane with no detected agent (a shell, an editor) is in `panes` only. It is still a terminal the user can open.
        val agentPanes = snap.agents.map { it.paneId }.toSet()
        val plain = snap.panes.filter { it.paneId !in agentPanes }.map { p ->
            Agent(
                machineId = machineId,
                id = p.paneId,
                name = p.label?.takeIf { it.isNotBlank() } ?: labels[p.workspaceId]?.takeIf { it.isNotBlank() } ?: "Terminal",
                task = p.terminalTitleStripped?.takeIf { it.isNotBlank() } ?: p.terminalTitle.orEmpty(),
                app = p.agent.orEmpty(),
                cwd = p.foregroundCwd ?: p.cwd.orEmpty(),
                state = state(p.agentStatus),
            )
        }
        return withAgent + plain
    }

    companion object {
        fun state(status: String) = when (status) {
            TuiStatus.BLOCKED -> AgentState.Blocked
            TuiStatus.DONE -> AgentState.Done
            TuiStatus.WORKING -> AgentState.Working
            TuiStatus.IDLE -> AgentState.Idle
            else -> AgentState.None
        }

        /**
         * Approve/Deny only appear for a prompt this client can answer with keys; everything else is [BlockedKind.Other]: "needs you".
         * [rule] is the detection rule the server says blocks the pane (`agent.explain`); where it names what the agent asks it wins
         * over the guess read off the screen ([PromptShape]).
         */
        fun kind(shape: PromptShape?, rule: String? = null): BlockedKind = ruleKind(rule) ?: when (shape) {
            is PromptShape.YesNo, is PromptShape.Numbered -> BlockedKind.Permission
            is PromptShape.Menu -> BlockedKind.Question
            else -> BlockedKind.Other
        }

        /**
         * What a detection rule asks, by its id in the bundled manifests: permissions, approvals, trust and sign-in are one thing,
         * questions and menus another. Null for a rule that says nothing about the ask (an OSC title, a fallback): the shape decides.
         */
        fun ruleKind(rule: String?): BlockedKind? = when {
            rule == null -> null
            rule.contains("credential") || rule.contains("auth") -> BlockedKind.Auth
            rule.contains("permission") || rule.contains("approval") || rule.contains("approve") || rule.contains("confirm") || rule.contains("trust") -> BlockedKind.Permission
            rule.contains("question") || rule.contains("clarification") || rule.contains("elicitation") || rule.contains("menu") || rule.contains("picker") ||
                rule.contains("pick") || rule.contains("selection") || rule.contains("select") || rule.contains("option") -> BlockedKind.Question
            else -> null
        }
    }
}
