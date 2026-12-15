package dev.dickey.herdroid.conn

import dev.dickey.herdroid.backend.BackendFactory
import dev.dickey.herdroid.backend.BackendKind
import dev.dickey.herdroid.backend.HerdrBackend
import dev.dickey.herdroid.backend.LinkLost
import dev.dickey.herdroid.backend.tui.TuiBackend
import dev.dickey.herdroid.ssh.SshTuiLink
import dev.dickey.herdroid.backend.core.CoreBackend
import dev.dickey.herdroid.backend.core.CoreLinkOpener
import dev.dickey.herdroid.data.AuthMode
import dev.dickey.herdroid.data.Machine
import dev.dickey.herdroid.data.MachineStore
import dev.dickey.herdroid.demo.DemoBackend
import dev.dickey.herdroid.ssh.AuthFailed
import dev.dickey.herdroid.ssh.CoreCommand
import dev.dickey.herdroid.ssh.Identity
import dev.dickey.herdroid.ssh.SshSession
import dev.dickey.herdroid.ssh.SshTarget
import dev.dickey.herdroid.ssh.SshTransport

/** The app's factory: demo machines get the fake backend, real ones an SSH session running the core's `connect` or talking to the TUI socket. */
class SshBackendFactory(
    private val transport: SshTransport,
    private val identity: Identity,
    private val store: MachineStore,
) : BackendFactory {
    override suspend fun create(machine: Machine): HerdrBackend {
        if (machine.demo) return DemoBackend(machine.id)
        val session = open(machine)
        try {
            val link = SshTuiLink(session)
            val kind = if (machine.server == BackendKind.Auto) BackendDetector.detect(session, link) else machine.server
            val inner: HerdrBackend = when (kind) {
                BackendKind.Tui -> TuiBackend(machine.id, link, ptyOpener = dev.dickey.herdroid.backend.PtyOpener { cmd, c, r -> session.execPty(cmd, c, r) })
                else -> CoreBackend(machine.id, CoreLinkOpener { session.exec(CoreCommand.command) }, byteOpener = dev.dickey.herdroid.backend.ByteLinkOpener { session.execBytes(CoreCommand.command) })
            }
            return SessionBackend(inner, session)
        } catch (e: Throwable) {
            session.close()
            throw e
        }
    }

    private suspend fun open(m: Machine): SshSession {
        val target = when (m.auth) {
            AuthMode.Key -> SshTarget(m.host, m.port, m.username, privateKey = identity.privateKey() ?: throw AuthFailed("Key unreadable, generate a new one"), hostKey = m.hostKey)
            AuthMode.Password -> SshTarget(m.host, m.port, m.username, password = store.password(m) ?: throw AuthFailed("Password missing"), hostKey = m.hostKey)
        }
        return transport.connect(target)
    }
}

/** Closes the SSH session with the backend. */
private class SessionBackend(private val inner: HerdrBackend, private val session: SshSession) : HerdrBackend by inner {
    override fun close() {
        runCatching { inner.close() }
        session.close()
    }
}
