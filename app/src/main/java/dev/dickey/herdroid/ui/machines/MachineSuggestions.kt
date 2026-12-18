package dev.dickey.herdroid.ui.machines

import dev.dickey.herdroid.backend.CoreMachine
import dev.dickey.herdroid.data.Machine
import dev.dickey.herdroid.data.MachineInput

/**
 * One machine a connected core knows that Herdroid does not have yet: [source] is the saved machine whose core reported it,
 * [name] and [target] are the fill-in for the add screen. Pure, so the rules have JVM tests.
 */
data class MachineSuggestion(val source: String, val name: String, val target: String)

object MachineSuggestions {
    /**
     * The machines worth suggesting, in the order the sources were given. Dropped: machines reached by a command rather than ssh
     * (`via` — the phone signs in over ssh only), temporary ones, ones the core reaches as localhost, machines Herdroid already has (same host and port, compared the way
     * `duplicateTargets` compares, so case and a trailing dot do not matter), and machines with no name or target.
     */
    fun of(seen: Map<String, List<CoreMachine>>, saved: List<Machine>): List<MachineSuggestion> {
        val have = saved.map { addressKey(it.host, it.port) }.toSet()
        val out = mutableListOf<MachineSuggestion>()
        val taken = have.toMutableSet()
        for ((source, list) in seen) for (m in list) {
            if (m.via || m.temporary || m.name.isBlank() || m.target.isBlank()) continue
            // "localhost" is the core's own computer; on the phone it would mean the phone.
            if (loopback(m.target)) continue
            // Already saved, or already suggested by another core.
            if (!taken.add(targetKey(m.target))) continue
            out += MachineSuggestion(source, m.name, m.target)
        }
        return out
    }

    /**
     * Fills the add form from a suggestion: its name, and the target split into user and host ("user@host:port" or "host").
     * A target without a user keeps the form's user.
     */
    fun fill(s: MachineSuggestion, form: WizardForm): WizardForm {
        val (user, rest) = MachineInput.splitUserHost(s.target.trim())
        val (host, port) = MachineInput.parseHost(rest) ?: return form.copy(name = s.name, host = s.target, user = user ?: form.user)
        return form.copy(
            name = s.name,
            user = (user ?: form.user).trim(),
            host = host,
            port = if (port != 22) port.toString() else "",
        )
    }

    /** A target that names the core's own computer: localhost, 127.x, ::1. */
    private fun loopback(target: String): Boolean {
        val host = targetKey(target).substringBeforeLast(':').removePrefix("[").removeSuffix("]")
        return host == "localhost" || host.endsWith(".localhost") || host.startsWith("127.") || host == "::1"
    }

    /** "host:port" lowercased, the same key `duplicateTargets` uses; a target with no usable host keeps its raw text. */
    private fun addressKey(host: String, port: Int): String = host.trim().trimEnd('.').lowercase() + ":" + port

    /** The address key of a core machine target ("user@host[:port]" or "host[:port]"); the raw text when it does not parse. */
    private fun targetKey(target: String): String {
        val rest = MachineInput.splitUserHost(target.trim()).second
        val (host, port) = MachineInput.parseHost(rest) ?: return target.trim().lowercase()
        return addressKey(host, port)
    }
}