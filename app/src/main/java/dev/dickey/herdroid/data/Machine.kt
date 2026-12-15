package dev.dickey.herdroid.data

import dev.dickey.herdroid.backend.BackendKind
import kotlinx.serialization.Serializable

enum class AuthMode { Key, Password }

/**
 * One saved machine. The password (when [auth] is [AuthMode.Password]) is stored sealed by the Keystore cipher; the key
 * login uses the one phone-wide identity. [hostKey] is "<type> <base64 blob>" once the user trusted the host; null until then.
 */
@Serializable
data class Machine(
    val id: String,
    val name: String,
    val host: String,
    val port: Int = 22,
    val username: String,
    val auth: AuthMode = AuthMode.Key,
    /** The user's choice of server kind. [BackendKind.Auto] (the default) detects it on connect. */
    val server: BackendKind = BackendKind.Auto,
    val hostKey: String? = null,
    val sealedPassword: String? = null,
    val demo: Boolean = false,
) {
    /** "user@host" or "user@host:2222": the second line of a machine row. */
    val target: String get() = "$username@$host" + if (port != 22) ":$port" else ""
}

/** Normalises what a user typed on the Machine screen; null fields mean the input is not usable yet. */
object MachineInput {
    /** "host" or "host:port". Returns host and port, or null when blank or the port is not a number. */
    fun parseHost(raw: String): Pair<String, Int>? {
        val t = raw.trim().removePrefix("ssh://").trimEnd('/')
        if (t.isEmpty() || t.contains(' ') || t.contains('@')) return null
        if (t.startsWith("[")) { // [::1]:22
            val end = t.indexOf(']')
            if (end < 0) return null
            val host = t.substring(1, end)
            val rest = t.substring(end + 1)
            val port = if (rest.isEmpty()) 22 else rest.removePrefix(":").toIntOrNull() ?: return null
            return host to port
        }
        val colons = t.count { it == ':' }
        if (colons > 1) return t to 22 // bare IPv6
        val host = t.substringBefore(':')
        val port = if (colons == 1) t.substringAfter(':').toIntOrNull() ?: return null else 22
        if (host.isEmpty() || port !in 1..65535) return null
        return host to port
    }

    /** "user@host[:port]" typed into Host: returns (user, rest) with the user cut off, or (null, raw) when there is no "@". */
    fun splitUserHost(raw: String): Pair<String?, String> {
        val t = raw.trim().removePrefix("ssh://")
        val at = t.lastIndexOf('@')
        if (at <= 0) return null to raw
        return t.substring(0, at) to t.substring(at + 1)
    }

    private fun hostLike(s: String): Boolean {
        val t = s.trim()
        if (t.isEmpty() || t.contains(' ')) return false
        val h = if (t.startsWith("[")) t else if (t.count { it == ':' } == 1) t.substringBefore(':') else t
        return h.contains('.') || h.contains(':') || h.startsWith("[")
    }

    /** True when Host holds a bare name (a user name) and User holds an address (host or host:port). */
    fun looksSwapped(host: String, user: String): Boolean {
        val h = host.trim()
        return h.isNotEmpty() && !h.contains('.') && !h.contains(':') && !h.contains('@') && !h.contains(' ') && hostLike(user)
    }

    /** Plain-English problem with what is typed in Host, or null when it is fine or still empty. */
    fun hostError(raw: String): String? {
        val t = raw.trim()
        if (t.isEmpty() || parseHost(raw) != null) return null
        if (t.contains(' ')) return "No spaces in the host."
        if (t.contains('@')) return "Put the user in the User field."
        return "Use host or host:port, with a port from 1 to 65535."
    }
}
