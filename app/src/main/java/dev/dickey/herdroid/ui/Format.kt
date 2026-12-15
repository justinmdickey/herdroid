package dev.dickey.herdroid.ui

import dev.dickey.herdroid.backend.Agent
import dev.dickey.herdroid.backend.AgentState
import dev.dickey.herdroid.backend.BlockedKind
import dev.dickey.herdroid.conn.LinkState
import dev.dickey.herdroid.conn.MachineStatus

/** Plain words for what the screens show. Pure, so tests pin them. */
object Format {
    /** "now", "5m", "2h", "3d": how long ago [sinceMs] was. Empty when unknown. */
    fun ago(nowMs: Long, sinceMs: Long?): String {
        if (sinceMs == null) return ""
        val s = ((nowMs - sinceMs) / 1000).coerceAtLeast(0)
        return when {
            s < 10 -> "now"
            s < 60 -> "${s}s"
            s < 3600 -> "${s / 60}m"
            s < 86_400 -> "${s / 3600}h"
            else -> "${s / 86_400}d"
        }
    }

    fun stateLabel(a: Agent): String = when (a.state) {
        AgentState.Blocked -> when (a.kind) {
            BlockedKind.Permission -> "Needs approval"
            BlockedKind.Question -> "Has a question"
            BlockedKind.Auth -> "Needs sign-in"
            else -> "Blocked"
        }
        AgentState.Error -> "Error"
        AgentState.Done -> "Done"
        AgentState.Working -> "Working"
        AgentState.Idle -> "Idle"
        AgentState.None -> "No status"
    }

    fun linkLabel(s: MachineStatus?): String = when (s?.state) {
        null -> "Starting"
        LinkState.Connecting -> "Connecting"
        LinkState.Connected -> "Connected" + (s.latencyMs?.let { " · $it ms" } ?: "")
        LinkState.Reconnecting -> "Reconnecting" + if (s.detail.isNotBlank()) " · ${s.detail}" else ""
        LinkState.NeedsTrust -> "Trust this host"
        LinkState.KeyChanged -> "Host key changed"
        LinkState.AuthFailed -> "Sign-in refused"
        LinkState.Failed -> s.detail.ifBlank { "Failed" }
    }

    /** The key a button sends for Approve and Deny on a permission prompt. */
    const val APPROVE_KEY = "1"
    const val DENY_KEY = "esc"
}
