package dev.dickey.herdroid.backend.approval

import dev.dickey.herdroid.backend.Agent
import dev.dickey.herdroid.backend.AgentRef
import dev.dickey.herdroid.backend.AgentRow
import dev.dickey.herdroid.backend.AgentState
import dev.dickey.herdroid.backend.BlockedKind
import dev.dickey.herdroid.backend.HerdrBackend
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.distinctUntilChanged
import kotlinx.coroutines.flow.map
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.launch
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import kotlinx.coroutines.withContext

/**
 * What every waiting agent asks for, worked out once for the whole app: the screens, the list and the alerts all read [all]. A new prompt
 * is read at once, and again shortly after when it was not fully drawn or written yet. A screen that shows a prompt keeps it fresh with
 * [watch]. Reads only, over the connection the machine already has.
 */
class ApprovalBook(
    private val scope: CoroutineScope,
    private val rows: Flow<List<AgentRow>>,
    private val backend: (machineId: String) -> HerdrBackend?,
    /** The waits before each look at a new prompt; the later ones only while it is not certain. */
    private val looks: List<Long> = listOf(0, 800, 2_500, 6_000, 15_000),
) {
    /** [prompt] is the [Agent.promptKey] it was read for: an entry for another prompt is never shown. */
    private data class Entry(val prompt: String, val approval: Approval, val calls: List<PendingCall>, val missed: Int = 0)

    private val entries = MutableStateFlow<Map<AgentRef, Entry>>(emptyMap())
    private val _all = MutableStateFlow<Map<AgentRef, Approval>>(emptyMap())
    val all: StateFlow<Map<AgentRef, Approval>> = _all.asStateFlow()

    @Volatile private var waiting: Map<AgentRef, Agent> = emptyMap()
    private val locks = java.util.concurrent.ConcurrentHashMap<AgentRef, Mutex>()
    private val jobs = HashMap<AgentRef, Pair<String, Job>>()   // touched by the one collector only
    private var job: Job? = null

    fun start() {
        if (job != null) return
        job = scope.launch {
            rows.map { l -> l.map { it.agent }.filter { it.live && it.state == AgentState.Blocked }.associateBy { it.ref } }.distinctUntilChanged().collect { now ->
                waiting = now
                for (ref in jobs.keys.toList()) if (jobs[ref]?.first != now[ref]?.promptKey) jobs.remove(ref)?.second?.cancel()
                entries.update { m -> m.filter { (ref, e) -> now[ref]?.promptKey == e.prompt } }
                publish()
                for ((ref, a) in now) if (ref !in jobs) jobs[ref] = a.promptKey to scope.launch { look(ref) }
            }
        }
    }

    private suspend fun look(ref: AgentRef) {
        for (wait in looks) {
            delay(wait)
            refresh(ref)
            if (entries.value[ref]?.approval?.let { it.certain && it.screenKey != null } == true) return
        }
    }

    /** Reads [ref]'s prompt again every few seconds, as long as the caller runs. */
    suspend fun watch(ref: AgentRef, everyMs: Long = 2_500) { while (true) { delay(everyMs); refresh(ref) } }

    suspend fun refresh(ref: AgentRef) {
        val a = waiting[ref] ?: return
        val b = backend(ref.machineId) ?: return
        locks.getOrPut(ref) { Mutex() }.withLock {
            val old = entries.value[ref]?.takeIf { it.prompt == a.promptKey }
            val screen = quietly { b.readScreen(ref.agentId, PromptDialog.READ_LINES).text } ?: return
            val key = withContext(Dispatchers.Default) { PromptDialog.read(screen) }?.key
            if (old != null && old.approval.screenKey != null) {
                if (key == old.approval.screenKey && old.approval.certain) { if (old.missed > 0) put(ref, old.copy(missed = 0)); return }
                // Gone from the screen while the server still says it waits: once may be a redraw, twice is not.
                if (key == null) { put(ref, if (old.missed == 0) old.copy(missed = 1) else old.copy(approval = old.approval.copy(certain = false))); return }
            }
            val calls = quietly { PendingCalls.read(b, a) } ?: old?.calls.orEmpty()
            val made = withContext(Dispatchers.Default) { Approvals.of(a, screen, calls) }
            if (waiting[ref]?.promptKey == a.promptKey) put(ref, Entry(a.promptKey, made, calls))
        }
    }

    private suspend fun <T> quietly(f: suspend () -> T): T? = try { f() } catch (e: CancellationException) { throw e } catch (e: Exception) { null }

    private fun put(ref: AgentRef, e: Entry) { entries.update { it + (ref to e) }; publish() }

    private fun publish() { _all.value = entries.value.mapValues { it.value.approval } }
}

/** [this] plus what little is known of permissions not read yet, which is never certain: no Approve on a prompt nobody has looked at. */
fun Map<AgentRef, Approval>.withUnread(rows: List<AgentRow>): Map<AgentRef, Approval> =
    rows.filter { it.agent.live && it.agent.state == AgentState.Blocked && it.agent.kind == BlockedKind.Permission && it.ref !in this }.associate { it.ref to Approvals.of(it.agent) } + this
