package dev.dickey.herdroid.ui.spaces

import androidx.compose.foundation.layout.Column
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import dev.dickey.herdroid.backend.HerdrBackend
import dev.dickey.herdroid.backend.SpaceGroup
import dev.dickey.herdroid.backend.core.DocRefused
import dev.dickey.herdroid.ui.Format
import dev.dickey.herdroid.ui.theme.Error
import dev.dickey.herdroid.ui.theme.Raised
import dev.dickey.herdroid.ui.theme.TextPrimary
import dev.dickey.herdroid.ui.theme.TextSecondary
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.launch

/** How many sessions the confirmation names before it says "and N more". */
private const val LISTED = 6

/** The confirmation's second line: what happens to the space's sessions. An empty space has nothing to say about them. */
fun deleteLine(sessions: List<String>): String = when {
    sessions.isEmpty() -> "Nothing is running here."
    sessions.size == 1 -> "${sessions[0]} keeps running, in No space."
    else -> "These keep running, in No space:"
}

/** How many of [sessions] the confirmation lists, and the count of the rest. */
fun deleteListed(sessions: List<String>): Pair<List<String>, Int> =
    sessions.take(LISTED) to (sessions.size - sessions.take(LISTED).size)

/**
 * Asks before a space goes. The sessions are named because nothing is killed: they carry on in "No space". The tap closes the dialog first, so
 * the caller's state is never read after it.
 */
@Composable
fun DeleteSpaceDialog(name: String, sessions: List<String>, onConfirm: () -> Unit, onDismiss: () -> Unit) {
    val (listed, rest) = deleteListed(sessions)
    AlertDialog(
        onDismissRequest = onDismiss, containerColor = Raised, shape = RoundedCornerShape(12.dp),
        title = { Text("Delete $name?", fontSize = 18.sp, lineHeight = 24.sp, fontWeight = FontWeight.Bold, maxLines = 1, overflow = TextOverflow.Ellipsis) },
        text = {
            Column {
                Text(deleteLine(sessions), color = TextSecondary, fontSize = 14.sp, lineHeight = 20.sp)
                listed.forEach { Text(it, color = TextPrimary, fontSize = 14.sp, lineHeight = 20.sp, maxLines = 1, overflow = TextOverflow.Ellipsis) }
                if (rest > 0) Text("and $rest more", color = TextSecondary, fontSize = 14.sp, lineHeight = 20.sp)
            }
        },
        confirmButton = { TextButton(onClick = { onDismiss(); onConfirm() }) { Text("Delete", color = MaterialTheme.colorScheme.error) } },
        dismissButton = { TextButton(onClick = onDismiss) { Text("Cancel", color = TextSecondary) } },
    )
}

/** Makes the delete and returns the line that says how it went, as [moveNow] does for a move. */
internal suspend fun deleteNow(backend: HerdrBackend?, name: String, spaceId: String?): String = try {
    if (backend == null || spaceId == null) "Couldn't delete it. Not connected."
    else { backend.deleteSpace(spaceId); "Deleted $name" }
} catch (e: CancellationException) {
    throw e
} catch (e: DocRefused) {
    e.message.orEmpty()
} catch (e: Exception) {
    "Couldn't delete it. Try again."
}

/**
 * The confirmation wired to the app. The call runs in [appScope], never the composition's: confirming closes the dialog, which takes this
 * composable away and would cancel the call at its next round trip without a word.
 */
@Composable
fun DeleteSpaceAsk(group: SpaceGroup, backend: suspend () -> HerdrBackend?, appScope: CoroutineScope, say: (String) -> Unit, onDone: () -> Unit) {
    val sessions = group.rows.map { Format.displayName(it.agent) }
    DeleteSpaceDialog(group.name, sessions,
        onConfirm = { onDone(); appScope.launch { say(deleteNow(backend(), group.name, group.id)) } },
        onDismiss = onDone,
    )
}