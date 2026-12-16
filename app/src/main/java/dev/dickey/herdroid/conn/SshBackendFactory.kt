package dev.dickey.herdroid.conn

import dev.dickey.herdroid.backend.BackendFactory
import dev.dickey.herdroid.backend.BackendKind
import dev.dickey.herdroid.backend.HerdrBackend
import dev.dickey.herdroid.backend.HostProbe
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.coroutineScope
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch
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
            fun tui() = TuiBackend(machine.id, link, ptyOpener = dev.dickey.herdroid.backend.PtyOpener { cmd, c, r -> if (cmd.contains(" observe ")) openOwnedBytes(::open, machine, cmd) else openOwnedPty(::open, machine, cmd, c, r) })
            fun core() = CoreBackend(machine.id, CoreLinkOpener { session.exec(CoreCommand.command) }, byteOpener = dev.dickey.herdroid.backend.ByteLinkOpener { session.execBytes(CoreCommand.command) })
            val inner: HerdrBackend = when (kind) {
                BackendKind.Tui -> tui()
                BackendKind.Both -> dev.dickey.herdroid.backend.CombinedBackend(core(), tui())
                else -> core()
            }
            return SessionBackend(inner, session)
        } catch (e: Throwable) {
            session.close()
            throw e
        }
    }

    private suspend fun open(m: Machine): SshSession = transport.connect(targetFor(m))

    /** How to reach [m], jump host included. Throws [AuthFailed] when a saved secret cannot be read back. */
    private suspend fun targetFor(m: Machine): SshTarget {
        val key: ByteArray? = when (m.auth) {
            AuthMode.Key -> identity.privateKey() ?: throw AuthFailed("Key unreadable, generate a new one")
            AuthMode.ImportedKey -> store.importedKey(m)?.toByteArray(Charsets.UTF_8) ?: throw AuthFailed("Imported key unreadable, import it again")
            AuthMode.Password -> null
        }
        val password = if (m.auth == AuthMode.Password) store.password(m) ?: throw AuthFailed(if (m.rememberPassword) "Password missing" else "Password needed: open the machine and type it again") else null
        val jump = m.jumpSpec?.let { j -> SshTarget(j.host, j.port, j.user, privateKey = key, password = password, hostKey = m.jumpHostKey) }
        return SshTarget(m.host, m.port, m.username, privateKey = key, password = password, hostKey = m.hostKey, jump = jump)
    }
}

/** Closes the SSH session with the backend. */
private class SessionBackend(private val inner: HerdrBackend, private val session: SshSession) : HerdrBackend by inner {
    /** Runs the probe script over its own exec channel; any failure gives an empty probe (the form still works, with a shell and free text). */
    override suspend fun probeHost(): HostProbe = coroutineScope {
        val ch = try { session.exec(HostProbe.command()) } catch (e: CancellationException) { throw e } catch (e: Exception) { return@coroutineScope HostProbe() }
        val dog = launch { delay(8_000); ch.close() }
        try {
            val lines = ArrayList<String>()
            while (lines.size < 60) lines += ch.readLine() ?: break
            HostProbe.parse(lines)
        } catch (e: CancellationException) {
            throw e
        } catch (e: Exception) {
            HostProbe()
        } finally {
            dog.cancel(); ch.close()
        }
    }

    override suspend fun upload(dir: String, name: String, input: java.io.InputStream, onProgress: (Long) -> Unit): String = session.upload(dir, name, input, onProgress)

    override fun close() {
        runCatching { inner.close() }
        session.close()
    }
}

/**
 * A live terminal gets its own SSH connection. Opening a pseudo-terminal channel on the session the Herdr TUI backend keeps busy
 * (its events stream is always open) made the server drop the whole connection with "message authentication code incorrect",
 * which took the status feed down with it. The connection is closed together with the link.
 */
internal suspend fun openOwnedPty(
    connect: suspend (Machine) -> SshSession,
    machine: Machine,
    command: String,
    cols: Int,
    rows: Int,
): dev.dickey.herdroid.backend.ByteLink {
    val own = connect(machine)
    try {
        return OwnedLink(own.execPty(command, cols, rows), own)
    } catch (t: Throwable) {
        runCatching { own.close() }
        throw t
    }
}

/** The view-only observer streams JSON lines: no pseudo-terminal (it would mangle them), and its own SSH connection like [openOwnedPty]. */
internal suspend fun openOwnedBytes(connect: suspend (Machine) -> SshSession, machine: Machine, command: String): dev.dickey.herdroid.backend.ByteLink {
    val own = connect(machine)
    try {
        return OwnedLink(own.execBytes(command), own)
    } catch (t: Throwable) {
        runCatching { own.close() }
        throw t
    }
}

private class OwnedLink(private val link: dev.dickey.herdroid.backend.ByteLink, private val session: SshSession) : dev.dickey.herdroid.backend.ByteLink {
    override suspend fun read(buf: ByteArray) = link.read(buf)
    override suspend fun write(data: ByteArray) = link.write(data)
    override suspend fun resize(cols: Int, rows: Int) = link.resize(cols, rows)
    override fun close() { runCatching { link.close() }; runCatching { session.close() } }
}
