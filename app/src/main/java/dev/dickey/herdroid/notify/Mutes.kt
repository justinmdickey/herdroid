package dev.dickey.herdroid.notify

import dev.dickey.herdroid.backend.AgentRef
import dev.dickey.herdroid.conn.MachineStatus
import dev.dickey.herdroid.data.KeyValueStore
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.combine
import kotlinx.coroutines.flow.distinctUntilChanged
import kotlinx.coroutines.flow.map
import kotlinx.coroutines.flow.transformLatest
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock

/** How long an agent is muted. [ms] null = until it is turned on again. */
enum class MuteFor(val label: String, val ms: Long?) {
    Hour("1 hour", 3_600_000),
    EightHours("8 hours", 8 * 3_600_000),
    Always("Until I unmute", null),
}

/** The muted agents and when each mute ends (epoch ms, [FOREVER] = not by itself). */
data class Mutes(val until: Map<AgentRef, Long> = emptyMap()) {
    fun has(ref: AgentRef, now: Long): Boolean = (until[ref] ?: return false) > now

    /** Without the ones that are over. */
    fun at(now: Long): Mutes = if (until.values.all { it > now }) this else Mutes(until.filterValues { it > now })

    /** When the next mute ends by itself; null when none does. */
    fun nextEnd(): Long? = until.values.filter { it != FOREVER }.minOrNull()

    /** One line per agent: the end, a space, the agent. Null when there is none. */
    fun encode(): String? = until.entries.joinToString("\n") { "${it.value} ${it.key.encode()}" }.ifEmpty { null }

    companion object {
        const val FOREVER = Long.MAX_VALUE
        val NONE = Mutes()

        /** A line that cannot be read is left out: at worst that agent alerts again. */
        fun decode(raw: String?): Mutes = Mutes(
            raw.orEmpty().lines().mapNotNull { l ->
                val end = l.substringBefore(' ').toLongOrNull() ?: return@mapNotNull null
                AgentRef.decode(l.substringAfter(' ', ""))?.let { it to end }
            }.toMap(),
        )

        /**
         * Whether [ref] is known to be gone: its machine was removed, or the machine's own list no longer has it running. An agent that is
         * only out of reach (no connection, no list yet, its server behind the connection still silent) is not gone.
         */
        fun gone(ref: AgentRef, machines: Set<String>, status: Map<String, MachineStatus>): Boolean {
            if (ref.machineId !in machines) return true
            val s = status[ref.machineId]?.takeIf { it.synced } ?: return false
            val a = s.agents.firstOrNull { it.id == ref.agentId } ?: return s.pending.none { ref.agentId.startsWith(it) }
            return !a.live
        }
    }
}

/** Who makes no alert: every agent of the machines in [machinesOff], and the muted ones. */
data class Quiet(val machinesOff: Set<String> = emptySet(), val mutes: Mutes = Mutes.NONE) {
    fun has(ref: AgentRef, now: Long): Boolean = ref.machineId in machinesOff || mutes.has(ref, now)

    companion object { val NONE = Quiet() }
}

/** The saved mutes. The end is a time of day, so a mute goes on through a restart of the app and ends when it should. */
class MuteStore(private val kv: KeyValueStore, private val clock: () -> Long = System::currentTimeMillis) {
    private val lock = Mutex()
    private val saved: Flow<Mutes> = kv.flow(KEY).distinctUntilChanged().map(Mutes::decode)

    /** The mutes in force now; a new value comes when one starts, is taken off or ends. */
    @OptIn(ExperimentalCoroutinesApi::class)
    val active: Flow<Mutes> = saved.transformLatest { all ->
        while (true) {
            val now = clock()
            val left = all.at(now)
            emit(left)
            val end = left.nextEnd() ?: break
            // In short steps: a delay stands still while the phone sleeps, the clock does not.
            delay((end - now).coerceAtMost(STEP_MS))
        }
    }.distinctUntilChanged()

    suspend fun mute(ref: AgentRef, how: MuteFor) = edit { it + (ref to (how.ms?.let { ms -> clock() + ms } ?: Mutes.FOREVER)) }

    suspend fun unmute(ref: AgentRef) = edit { it - ref }

    private suspend fun edit(change: (Map<AgentRef, Long>) -> Map<AgentRef, Long>) = lock.withLock {
        kv.put(KEY, Mutes(change(Mutes.decode(kv.get(KEY)).at(clock()).until)).encode())
    }

    /** Drops the mutes of agents that are gone ([Mutes.gone]), for as long as the caller collects. [machines] must not start with a made-up empty list. */
    suspend fun tidy(machines: Flow<Set<String>>, status: Flow<Map<String, MachineStatus>>) =
        combine(saved, machines, status) { m, ids, st -> m.until.keys.filter { Mutes.gone(it, ids, st) } }
            .collect { gone -> if (gone.isNotEmpty()) edit { it - gone.toSet() } }

    private companion object {
        const val KEY = "mutes"
        const val STEP_MS = 60_000L
    }
}
