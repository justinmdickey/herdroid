package dev.dickey.herdroid.conn

import dev.dickey.herdroid.backend.BackendFactory
import dev.dickey.herdroid.backend.BackendKind
import dev.dickey.herdroid.backend.HerdrBackend
import dev.dickey.herdroid.backend.GitInfo
import dev.dickey.herdroid.backend.GitProbe
import dev.dickey.herdroid.backend.HostProbe
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.coroutineScope
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch
import kotlinx.coroutines.sync.withLock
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
    private val stats: ConnectionStats? = null,
) : BackendFactory {
    /** One extra login per machine, shared by every live terminal, scan and probe, and closed a while after the last one is done. */
    private val pools = HashMap<String, SessionPool>()
    private fun poolOf(m: Machine, kind: String) = synchronized(pools) { pools.getOrPut(m.id + "/" + kind) { SessionPool(cooldownMs = if (kind == "term") 5_000 else 0) } }

    /** The login the link, scans and probes share. */
    private suspend fun shared(m: Machine, reason: String): SshSession = poolOf(m, "main").acquire { open(m, reason) }

    /**
     * The login live TUI terminals share (a pseudo-terminal on the link's own login made the server drop it, see [openOwnedPty]). After
     * a failed login it refuses new ones for a few seconds, so a terminal that keeps retrying cannot add to the churn.
     */
    private suspend fun pooled(m: Machine): SshSession = poolOf(m, "term").acquire { open(m, "terminal") }

    override suspend fun create(machine: Machine): HerdrBackend {
        if (machine.demo) return DemoBackend(machine.id)
        val session = shared(machine, "link")
        try {
            val link = SshTuiLink(session)
            val kind = if (machine.server == BackendKind.Auto) BackendDetector.detect(session, link) else machine.server
            fun tui(link: SshTuiLink) = TuiBackend(machine.id, link, ptyOpener = dev.dickey.herdroid.backend.PtyOpener { cmd, c, r -> if (cmd.contains(" observe ")) openOwnedBytes(::pooled, machine, cmd) else openOwnedPty(::pooled, machine, cmd, c, r) })
            fun core() = CoreBackend(machine.id, CoreLinkOpener { session.exec(CoreCommand.command) }, byteOpener = dev.dickey.herdroid.backend.ByteLinkOpener { session.execBytes(CoreCommand.command) })
            val inner: HerdrBackend = when (kind) {
                BackendKind.Tui -> tui(link)
                // A fresh link per TUI attempt: one that failed stays on the bridge route, which not every host has.
                BackendKind.Both -> dev.dickey.herdroid.backend.CombinedBackend({ core() }, { tui(SshTuiLink(session)) }, loginOpen = { session.isOpen })
                else -> core()
            }
            return SessionBackend(inner, session) { poolOf(machine, "main").invalidate() }
        } catch (e: Throwable) {
            session.close()
            poolOf(machine, "main").invalidate()
            throw e
        }
    }

    override suspend fun scanServers(machine: Machine): ServerScan? {
        if (machine.demo) return null
        val session = shared(machine, "scan")
        try { return ServerScanner.scan(session) } finally { session.close() }
    }

    private suspend fun open(m: Machine, reason: String): SshSession { stats?.sessionOpened(m.id, reason); return transport.connect(targetFor(m)) }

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
private class SessionBackend(private val inner: HerdrBackend, private val session: SshSession, private val onClosed: () -> Unit = {}) : HerdrBackend by inner {
    /** Runs the probe script over its own exec channel; any failure gives an empty probe (the form still works, with a shell and free text). */
    override suspend fun probeHost(): HostProbe = execLines(session, HostProbe.command(), 60, 8_000)?.let { HostProbe.parse(it) } ?: HostProbe()

    /** git state of [dir] over its own exec channel; null when it is not a repository or anything fails. */
    override suspend fun gitInfo(dir: String): GitInfo? = execLines(session, GitProbe.command(dir), 420, 8_000)?.let { GitProbe.parse(it) }

    /** One exec channel on this connection's login (a second sample is taken a second later on the machine itself). */
    override suspend fun vitals(): dev.dickey.herdroid.backend.Vitals? = execLines(session, dev.dickey.herdroid.backend.VitalsProbe.command(), 20, 8_000)?.let { dev.dickey.herdroid.backend.VitalsProbe.parse(it) }

    override suspend fun slashCommands(program: dev.dickey.herdroid.backend.AgentProgram, cwd: String): List<dev.dickey.herdroid.backend.SlashCommand> =
        execLines(session, dev.dickey.herdroid.backend.SlashCommands.command(program, cwd), 420, 8_000)?.let { dev.dickey.herdroid.backend.SlashCommands.parse(it) } ?: emptyList()

    override suspend fun pastSessions(program: dev.dickey.herdroid.backend.AgentProgram, cwd: String): List<dev.dickey.herdroid.backend.PastSession> =
        dev.dickey.herdroid.backend.ResumeCommands.listCommand(program, cwd)?.let { c -> execLines(session, c, 60, 8_000)?.let { dev.dickey.herdroid.backend.ResumeCommands.parseList(it) } }.orEmpty()

    override suspend fun readOutput(command: String, maxBytes: Int, timeoutMs: Long): ByteArray? = execBytesLimited(session, command, maxBytes, timeoutMs)

    override suspend fun upload(dir: String, name: String, input: java.io.InputStream, onProgress: (Long) -> Unit): String = session.upload(dir, name, input, onProgress)

    override fun close() {
        runCatching { inner.close() }
        session.close()
        onClosed()   // the link ended: its login is not reused for the next one (it may be the reason it ended)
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

/** Runs [command] on its own channel and returns up to [maxLines] lines, giving up after [timeoutMs]. Null on any failure. */
internal suspend fun execLines(session: SshSession, command: String, maxLines: Int, timeoutMs: Long): List<String>? = coroutineScope {
    val ch = try { session.exec(command) } catch (e: CancellationException) { throw e } catch (e: Exception) { return@coroutineScope null }
    val dog = launch { delay(timeoutMs); ch.close() }
    try {
        val lines = ArrayList<String>()
        while (lines.size < maxLines) lines += ch.readLine() ?: break
        lines
    } catch (e: CancellationException) {
        throw e
    } catch (e: Exception) {
        null
    } finally {
        dog.cancel(); ch.close()
    }
}

/** Runs [command] on its own channel and returns up to [maxBytes] of its output, giving up after [timeoutMs]. Null on any failure. */
internal suspend fun execBytesLimited(session: SshSession, command: String, maxBytes: Int, timeoutMs: Long): ByteArray? = coroutineScope {
    val link = try { session.execBytes(command) } catch (e: CancellationException) { throw e } catch (e: Exception) { return@coroutineScope null }
    val dog = launch { delay(timeoutMs); link.close() }
    try {
        val out = java.io.ByteArrayOutputStream()
        val buf = ByteArray(32 * 1024)
        while (out.size() < maxBytes) {
            val n = link.read(buf)
            if (n < 0) break
            out.write(buf, 0, minOf(n, maxBytes - out.size()))
        }
        if (dog.isCompleted) null else out.toByteArray()
    } catch (e: CancellationException) {
        throw e
    } catch (e: Exception) {
        null
    } finally {
        dog.cancel(); link.close()
    }
}

/**
 * Keeps one SSH login for the short jobs that need their own connection (a live terminal, a scan), instead of a new login for each:
 * hopping between terminals used to mean one login per hop. [acquire] hands out a view that shares the login; closing the view only
 * lets go of it, and the login itself closes [idleMs] after the last one let go (or is replaced when it died).
 */
internal class SessionPool(private val idleMs: Long = 45_000, private val cooldownMs: Long = 0, private val clock: () -> Long = System::currentTimeMillis) {
    @Volatile private var failedAt = Long.MIN_VALUE / 2
    private var real: SshSession? = null
    private var users = 0
    private var gen = 0
    private var closer: java.util.concurrent.ScheduledFuture<*>? = null
    private val opening = kotlinx.coroutines.sync.Mutex()

    suspend fun acquire(open: suspend () -> SshSession): SshSession {
        val s = synchronized(this) {
            closer?.cancel(false); closer = null
            real?.takeIf { it.isOpen }?.also { users++ }
        }
        if (s != null) return Lease(s)
        // One login in flight: callers that arrive meanwhile wait for it and share it, instead of each signing in.
        return opening.withLock {
            synchronized(this) { real?.takeIf { it.isOpen }?.also { users++ } }?.let { return@withLock Lease(it) }
            if (clock() - failedAt < cooldownMs) throw dev.dickey.herdroid.backend.LinkLost("Waiting before signing in again")
            val fresh = try { open() } catch (t: Throwable) { if (t !is kotlinx.coroutines.CancellationException) failedAt = clock(); throw t }
            synchronized(this) { real = fresh; users++ }
            Lease(fresh)
        }
    }

    /** Closes the shared login now and makes the next [acquire] sign in again. Views already handed out stop working. */
    fun invalidate() {
        val dead = synchronized(this) { closer?.cancel(false); closer = null; real.also { real = null; users = 0; gen++ } }
        runCatching { dead?.close() }
    }

    private fun release() = synchronized(this) {
        users--
        if (users <= 0) {
            users = 0
            closer?.cancel(false)
            closer = timer.schedule({ synchronized(this) { if (users == 0) { runCatching { real?.close() }; real = null } } }, idleMs, java.util.concurrent.TimeUnit.MILLISECONDS)
        }
    }

    private inner class Lease(private val s: SshSession) : SshSession by s {
        private var done = false
        private val born = synchronized(this@SessionPool) { gen }
        override fun close() { synchronized(this@SessionPool) { if (done) return; done = true; if (born != gen) return }; release() }
    }

    private companion object {
        val timer: java.util.concurrent.ScheduledExecutorService = java.util.concurrent.Executors.newSingleThreadScheduledExecutor { r -> Thread(r, "session-pool").apply { isDaemon = true } }
    }
}
