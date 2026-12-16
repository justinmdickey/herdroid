package dev.dickey.herdroid.ui.terminal.font

import android.content.Context
import android.graphics.Typeface
import android.graphics.fonts.Font
import android.graphics.fonts.FontFamily
import okhttp3.OkHttpClient
import okhttp3.Request
import java.io.File
import java.io.IOException
import java.io.InputStream
import java.security.MessageDigest

/** A font file that arrived wrong: not what the release publishes. */
class FontVerificationFailed(message: String) : IOException(message)

/**
 * The fonts on this phone: the bundled ones, the downloaded ones cached under files/fonts, and the one the user imported.
 * Downloads are written to a temporary file, checked against their sha256 and only then moved into place; a missing or broken
 * file never reaches the terminal, which falls back to the bundled default.
 */
class FontStore(private val dir: File, private val http: OkHttpClient) {
    private fun fileFor(f: FontFile) = File(dir, f.name)

    fun isInstalled(font: TerminalFont): Boolean = when (val s = font.source) {
        is FontSource.Download -> fileFor(s.regular).isFile && fileFor(s.bold).isFile
        is FontSource.Custom -> customFile().isFile
        else -> true
    }

    fun customFile() = File(dir, "custom.ttf")

    /** Fetches both files of [font]. [onProgress] gets 0..1. Throws [FontVerificationFailed] when a file does not match its checksum. */
    fun download(font: TerminalFont, onProgress: (Float) -> Unit = {}) {
        val s = font.source as? FontSource.Download ?: return
        dir.mkdirs()
        val files = listOf(s.regular, s.bold)
        files.forEachIndexed { i, f ->
            if (fileFor(f).isFile && sha256(fileFor(f).inputStream()) == f.sha256) { onProgress((i + 1f) / files.size); return@forEachIndexed }
            val tmp = File(dir, f.name + ".part")
            try {
                http.newCall(Request.Builder().url(f.url).build()).execute().use { r ->
                    if (!r.isSuccessful) throw IOException("The font server answered ${r.code}")
                    val body = r.body ?: throw IOException("Empty answer")
                    val total = body.contentLength()
                    val md = MessageDigest.getInstance("SHA-256")
                    var got = 0L
                    tmp.outputStream().use { out ->
                        body.byteStream().use { inp ->
                            val buf = ByteArray(64 * 1024)
                            while (true) {
                                val n = inp.read(buf); if (n < 0) break
                                out.write(buf, 0, n); md.update(buf, 0, n); got += n
                                if (total > 0) onProgress((i + got.toFloat() / total) / files.size)
                            }
                        }
                    }
                    if (hex(md.digest()) != f.sha256) throw FontVerificationFailed("${font.name} did not match its checksum, so it was not kept")
                }
                if (!tmp.renameTo(fileFor(f))) throw IOException("Could not save the font")
            } finally { tmp.delete() }
        }
        onProgress(1f)
    }

    /** Removes a downloaded font from the phone. */
    fun remove(font: TerminalFont) {
        val s = font.source as? FontSource.Download ?: return
        fileFor(s.regular).delete(); fileFor(s.bold).delete()
    }

    /** Copies an imported .ttf/.otf in as the custom font. Throws when Android cannot read it as a font. */
    fun importCustom(input: InputStream) {
        dir.mkdirs()
        val tmp = File(dir, "custom.part")
        try {
            tmp.outputStream().use { out -> input.use { it.copyTo(out) } }
            val head = tmp.inputStream().use { i -> ByteArray(4).also { i.read(it) } }.toString(Charsets.ISO_8859_1)
            val sfnt = head == "\u0000\u0001\u0000\u0000" || head == "OTTO" || head == "true" || head == "ttcf"
            if (!sfnt || runCatching { Font.Builder(tmp).build() }.isFailure) throw IOException("That file is not a font Android can use")
            if (!tmp.renameTo(customFile())) throw IOException("Could not save the font")
        } finally { tmp.delete() }
    }

    /**
     * The typeface for [font], or the bundled default when its files are missing or unreadable. Always has Symbols Nerd Font Mono and the
     * system monospace behind it, so an icon or a character the font lacks still draws.
     */
    fun typeface(context: Context, font: TerminalFont?, symbols: FontFamily?): Typeface {
        val chosen = runCatching { family(context, font ?: FontCatalog.byId(FontCatalog.DEFAULT_ID)!!) }.getOrNull()
            ?: runCatching { family(context, FontCatalog.byId(FontCatalog.DEFAULT_ID)!!) }.getOrNull()
        return runCatching {
            if (chosen == null) Typeface.CustomFallbackBuilder(symbols ?: return@runCatching Typeface.MONOSPACE).setSystemFallback("monospace").build()
            else Typeface.CustomFallbackBuilder(chosen).apply { symbols?.let { addCustomFallback(it) } }.setSystemFallback("monospace").build()
        }.getOrDefault(Typeface.MONOSPACE)
    }

    private fun family(context: Context, font: TerminalFont): FontFamily? = when (val s = font.source) {
        is FontSource.Bundled -> FontFamily.Builder(Font.Builder(context.assets, s.regular).setWeight(400).build())
            .addFont(Font.Builder(context.assets, s.bold).setWeight(700).build()).build()
        is FontSource.Download -> if (isInstalled(font)) FontFamily.Builder(Font.Builder(fileFor(s.regular)).setWeight(400).build())
            .addFont(Font.Builder(fileFor(s.bold)).setWeight(700).build()).build() else null
        is FontSource.Custom -> if (customFile().isFile) FontFamily.Builder(Font.Builder(customFile()).build()).build() else null
        is FontSource.System -> null
    }

    companion object {
        fun sha256(input: InputStream): String = input.use { i ->
            val md = MessageDigest.getInstance("SHA-256"); val b = ByteArray(64 * 1024)
            while (true) { val n = i.read(b); if (n < 0) break; md.update(b, 0, n) }
            hex(md.digest())
        }
        fun hex(b: ByteArray) = b.joinToString("") { "%02x".format(it) }
    }
}
