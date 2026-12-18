package dev.dickey.herdroid.ssh

import com.jcraft.jsch.ChannelDirectStreamLocal
import com.jcraft.jsch.ChannelExec
import com.jcraft.jsch.HostKey
import com.jcraft.jsch.HostKeyRepository
import com.jcraft.jsch.JSch
import com.jcraft.jsch.JSchException
import com.jcraft.jsch.Session
import com.jcraft.jsch.UserInfo
import dev.dickey.herdroid.backend.ByteLink
import dev.dickey.herdroid.backend.LinkLost
import dev.dickey.herdroid.backend.core.LineChannel
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.async
import kotlinx.coroutines.currentCoroutineContext
import kotlinx.coroutines.ensureActive
import kotlinx.coroutines.isActive
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import java.io.BufferedReader
import java.io.InputStreamReader
import java.io.OutputStream
import java.util.Base64

/** SSH over JSch (maintained fork, mwiede) with BouncyCastle for Ed25519 and Curve25519, which Android's own providers lack. */
class JschTransport : SshTransport {
    init { configureOnce() }

    override suspend fun connect(target: SshTarget): SshSession = withContext(Dispatchers.IO) {
        val jump = target.jump ?: return@withContext JschSession(open(target, target.host, target.port), null)
        val first = openJump(jump)
        try {
            val (host, port) = forward(first, target.host, target.port)
            JschSession(open(target, host, port, alias = target.host), first)
        } catch (e: Throwable) {
            first.disconnect()
            throw e
        }
    }

    /** Signs in to [t] ([host]:[port] is where to dial: the loopback end of a forward when going through a jump host). */
    private fun open(t: SshTarget, host: String, port: Int, alias: String? = null): Session {
        val seen = Seen()
        val jsch = JSch()
        jsch.hostKeyRepository = TrustedKey(t.hostKey, t.host, seen, jsch)
        t.privateKey?.let { jsch.addIdentity("herdroid", it, null, null) }
        val s = jsch.getSession(t.user, host, port)
        alias?.let { s.hostKeyAlias = it }
        s.setConfig("StrictHostKeyChecking", "yes")
        s.setConfig("PreferredAuthentications", if (t.privateKey != null) "publickey" else "password,keyboard-interactive")
        t.password?.let { s.setPassword(it) }
        s.setUserInfo(NoPrompt)
        // Keepalive every 10 s, dead after 3 missed (30 s): mobile NATs drop idle connections silently, and a dead link must be noticed to be replaced.
        s.serverAliveInterval = 10_000
        s.serverAliveCountMax = 3
        try {
            s.connect(15_000)
        } catch (e: JSchException) {
            throw translate(e, seen)
        }
        return s
    }

    /**
     * Signs in to the jump host. Whatever goes wrong there is said to be about the jump host: its key problems must never reach the
     * caller as the machine's own (the caller would offer to trust the jump host's key as the machine's).
     */
    private fun openJump(j: SshTarget): Session = try {
        open(j, j.host, j.port)
    } catch (e: HostKeyUnknown) {
        throw LinkLost("The jump host ${j.host} is not trusted yet. Edit the machine to trust it.", e)
    } catch (e: HostKeyChanged) {
        throw LinkLost("The jump host ${j.host} now shows a different key. Nothing was sent.", e)
    } catch (e: AuthFailed) {
        throw AuthFailed("Jump host sign-in refused")
    } catch (e: LinkLost) {
        throw LinkLost("Jump host: " + e.message.orEmpty(), e)
    }

    /** Opens a forward on the jump host's session to [host]:[port] and returns where to dial locally. */
    private fun forward(jump: Session, host: String, port: Int): Pair<String, Int> = try {
        "127.0.0.1" to jump.setPortForwardingL("127.0.0.1", 0, host, port)
    } catch (e: JSchException) {
        throw LinkLost("The jump host would not forward to $host:$port", e)
    }

    override suspend fun probeHostKey(host: String, port: Int, via: SshTarget?): Nothing = withContext(Dispatchers.IO) {
        val jumpSession = via?.let { openJump(it) }
        try {
            val (dialHost, dialPort) = jumpSession?.let { forward(it, host, port) } ?: (host to port)
            val seen = Seen()
            val jsch = JSch()
            jsch.hostKeyRepository = TrustedKey(null, host, seen, jsch)
            val s = jsch.getSession("probe", dialHost, dialPort)
            if (jumpSession != null) s.hostKeyAlias = host
            s.setConfig("StrictHostKeyChecking", "yes")
            try {
                s.connect(15_000)
                s.disconnect()
                throw LinkLost("no host key seen")
            } catch (e: JSchException) {
                throw translate(e, seen)
            }
        } finally {
            jumpSession?.disconnect()
        }
    }

    private fun translate(e: JSchException, seen: Seen): Throwable = when {
        seen.changed && seen.key != null -> HostKeyChanged(seen.fingerprint, seen.key!!)
        seen.unknown && seen.key != null -> HostKeyUnknown(seen.fingerprint, seen.key!!)
        e.message?.contains("Auth", true) == true -> AuthFailed("Sign-in refused")
        else -> LinkLost(friendlyLinkMessage(e.message), e)
    }

    private class Seen { var key: String? = null; var fingerprint: String = ""; var unknown = false; var changed = false }

    /** Accepts exactly the one trusted key. Everything else is recorded and rejected, so [translate] can say why. */
    private class TrustedKey(private val trusted: String?, private val host: String, private val seen: Seen, private val jsch: JSch) : HostKeyRepository {
        override fun check(host: String, key: ByteArray): Int {
            val hk = HostKey(host, key)
            val line = hk.type + " " + hk.key
            seen.key = line
            seen.fingerprint = hk.getFingerPrint(jsch)
            return when {
                trusted == null -> { seen.unknown = true; HostKeyRepository.NOT_INCLUDED }
                trusted == line -> HostKeyRepository.OK
                else -> { seen.changed = true; HostKeyRepository.CHANGED }
            }
        }
        override fun add(hostkey: HostKey, ui: UserInfo?) = Unit
        override fun remove(host: String, type: String) = Unit
        override fun remove(host: String, type: String, key: ByteArray) = Unit
        override fun getKnownHostsRepositoryID(): String = "herdroid"
        // Tell JSch which key type is pinned so it offers exactly that algorithm. Empty here would let a server that gained
        // another key type win the negotiation and look like a changed host key.
        override fun getHostKey(): Array<HostKey> = pinned()
        override fun getHostKey(host: String, type: String?): Array<HostKey> = pinned().filter { type == null || it.type == type }.toTypedArray()

        private fun pinned(): Array<HostKey> = pinnedKey(trusted, host)?.let { arrayOf(it) } ?: emptyArray()
    }

    private object NoPrompt : UserInfo {
        override fun getPassphrase(): String? = null
        override fun getPassword(): String? = null
        override fun promptPassword(message: String?) = false
        override fun promptPassphrase(message: String?) = false
        override fun promptYesNo(message: String?) = false
        override fun showMessage(message: String?) = Unit
    }

    companion object {
        @Volatile private var done = false

        @Synchronized
        fun configureOnce() {
            if (done) return
            // Android has no JDK EdDSA/XDH: route them to the BouncyCastle classes inside the JSch jar.
            JSch.setConfig("ssh-ed25519", "com.jcraft.jsch.bc.SignatureEd25519")
            JSch.setConfig("keypairgen.eddsa", "com.jcraft.jsch.bc.KeyPairGenEdDSA")
            JSch.setConfig("keypairgen_fromprivate.eddsa", "com.jcraft.jsch.bc.KeyPairGenEdDSA")
            JSch.setConfig("xdh", "com.jcraft.jsch.bc.XDH")
            // Skip the post-quantum key exchanges: they need JDK/BC classes we do not ship.
            // On Android the default AES-GCM / ETM-MAC suites made the server drop a busy session ("message authentication code incorrect") a few seconds in,
            // while the same code on a desktop JVM was fine. Plain AES-CTR with HMAC-SHA2 is rock solid on both and supported by every OpenSSH of the last decade.
            for (d in listOf("c2s", "s2c")) {
                JSch.setConfig("cipher.$d", "aes128-ctr,aes256-ctr,aes192-ctr")
                JSch.setConfig("mac.$d", "hmac-sha2-256,hmac-sha2-512")
            }
            JSch.setConfig("kex", "curve25519-sha256,curve25519-sha256@libssh.org,ecdh-sha2-nistp256,ecdh-sha2-nistp384,ecdh-sha2-nistp521,diffie-hellman-group-exchange-sha256,diffie-hellman-group16-sha512,diffie-hellman-group14-sha256")
            done = true
        }
    }
}

private class JschSession(private val s: Session, private val jump: Session? = null) : SshSession {
    override val isOpen: Boolean get() = s.isConnected && (jump?.isConnected ?: true)

    override suspend fun exec(command: String): LineChannel = withContext(Dispatchers.IO) {
        // JSch throws JSchException ("session is down", a refused channel) for a dead link: that is LinkLost, never a crash.
        val ch = try { s.openChannel("exec") as ChannelExec } catch (e: JSchException) { throw LinkLost(friendlyLinkMessage(e.message), e) }
        ch.setCommand(command)
        val stderr = StringBuilder()
        try {
            val err = ch.errStream
            val out = ch.inputStream
            val inp = ch.outputStream
            ch.connect(15_000)
            Thread { runCatching { err.bufferedReader().forEachLine { if (stderr.length < 2000) stderr.appendLine(it) } } }.apply { isDaemon = true }.start()
            ExecLines(ch, BufferedReader(InputStreamReader(out, Charsets.UTF_8)), inp, stderr)
        } catch (e: JSchException) {
            runCatching { ch.disconnect() }
            throw LinkLost(friendlyLinkMessage(e.message), e)
        }
    }

    override suspend fun upload(dir: String, name: String, input: java.io.InputStream, onProgress: (Long) -> Unit): String = withContext(Dispatchers.IO) {
        val ch = try { s.openChannel("sftp") as com.jcraft.jsch.ChannelSftp } catch (e: JSchException) { throw LinkLost(friendlyLinkMessage(e.message), e) }
        try {
            ch.connect(15_000)
            val home = ch.home
            val abs = if (dir.startsWith("/")) dir else home.trimEnd('/') + "/" + dir
            // mkdir -p: every missing level, ignoring the ones that exist.
            var cur = ""
            for (part in abs.split('/').filter { it.isNotEmpty() }) {
                cur += "/$part"
                try { ch.stat(cur) } catch (e: com.jcraft.jsch.SftpException) { ch.mkdir(cur) }
            }
            val target = "$abs/$name"
            var sent = 0L
            ch.put(input, target, object : com.jcraft.jsch.SftpProgressMonitor {
                override fun init(op: Int, src: String?, dest: String?, max: Long) {}
                override fun count(count: Long): Boolean { sent += count; onProgress(sent); return this@withContext.isActive }
                override fun end() {}
            }, com.jcraft.jsch.ChannelSftp.OVERWRITE)
            target
        } catch (e: JSchException) {
            throw LinkLost(friendlyLinkMessage(e.message), e)
        } catch (e: com.jcraft.jsch.SftpException) {
            throw dev.dickey.herdroid.backend.RpcFailure("sftp", e.message ?: "SFTP failed")
        } finally {
            runCatching { ch.disconnect() }
            runCatching { input.close() }
        }
    }

    override suspend fun execBytes(command: String): ByteLink = withContext(Dispatchers.IO) {
        val ch = s.openChannel("exec") as ChannelExec
        ch.setCommand(command)
        val err = ch.errStream
        val stderr = StringBuilder()
        val out = ch.inputStream
        val inp = ch.outputStream
        connectOrRelease(ch)
        Thread { runCatching { err.bufferedReader().forEachLine { if (stderr.length < 2000) stderr.appendLine(it) } } }.apply { isDaemon = true }.start()
        JschByteLink(ch, out, inp, stderr)
    }

    /**
     * Connects [ch]; a failed connect, or a caller cancelled while the (uninterruptible) connect ran, disconnects it. Otherwise the
     * remote process (a TUI attach client) would live on with nobody holding it, and keep the pane at the phone's size.
     */
    private suspend fun connectOrRelease(ch: ChannelExec) {
        var ok = false
        try {
            ch.connect(15_000)
            currentCoroutineContext().ensureActive()
            ok = true
        } catch (e: JSchException) {
            throw LinkLost(friendlyLinkMessage(e.message), e)
        } finally {
            if (!ok) runCatching { ch.disconnect() }
        }
    }

    override suspend fun execPty(command: String, cols: Int, rows: Int): ByteLink = withContext(Dispatchers.IO) {
        val ch = s.openChannel("exec") as ChannelExec
        ch.setCommand(command)
        ch.setPty(true)
        ch.setPtyType("xterm-256color", cols, rows, 0, 0)
        val out = ch.inputStream
        val inp = ch.outputStream
        connectOrRelease(ch)
        JschByteLink(ch, out, inp, null)
    }

    override suspend fun openSocket(path: String): LineChannel = withContext(Dispatchers.IO) {
        val ch = try { s.openChannel("direct-streamlocal@openssh.com") as ChannelDirectStreamLocal } catch (e: JSchException) { throw LinkLost(e.message ?: "channel refused", e) }
        ch.setSocketPath(path)
        val out = ch.inputStream
        val inp = ch.outputStream
        try { ch.connect(15_000) } catch (e: JSchException) { runCatching { ch.disconnect() }; throw LinkLost("Stream-local forwarding refused: ${e.message}", e) }
        SocketLines(ch, BufferedReader(InputStreamReader(out, Charsets.UTF_8)), inp)
    }

    override fun close() = closeOffMain { runCatching { s.disconnect() }; jump?.let { runCatching { it.disconnect() } } }
}

internal val ioScope = kotlinx.coroutines.CoroutineScope(kotlinx.coroutines.SupervisorJob() + Dispatchers.IO)

/** True on the Android main thread. A var so a test can name its own thread "main" (JUnit has no Looper). */
internal var onMainThread: () -> Boolean = { runCatching { android.os.Looper.getMainLooper().thread === Thread.currentThread() }.getOrDefault(false) }

/**
 * Closing a JSch channel or session writes a packet (CHANNEL_CLOSE, DISCONNECT). On the main thread Android's StrictMode throws
 * NetworkOnMainThreadException from that socket write, but only after JSch has already encrypted the packet, so the cipher
 * stream is one packet ahead of what the server received and the next packet from any thread decrypts to garbage on the server:
 * "Bad packet length", "message authentication code incorrect", and the whole login drops (issue #59). Callers that run on the
 * main dispatcher (a cancelled coroutine's `finally`, a ViewModel's onCleared) must therefore never reach a JSch close directly:
 * every close goes through here, and the main thread only hands it over.
 */
internal fun closeOffMain(block: () -> Unit) {
    if (onMainThread()) ioScope.launch { runCatching(block) } else runCatching(block)
}

/**
 * The transport contract for every [LineChannel]: a blocked socket read cannot be interrupted, so cancelling the caller runs
 * [close], which ends the read. Without it a cancelled caller would wait on (and leak) the channel. Shared by exec and socket channels.
 */
internal suspend fun <T> blockingRead(close: () -> Unit, block: () -> T): T {
    val read = ioScope.async { block() }
    try {
        return read.await()
    } catch (e: kotlinx.coroutines.CancellationException) {
        close(); read.cancel(); throw e
    }
}

private class ExecLines(
    private val ch: ChannelExec,
    private val reader: BufferedReader,
    private val out: OutputStream,
    private val stderr: StringBuilder,
) : LineChannel {
    private val writeLock = Any()

    override suspend fun readLine(): String? = blockingRead(::close) {
        val line = try { reader.readLine() } catch (e: Exception) { throw LinkLost(friendlyLinkMessage(e.message), e) }
        if (line == null) {
            val msg = stderr.toString().trim()
            if (msg.isNotEmpty()) throw LinkLost(msg.lines().last())
        }
        line
    }

    override suspend fun writeLine(line: String) = withContext(Dispatchers.IO) {
        synchronized(writeLock) { out.write((line + "\n").toByteArray(Charsets.UTF_8)); out.flush() }
    }

    override fun close() = closeOffMain { ch.disconnect() }
}

/** Raw bytes over a JSch channel. Blocking I/O runs on [ioScope]; a cancelled caller closes the channel, which ends a stuck read. */
private class JschByteLink(
    private val ch: ChannelExec,
    private val input: java.io.InputStream,
    private val out: OutputStream,
    private val stderr: StringBuilder?,
) : ByteLink {
    private val writeLock = Any()

    private suspend fun <T> blocking(block: () -> T): T {
        val job = ioScope.async { block() }
        try { return job.await() } catch (e: kotlinx.coroutines.CancellationException) { close(); job.cancel(); throw e }
    }

    override suspend fun read(buf: ByteArray): Int = blocking {
        val n = try { input.read(buf) } catch (e: Exception) { throw LinkLost(friendlyLinkMessage(e.message), e) }
        if (n < 0) {
            val msg = stderr?.toString()?.trim().orEmpty()
            if (msg.isNotEmpty()) throw LinkLost(msg.lines().last())
        }
        n
    }

    override suspend fun write(data: ByteArray) = blocking {
        try { synchronized(writeLock) { out.write(data); out.flush() } } catch (e: Exception) { throw LinkLost(friendlyLinkMessage(e.message), e) }
    }

    override suspend fun resize(cols: Int, rows: Int) = blocking { runCatching { ch.setPtySize(cols, rows, 0, 0) }; Unit }

    /** Closes our side of the channel's output: JSch sends end of input, so the program on the machine stops waiting for stdin. */
    override fun endInput() = closeOffMain { runCatching { out.close() } }

    override fun close() = closeOffMain { ch.disconnect() }
}

/** JSch's own wording ("Session.connect: java.net.SocketException: Connection reset") turned into words for a status line. */
internal fun friendlyLinkMessage(raw: String?): String {
    val m = raw.orEmpty()
    return when {
        m.contains("refused", true) -> "Connection refused"
        m.contains("reset", true) || m.contains("broken pipe", true) || m.contains("closed", true) || m.contains("is down", true) -> "Connection lost"
        m.contains("timed out", true) || m.contains("timeout", true) -> "Timed out"
        m.contains("unreachable", true) || m.contains("UnknownHost", true) -> "Host not reachable"
        m.isBlank() -> "SSH failed"
        else -> m.substringAfterLast(": ").take(80)
    }
}

/** The pinned "<type> <base64>" as a JSch HostKey, or null when nothing is pinned or the text is malformed. */
internal fun pinnedKey(trusted: String?, host: String): HostKey? {
    val parts = trusted?.trim()?.split(' ') ?: return null
    if (parts.size != 2) return null
    return runCatching { HostKey(host, Base64.getDecoder().decode(parts[1])) }.getOrNull()?.takeIf { it.type == parts[0] }
}

/** Ed25519 identity helpers shared by tests and the key store. */
object KeyText {
    fun b64(bytes: ByteArray): String = Base64.getEncoder().encodeToString(bytes)
}
