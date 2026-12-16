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

/** Which of the session dialogs is up. [Menu] is the list's long-press chooser; the agent screen goes straight to the other two. */
enum class SessionStage { Menu, Rename, End }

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
    val scope = rememberCoroutineScope()
    val context = LocalContext.current
    val ref = row.ref
    val actions = remember(ref) { AgentActions({ c.connections.backend(ref.machineId) }, ref.agentId) }
    if (stage == null) return
    val a = row.agent
    val finished = !a.live
    fun say(text: String) = toastOnMain(context, text)
    val dismiss = { onStage(null) }

    when (stage) {
        SessionStage.Menu -> AlertDialog(
            onDismissRequest = dismiss, containerColor = Raised,
            title = { Text(a.name, fontSize = 18.sp, fontWeight = FontWeight.Bold, maxLines = 1) },
            text = {
                Column {
                    Seen.unreadTarget(a)?.let { t ->
                        TextButton(onClick = { dismiss(); scope.launch { val r = actions.setSeen(t); if (!r.ok) say(r.notice ?: "Could not mark it unread") } }) { Text("Mark unread", color = AccentText) }
                    }
                    if (a.pinSync) TextButton(onClick = { dismiss(); scope.launch { val r = actions.setPinned(!a.pinned); if (!r.ok) say(r.notice ?: "Could not change the pin") } }) { Text(if (a.pinned) "Unpin" else "Pin to top", color = AccentText) }
                    TextButton(onClick = { onStage(SessionStage.Rename) }) { Text("Rename", color = AccentText) }
                    TextButton(onClick = { onStage(SessionStage.End) }) { Text(endLabel(finished), color = MaterialTheme.colorScheme.error) }
                }
            },
            confirmButton = {},
            dismissButton = { TextButton(onClick = dismiss) { Text("Cancel", color = TextSecondary) } },
        )
        SessionStage.Rename -> {
            val strict = RenameRules.strictFor(c.connections.backend(ref.machineId)?.kind ?: dev.dickey.herdroid.backend.BackendKind.Core, ref.agentId, a.state != AgentState.None || a.app.isNotEmpty())
            EditDialog(
                title = "Rename", initial = a.name, label = "Name", selectAll = true,
                note = if (strict) "Agents on the Herdr TUI use lowercase letters, digits, - and _." else null,
                onSave = { typed ->
                    when (val r = RenameRules.check(typed, strict)) {
                        is RenameRules.Result.Invalid -> say(r.why)
                        is RenameRules.Result.Ok -> scope.launch {
                            val res = actions.rename(r.name)
                            say(if (res.ok) r.note ?: "Renamed" else res.notice ?: "Could not rename")
                        }
                    }
                },
                onDismiss = dismiss,
            )
        }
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
