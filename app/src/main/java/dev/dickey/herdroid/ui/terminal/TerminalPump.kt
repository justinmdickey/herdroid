package dev.dickey.herdroid.ui.terminal

import dev.dickey.herdroid.backend.LinkLost
import dev.dickey.herdroid.backend.TerminalSession
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Job
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.launch
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock

sealed interface TermState {
    /** Waiting for the view's size, or for the server to answer. */
    data object Connecting : TermState
    data object Live : TermState
    /** The link dropped and the pump is opening a new session by itself; [attempt] counts from 1. */
    data class Reconnecting(val attempt: Int) : TermState
    /** The program ended or the stream was closed by the server; [reason] is the server's word for it ("exited", ...) or null. */
    data class Ended(val reason: String?) : TermState
    data class Failed(val message: String) : TermState
}

/**
 * Glue between a view and a [TerminalSession], free of Android so a JVM test can drive it: opens the session at the size the
 * view reports first, pours output into [sink], forwards later size changes once each, and closes everything on [close].
 * [reconnect] starts over (the next [onSize] opens a fresh session).
 */
const val RESIZE_SETTLE_MS = 120L

/** How long to wait before each automatic re-attach after a dropped link (a phone on mobile data drops often). */
val RETRY_DELAYS_MS = listOf(1_000L, 2_000L, 4_000L, 8_000L, 15_000L, 15_000L)

class TerminalPump(
    private val scope: CoroutineScope,
    private val open: suspend (cols: Int, rows: Int) -> TerminalSession,
    private val sink: (ByteArray) -> Unit,
    private val retryDelaysMs: List<Long> = RETRY_DELAYS_MS,
    /** True while the program should still be there: a stream that ends without a reason is then a dropped link, not an exit. */
    private val stillAlive: () -> Boolean = { false },
) {
    private val _state = MutableStateFlow<TermState>(TermState.Connecting)
    val state: StateFlow<TermState> = _state.asStateFlow()

    private val lock = Mutex()
    private var job: Job? = null
    @Volatile private var session: TerminalSession? = null
    private var size: Pair<Int, Int>? = null
    private var sent: Pair<Int, Int>? = null
    private var generation = 0
    private var resizeJob: Job? = null

    /** The view's size in cells. The first call opens the session at that size. */
    fun onSize(cols: Int, rows: Int) {
        if (cols <= 0 || rows <= 0) return
        val first = size == null
        size = cols to rows
        if (first) start()
        else session?.let { s ->
            // The keyboard sliding in reports a dozen sizes in a row: send the last one once it settles.
            resizeJob?.cancel()
            resizeJob = scope.launch {
                delay(RESIZE_SETTLE_MS)
                val want = size
                if (want != null && sent != want) { sent = want; runCatching { s.resize(want.first, want.second) } }
            }
        }
    }

    private fun start() {
        if (size == null) return
        val gen = ++generation
        _state.value = TermState.Connecting
        job = scope.launch {
            var attempt = 0
            while (gen == generation) {
                val (cols, rows) = size ?: return@launch
                var s: TerminalSession? = null
                var failure: String? = null
                var retryable = false
                try {
                    s = open(cols, rows)
                    if (gen != generation) { s.close(); return@launch }
                    session = s; sent = cols to rows
                    // The view may have changed size while the attach was in flight.
                    size?.let { if (it != sent) { sent = it; s.resize(it.first, it.second) } }
                    _state.value = TermState.Live
                    attempt = 0
                    s.output.collect { sink(it) }
                    val why = s.endReason
                    if (gen != generation) return@launch
                    if (why == null && stillAlive()) { retryable = true; failure = "Connection lost" }
                    else { _state.value = TermState.Ended(why); return@launch }
                } catch (e: CancellationException) {
                    throw e
                } catch (e: LinkLost) {
                    retryable = true; failure = e.message ?: "Connection lost"
                } catch (e: Exception) {
                    if (gen == generation) _state.value = TermState.Failed(e.message ?: "Connection failed")
                    return@launch
                } finally {
                    if (session === s) session = null
                    s?.close()
                }
                if (gen != generation) return@launch
                if (!retryable || attempt >= retryDelaysMs.size) { _state.value = TermState.Failed(failure ?: "Connection failed"); return@launch }
                _state.value = TermState.Reconnecting(attempt + 1)
                delay(retryDelaysMs[attempt])
                attempt++
            }
        }
    }

    fun write(bytes: ByteArray) {
        val s = session ?: return
        scope.launch { lock.withLock { runCatching { s.write(bytes) } } }
    }

    fun reconnect() {
        resizeJob?.cancel(); job?.cancel(); session?.close(); session = null; sent = null
        if (size != null) start()
    }

    fun close() {
        generation++
        resizeJob?.cancel(); job?.cancel(); session?.close(); session = null
    }
}

/**
 * herdr-core opens an attach with a replay that first leaves the alternate screen (ESC [ ? 1049 l, 1047 l, 47 l) although the
 * view is already on the main one. In the terminal view's emulator that makes the whole replayed screen stay unpainted until
 * the rows change again, so those three resets are dropped; the replay's clear and redraw do the rest.
 */
object ReplayFix {
    private val ALT_SCREEN_OFF = listOf("\u001b[?1049l", "\u001b[?1047l", "\u001b[?47l")

    fun patch(data: ByteArray): ByteArray {
        if (data.none { it == 0x1b.toByte() }) return data
        var s = String(data, Charsets.ISO_8859_1)
        for (seq in ALT_SCREEN_OFF) s = s.replace(seq, "")
        return s.toByteArray(Charsets.ISO_8859_1)
    }
}
