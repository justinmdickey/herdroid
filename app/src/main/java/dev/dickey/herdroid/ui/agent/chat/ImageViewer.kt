package dev.dickey.herdroid.ui.agent.chat

import android.content.ContentValues
import android.content.Context
import android.content.Intent
import android.graphics.Bitmap
import android.os.Environment
import android.provider.MediaStore
import android.widget.Toast
import androidx.compose.foundation.Image
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.gestures.awaitEachGesture
import androidx.compose.foundation.gestures.awaitFirstDown
import androidx.compose.foundation.gestures.detectTapGestures
import androidx.compose.foundation.gestures.detectTransformGestures
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.safeDrawingPadding
import androidx.compose.foundation.layout.size
import androidx.compose.material3.Icon
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableFloatStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.produceState
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.asImageBitmap
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.layout.onSizeChanged
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.role
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.compose.ui.window.Dialog
import androidx.compose.ui.window.DialogProperties
import androidx.core.content.FileProvider
import dev.dickey.herdroid.backend.chat.ImageRef
import dev.dickey.herdroid.ui.theme.HerdroidIcons
import java.io.File
import kotlin.math.abs
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext

private const val VIEW_PX = 2048

/** Pure zoom and pan arithmetic, so a JVM test can pin it. */
object ViewerMath {
    const val MIN = 1f
    const val MAX = 6f
    const val DISMISS_PX = 220f

    fun zoom(scale: Float, by: Float): Float = (scale * by).coerceIn(MIN, MAX)

    /** The pan that keeps the picture covering the view: no more than half the extra size either way. */
    fun clampPan(pan: Float, scale: Float, viewSize: Float): Float {
        val max = viewSize * (scale - 1f) / 2f
        return pan.coerceIn(-max, max)
    }

    /** Double tap: back to fit when zoomed in, else in to 2.5x. */
    fun doubleTap(scale: Float): Float = if (scale > 1.05f) 1f else 2.5f

    fun dismisses(dragY: Float, scale: Float): Boolean = scale <= 1.01f && dragY > DISMISS_PX

    /** The scrim fades as the picture is dragged down. */
    fun scrim(dragY: Float, scale: Float): Float = if (scale > 1.01f) 0.94f else (0.94f * (1f - (abs(dragY) / 900f).coerceIn(0f, 0.7f)))
}

/** Full-screen picture: pinch and double-tap zoom, pan, swipe down to close, dark scrim, Share and Save. */
@Composable
fun ImageViewer(ref: ImageRef, onDismiss: () -> Unit) {
    val host = LocalChatImages.current
    val bmp by produceState<Bitmap?>(null, ref.key) { value = host.loader.bitmap(ref, VIEW_PX) }
    val ctx = LocalContext.current
    val scope = rememberCoroutineScope()
    Dialog(onDismissRequest = onDismiss, properties = DialogProperties(usePlatformDefaultWidth = false, decorFitsSystemWindows = false)) {
        ViewerBody(
            bmp, onDismiss,
            onShare = { scope.launch { host.loader.bytes(ref)?.let { shareImage(ctx, it) } } },
            onSave = { scope.launch { Toast.makeText(ctx, if (host.loader.bytes(ref)?.let { saveImage(ctx, it) } == true) "Saved to Pictures" else "Could not save", Toast.LENGTH_SHORT).show() } },
        )
    }
}

/** The viewer's contents, separate from its window so a screenshot test can draw it. */
@Composable
fun ViewerBody(b: Bitmap?, onDismiss: () -> Unit, onShare: () -> Unit, onSave: () -> Unit) {
    var scale by remember { mutableFloatStateOf(1f) }
    var panX by remember { mutableFloatStateOf(0f) }
    var panY by remember { mutableFloatStateOf(0f) }
    var dragY by remember { mutableFloatStateOf(0f) }
    var size by remember { mutableStateOf(androidx.compose.ui.unit.IntSize.Zero) }
    Box(Modifier.fillMaxSize().testTag("image-viewer").background(Color.Black.copy(alpha = ViewerMath.scrim(dragY, scale)))) {
        if (b != null) {
            Image(
                b.asImageBitmap(), "Full-screen image", contentScale = ContentScale.Fit,
                modifier = Modifier.fillMaxSize()
                    .onSizeChanged { size = it }
                    .pointerInput(Unit) {
                        detectTapGestures(onDoubleTap = { scale = ViewerMath.doubleTap(scale); if (scale == 1f) { panX = 0f; panY = 0f } })
                    }
                    .pointerInput(Unit) {
                        detectTransformGestures { _, pan, zoom, _ ->
                            scale = ViewerMath.zoom(scale, zoom)
                            if (scale > 1.01f) {
                                panX = ViewerMath.clampPan(panX + pan.x * scale, scale, size.width.toFloat())
                                panY = ViewerMath.clampPan(panY + pan.y * scale, scale, size.height.toFloat())
                            } else { panX = 0f; panY = 0f; dragY = (dragY + pan.y).coerceAtLeast(0f) }
                        }
                    }
                    .pointerInput(Unit) {
                        awaitEachGesture {
                            awaitFirstDown(requireUnconsumed = false)
                            do {
                                val e = awaitPointerEvent(androidx.compose.ui.input.pointer.PointerEventPass.Final)
                            } while (e.changes.any { it.pressed })
                            if (ViewerMath.dismisses(dragY, scale)) onDismiss() else dragY = 0f
                        }
                    }
                    .graphicsLayer { scaleX = scale; scaleY = scale; translationX = panX; translationY = panY + dragY },
            )
        } else Text("Loading", color = Color.White.copy(alpha = 0.7f), modifier = Modifier.align(Alignment.Center))
        Row(
            Modifier.fillMaxWidth().safeDrawingPadding().padding(12.dp), horizontalArrangement = Arrangement.SpaceBetween, verticalAlignment = Alignment.CenterVertically,
        ) {
            Icon(
                HerdroidIcons.Close, "Close", tint = Color.White,
                modifier = Modifier.size(44.dp).padding(10.dp).clickable(onClick = onDismiss).semantics { role = Role.Button },
            )
            Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                ViewerButton("Share", enabled = b != null, onClick = onShare)
                ViewerButton("Save", enabled = b != null, onClick = onSave)
            }
        }
    }
}

@Composable
private fun ViewerButton(label: String, enabled: Boolean, onClick: () -> Unit) {
    Text(
        label, color = if (enabled) Color.White else Color.White.copy(alpha = 0.4f), fontSize = 14.sp, fontWeight = FontWeight.SemiBold,
        modifier = Modifier.background(Color.White.copy(alpha = 0.16f), androidx.compose.foundation.shape.RoundedCornerShape(50))
            .clickable(enabled = enabled, onClick = onClick).padding(horizontal = 16.dp, vertical = 10.dp).semantics { role = Role.Button },
    )
}

/** What kind of picture these bytes are, by their first bytes; "png" when unsure. */
fun imageExt(b: ByteArray): Pair<String, String> = when {
    b.size > 3 && b[0] == 0xFF.toByte() && b[1] == 0xD8.toByte() -> "jpg" to "image/jpeg"
    b.size > 3 && b[0] == 'G'.code.toByte() && b[1] == 'I'.code.toByte() -> "gif" to "image/gif"
    b.size > 12 && b[0] == 'R'.code.toByte() && b[8] == 'W'.code.toByte() -> "webp" to "image/webp"
    else -> "png" to "image/png"
}

private suspend fun shareImage(ctx: Context, bytes: ByteArray) = withContext(Dispatchers.IO) {
    runCatching {
        val (ext, mime) = imageExt(bytes)
        val dir = File(ctx.cacheDir, "attach").apply { mkdirs() }
        val f = File(dir, "shared-${System.currentTimeMillis()}.$ext").apply { writeBytes(bytes) }
        val uri = FileProvider.getUriForFile(ctx, "${ctx.packageName}.files", f)
        val send = Intent(Intent.ACTION_SEND).setType(mime).putExtra(Intent.EXTRA_STREAM, uri).addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION)
        withContext(Dispatchers.Main) { ctx.startActivity(Intent.createChooser(send, "Share image").addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)) }
    }
}

/** Saves into Pictures/Herdroid through MediaStore: no storage permission on Android 10 and later. */
private suspend fun saveImage(ctx: Context, bytes: ByteArray): Boolean = withContext(Dispatchers.IO) {
    runCatching {
        val (ext, mime) = imageExt(bytes)
        val cv = ContentValues().apply {
            put(MediaStore.Images.Media.DISPLAY_NAME, "herdroid-${System.currentTimeMillis()}.$ext")
            put(MediaStore.Images.Media.MIME_TYPE, mime)
            put(MediaStore.Images.Media.RELATIVE_PATH, Environment.DIRECTORY_PICTURES + "/Herdroid")
        }
        val uri = ctx.contentResolver.insert(MediaStore.Images.Media.EXTERNAL_CONTENT_URI, cv) ?: return@runCatching false
        ctx.contentResolver.openOutputStream(uri)?.use { it.write(bytes) } ?: return@runCatching false
        true
    }.getOrDefault(false)
}
