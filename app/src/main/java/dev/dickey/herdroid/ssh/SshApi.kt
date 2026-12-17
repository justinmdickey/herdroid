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
    /** Go through this host first (SSH local forwarding): it is signed in to and its own key checked before anything is sent on. */
    val jump: SshTarget? = null,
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

    /**
     * Opens a stream to the Unix socket at [path] on the host (SSH `direct-streamlocal@openssh.com`, what `ssh -L` to a socket
     * uses). Throws [dev.dickey.herdroid.backend.LinkLost] when the server refuses the channel (AllowStreamLocalForwarding off,
     * or no such socket).
     */
    suspend fun openSocket(path: String): LineChannel

    /** Runs [command] without a pseudo-terminal and gives its raw stdin/stdout (binary-safe). */
    suspend fun execBytes(command: String): dev.dickey.herdroid.backend.ByteLink = throw UnsupportedOperationException("execBytes")

    /** Runs [command] on a pseudo-terminal of [cols] x [rows] cells (TERM=xterm-256color); [dev.dickey.herdroid.backend.ByteLink.resize] sends window changes. */
    suspend fun execPty(command: String, cols: Int, rows: Int): dev.dickey.herdroid.backend.ByteLink = throw UnsupportedOperationException("execPty")

    /**
     * Copies [input] to [dir] (relative to the user's home when not absolute; created if missing) as [name] over SFTP and returns the
     * absolute path it landed at. [onProgress] gets the bytes sent so far.
     */
    suspend fun upload(dir: String, name: String, input: java.io.InputStream, onProgress: (Long) -> Unit = {}): String =
        throw dev.dickey.herdroid.backend.Unsupported("This connection cannot send files")

    /** False once the link is known to be dead, so a holder of this session knows to make a new one. */
    val isOpen: Boolean get() = true

    fun close()
}

interface SshTransport {
    /** Connects and signs in; throws [HostKeyUnknown], [HostKeyChanged], [AuthFailed] or a [dev.dickey.herdroid.backend.LinkLost]. */
    suspend fun connect(target: SshTarget): SshSession

    /** Reads the host's key without signing in (for first-time trust); [via] is a jump host that is already trusted and signed in to on the way.  Always throws [HostKeyUnknown], or [dev.dickey.herdroid.backend.LinkLost]. */
    suspend fun probeHostKey(host: String, port: Int, via: SshTarget? = null): Nothing
}

/** The remote command that starts the core's stdio endpoint. Written for any login shell (fish included): the script runs under sh. */
object CoreCommand {
    const val SCRIPT = "PATH=\"\$HOME/.local/bin:\$HOME/.cargo/bin:/usr/local/bin:\$PATH\"; " +
        "if command -v herdr-core >/dev/null 2>&1; then exec herdr-core connect; " +
        "elif command -v hc >/dev/null 2>&1; then exec hc connect; " +
        "else echo \"herdr-core not found on PATH\" >&2; exit 127; fi"

    val command: String = "sh -c '$SCRIPT'"

    /** `hc server restart` over a fresh exec channel: the same restart from the command line, for a core that does not answer. Its stderr joins its stdout, so a refusal's words are readable. */
    val SERVER_RESTART: String = "sh -c 'PATH=\"\$HOME/.local/bin:\$HOME/.cargo/bin:/usr/local/bin:\$PATH\"; " +
        "if command -v hc >/dev/null 2>&1; then exec hc server restart 2>&1; " +
        "else echo \"hc not found on PATH\"; exit 127; fi'"
}

/** Remote commands for the Herdr TUI backend. Each runs under `sh -c` so a fish login shell does not matter. */
object TuiCommand {
    /** Where the API socket is: the same resolution the server uses (HERDR_SOCKET_PATH, then the XDG config dir). */
    const val SOCKET_PATH = "sh -c 'printf \"%s\\n\" \"\${HERDR_SOCKET_PATH:-\${XDG_CONFIG_HOME:-\$HOME/.config}/herdr/herdr.sock}\"'"

    /** Fallback when stream-local forwarding is refused: bridge stdin/stdout to the socket with socat, else python3. No quotes or backslashes inside, for any login shell. */
    val BRIDGE: String = "sh -c '" +
        "S=\"\${HERDR_SOCKET_PATH:-\${XDG_CONFIG_HOME:-\$HOME/.config}/herdr/herdr.sock}\"; " +
        "if command -v socat >/dev/null 2>&1; then exec socat - \"UNIX-CONNECT:\$S\"; " +
        "elif command -v python3 >/dev/null 2>&1; then exec python3 -c \"" +
        "import socket,sys,threading,os;" +
        "s=socket.socket(socket.AF_UNIX);s.connect(sys.argv[1])\n" +
        "def up():\n" +
        " while True:\n" +
        "  d=os.read(0,65536)\n" +
        "  if not d: break\n" +
        "  s.sendall(d)\n" +
        " s.shutdown(socket.SHUT_WR)\n" +
        "threading.Thread(target=up,daemon=True).start()\n" +
        "while True:\n" +
        " d=s.recv(65536)\n" +
        " if not d: break\n" +
        " os.write(1,d)\n" +
        "\" \"\$S\"; " +
        "else echo \"need socat or python3 to reach the Herdr socket\" >&2; exit 127; fi'"

    /** Prints "core" when herdr-core (or hc) is installed, else "none". Used to pick the server kind. */
    val PROBE_CORE: String = "sh -c 'PATH=\"\$HOME/.local/bin:\$HOME/.cargo/bin:/usr/local/bin:\$PATH\"; " +
        "if command -v herdr-core >/dev/null 2>&1 || command -v hc >/dev/null 2>&1; then echo core; else echo none; fi'"
}
