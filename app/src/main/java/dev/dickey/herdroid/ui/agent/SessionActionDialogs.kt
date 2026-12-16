package dev.dickey.herdroid.ui.agent

import android.widget.Toast
import androidx.compose.foundation.layout.Column
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.sp
import dev.dickey.herdroid.LocalContainer
import dev.dickey.herdroid.backend.AgentRow
import dev.dickey.herdroid.backend.AgentState
import dev.dickey.herdroid.backend.RenameRules
import dev.dickey.herdroid.backend.Seen
import dev.dickey.herdroid.ui.settings.ConfirmDialog
import dev.dickey.herdroid.ui.settings.EditDialog
import dev.dickey.herdroid.ui.theme.AccentText
import dev.dickey.herdroid.ui.theme.Raised
import dev.dickey.herdroid.ui.theme.TextSecondary
import kotlinx.coroutines.launch

/** Which of the session dialogs is up: the peek sheet and the agent screen both go straight to one of them. */
enum class SessionStage { Rename, End }

/** What ending a session is called: a live one is ended, a finished one is only removed from the list. */
fun endLabel(finished: Boolean) = if (finished) "Remove from list" else "End session"

/**
 * Rename and end for one session: the dialogs and the calls behind them, shared by the agent screen's menu and the list's
 * long-press. [onEnded] runs after the session was ended or removed.
 */
@Composable
fun SessionActionDialogs(row: AgentRow, stage: SessionStage?, onStage: (SessionStage?) -> Unit, onEnded: () -> Unit = {}) {
    // The scope must outlive the dialog: confirming closes it (stage becomes null) while the call is still running, and a scope
    // created after an early return was cancelled at that moment, so "End session" silently did nothing.
    val c = LocalContainer.current
    val context = LocalContext.current
    val ref = row.ref
    val actions = remember(ref) { AgentActions({ c.connections.backend(ref.machineId) }, ref.agentId) }
    if (stage == null) return
    val a = row.agent
    val finished = !a.live
    fun say(text: String) = toastOnMain(context, text)
    val dismiss = { onStage(null) }

    when (stage) {
        SessionStage.Rename -> RenameDialog(a.name, c.scope, actions, ::say, dismiss)
        SessionStage.End -> ConfirmDialog(
            title = if (finished) "Remove ${a.name}?" else "End ${a.name}?",
            text = if (finished) "It has already finished. This only takes it off the list." else "This stops what is running in it and closes the terminal. Anything not saved there is lost.",
            confirm = if (finished) "Remove" else "End session",
            onConfirm = {
                // Off the list at once; back on it, with the reason, if the server refuses. Runs in the app scope: the row (and this
                // dialog with it) leaves the screen while the call is still going.
                c.connections.hideRow(ref)
                c.scope.launch {
                    val res = actions.end(finished)
                    // The app scope runs on a background thread; navigation and Toasts belong to the main one.
                    kotlinx.coroutines.withContext(kotlinx.coroutines.Dispatchers.Main) {
                        if (res.ok) onEnded() else { c.connections.restoreRow(ref); say(res.notice ?: "Could not end it") }
                    }
                }
            },
            onDismiss = dismiss,
        )
    }
}

/**
 * The rename dialog. The call runs in [appScope], never the composition's: saving closes the dialog, and from the list that removes
 * the host composable too, which cancelled a call made in its own scope, so Rename silently did nothing (#73).
 */
@Composable
internal fun RenameDialog(current: String, appScope: kotlinx.coroutines.CoroutineScope, actions: AgentActions, say: (String) -> Unit, onDismiss: () -> Unit) {
    EditDialog(
        title = "Rename", initial = current, label = "Name", selectAll = true,
        onSave = { typed ->
            when (val r = RenameRules.check(typed, strict = false)) {
                is RenameRules.Result.Invalid -> say(r.why)
                is RenameRules.Result.Ok -> appScope.launch {
                    val res = actions.rename(r.name)
                    kotlinx.coroutines.withContext(kotlinx.coroutines.Dispatchers.Main) {
                        say(if (res.ok) r.note ?: "Renamed" else res.notice ?: "Could not rename")
                    }
                }
            }
        },
        onDismiss = onDismiss,
    )
}
