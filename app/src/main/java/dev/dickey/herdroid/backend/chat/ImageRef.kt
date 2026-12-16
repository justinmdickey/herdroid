package dev.dickey.herdroid.backend.chat

import dev.dickey.herdroid.backend.chat.J.asObj
import dev.dickey.herdroid.backend.chat.J.o
import dev.dickey.herdroid.backend.chat.J.str
import kotlinx.serialization.json.JsonObject

/** A picture in the conversation: bytes the transcript carries itself, or a file on the machine fetched when it scrolls into view. */
sealed interface ImageRef {
    /** Stable cache key. */
    val key: String

    data class Inline(val mime: String, val b64: String) : ImageRef {
        override val key: String get() = "i:" + b64.length + ":" + b64.hashCode() + ":" + b64.takeLast(16)
    }

    data class File(val path: String) : ImageRef {
        override val key: String get() = "f:$path"
    }
}

object ImageRefs {
    /** Larger than this (as base64 text) is not kept in memory; the bubble shows "image unavailable" instead. */
    const val MAX_INLINE_CHARS = 8_000_000
    /** Files over this many bytes are never fetched. */
    const val MAX_FILE_BYTES = 10 * 1024 * 1024
    const val MAX_PER_ITEM = 6

    private val EXT = Regex("\\.(png|jpe?g|gif|webp|bmp)$", RegexOption.IGNORE_CASE)
    private val PATH = Regex("""(?<![\w./~:-])((?:~|/)[^\s"'<>|`]*\.(?:png|jpe?g|gif|webp|bmp))(?![\w/])""", RegexOption.IGNORE_CASE)

    fun isImagePath(p: String): Boolean = EXT.containsMatchIn(p.trim())

    /** Image file paths written in a user's message (the attach sheet inserts them). Absolute or home-relative only. */
    fun pathsIn(text: String): List<ImageRef.File> = PATH.findAll(text).map { ImageRef.File(it.groupValues[1]) }.distinct().take(MAX_PER_ITEM).toList()

    /** The image a Read-like tool call is about, when it is one. */
    fun fromToolArgs(name: String, args: JsonObject): ImageRef.File? {
        if (!name.equals("Read", true) && !name.equals("read", true) && !name.equals("view", true) && !name.equals("view_image", true) && !name.equals("read_file", true)) return null
        val p = args.str("file_path") ?: args.str("path") ?: return null
        return if (isImagePath(p) && (p.startsWith("/") || p.startsWith("~/"))) ImageRef.File(p.trim()) else null
    }

    /**
     * One image block, in whichever shape the agent writes it: Anthropic (`source.data` + `media_type`), Pi (`data` + `mimeType`),
     * or an OpenAI-style data URI (`image_url`). Null when it carries no usable bytes.
     */
    fun fromBlock(b: JsonObject): ImageRef.Inline? {
        val src = b.o("source")
        val data: String?; val mime: String?
        if (src != null) { data = src.str("data"); mime = src.str("media_type") }
        else if (b.str("data") != null) { data = b.str("data"); mime = b.str("mimeType") ?: b.str("mime_type") }
        else {
            val url = b.str("image_url") ?: b.o("image_url")?.str("url") ?: b.str("url")
            if (url == null || !url.startsWith("data:") || !url.contains(";base64,")) return null
            mime = url.substringAfter("data:").substringBefore(";"); data = url.substringAfter(";base64,")
        }
        if (data.isNullOrBlank() || data.length > MAX_INLINE_CHARS) return null
        val m = mime?.takeIf { it.startsWith("image/") } ?: "image/png"
        return ImageRef.Inline(m, data)
    }

    fun fromBlocks(arr: kotlinx.serialization.json.JsonArray?): List<ImageRef.Inline> =
        arr?.mapNotNull { e -> e.asObj()?.takeIf { it.str("type") in IMAGE_TYPES }?.let(::fromBlock) }?.take(MAX_PER_ITEM).orEmpty()

    private val IMAGE_TYPES = setOf("image", "input_image", "image_url", "output_image")
}
