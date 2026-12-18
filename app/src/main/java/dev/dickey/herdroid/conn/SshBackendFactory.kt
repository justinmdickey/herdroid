package dev.dickey.herdroid.conn

import dev.dickey.herdroid.backend.BackendFactory
import dev.dickey.herdroid.backend.BackendKind
import dev.dickey.herdroid.backend.HerdrBackend
import dev.dickey.herdroid.backend.ChangedFile
import dev.dickey.herdroid.backend.ChangesProbe
import dev.dickey.herdroid.backend.ChangesResult
import dev.dickey.herdroid.backend.DiffProbe
import dev.dickey.herdroid.backend.DiffResult
import dev.dickey.herdroid.backend.FilesProbe
import dev.dickey.herdroid.backend.FilesResult
import dev.dickey.herdroid.backend.GitInfo
import dev.dickey.herdroid.backend.GitProbe
import dev.dickey.herdroid.backend.WorktreeWrite
import dev.dickey.herdroid.backend.WorktreesProbe
import dev.dickey.herdroid.backend.WorktreesResult
import dev.dickey.herdroid.backend.HostProbe
import dev.dickey.herdroid.backend.TemplateRead
import dev.dickey.herdroid.backend.TemplateSave
import dev.dickey.herdroid.backend.TemplatesProbe
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.CoroutineStart
import kotlinx.coroutines.Deferred
import kotlinx.coroutines.Job
import kotlinx.coroutines.async
import kotlinx.coroutines.coroutineScope
import kotlinx.coroutines.currentCoroutineContext
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch
import kotlinx.coroutines.withTimeoutOrNull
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
import dev.dickey.herdroid.ssh.KeyText
import dev.dickey.herdroid.ssh.SshSession
import dev.dickey.herdroid.ssh.SshTarget
import dev.dickey.herdroid.ssh.SshTransport
import dev.dickey.herdroid.ssh.ioScope

/** The app's factory: demo machines get the fake backend, real ones an SSH session running the core's `connect` or talking to the TUI socket. */
class SshBackendFactory(
    private val transport: SshTransport,
    private val identity: Identity,
    private val store: MachineStore,
    private val stats: ConnectionStats? = null,
) : BackendFactory {
    /** One extra login per machine, shared by every live terminal, scan and probe, and closed a while after the last one is done. */
    private val pools = HashMap<String, Pair<String, SessionPool>>()

    /**
     * A login from the pool of [m]. A pool belongs to one address, user and key: after an edit a new one takes its place, and the logins of
     * the old one close when their last user lets go.
     */
    private suspend fun acquire(m: Machine, kind: String, reason: String, link: Boolean = false): SessionPool.Lease {
        val target = targetFor(m)
        val key = target.signInKey()
        val pool = synchronized(pools) {
            val id = m.id + "/" + kind
            pools[id]?.takeIf { it.first == key }?.second ?: SessionPool(cooldownMs = if (kind == "term") 5_000 else 0).also { pools[id] = key to it }
        }
        return pool.acquire(link) { stats?.sessionOpened(m.id, reason); transport.connect(target) }
    }

    override suspend fun signInKey(machine: Machine): String = if (machine.demo) "demo" else targetFor(machine).signInKey()

    /**
     * The login live TUI terminals share (a pseudo-terminal on the link's own login made the server drop it, see [openOwnedPty]). After
     * a failed login it refuses new ones for a few seconds, so a terminal that keeps retrying cannot add to the churn.
     */
    private suspend fun pooled(m: Machine): SshSession = acquire(m, "term", "terminal")

    override suspend fun create(machine: Machine): HerdrBackend {
        if (machine.demo) return DemoBackend(machine.id)
        val session = acquire(machine, "main", "link", link = true)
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
            return SessionBackend(inner, session)
        } catch (e: Throwable) {
            session.discard()
            throw e
        }
    }

    override suspend fun scanServers(machine: Machine): ServerScan? {
        if (machine.demo) return null
        val session = acquire(machine, "main", "scan")
        try { return ServerScanner.scan(session) } finally { session.close() }
    }

    /** The fallback restart over a login of its own (same host key and sign-in checks as every login), closed afterwards. */
    override suspend fun restartShell(machine: Machine): List<String>? {
        if (machine.demo) return null
        val session = acquire(machine, "restart", "restart")
        try { return execLines(session, CoreCommand.SERVER_RESTART, 40, SHELL_RESTART_MS) } finally { session.close() }
    }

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

/** One line that changes with anything in this target; hashed, since it covers the password and the key. */
private fun SshTarget.signInKey(): String {
    fun text(t: SshTarget?): String = if (t == null) "-" else listOf(t.host, t.port, t.user, t.password, t.privateKey?.let(KeyText::b64), t.hostKey, text(t.jump)).joinToString("\n")
    return KeyText.b64(java.security.MessageDigest.getInstance("SHA-256").digest(text(this).toByteArray()))
}

/** Closes the SSH session with the backend. */
private class SessionBackend(private val inner: HerdrBackend, private val session: SessionPool.Lease) : HerdrBackend by inner {
    /** Runs the probe script over its own exec channel; any failure gives an empty probe (the form still works, with a shell and free text). */
    override suspend fun probeHost(): HostProbe = execLines(session, HostProbe.command(), 60, 8_000)?.let { HostProbe.parse(it) } ?: HostProbe()

    /** git state of [dir] over its own exec channel; null when it is not a repository or anything fails. */
    override suspend fun gitInfo(dir: String): GitInfo? = execLines(session, GitProbe.command(dir), 420, 8_000)?.let { GitProbe.parse(it) }

    override suspend fun changes(dir: String): ChangesResult? =
        execBytesLimited(session, ChangesProbe.command(dir), ChangesProbe.MAX_BYTES, 20_000)?.let { ChangesProbe.parse(it) }

    override suspend fun fileDiff(dir: String, file: ChangedFile): DiffResult? = DiffProbe.known(file)
        ?: execBytesLimited(session, DiffProbe.command(dir, file), DiffProbe.MAX_BYTES, 20_000)?.let { DiffProbe.parse(it) }

    override suspend fun files(dir: String, path: String): FilesResult? = FilesProbe.known(path)
        ?: execBytesLimited(session, FilesProbe.command(dir, path), FilesProbe.MAX_BYTES, 20_000)?.let { FilesProbe.parse(it) }

    override suspend fun worktrees(dir: String): WorktreesResult? = execLines(session, WorktreesProbe.listCommand(dir), 420, 8_000)?.let { WorktreesProbe.parse(it) }

    override suspend fun branchExists(dir: String, branch: String): Boolean = execLines(session, WorktreesProbe.branchCommand(dir, branch), 5, 8_000)?.lastOrNull() == "yes"

    override suspend fun addWorktree(dir: String, branch: String, folder: String): WorktreeWrite =
        execLines(session, WorktreesProbe.addCommand(dir, branch, folder), WorktreesProbe.WRITE_LINES, WorktreesProbe.WRITE_WAIT_MS)?.let { WorktreesProbe.parseWrite(it) } ?: WorktreeWrite.Failed("Couldn't reach the machine")

    override suspend fun removeWorktree(dir: String, path: String, force: Boolean): WorktreeWrite =
        execLines(session, WorktreesProbe.removeCommand(dir, path, force), WorktreesProbe.WRITE_LINES, WorktreesProbe.WRITE_WAIT_MS)?.let { WorktreesProbe.parseWrite(it) } ?: WorktreeWrite.Failed("Couldn't reach the machine")

    /** One exec channel on this connection's login (a second sample is taken a second later on the machine itself). */
    override suspend fun vitals(): dev.dickey.herdroid.backend.Vitals? = execLines(session, dev.dickey.herdroid.backend.VitalsProbe.command(), 20, 8_000)?.let { dev.dickey.herdroid.backend.VitalsProbe.parse(it) }

    override suspend fun slashCommands(program: dev.dickey.herdroid.backend.AgentProgram, cwd: String): List<dev.dickey.herdroid.backend.SlashCommand> =
        execLines(session, dev.dickey.herdroid.backend.SlashCommands.command(program, cwd), 420, 8_000)?.let { dev.dickey.herdroid.backend.SlashCommands.parse(it) } ?: emptyList()

    override suspend fun pastSessions(program: dev.dickey.herdroid.backend.AgentProgram, cwd: String): List<dev.dickey.herdroid.backend.PastSession> =
        dev.dickey.herdroid.backend.ResumeCommands.listCommand(program, cwd)?.let { c -> execLines(session, c, 60, 8_000)?.let { dev.dickey.herdroid.backend.ResumeCommands.parseList(it) } }.orEmpty()

    override suspend fun readOutput(command: String, maxBytes: Int, timeoutMs: Long): ByteArray? = execBytesLimited(session, command, maxBytes, timeoutMs)

    /** The names in this machine's template folder, over its own exec channel; empty when it cannot be read. */
    override suspend fun templateNames(): List<String> =
        execBytesLimited(session, TemplatesProbe.listCommand(), TemplatesProbe.MAX_BYTES, TEMPLATES_MS)?.let { TemplatesProbe.parseNames(it) }.orEmpty()

    override suspend fun templateText(name: String): TemplateRead =
        TemplatesProbe.readCommand(name).let { execBytesLimited(session, it, TemplatesProbe.MAX_BYTES, TEMPLATES_MS) }?.let(TemplatesProbe::parseRead) ?: TemplateRead.Failed

    /** The text goes in on the command's stdin, so a hostile body is never part of the command line. */
    override suspend fun writeTemplate(name: String, text: String): TemplateSave =
        TemplatesProbe.writeCommand(name).let { execStdinLimited(session, it, text.toByteArray(Charsets.UTF_8), TemplatesProbe.MAX_BYTES, TEMPLATES_MS) }
            ?.let(TemplatesProbe::parseSave) ?: TemplateSave.Failed

    /**
     * A hung core may never answer `server.restart`. Then the fallback runs from the command line over this login's own exec
     * channel, like every other remote command here; its answer decides nothing, the new core's identity does.
     */
    override suspend fun restartCore(timeoutMs: Long): dev.dickey.herdroid.backend.CoreRestart {
        val r = try { inner.restartCore(timeoutMs) } catch (e: CancellationException) { throw e } catch (e: Exception) {
            dev.dickey.herdroid.backend.CoreRestart.Refused(e.message ?: "The core refused the restart.")
        }
        if (r !is dev.dickey.herdroid.backend.CoreRestart.NoAnswer) return r
        return dev.dickey.herdroid.ssh.coreRestartOf(execLines(session, CoreCommand.SERVER_RESTART, 40, SHELL_RESTART_MS))
    }

    override suspend fun upload(dir: String, name: String, input: java.io.InputStream, onProgress: (Long) -> Unit): String = session.upload(dir, name, input, onProgress)

    override fun close() {
        runCatching { inner.close() }
        session.discard()   // the link ended: its login is not reused for the next one (it may be the reason it ended)
    }

}

/** The fallback script bounds itself (5 s status, 3 s TERM, 3 s KILL); this is that, with room for a slow `hc server restart`. */
internal const val SHELL_RESTART_MS = 15_000L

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

/** A little before the app stops waiting (20 s) on one of the template commands. */
internal const val TEMPLATES_MS = 19_000L

/**
 * As [execBytesLimited], but [input] is written to the command's stdin first and its end is sent, so the program on the machine reads it
 * and sees end of input (a template's text travels this way, never inside the command line).
 */
internal suspend fun execStdinLimited(session: SshSession, command: String, input: ByteArray, maxBytes: Int, timeoutMs: Long): ByteArray? = coroutineScope {
    val link = try { session.execBytes(command) } catch (e: CancellationException) { throw e } catch (e: Exception) { return@coroutineScope null }
    val dog = launch { delay(timeoutMs); link.close() }
    try {
        link.write(input)
        link.endInput()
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
 * Keeps one SSH login for everything that can share it (the link and scans; live terminals have a pool of their own), instead of a new login
 * for each: hopping between terminals used to mean one login per hop. [acquire] hands out a view of the login; closing the view only lets go
 * of it, and the login itself closes [idleMs] after the last one let go (or is replaced when it died).
 *
 * A view only ever closes the login it was made for, so one that closes late cannot touch a newer login.
 */
internal class SessionPool(
    private val idleMs: Long = 45_000,
    private val cooldownMs: Long = 0,
    /** How long a new link waits for a sign-in somebody else started before it gives up on it and signs in itself. */
    private val joinMs: Long = 4_000,
    private val clock: () -> Long = System::currentTimeMillis,
) {
    /** One login. All fields change under the pool's lock. */
    internal class Login(val session: SshSession) {
        var users = 0
        /** A link runs (or ran) on it. */
        var linked = false
        var closer: java.util.concurrent.ScheduledFuture<*>? = null
    }

    private class Opening { lateinit var login: Deferred<Login> }

    private var failedAt = Long.MIN_VALUE / 2
    private var current: Login? = null
    private var opening: Opening? = null

    /**
     * A view of the shared login; [open] signs in when there is none. One sign-in at a time: callers that arrive meanwhile share it. It runs
     * on its own, so it is not lost when the caller that started it is cancelled (a blocking connect cannot be stopped anyway).
     *
     * [link] is for the machine's link, of which there is one at a time. It never gets a login an earlier link used: that link is over, and a
     * login that died on a sleeping phone can look open for another 30 s.
     */
    suspend fun acquire(link: Boolean = false, open: suspend () -> SshSession): Lease {
        val scope = CoroutineScope(currentCoroutineContext().minusKey(Job))
        var old: SshSession? = null
        var mine = false
        val o = synchronized(this) {
            if (link && current?.linked == true) { old = current?.session; current = null }
            current?.takeIf { it.session.isOpen }?.let { return lease(it, link) }
            opening ?: run { mine = true; start(scope, open) }
        }
        // Off this thread: closing a dead login can block on its socket.
        old?.let { ioScope.launch { runCatching { it.close() } } }
        if (mine || !link) return lease(o.login.await(), link)
        withTimeoutOrNull(joinMs) { o.login.await() }?.let { return lease(it, link) }
        val next = synchronized(this) { if (opening === o) opening = null; opening ?: start(scope, open) }
        return lease(next.login.await(), link)
    }

    /** Call with the lock held. */
    private fun start(scope: CoroutineScope, open: suspend () -> SshSession): Opening {
        if (clock() - failedAt < cooldownMs) throw LinkLost("Waiting before signing in again")
        val o = Opening()
        opening = o
        o.login = scope.async(start = CoroutineStart.LAZY) {
            val login = try { Login(open()) } catch (t: Throwable) {
                synchronized(this@SessionPool) { if (opening === o) { opening = null; if (t !is CancellationException) failedAt = clock() } }
                throw t
            }
            val wanted = synchronized(this@SessionPool) { (opening === o).also { if (it) { opening = null; current = login; closeWhenIdle(login) } } }
            if (!wanted) { runCatching { login.session.close() }; throw LinkLost("Replaced by a newer sign-in") }
            login
        }
        return o
    }

    private fun lease(l: Login, link: Boolean): Lease = synchronized(this) {
        l.closer?.cancel(false); l.closer = null
        l.users++
        if (link) l.linked = true
        Lease(l)
    }

    /** Call with the lock held. */
    private fun closeWhenIdle(l: Login) {
        l.closer?.cancel(false)
        l.closer = timer.schedule({
            val idle = synchronized(this) { (l.users == 0).also { if (it && current === l) current = null } }
            if (idle) runCatching { l.session.close() }
        }, idleMs, java.util.concurrent.TimeUnit.MILLISECONDS)
    }

    inner class Lease internal constructor(private val login: Login) : SshSession by login.session {
        private var done = false

        /** Lets go of the login. */
        override fun close() = synchronized(this@SessionPool) {
            if (!done) { done = true; if (--login.users == 0) closeWhenIdle(login) }
        }

        /** Closes the login itself, for everybody who shares it, and makes the next [acquire] sign in again. */
        fun discard() {
            synchronized(this@SessionPool) {
                if (!done) { done = true; login.users-- }
                login.closer?.cancel(false); login.closer = null
                if (current === login) current = null
            }
            runCatching { login.session.close() }
        }
    }

    private companion object {
        val timer: java.util.concurrent.ScheduledExecutorService = java.util.concurrent.Executors.newSingleThreadScheduledExecutor { r -> Thread(r, "session-pool").apply { isDaemon = true } }
    }
}
