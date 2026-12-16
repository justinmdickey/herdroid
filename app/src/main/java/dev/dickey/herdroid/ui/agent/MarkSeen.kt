package dev.dickey.herdroid.ui.agent

import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableLongStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.compose.LocalLifecycleOwner
import androidx.lifecycle.repeatOnLifecycle
import dev.dickey.herdroid.LocalContainer
import dev.dickey.herdroid.backend.AgentRef
import dev.dickey.herdroid.backend.Seen
import kotlinx.coroutines.CancellationException

/**
 * Writes the shared seen mark for the agent on screen, once per turn, and only while the app is in the foreground (a phone left
 * on this screen in a pocket must not clear everyone's "done"). Put it in any screen that shows one agent.
 * A turn is looked at once: after it, a "Mark unread" from any client stays unread until the next turn ends.
 */
@Composable
fun MarkSeenWhileShown(ref: AgentRef) {
    val c = LocalContainer.current
    val rows by c.connections.rows.collectAsState()
    val agent = rows.firstOrNull { it.ref == ref }?.agent
    val lifecycle = LocalLifecycleOwner.current.lifecycle
    var handled by remember(ref) { mutableLongStateOf(-1L) }
    LaunchedEffect(ref, agent?.turn, agent?.seen, agent?.seenSync, agent?.live) {
        val a = agent ?: return@LaunchedEffect
        if (!a.seenSync || !a.live) return@LaunchedEffect
        lifecycle.repeatOnLifecycle(Lifecycle.State.RESUMED) {
            if (handled == a.turn) return@repeatOnLifecycle
            val turn = Seen.toWrite(a)
            handled = a.turn
            if (turn == null) return@repeatOnLifecycle
            val b = c.connections.backend(ref.machineId)
            if (b == null) { handled = -1L; return@repeatOnLifecycle }
            try { b.setSeen(a.id, turn) } catch (e: CancellationException) { throw e } catch (e: Exception) { handled = -1L }
        }
    }
}
