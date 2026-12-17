package dev.dickey.herdroid.backend

import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.delay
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

/**
 * Asks about one folder for as long as the screen showing its agent is in front: once at once (opening, and again whenever the
 * caller restarts this — a state change of the agent is one), then about every [periodMs], and stops when [front] turns false
 * (the screen leaves, the app goes to the background, the machine goes offline). It goes through the cache, so a folder the
 * lists have just asked about is not asked twice.
 */
internal suspend fun pollGit(git: GitStatusCache, machineId: String, dir: String, periodMs: Long = 15_000, front: () -> Boolean) {
    while (front()) {
        git.refresh(machineId, dir)
        delay(periodMs)
    }
}
