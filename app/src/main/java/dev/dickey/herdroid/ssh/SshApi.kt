package dev.dickey.herdroid.ssh

import dev.dickey.herdroid.backend.BackendException
import dev.dickey.herdroid.backend.core.LineChannel

/** Where to connect and how to sign in. [hostKey] is the trusted "<type> <base64>" or null when the host is not trusted yet. */
data class SshTarget(
    val host: String,
    val port: Int,
    val user: String,
    val privateKey: ByteArray? = null,
    val password: String? = null,
    val hostKey: String? = null,
) {
    /** Never prints the password or key. */
    override fun toString() = "SshTarget($user@$host:$port)"
}

/** The host is new to us: the caller shows [fingerprint] and, on a yes, saves [hostKey]. Thrown before any sign-in is tried. */
class HostKeyUnknown(val fingerprint: String, val hostKey: String) : BackendException("Host not trusted yet")

/** The host key differs from the trusted one. A hard stop: nothing is sent. */
class HostKeyChanged(val fingerprint: String, val hostKey: String) : BackendException("Host key changed")

/** Sign-in refused (wrong key or password). */
class AuthFailed(message: String) : BackendException(message)

/** An open SSH connection that can start commands. */
interface SshSession {
    /** Runs [command] and returns its stdin/stdout as lines. */
    suspend fun exec(command: String): LineChannel

    fun close()
}

interface SshTransport {
    /** Connects and signs in; throws [HostKeyUnknown], [HostKeyChanged], [AuthFailed] or a [dev.dickey.herdroid.backend.LinkLost]. */
    suspend fun connect(target: SshTarget): SshSession

    /** Reads the host's key without signing in (for first-time trust). Always throws [HostKeyUnknown], or [dev.dickey.herdroid.backend.LinkLost]. */
    suspend fun probeHostKey(host: String, port: Int): Nothing
}

/** The remote command that starts the core's stdio endpoint. Written for any login shell (fish included): the script runs under sh. */
object CoreCommand {
    const val SCRIPT = "PATH=\"\$HOME/.local/bin:\$HOME/.cargo/bin:/usr/local/bin:\$PATH\"; " +
        "if command -v herdr-core >/dev/null 2>&1; then exec herdr-core connect; " +
        "elif command -v hc >/dev/null 2>&1; then exec hc connect; " +
        "else echo \"herdr-core not found on PATH\" >&2; exit 127; fi"

    val command: String = "sh -c '$SCRIPT'"
}
