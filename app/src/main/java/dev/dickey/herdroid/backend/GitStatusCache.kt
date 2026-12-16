package dev.dickey.herdroid.backend

import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.update

/**
 * The git state of project folders, kept for the whole app so the list, the group headers and the status strip share one call per
 * folder and show the last answer at once instead of a spinner. A folder is asked about at most once per [minAgeMs] (a refusal or
 * "not a repository" counts as an answer, so it is not hammered); [infos] holds only the folders git answered for.
 */
class GitStatusCache(private val backendOf: (String) -> HerdrBackend?, private val clock: () -> Long = System::currentTimeMillis, private val minAgeMs: Long = 10_000) {
    private class Entry(val info: GitInfo?, val at: Long)

    private val entries = HashMap<String, Entry>()
    private val inFlight = HashSet<String>()
    private val _infos = MutableStateFlow<Map<String, GitInfo>>(emptyMap())
    val infos: StateFlow<Map<String, GitInfo>> = _infos.asStateFlow()

    /** Asks the machine about [dir] unless a fresh answer is already held. Never throws (cancellation aside). */
    suspend fun refresh(machineId: String, dir: String, maxAgeMs: Long = minAgeMs) {
        if (dir.isBlank()) return
        val k = key(machineId, dir)
        synchronized(entries) {
            val e = entries[k]
            if (e != null && clock() - e.at < maxAgeMs) return
            if (!inFlight.add(k)) return
        }
        val info = try { backendOf(machineId)?.gitInfo(dir) } catch (e: CancellationException) { synchronized(entries) { inFlight.remove(k) }; throw e } catch (e: Exception) { null }
        synchronized(entries) { entries[k] = Entry(info, clock()); inFlight.remove(k) }
        _infos.update { if (info != null) it + (k to info) else it - k }
    }

    fun info(machineId: String, dir: String): GitInfo? = _infos.value[key(machineId, dir)]

    companion object {
        fun key(machineId: String, dir: String) = "$machineId|${dir.trimEnd('/')}"
    }
}
