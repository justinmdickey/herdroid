package dev.dickey.herdroid.backend

import dev.dickey.herdroid.ssh.ShellQuote
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.update

/** How busy a machine is: processor, memory and the root disk in percent, and the one-minute load. Any part the machine did not give is null. */
data class Vitals(val cpu: Int? = null, val mem: Int? = null, val disk: Int? = null, val load: Double? = null) {
    /** Worth a second look: any of the three percentages above [HOT]. */
    fun hot(p: Int?) = p != null && p > HOT

    companion object { const val HOT = 85 }
}

/**
 * Reads a Linux machine's vitals with one short command on the SSH login the app already holds (one exec channel, no new login,
 * nothing installed): two samples of the first line of /proc/stat a second apart, /proc/meminfo, `df -P /`, /proc/loadavg.
 * A machine without /proc (macOS, BSD, Windows) prints nothing and parses to null, so the card shows no vitals line.
 */
object VitalsProbe {
    fun command(): String {
        val script = "[ -r /proc/stat ] && [ -r /proc/meminfo ] || exit 0; " +
            "head -n 1 /proc/stat; sleep 1; head -n 1 /proc/stat; " +
            "grep -E '^(MemTotal|MemAvailable):' /proc/meminfo; df -P / 2>/dev/null | tail -n 1; cat /proc/loadavg 2>/dev/null; true"
        return "sh -c " + ShellQuote.single(script)
    }

    fun parse(lines: List<String>): Vitals? {
        val stats = lines.filter { it.startsWith("cpu ") }.map { l -> l.trim().split(Regex("\\s+")).drop(1).mapNotNull { it.toLongOrNull() } }.filter { it.size >= 5 }
        var cpu: Int? = null
        if (stats.size >= 2) {
            fun total(v: List<Long>) = v.take(8).sum()
            fun idle(v: List<Long>) = v[3] + v[4]
            val dt = total(stats[1]) - total(stats[0])
            val di = idle(stats[1]) - idle(stats[0])
            if (dt > 0) cpu = ((dt - di) * 100.0 / dt).toInt().coerceIn(0, 100)
        }
        fun kb(name: String) = lines.firstOrNull { it.startsWith("$name:") }?.substringAfter(':')?.trim()?.split(Regex("\\s+"))?.firstOrNull()?.toLongOrNull()
        val total = kb("MemTotal")
        val avail = kb("MemAvailable")
        val mem = if (total != null && total > 0 && avail != null) ((total - avail) * 100.0 / total).toInt().coerceIn(0, 100) else null
        val disk = lines.firstOrNull { l -> l.contains('%') && l.trim().split(Regex("\\s+")).size >= 6 }
            ?.trim()?.split(Regex("\\s+"))?.firstOrNull { it.endsWith("%") }?.removeSuffix("%")?.toIntOrNull()
        val load = lines.firstOrNull { Regex("^\\d+\\.\\d+ \\d+\\.\\d+ \\d+\\.\\d+ ").containsMatchIn(it) }?.trim()?.substringBefore(' ')?.toDoubleOrNull()
        if (cpu == null && mem == null && disk == null && load == null) return null
        return Vitals(cpu, mem, disk, load)
    }
}

/**
 * The latest [Vitals] per machine, kept for the whole app. [refresh] asks a machine at most once per [minAgeMs] (pull-to-refresh
 * passes a smaller age), never twice at once, and a machine that gives nothing (not Linux, not connected) simply has no entry.
 * The caller decides when: only while the Machines screen is on top, so nothing runs in the background.
 */
class VitalsCache(private val backendOf: (String) -> HerdrBackend?, private val clock: () -> Long = System::currentTimeMillis, private val minAgeMs: Long = 25_000) {
    private val lastAt = HashMap<String, Long>()
    private val inFlight = HashSet<String>()
    private val _values = MutableStateFlow<Map<String, Vitals>>(emptyMap())
    val values: StateFlow<Map<String, Vitals>> = _values.asStateFlow()

    suspend fun refresh(machineId: String, maxAgeMs: Long = minAgeMs) {
        synchronized(lastAt) {
            val at = lastAt[machineId]
            if (at != null && clock() - at < maxAgeMs) return
            if (!inFlight.add(machineId)) return
        }
        val v = try { backendOf(machineId)?.vitals() } catch (e: CancellationException) { synchronized(lastAt) { inFlight.remove(machineId) }; throw e } catch (e: Exception) { null }
        synchronized(lastAt) { lastAt[machineId] = clock(); inFlight.remove(machineId) }
        _values.update { if (v != null) it + (machineId to v) else it - machineId }
    }

    fun forget(machineId: String) { synchronized(lastAt) { lastAt.remove(machineId) }; _values.update { it - machineId } }
}
