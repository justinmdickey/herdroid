package dev.dickey.herdroid.ui.terminal

import android.net.Uri
import android.provider.OpenableColumns
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.defaultMinSize
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.Icon
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.hapticfeedback.HapticFeedbackType
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalHapticFeedback
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.role
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.unit.dp
import dev.dickey.herdroid.LocalContainer
import dev.dickey.herdroid.attach.Attachment
import dev.dickey.herdroid.attach.uploadPercent
import dev.dickey.herdroid.ui.theme.HerdroidIcons
import dev.dickey.herdroid.ui.theme.TextMuted
import dev.dickey.herdroid.ui.theme.TextSecondary
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext

/** What the attach button shows: idle, or an upload in progress ([percent] null while the size is unknown). */
data class AttachUi(val busy: Boolean = false, val percent: Int? = null, val error: String? = null)

class Attach(val ui: AttachUi, val onTap: () -> Unit, val dismissError: () -> Unit)

/**
 * Attach a photo or file: the system picker, then SFTP into a folder under the machine user's home; the path is added to the draft
 * through [onPath]. Nothing is sent to the agent. Tapping while it uploads cancels.
 */
@Composable
fun rememberAttach(machineId: String, onPath: (String) -> Unit): Attach {
    val c = LocalContainer.current
    val context = LocalContext.current
    var ui by remember { mutableStateOf(AttachUi()) }
    var job by remember { mutableStateOf<Job?>(null) }

    fun start(uri: Uri) {
        ui = AttachUi(busy = true)
        job = c.scope.launch {
            try {
                val resolver = context.contentResolver
                var display: String? = null
                var size = -1L
                runCatching {
                    resolver.query(uri, null, null, null, null)?.use { q ->
                        if (q.moveToFirst()) {
                            q.getColumnIndex(OpenableColumns.DISPLAY_NAME).takeIf { it >= 0 }?.let { display = q.getString(it) }
                            q.getColumnIndex(OpenableColumns.SIZE).takeIf { it >= 0 }?.let { size = q.getLong(it) }
                        }
                    }
                }
                val name = Attachment.remoteName(display, System.currentTimeMillis(), resolver.getType(uri))
                val input = resolver.openInputStream(uri) ?: throw IllegalStateException("Could not read that file.")
                val backend = c.connections.awaitBackend(machineId) ?: throw dev.dickey.herdroid.backend.LinkLost("Not connected")
                val path = backend.upload(Attachment.DIR, name, input) { sent -> ui = AttachUi(busy = true, percent = uploadPercent(sent, size)) }
                withContext(Dispatchers.Main) { onPath(path); ui = AttachUi() }
            } catch (e: CancellationException) {
                ui = AttachUi()
                throw e
            } catch (e: Exception) {
                ui = AttachUi(error = Attachment.describe(e))
            }
        }
    }

    val picker = rememberLauncherForActivityResult(ActivityResultContracts.GetContent()) { uri -> if (uri != null) start(uri) }
    return Attach(ui, onTap = { if (ui.busy) job?.cancel() else picker.launch("*/*") }, dismissError = { ui = ui.copy(error = null) })
}

/** The paperclip: tap to pick a file; while uploading it shows the progress and a tap cancels. */
@Composable
fun AttachButton(ui: AttachUi, enabled: Boolean, onTap: () -> Unit) {
    val haptic = LocalHapticFeedback.current
    val desc = if (ui.busy) "Cancel upload" else "Attach a photo or file"
    Box(
        Modifier.defaultMinSize(minWidth = 44.dp, minHeight = 44.dp).clip(CircleShape)
            .then(if (enabled || ui.busy) Modifier.clickable { haptic.performHapticFeedback(HapticFeedbackType.TextHandleMove); onTap() } else Modifier)
            .semantics { contentDescription = desc; role = Role.Button },
        contentAlignment = Alignment.Center,
    ) {
        if (ui.busy) {
            if (ui.percent != null) CircularProgressIndicator(progress = { ui.percent / 100f }, modifier = Modifier.size(22.dp), color = TextSecondary, strokeWidth = 2.dp)
            else CircularProgressIndicator(Modifier.size(22.dp), color = TextSecondary, strokeWidth = 2.dp)
        } else Icon(HerdroidIcons.Attach, null, tint = if (enabled) TextSecondary else TextMuted, modifier = Modifier.size(22.dp))
    }
}
