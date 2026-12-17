package dev.dickey.herdroid.ui.agents

import androidx.compose.runtime.Composable
import dev.dickey.herdroid.backend.AgentRow
import dev.dickey.herdroid.backend.AgentRef
import dev.dickey.herdroid.backend.HerdrBackend
import kotlinx.coroutines.CancellationException

/** What "Clear finished" did: how many were removed, and how many stayed (a live one is never removed). */
class ClearReport(val removed: Int, val kept: Int) {
    /** The one line the snackbar shows. */
    fun message(): String = when {
        kept == 0 -> "Removed $removed finished " + if (removed == 1) "terminal" else "terminals"
        removed == 0 -> "$kept finished " + (if (kept == 1) "terminal" else "terminals") + " stayed"
        else -> "Removed $removed · $kept stayed"
    }
}

/**
 * Removes the finished terminals [refs] names, one by one. [rows] is read again before each removal, so a terminal that became
 * live meanwhile (or is gone) is skipped, never removed; the server refuses `rm` on a live one too, which counts the same.
 * A machine without a backend counts as a failure.
 */
suspend fun clearFinished(rows: () -> List<AgentRow>, backendOf: (String) -> HerdrBackend?, refs: List<AgentRef>): ClearReport {
    var removed = 0
    var kept = 0
    for (ref in refs) {
        val row = rows().firstOrNull { it.ref == ref } ?: continue   // gone already: nothing to remove
        if (row.agent.live) { kept++; continue }
        val b = backendOf(ref.machineId) ?: run { kept++; continue }
        try {
            b.remove(ref.agentId)
            removed++
        } catch (e: CancellationException) {
            throw e
        } catch (e: Exception) {
            kept++
        }
    }
    return ClearReport(removed, kept)
}

/** Asks before [refs] are removed, and hands back exactly those. The dialog closes itself before it confirms, so they are not read from the caller's state. */
@Composable
fun ClearFinishedDialog(refs: List<AgentRef>, onClear: (List<AgentRef>) -> Unit, onDismiss: () -> Unit) = dev.dickey.herdroid.ui.settings.ConfirmDialog(
    title = "Remove ${refs.size} finished " + if (refs.size == 1) "terminal?" else "terminals?",
    text = "Running ones stay.",
    confirm = "Remove",
    onConfirm = { onClear(refs) },
    onDismiss = onDismiss,
)
