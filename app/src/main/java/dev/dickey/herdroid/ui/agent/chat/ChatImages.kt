package dev.dickey.herdroid.ui.agent.chat

import android.graphics.Bitmap
import android.graphics.BitmapFactory
import android.util.Base64
import android.util.LruCache
import androidx.compose.foundation.Image
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.compositionLocalOf
import androidx.compose.runtime.getValue
import androidx.compose.runtime.produceState
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.asImageBitmap
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.platform.LocalInspectionMode
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.role
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import dev.dickey.herdroid.backend.chat.ImageRef
import dev.dickey.herdroid.backend.chat.ImageRefs
import dev.dickey.herdroid.ssh.ShellQuote
import dev.dickey.herdroid.ui.theme.Raised
import dev.dickey.herdroid.ui.theme.TextMuted
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext

/** Decoding that can never blow the heap: the file is read at a power-of-two reduction so neither side exceeds [maxDim]. */
object ImageDecode {
    fun sampleSize(w: Int, h: Int, maxDim: Int): Int {
        var s = 1
        while (w / (s * 2) >= maxDim || h / (s * 2) >= maxDim) s *= 2
        return s
    }

    fun bounded(bytes: ByteArray, maxDim: Int): Bitmap? {
        val o = BitmapFactory.Options().apply { inJustDecodeBounds = true }
        BitmapFactory.decodeByteArray(bytes, 0, bytes.size, o)
        if (o.outWidth <= 0 || o.outHeight <= 0) return null
        val d = BitmapFactory.Options().apply { inSampleSize = sampleSize(o.outWidth, o.outHeight, maxDim) }
        return runCatching { BitmapFactory.decodeByteArray(bytes, 0, bytes.size, d) }.getOrNull()
    }

    /** The shell line that prints a file's bytes, only when it is a regular file within the size cap. `~/` expands to the login home. */
    fun fetchCommand(path: String): String {
        val q = if (path.startsWith("~/")) "\"\$HOME\"/" + ShellQuote.single(path.removePrefix("~/")) else ShellQuote.single(path)
        return "sh -c " + ShellQuote.single("f=$q; [ -f \"\$f\" ] && [ \"\$(wc -c < \"\$f\")\" -le ${ImageRefs.MAX_FILE_BYTES} ] && cat \"\$f\"")
    }
}

/**
 * Fetches and caches the bytes behind an [ImageRef]. File images go through [fetch] (the existing SSH exec), lazily, one cached copy
 * each, at most [ImageRefs.MAX_FILE_BYTES]. Nothing here runs on the main thread.
 */
class ChatImageLoader(private val fetch: (suspend (String) -> ByteArray?)? = null) {
    private val bytes = object : LruCache<String, ByteArray>(32 * 1024 * 1024) { override fun sizeOf(k: String, v: ByteArray) = v.size }
    private val thumbs = object : LruCache<String, Bitmap>(24 * 1024 * 1024) { override fun sizeOf(k: String, v: Bitmap) = v.byteCount }
    private val failed = HashSet<String>()

    suspend fun bytes(ref: ImageRef): ByteArray? = withContext(Dispatchers.IO) {
        bytes.get(ref.key)?.let { return@withContext it }
        if (ref.key in failed) return@withContext null
        val b = when (ref) {
            is ImageRef.Inline -> runCatching { Base64.decode(ref.b64, Base64.DEFAULT) }.getOrNull()
            is ImageRef.File -> fetch?.let { f -> runCatching { f(ImageDecode.fetchCommand(ref.path)) }.getOrNull() }?.takeIf { it.isNotEmpty() && it.size <= ImageRefs.MAX_FILE_BYTES }
        }
        if (b == null) { synchronized(failed) { failed += ref.key }; null } else { bytes.put(ref.key, b); b }
    }

    /** A decoded picture already in memory, without waiting. */
    fun peek(ref: ImageRef, maxDim: Int): Bitmap? = thumbs.get(ref.key + "@" + maxDim)

    /** Puts a decoded picture in the cache (tests, and anything that already holds one). */
    fun prime(ref: ImageRef, maxDim: Int, bmp: Bitmap) { thumbs.put(ref.key + "@" + maxDim, bmp) }

    suspend fun bitmap(ref: ImageRef, maxDim: Int): Bitmap? = withContext(Dispatchers.IO) {
        val k = ref.key + "@" + maxDim
        thumbs.get(k)?.let { return@withContext it }
        val b = bytes(ref) ?: return@withContext null
        ImageDecode.bounded(b, maxDim)?.also { thumbs.put(k, it) }
    }
}

/** What the chat needs from its host: the loader and what a tap does. The default shows inline images and ignores taps. */
class ChatImageHost(val loader: ChatImageLoader = ChatImageLoader(), val onOpen: (ImageRef) -> Unit = {})

val LocalChatImages = compositionLocalOf { ChatImageHost() }

const val THUMB_PX = 720

/** A bounded, rounded thumbnail: a spinner while it loads, "image unavailable" when it cannot, a tap opens the viewer. */
@Composable
fun ImageThumb(ref: ImageRef, modifier: Modifier = Modifier) {
    val host = LocalChatImages.current
    val state by produceState<Any?>(initialValue = host.loader.peek(ref, THUMB_PX), ref.key) {
        if (value == null) value = host.loader.bitmap(ref, THUMB_PX) ?: Failed
    }
    val shape = RoundedCornerShape(12.dp)
    val s = state
    when (s) {
        is Bitmap -> Image(
            s.asImageBitmap(), "Image, tap to open", contentScale = ContentScale.Fit,
            modifier = modifier.testTag("chat-image").clip(shape).widthIn(max = 240.dp).heightIn(max = 240.dp).clickable { host.onOpen(ref) }
                .semantics { role = Role.Button },
        )
        else -> Box(
            modifier.testTag(if (s == null) "chat-image-loading" else "chat-image-unavailable").size(width = 160.dp, height = 110.dp).clip(shape).background(Raised),
            contentAlignment = Alignment.Center,
        ) {
            if (s == null && !LocalInspectionMode.current) CircularProgressIndicator(Modifier.size(22.dp), strokeWidth = 2.dp, color = TextMuted)
            else Text(if (s == null) "Loading" else "image unavailable", color = TextMuted, fontSize = 12.sp, modifier = Modifier.semantics { contentDescription = "Image unavailable" })
        }
    }
}

private object Failed
