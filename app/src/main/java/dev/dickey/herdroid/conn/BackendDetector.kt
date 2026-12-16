package dev.dickey.herdroid.conn

import dev.dickey.herdroid.backend.BackendKind
import dev.dickey.herdroid.backend.LinkLost
import dev.dickey.herdroid.backend.Unsupported
import dev.dickey.herdroid.backend.tui.TuiClient
import dev.dickey.herdroid.ssh.SshSession
import dev.dickey.herdroid.ssh.SshTuiLink
import dev.dickey.herdroid.ssh.TuiCommand

/**
 * Decides which Herdr a machine runs when the user chose Auto. Both are asked: herdr-core (its binary is on the host) and the
 * TUI's socket (it must answer `ping`). A host can run both at once, and each has terminals the other does not show, so both
 * answering gives [BackendKind.Both]. Neither: [Unsupported] with a message that says what was tried.
 */
object BackendDetector {
    suspend fun detect(session: SshSession, link: SshTuiLink = SshTuiLink(session)): BackendKind {
        val core = hasCore(session)
        val tuiError: String? = try {
            TuiClient(link, 5_000).call("ping"); null
        } catch (e: Exception) {
            if (e is kotlinx.coroutines.CancellationException) throw e
            e.message ?: "no answer"
        }
        return when {
            core && tuiError == null -> BackendKind.Both
            core -> BackendKind.Core
            tuiError == null -> BackendKind.Tui
            else -> throw Unsupported("No Herdr found: herdr-core is not installed and the Herdr TUI is not reachable ($tuiError)")
        }
    }

    private suspend fun hasCore(session: SshSession): Boolean {
        val ch = session.exec(TuiCommand.PROBE_CORE)
        return try { ch.readLine()?.trim() == "core" } catch (e: LinkLost) { false } finally { ch.close() }
    }
}
