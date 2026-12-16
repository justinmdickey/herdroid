package dev.dickey.herdroid.ui.agent

import android.widget.Toast
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.platform.LocalContext
import dev.dickey.herdroid.LocalContainer
import dev.dickey.herdroid.backend.Agent
import dev.dickey.herdroid.backend.AgentRef
import dev.dickey.herdroid.conn.LinkState

/** What the list shows after a session you had open ended: "build ended", with the exit code when the server gave one and it was not 0. */
fun endedMessage(name: String, exitCode: Int?): String = if (exitCode != null && exitCode != 0) "$name ended (exit code $exitCode)" else "$name ended"

/**
 * Whether a session that was running while its screen was open has ended: its terminal is finished (herdr-core's `finished` event),
 * or it is gone from a machine that is connected (herdr-core `removed`; Herdr TUI `pane_closed` / `pane_exited`, after which the list is
 * re-read). A row missing is an end only when [machineSynced]: the machine is connected AND its first snapshot since the (re)connect
 * has arrived, so a session absent only because the list has not refilled yet is not an end. [byUser] = the user just ended it from here: say nothing.
 */
fun sessionEnded(agent: Agent?, wasLive: Boolean, machineSynced: Boolean, byUser: Boolean): Boolean =
    wasLive && !byUser && ((agent != null && !agent.live) || (agent == null && machineSynced))

/**
 * Leaves the session's screen when its program exits (typing `exit`, the agent quitting, End from elsewhere): [onEnded] gets the
 * message to show on the list. Only fires for a session seen running while this screen was open, so opening a finished one still works.
 */
@Composable
fun LeaveWhenSessionEnds(ref: AgentRef, onEnded: (String) -> Unit) {
    val c = LocalContainer.current
    val rows by c.connections.rows.collectAsState()
    val status by c.connections.status.collectAsState()
    val agent = rows.firstOrNull { it.ref == ref }?.agent
    var seen by remember(ref) { mutableStateOf<Agent?>(null) }
    if (agent != null && agent.live) seen = agent
    val ms = status[ref.machineId]
    val synced = ms?.state == LinkState.Connected && ms.synced
    val ended = sessionEnded(agent, seen != null, synced, c.connections.isHidden(ref))
    LaunchedEffect(ref, ended) {
        // A vanished row must stay vanished for a moment (a snapshot can land in two parts); a finished terminal leaves at once.
        if (ended && agent == null) kotlinx.coroutines.delay(MISSING_GRACE_MS)
        if (ended) onEnded(endedMessage((agent ?: seen)?.name ?: "Session", agent?.exitCode))
    }
}

const val MISSING_GRACE_MS = 1_500L

/** Shows [text] briefly; the list is already on screen. */
fun sayOnList(context: android.content.Context, text: String) = toastOnMain(context, text)

/** A Toast must be made on the main thread; the End call runs in the app scope on a background one (that crashed the app once). */
fun toastOnMain(context: android.content.Context, text: String) {
    val show = { Toast.makeText(context.applicationContext, text, Toast.LENGTH_SHORT).show() }
    if (android.os.Looper.myLooper() == android.os.Looper.getMainLooper()) show() else android.os.Handler(android.os.Looper.getMainLooper()).post { show() }
}
