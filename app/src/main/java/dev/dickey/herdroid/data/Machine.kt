package dev.dickey.herdroid.data

import dev.dickey.herdroid.backend.BackendKind
import kotlinx.serialization.Serializable

/** [Key] is the phone's own device key; [ImportedKey] is a private key the user pasted for this machine. */
enum class AuthMode { Key, Password, ImportedKey }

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
    /** A jump host to go through, as "user@host:port" (user and port optional). Signs in with the same credentials as the machine. */
    val jump: String? = null,
    /** The trusted "<type> <base64>" key of the jump host. */
    val jumpHostKey: String? = null,
    /** The pasted private key when [auth] is [AuthMode.ImportedKey], sealed by the Keystore cipher. */
    val sealedKey: String? = null,
    /** False = the password is never written down: it lives in memory until the app closes, then it is asked for again. */
    val rememberPassword: Boolean = true,
) {
    /** The jump host as host, port and user, or null when none is set. */
    val jumpSpec: JumpSpec? get() = jump?.let { JumpSpec.parse(it, username) }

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

/** A jump host: where to hop through on the way to a machine. */
data class JumpSpec(val user: String, val host: String, val port: Int = 22) {
    /** The text a machine stores: "user@host" or "user@host:2222". */
    fun text(): String = "$user@$host" + if (port != 22) ":$port" else ""

    companion object {
        /** "[user@]host[:port]"; the user defaults to [defaultUser]. Null when it is not usable. */
        fun parse(raw: String, defaultUser: String): JumpSpec? {
            val t = raw.trim().removePrefix("ssh://").trimEnd('/')
            if (t.isEmpty() || t.contains(' ')) return null
            val (u, rest) = MachineInput.splitUserHost(t)
            val (h, p) = MachineInput.parseHost(rest) ?: return null
            val user = (u ?: defaultUser).trim()
            return if (user.isEmpty()) null else JumpSpec(user, h, p)
        }
    }
}

/**
 * Saved machines that lead to the same Herdr: the same host and port, or one is the other's jump host. Maps a machine id to the names of the others it
 * clashes with. Both sides are flagged, because the same session would then be listed under both. Demo machines are ignored.
 */
fun duplicateTargets(machines: List<Machine>): Map<String, List<String>> {
    fun key(host: String, port: Int) = host.trim().trimEnd('.').lowercase() + ":" + port
    val real = machines.filter { !it.demo }
    val out = LinkedHashMap<String, MutableList<String>>()
    fun pair(a: Machine, b: Machine) {
        out.getOrPut(a.id) { mutableListOf() }.takeIf { b.name !in it }?.add(b.name)
        out.getOrPut(b.id) { mutableListOf() }.takeIf { a.name !in it }?.add(a.name)
    }
    for (i in real.indices) for (j in i + 1 until real.size) {
        val a = real[i]; val b = real[j]
        val same = key(a.host, a.port) == key(b.host, b.port)
        val aJumpsB = a.jumpSpec?.let { key(it.host, it.port) == key(b.host, b.port) } == true
        val bJumpsA = b.jumpSpec?.let { key(it.host, it.port) == key(a.host, a.port) } == true
        if (same || aJumpsB || bJumpsA) pair(a, b)
    }
    return out
}
