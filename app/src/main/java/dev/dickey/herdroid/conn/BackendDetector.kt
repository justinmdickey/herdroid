package dev.dickey.herdroid.conn

import dev.dickey.herdroid.backend.BackendKind
import dev.dickey.herdroid.backend.LinkLost
import dev.dickey.herdroid.backend.Unsupported
import dev.dickey.herdroid.backend.tui.TuiClient
import dev.dickey.herdroid.ssh.SshSession
import dev.dickey.herdroid.ssh.SshTuiLink
import dev.dickey.herdroid.ssh.TuiCommand

/**
 * Decides which Herdr a machine runs when the user chose Auto: herdr-core first (its binary is on the host), else the TUI's
 * socket, which must answer `ping`. Neither: [Unsupported] with a message that says what was tried.
 */
object BackendDetector {
    suspend fun detect(session: SshSession, link: SshTuiLink = SshTuiLink(session)): BackendKind {
        if (hasCore(session)) return BackendKind.Core
        try {
            TuiClient(link, 10_000).call("ping")
            return BackendKind.Tui
        } catch (e: Exception) {
            if (e is kotlinx.coroutines.CancellationException) throw e
            throw Unsupported("No Herdr found: herdr-core is not installed and the Herdr TUI is not reachable (${e.message ?: "no answer"})")
        }
    }

    private suspend fun hasCore(session: SshSession): Boolean {
        val ch = session.exec(TuiCommand.PROBE_CORE)
        return try { ch.readLine()?.trim() == "core" } catch (e: LinkLost) { false } finally { ch.close() }
    }
}
