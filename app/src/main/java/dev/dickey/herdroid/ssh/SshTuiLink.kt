package dev.dickey.herdroid.ssh

import dev.dickey.herdroid.backend.LinkLost
import dev.dickey.herdroid.backend.core.LineChannel
import dev.dickey.herdroid.backend.tui.TuiLinkOpener

/**
 * Reaches the Herdr TUI socket through one SSH session. First choice is a stream-local channel straight to the socket (JSch
 * 2.28 has `ChannelDirectStreamLocal`); if the host refuses it, the same connection is made by an exec'd bridge
 * ([TuiCommand.BRIDGE]) and stays that way for the rest of the session.
 */
class SshTuiLink(private val session: SshSession) : TuiLinkOpener {
    @Volatile private var path: String? = null
    @Volatile private var bridge = false

    /** Which route is in use, for tests and the status line: "socket" or "bridge". */
    val route: String get() = if (bridge) "bridge" else "socket"

    private suspend fun socketPath(): String = path ?: run {
        val ch = session.exec(TuiCommand.SOCKET_PATH)
        try { ch.readLine()?.trim()?.takeIf { it.startsWith("/") } ?: throw LinkLost("Could not find the Herdr socket path") }
        finally { ch.close() }
    }.also { path = it }

    override suspend fun open(): LineChannel {
        if (!bridge) {
            try { return session.openSocket(socketPath()) } catch (e: LinkLost) { bridge = true }
        }
        return session.exec(TuiCommand.BRIDGE)
    }
}
