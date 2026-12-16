package dev.dickey.herdroid.attach

/**
 * Pure helpers for "attach a photo or file": where it lands on the machine and how its path goes into the message.
 * Nothing is sent to the agent by this; the path is only added to the draft.
 */
object Attachment {
    /** Folder under the machine user's home that holds uploads. Created on first use. */
    const val DIR = ".cache/herdroid/attachments"

    /**
     * A safe file name for the remote side: no folders, no spaces or shell characters (the path is typed into a prompt), the
     * extension kept, a timestamp in front so two "image.jpg" never collide.
     */
    fun remoteName(displayName: String?, nowMs: Long, mime: String? = null): String {
        val base = (displayName ?: "").substringAfterLast('/').substringAfterLast('\\').trim()
        val dot = base.lastIndexOf('.')
        val stem = (if (dot > 0) base.substring(0, dot) else base).map { if (it.isLetterOrDigit() || it == '-' || it == '_') it else '-' }
            .joinToString("").trim('-').replace(Regex("-{2,}"), "-").take(40).ifEmpty { "file" }
        val ext = (if (dot > 0) base.substring(dot + 1) else "").filter { it.isLetterOrDigit() }.take(8).lowercase()
            .ifEmpty { extFor(mime) }
        val stamp = java.text.SimpleDateFormat("yyyyMMdd-HHmmss", java.util.Locale.US).apply { timeZone = java.util.TimeZone.getTimeZone("UTC") }.format(java.util.Date(nowMs))
        return "$stamp-$stem" + if (ext.isNotEmpty()) ".$ext" else ""
    }

    private fun extFor(mime: String?): String = when (mime?.lowercase()) {
        "image/jpeg" -> "jpg"; "image/png" -> "png"; "image/webp" -> "webp"; "image/gif" -> "gif"; "application/pdf" -> "pdf"; "text/plain" -> "txt"
        else -> ""
    }

    /** The draft with [path] added: on its own after a space or line break, never glued to the last word. */
    fun insertPath(draft: String, path: String): String = when {
        draft.isEmpty() -> path
        draft.endsWith(" ") || draft.endsWith("\n") -> draft + path
        else -> "$draft $path"
    }

    /** The upload's failure in plain words. */
    fun describe(e: Throwable): String = when {
        e is dev.dickey.herdroid.backend.Unsupported -> e.message ?: "This machine does not accept files."
        e is dev.dickey.herdroid.backend.LinkLost -> "Connection lost. Try again."
        (e.message ?: "").contains("Permission denied", true) -> "The machine refused the file (no permission to write there)."
        (e.message ?: "").contains("No space", true) -> "The machine is out of disk space."
        else -> "Could not upload the file: " + (e.message ?: "unknown error")
    }
}

/** Percentage 0..100 of [sent] bytes out of [total]; null while the size is unknown. */
fun uploadPercent(sent: Long, total: Long): Int? = if (total <= 0) null else ((sent * 100) / total).toInt().coerceIn(0, 100)
