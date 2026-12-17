package dev.dickey.herdroid.ui.reply

import android.net.Uri
import android.provider.OpenableColumns
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.PickVisualMediaRequest
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.material3.ModalBottomSheet
import androidx.compose.material3.Text
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.sp
import androidx.core.content.FileProvider
import java.io.File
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

    /** Uploads each picked item in turn and adds all the paths to the draft in one go (one draft write: no stale-draft overwrites). */
    fun start(uris: List<Uri>) {
        if (uris.isEmpty()) return
        ui = AttachUi(busy = true)
        job = c.scope.launch {
            try {
                val resolver = context.contentResolver
                val backend = c.connections.awaitBackend(machineId) ?: throw dev.dickey.herdroid.backend.LinkLost("Not connected")
                val paths = ArrayList<String>()
                for (uri in uris) {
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
                    val name = Attachment.remoteName(display, System.currentTimeMillis() + paths.size, resolver.getType(uri))
                    val input = resolver.openInputStream(uri) ?: throw IllegalStateException("Could not read that file.")
                    paths += backend.upload(Attachment.DIR, name, input) { sent -> ui = AttachUi(busy = true, percent = uploadPercent(sent, size)) }
                }
                withContext(Dispatchers.Main) { onPath(paths.joinToString(" ")); ui = AttachUi() }
            } catch (e: CancellationException) {
                ui = AttachUi()
                throw e
            } catch (e: Exception) {
                ui = AttachUi(error = Attachment.describe(e))
            }
        }
    }

    var sheet by remember { mutableStateOf(false) }
    var cameraUri by remember { mutableStateOf<Uri?>(null) }
    val photos = rememberLauncherForActivityResult(ActivityResultContracts.PickMultipleVisualMedia(MAX_PICKS)) { uris -> start(uris) }
    val files = rememberLauncherForActivityResult(ActivityResultContracts.OpenMultipleDocuments()) { uris -> start(uris) }
    val camera = rememberLauncherForActivityResult(ActivityResultContracts.TakePicture()) { ok -> cameraUri?.takeIf { ok }?.let { start(listOf(it)) }; cameraUri = null }
    if (sheet) {
        val clip = remember(sheet) { clipboardImage(context) }
        AttachSheet(
            hasClipboardImage = clip != null,
            onPhotos = { sheet = false; photos.launch(PickVisualMediaRequest(ActivityResultContracts.PickVisualMedia.ImageOnly)) },
            onFiles = { sheet = false; files.launch(arrayOf("*/*")) },
            onCamera = {
                sheet = false
                runCatching {
                    val dir = File(context.cacheDir, "attach").apply { mkdirs() }
                    val uri = FileProvider.getUriForFile(context, "${context.packageName}.files", File(dir, "photo-${System.currentTimeMillis()}.jpg"))
                    cameraUri = uri; camera.launch(uri)
                }.onFailure { ui = AttachUi(error = "Could not open the camera.") }
            },
            onPaste = { sheet = false; clip?.let { start(listOf(it)) } },
            onDismiss = { sheet = false },
        )
    }
    return Attach(ui, onTap = { if (ui.busy) job?.cancel() else sheet = true }, dismissError = { ui = ui.copy(error = null) })
}

internal const val MAX_PICKS = 5

/** The image on the clipboard, if there is one (a content URI with an image type). */
internal fun clipboardImage(context: android.content.Context): Uri? = runCatching {
    val cm = context.getSystemService(android.content.Context.CLIPBOARD_SERVICE) as android.content.ClipboardManager
    val clip = cm.primaryClip ?: return null
    val item = clip.getItemAt(0)?.uri ?: return null
    val type = context.contentResolver.getType(item) ?: clip.description.getMimeType(0)
    item.takeIf { type?.startsWith("image/") == true }
}.getOrNull()

/** Four ways in: the photo picker (no permission), any file, the camera, or the image on the clipboard. */
@OptIn(androidx.compose.material3.ExperimentalMaterial3Api::class)
@Composable
internal fun AttachSheet(hasClipboardImage: Boolean, onPhotos: () -> Unit, onFiles: () -> Unit, onCamera: () -> Unit, onPaste: () -> Unit, onDismiss: () -> Unit) {
    ModalBottomSheet(onDismissRequest = onDismiss, containerColor = dev.dickey.herdroid.ui.theme.Raised) {
        Column(Modifier.padding(bottom = 24.dp)) {
            Text("Attach", color = dev.dickey.herdroid.ui.theme.TextPrimary, fontSize = 18.sp, fontWeight = FontWeight.SemiBold, modifier = Modifier.padding(horizontal = 20.dp, vertical = 8.dp))
            SheetRow("Photos", "Pick up to $MAX_PICKS from your gallery", onPhotos)
            SheetRow("Files", "Any file on this phone", onFiles)
            SheetRow("Camera", "Take a photo now", onCamera)
            if (hasClipboardImage) SheetRow("Paste image", "The image you copied", onPaste)
        }
    }
}

@Composable
private fun SheetRow(title: String, sub: String, onClick: () -> Unit) {
    Column(Modifier.fillMaxWidth().clickable(onClick = onClick).semantics { role = Role.Button; contentDescription = title }.padding(horizontal = 20.dp, vertical = 12.dp)) {
        Text(title, color = dev.dickey.herdroid.ui.theme.TextPrimary, fontSize = 16.sp)
        Text(sub, color = TextSecondary, fontSize = 13.sp)
    }
}

/** The paperclip: tap to pick a file; while uploading it shows the progress and a tap cancels. */
@Composable
fun AttachButton(ui: AttachUi, enabled: Boolean, target: androidx.compose.ui.unit.Dp = 44.dp, onTap: () -> Unit) {
    val haptic = LocalHapticFeedback.current
    val desc = if (ui.busy) "Cancel upload" else "Attach a photo or file"
    Box(
        Modifier.defaultMinSize(minWidth = target, minHeight = target).clip(CircleShape)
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
