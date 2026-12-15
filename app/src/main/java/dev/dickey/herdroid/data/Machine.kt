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
}
