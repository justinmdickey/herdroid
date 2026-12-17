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

    /** "512 B", "1.4 KB", "38 MB": one decimal under ten. */
    fun size(bytes: Long): String {
        var v = bytes.toDouble()
        var unit = 0
        while (v >= 999.5 && unit < SIZES.lastIndex) { v /= 1000; unit++ }
        val n = if (unit > 0 && v < 9.95) String.format(java.util.Locale.ROOT, "%.1f", v).removeSuffix(".0") else Math.round(v).toString()
        return "$n ${SIZES[unit]}"
    }

    private val SIZES = listOf("B", "KB", "MB", "GB", "TB")

    private val PROMPT =Regex("""^\S+@\S+[:\s].*[$#%]\s*$|^[~/]\S*\s*[$#%>]\s*$|^[$#%>]$|^\S+@[\w.-]+:\s*[~/]\S*$""")

    /** True for text that is only a shell prompt ("user@host:~$"): never worth a line of its own. */
    fun isPromptLine(t: String): Boolean = t.isNotBlank() && PROMPT.matches(t.trim())

    /** A name for the list: the session's own name, or "program · folder" when that is just "~", a path or a user@host prompt. */
    fun displayName(a: Agent): String {
        val n = a.name.trim()
        val bare = n.isEmpty() || n == "~" || n.startsWith("~/") || n.startsWith("/") || isPromptLine(n) || Regex("^\\S+@\\S+").containsMatchIn(n)
        if (!bare) return n
        val program = a.app.ifBlank { "shell" }
        val folder = dev.dickey.herdroid.backend.Folders.name(a.cwd).let { if (it == "~" || it.isEmpty()) "home" else it }
        return "$program \u00b7 $folder"
    }

    /** A folder longer than this is cut from the left ("…/api/src") in the header line. */
    const val FOLDER_LINE_MAX = 28

    /** The folder as the session header shows it: home as "~" ([Folders.short]), cut from the left when longer than [FOLDER_LINE_MAX]. */
    fun folderLine(cwd: String): String {
        val s = dev.dickey.herdroid.backend.Folders.short(cwd.trim())
        if (s.length <= FOLDER_LINE_MAX) return s
        val last = s.lastIndexOf('/')
        val cut = if (last <= 0) -1 else s.lastIndexOf('/', last - 1)
        return "\u2026" + if (cut < 0) s else s.substring(cut)
    }

    /** The session header's second line: "machine · folder", or the machine alone when no folder is known. */
    fun headerSub(machine: String?, cwd: String): String =
        listOfNotNull(machine?.trim()?.takeIf { it.isNotEmpty() }, folderLine(cwd).takeIf { it.isNotEmpty() })
            .joinToString(" \u00b7 ")

    /** A bare shell: no program that reports state, nothing to say about it. */
    fun isPlainShell(a: Agent): Boolean =
        (a.state == AgentState.None || a.state == AgentState.Idle) && a.message.isBlank() &&
            a.app.lowercase().substringAfterLast('/') in setOf("", "shell", "bash", "zsh", "fish", "sh", "dash") && taskLine(a.task).isBlank()

    /** What the agent is doing, with a bare shell prompt dropped. */
    fun taskLine(t: String): String = if (isPromptLine(t)) "" else t

    fun stateLabel(a: Agent): String = when (a.state) {
        AgentState.Blocked -> when (a.kind) {
            BlockedKind.Permission -> "Needs approval"
            BlockedKind.Question -> "Has a question"
            BlockedKind.Auth -> "Needs sign-in"
            BlockedKind.Other -> "Needs you"
            null -> "Blocked"
        }
        AgentState.Error -> "Error"
        AgentState.Done -> "Done"
        AgentState.Working -> "Working"
        AgentState.Idle -> "Idle"
        AgentState.None -> "No status"
    }

    /** What the machine card says beside its state dot: nothing while connected and fast, the latency once it is 150 ms or more, else the state in words. */
    fun linkNote(s: MachineStatus?): String = when {
        s?.restarting == true -> "Restarting"
        s?.state == LinkState.Connected -> s.latencyMs?.takeIf { it >= 150 }?.let { "$it ms" }.orEmpty()
        s?.state == LinkState.Reconnecting -> "Reconnecting"   // the reason is in Settings > Diagnostics; it does not fit a card line
        else -> linkLabel(s)
    }

    fun linkLabel(s: MachineStatus?): String = when {
        s?.restarting == true -> "Restarting"
        s?.state == null -> "Starting"
        s.state == LinkState.Connecting -> "Connecting"
        s.state == LinkState.Connected -> "Connected" + (s.latencyMs?.let { " · $it ms" } ?: "")
        s.state == LinkState.Reconnecting -> "Reconnecting" + if (s.detail.isNotBlank()) " · ${s.detail}" else ""
        s.state == LinkState.NeedsTrust -> "Trust this host"
        s.state == LinkState.KeyChanged -> "Host key changed"
        s.state == LinkState.AuthFailed -> "Sign-in refused"
        else -> s.detail.ifBlank { "Failed" }
    }
}
