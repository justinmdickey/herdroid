package dev.dickey.herdroid.conn

import dev.dickey.herdroid.backend.Agent
import dev.dickey.herdroid.backend.AgentProgram
import dev.dickey.herdroid.backend.AgentRef
import dev.dickey.herdroid.backend.AgentRow
import dev.dickey.herdroid.backend.AgentState
import dev.dickey.herdroid.backend.HerdrBackend
import dev.dickey.herdroid.backend.InferredPrompt
import dev.dickey.herdroid.backend.InferredStatus
import dev.dickey.herdroid.backend.ScreenInference
import java.util.concurrent.ConcurrentLinkedQueue
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.channels.Channel
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.launch
import kotlinx.coroutines.withTimeoutOrNull

/** How often screens are read. Injectable for tests. */
data class ReadTiming(
    /** Between two reads of one agent, app on screen / in the background. */
    val frontMs: Long = 10_000, val backMs: Long = 30_000,
    /** The same for the session on screen. */
    val openMs: Long = 2_500,
    /** The same for a shell or runtime that has shown no agent so far. */
    val plainFrontMs: Long = 30_000, val plainBackMs: Long = 120_000,
    /** A prompt, and the end of one, counts once a second look this much later agrees. */
    val confirmMs: Long = 2_000,
    /** A title that changed its meaning asks for a read after this pause, and at most one per gap. */
    val settleMs: Long = 500, val gapFrontMs: Long = 2_000, val gapBackMs: Long = 5_000,
    val timeoutMs: Long = 8_000,
    /** At most this many reads in one go; with more agents than this each is read less often. */
    val burst: Int = 16, val burstPauseMs: Long = 2_000,
)

/**
 * The status of agents that report none, worked out in one place for the whole app: [ConnectionManager.rows] lays [readings] over the rows.
 * One loop, one read at a time, over each machine's existing connection. A title that proves the agent is working costs no read.
 *
 * Nothing becomes "waiting" on one look. A prompt is published when two looks in a row show the same one, and taken back when two in a
 * row do not show it, so a half-drawn screen neither raises an alert nor repeats one. A prompt whose words never hold still is published
 * after [UNSTEADY] tries without Approve and Deny, and then stays one prompt until it is gone.
 */
class StatusReader(
    private val scope: CoroutineScope,
    private val rows: StateFlow<List<AgentRow>>,
    private val backend: (machineId: String) -> HerdrBackend?,
    private val foreground: StateFlow<Boolean>,
    /** The session on screen. It makes no alerts, so one look is enough for it, and what it shows must be known before you leave it. */
    private val open: StateFlow<AgentRef?> = MutableStateFlow(null),
    private val timing: ReadTiming = ReadTiming(),
    /** A clock that only goes forward, ms. */
    private val uptime: () -> Long = { System.nanoTime() / 1_000_000 },
) {
    private val _readings = MutableStateFlow<Map<AgentRef, Pair<AgentProgram, ScreenInference.Inferred>>>(emptyMap())
    val readings: StateFlow<Map<AgentRef, Pair<AgentProgram, ScreenInference.Inferred>>> = _readings.asStateFlow()

    private class Track(var agent: Agent) {
        var shown: Pair<AgentProgram, ScreenInference.Inferred>? = null
        /** A prompt seen once, not yet confirmed. */
        var candidate: ScreenInference.Inferred? = null
        var unsteady = 0
        /** The prompt on show was missing from the last look. */
        var leaving = false
        var answered = 0
        var readAt: Long? = null
        /** Look again at this time, whatever the usual interval says. */
        var soon: Long? = null
        var titleState: AgentState? = null
        var working = false
    }

    private val tracks = LinkedHashMap<AgentRef, Track>()   // touched by the loop only
    private val answers = ConcurrentLinkedQueue<AgentRef>()
    private val wake = Channel<Unit>(Channel.CONFLATED)

    fun start() {
        scope.launch { rows.collect { wake.trySend(Unit) } }
        scope.launch { foreground.collect { wake.trySend(Unit) } }
        scope.launch { open.collect { wake.trySend(Unit) } }
        scope.launch { loop() }
    }

    /** The prompt of [ref] was just answered from this phone: look again soon, and take the same words asked again for a new prompt. */
    fun answered(ref: AgentRef) { answers.add(ref); wake.trySend(Unit) }

    private suspend fun loop() {
        while (true) {
            sync()
            val now = uptime()
            val due = tracks.values.filter { needsLook(it) && dueAt(it) <= now }
            if (due.isEmpty()) {
                val next = tracks.values.filter { needsLook(it) }.minOfOrNull { dueAt(it) }
                if (next == null) wake.receive() else withTimeoutOrNull((next - now).coerceAtLeast(1)) { wake.receive() }
                continue
            }
            // Those nearly due come along, so in the background the reads stay together and the radio can sleep in between.
            val slack = if (foreground.value) 0 else timing.backMs / 4
            val batch = tracks.values.filter { needsLook(it) && (it.soon ?: (dueAt(it) - slack)) <= now }
                .sortedWith(compareBy<Track> { it.soon == null }.thenBy { it.readAt ?: Long.MIN_VALUE }).take(timing.burst)
            val silent = HashSet<String>()   // machines that did not answer in this round: do not wait for them again
            for (t in batch) {
                val machine = t.agent.machineId
                if (machine in silent || look(t)) continue
                silent += machine
                tracks.values.filter { it.agent.machineId == machine }.forEach(::later)
            }
            if (batch.size == timing.burst) delay(timing.burstPauseMs)
        }
    }

    /** Brings [tracks] in line with the rows, and takes in what titles say. */
    private fun sync() {
        val now = uptime()
        val silent = rows.value.filter { InferredStatus.wantsScreen(it) && InferredStatus.canRead(it.agent) }
        val refs = silent.mapTo(HashSet()) { it.ref }
        if (tracks.keys.retainAll(refs)) publish()
        for (r in silent) {
            val known = tracks[r.ref]
            val t = known ?: Track(r.agent).also { tracks[r.ref] = it }
            val old = t.agent
            t.agent = r.agent
            if (known != null && old.title == r.agent.title && old.programKind == r.agent.programKind) continue
            val title = InferredStatus.fromTitle(r.agent)?.second?.state
            val working = ScreenInference.titleProvesWorking(r.agent.programKind, r.agent.title)
            val changed = title != t.titleState || working != t.working || old.programKind != r.agent.programKind
            t.titleState = title; t.working = working
            if (known == null || !changed) continue
            // A spinner's next frame is no news; a title that starts or stops saying something is.
            val gap = if (foreground.value) timing.gapFrontMs else timing.gapBackMs
            val soon = if (working) now else maxOf(now + timing.settleMs, (t.readAt ?: 0) + gap)
            t.soon = minOf(t.soon ?: soon, soon)
        }
        while (true) {
            val t = tracks[answers.poll() ?: break] ?: continue
            t.answered++; t.candidate = null
            t.soon = now + timing.settleMs
        }
    }

    /** A title that proves the agent is working needs no look, once that is what the row says. */
    private fun needsLook(t: Track) = !(t.working && t.shown?.second?.state == AgentState.Working)

    private fun dueAt(t: Track): Long = t.soon ?: t.readAt?.let { it + interval(t) } ?: NEVER

    private fun interval(t: Track): Long {
        if (t.agent.ref == open.value) return timing.openMs
        val plain = t.shown == null && t.candidate == null && InferredStatus.wrapper(t.agent.programKind)
        val base = if (foreground.value) (if (plain) timing.plainFrontMs else timing.frontMs) else (if (plain) timing.plainBackMs else timing.backMs)
        return base * ((tracks.size + timing.burst - 1) / timing.burst).coerceAtLeast(1)
    }

    /** One look at [t]. False when its machine is connected and did not answer. Without an answer nothing changes. */
    private suspend fun look(t: Track): Boolean {
        t.soon = null
        if (t.working) {
            t.agent.programKind?.let { take(t, it to ScreenInference.Inferred(AgentState.Working)) }
            return true
        }
        val b = backend(t.agent.machineId)
        val text = try {
            b?.let { withTimeoutOrNull(timing.timeoutMs) { it.readScreen(t.agent.id).text } }
        } catch (e: CancellationException) { throw e } catch (e: Exception) { null }
        if (b == null) { t.soon = uptime() + retryMs(); return true }   // not connected (yet): asking again costs nothing
        if (text == null) return false
        t.readAt = uptime()
        take(t, InferredStatus.read(t.agent, text))
        return true
    }

    /** No answer: at the next usual time, or shortly when a confirmation is still due. */
    private fun later(t: Track) {
        t.readAt = uptime()
        t.soon = if (t.candidate != null || t.leaving) uptime() + retryMs() else null
    }

    private fun retryMs() = if (foreground.value) timing.gapFrontMs else timing.frontMs

    private fun take(t: Track, seen: Pair<AgentProgram, ScreenInference.Inferred>?) {
        val shown = t.shown?.second
        val waiting = shown?.state == AgentState.Blocked
        if (seen == null || seen.second.state != AgentState.Blocked) {
            t.candidate = null; t.unsteady = 0
            if (waiting && !t.leaving) { t.leaving = true; confirm(t); return }
            t.leaving = false
            show(t, seen)
            return
        }
        val now = seen.second
        t.leaving = false
        val key = InferredPrompt.key(now.fingerprint, t.answered)
        if (waiting && (shown.promptKey == key || shown.promptKey == unsteadyKey(t))) { t.candidate = null; t.unsteady = 0; return }
        val before = t.candidate
        when {
            t.agent.ref == open.value -> {
                val steady = !waiting || ++t.unsteady < UNSTEADY
                t.candidate = null
                show(t, seen.first to if (steady) now.copy(promptKey = key) else now.copy(answerable = false, promptKey = unsteadyKey(t)))
            }
            before?.fingerprint == now.fingerprint -> settle(t, seen.first to now.copy(promptKey = key))
            before != null && ++t.unsteady >= UNSTEADY -> settle(t, seen.first to now.copy(answerable = false, promptKey = unsteadyKey(t)))
            else -> { t.candidate = now; confirm(t) }
        }
    }

    private fun unsteadyKey(t: Track) = InferredPrompt.key("unsteady", t.answered)

    private fun settle(t: Track, r: Pair<AgentProgram, ScreenInference.Inferred>) { t.candidate = null; t.unsteady = 0; show(t, r) }

    private fun confirm(t: Track) { t.soon = uptime() + timing.confirmMs }

    private fun show(t: Track, r: Pair<AgentProgram, ScreenInference.Inferred>?) { if (t.shown != r) { t.shown = r; publish() } }

    private fun publish() { _readings.value = tracks.mapNotNull { (ref, t) -> t.shown?.let { ref to it } }.toMap() }

    private companion object { 
        const val UNSTEADY = 3
        const val NEVER = Long.MIN_VALUE / 2
    }
}
