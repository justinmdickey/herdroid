package dev.dickey.herdroid.backend

import dev.dickey.herdroid.ssh.ShellQuote

enum class FileKind { Folder, File, Link, /** A pipe, socket or device: never opened. */ Special }

/** One entry of a folder. [size] is null when it is not a file or could not be read; [target] is where a link goes, as the link says it. */
data class FileEntry(val name: String, val kind: FileKind, val size: Long? = null, val target: String? = null)

/** One row of a preview. A long line takes several rows, and only the first has the [number]. The text is safe to draw ([Visible]). */
data class TextRow(val number: Int?, val text: String)

/** Why there is nothing to show for a path. */
enum class NoFile { Gone, Denied, /** Not in the agent's folder. */ Outside, BrokenLink, Special, Binary, /** The name is not valid UTF-8, so it cannot be sent back as it was. */ BadName, TooMany, Failed }

sealed interface FilesResult {
    /** Folders first, then the rest, by name. [cut]: there are more entries than these. */
    data class Folder(val entries: List<FileEntry>, val cut: Boolean = false) : FilesResult

    /** The start of a text file of [size] bytes. [cut]: it goes on after these rows. No rows = an empty file. */
    data class Text(val rows: List<TextRow>, val size: Long, val cut: Boolean = false) : FilesResult
    data class Nothing(val why: NoFile) : FilesResult
}

/**
 * Opens one path under an agent's folder, to look at only: the script and its parser.
 *
 * - **It stays in the folder.** The script goes to where the path really is and compares that place (`pwd -P`) with where the folder really
 *   is, so `..`, a crafted name and a link on the way all end at the same check.
 * - **A link opens only when it leads to a place in the folder.** One that leaves it is refused, not followed after a question: a cloned
 *   repository can hold `notes.txt -> ~/.ssh/id_ed25519`, and a name on a small screen is no place to notice that.
 * - **It reads plain files only.** `head` is the one program that opens a file, after a check that it is a plain one: a pipe would wait for
 *   ever and a device may do something. Somebody who swaps the file between the check and the read can make it read another one; that takes
 *   write access to the folder at that moment. A pipe put there that way is ended by the time limit.
 * - **It ends by itself** after [SECONDS], with `timeout` or without it (macOS, old BusyBox): closing the SSH channel does not end a program.
 * - **It starts only the machine's own programs**, never one that lies in the folder ([SafePath]).
 *
 * The script is constant; folder and path are separate quoted arguments. Nothing is written, and nothing goes to stderr.
 */
object FilesProbe {
    const val MAX_ENTRIES = 500
    /** A folder with more than this is not listed: the shell would hold every name, sorted, before the first one comes out. */
    const val MAX_RAW = 20_000
    const val MAX_TEXT = 256_000
    const val MAX_LINES = 10_000
    /** A longer line goes on in the next row: one huge text (a minified file) would take seconds to lay out. */
    const val MAX_CHARS = 1_000
    private const val MAX_TARGET = 1_000
    /** 500 names and link targets, or the text. An answer above it has no end mark and counts as failed. */
    const val MAX_BYTES = 1_300_000
    /** A little before the app stops waiting (20 s). */
    const val SECONDS = 18

    private const val ALL = "./* ./.[!.]* ./..?*"

    private const val BODY = "exec 2>/dev/null; export LC_ALL=C; unset CDPATH; set +f; " +
        "stop() { printf '%s\\000' \"\$1\"; exit 0; }; " +
        // Where we really are. The x keeps a line break at the end of the name: without it "app<line break>" would pass for "app".
        "where() { w=\$(pwd -P && printf x); case \"\$w\" in /*x) ;; *) stop gone;; esac; w=\${w%?x}; [ \"\$w\" != / ] || w=; }; " +
        "inside() { where; case \"\$w/\" in \"\$top\"/*) ;; *) stop outside;; esac; }; " +
        "r=\$1; case \"\$r\" in '') stop gone;; /*) ;; *) r=./\$r;; esac; " +
        "cd -P -- \"\$r\" >/dev/null || { [ ! -d \"\$r\" ] || stop denied; stop gone; }; where; top=\$w; " +
        "case \"/\$2/\" in //) ;; */../*|*/./*|*//*) stop outside;; esac; " +
        // Goes to the folder that holds the path, and on to where it leads as long as that is a link.
        "n=./\$2; i=0; while :; do d=\${n%/*}; n=./\${n##*/}; " +
        "cd -P -- \"\${d:-/}\" >/dev/null || { [ \$i -eq 0 ] || stop broken; [ ! -d \"\$d\" ] || stop denied; stop gone; }; " +
        "[ -L \"\$n\" ] || break; i=\$((i+1)); [ \$i -le 20 ] || stop broken; " +
        "to=\$(readlink \"\$n\" && printf x); to=\${to%?x}; case \"\$to\" in '') stop broken;; /*) n=\$to;; *) n=./\$to;; esac; done; " +
        "if stat -c %s . >/dev/null; then so=-c; sf=%s; else so=-f; sf=%z; fi; " +
        // A folder: its folders, then the rest, then the sizes of the files, one a line in the same order.
        "if [ -d \"\$n\" ]; then cd -P -- \"\$n\" >/dev/null || stop denied; inside; [ -r . ] || stop denied; " +
        // Counted first, and no further than the limit. A Mac's find reads the whole folder before it prints, but there the folder's link count is the answer.
        "l=; [ \$so = -c ] || l=\$(stat -f %l .); [ \"\${l:-0}\" -le ${MAX_RAW + 2} ] || stop many; " +
        "[ \$((\$(find . -maxdepth 1 -print0 | tr '\\n\\000' '?\\n' | head -n ${MAX_RAW + 2} | wc -l))) -le ${MAX_RAW + 1} ] || stop many; " +
        // Only the root's own .git is left out: deeper down it is a file like any other.
        "git=; [ \"\$w\" != \"\$top\" ] || git=./.git; printf 'dir\\000'; c=0; more=0; " +
        "for f in $ALL; do [ -d \"\$f\" ] && [ ! -L \"\$f\" ] && [ \"\$f\" != \"\$git\" ] || continue; " +
        "c=\$((c+1)); [ \$c -le $MAX_ENTRIES ] || { more=1; break; }; printf 'd%s\\000' \"\${f#./}\"; done; " +
        "set --; [ \$more = 1 ] || for f in $ALL; do { [ -e \"\$f\" ] || [ -L \"\$f\" ]; } && [ \"\$f\" != \"\$git\" ] || continue; " +
        "if [ -L \"\$f\" ]; then k=l; elif [ -d \"\$f\" ]; then continue; elif [ -f \"\$f\" ]; then k=f; else k=o; fi; " +
        "c=\$((c+1)); [ \$c -le $MAX_ENTRIES ] || { more=1; break; }; printf '%s%s\\000' \$k \"\${f#./}\"; " +
        "case \$k in l) readlink \"\$f\" | head -c $MAX_TARGET; printf '\\000';; f) set -- \"\$@\" \"\$f\";; esac; done; " +
        // A file that went meanwhile has no line: then one by one, so that no size lands at another name.
        "if [ \$# -gt 0 ]; then s=\$(stat \$so \$sf \"\$@\"); [ \$((\$(printf '%s\\n' \"\$s\" | wc -l))) -eq \$# ] || s=\$(for f do stat \$so \$sf \"\$f\" || echo x; done); printf 's%s\\000' \"\$s\"; fi; " +
        "printf '=%s\\000' \$more; exit 0; fi; " +
        // A file. The read can be ended while it waits, whatever kills this shell.
        "if [ -f \"\$n\" ]; then inside; [ -r \"\$n\" ] || stop denied; printf 'file\\000%s\\000' \"\$(stat \$so \$sf \"\$n\")\"; " +
        "p=; trap 'kill \$p; exit 1' TERM; head -c ${MAX_TEXT + 1} \"\$n\" & p=\$!; wait \$p; printf '\\000=rc%s' \$?; exit 0; fi; " +
        "if [ -e \"\$n\" ]; then inside; stop special; fi; [ \$i -eq 0 ] || stop broken; stop gone"

    /** Runs its first argument as a script with the other ones, and ends it after a time. */
    private fun limited(seconds: Int): String = "exec 2>/dev/null; ${SafePath.SET}b=\$1; shift; " +
        "if timeout 5 true; then timeout $seconds sh -c \"\$b\" sh \"\$@\"; exit 0; fi; " +
        "sh -c \"\$b\" sh \"\$@\" & p=\$!; ( trap 'kill \$s; exit' TERM; sleep $seconds & s=\$!; wait \$s; kill \$p ) >/dev/null 2>&1 & w=\$!; wait \$p; kill \$w; exit 0"

    /** Opens [path], which starts at [dir] and has "/" between its names; "" is [dir] itself. Ask [known] first. */
    fun command(dir: String, path: String, seconds: Int = SECONDS): String =
        "sh -c " + ShellQuote.single(limited(seconds)) + " sh " + listOf(BODY, dir, path).joinToString(" ") { ShellQuote.single(it) }

    /** What can be said without asking the machine. */
    fun known(path: String): FilesResult? = when {
        path.isEmpty() -> null
        // The first is what a byte that is not UTF-8 turns into.
        '\uFFFD' in path || '\u0000' in path -> FilesResult.Nothing(NoFile.BadName)
        path.split('/').any { it.isEmpty() || it == "." || it == ".." } -> FilesResult.Nothing(NoFile.Outside)
        else -> null
    }

    fun parse(out: ByteArray): FilesResult {
        val end = out.indexOf(0)
        if (end < 0) return FAILED
        return when (String(out, 0, end, Charsets.UTF_8)) {
            "dir" -> folder(String(out, end + 1, out.size - end - 1, Charsets.ISO_8859_1))
            "file" -> file(out, end + 1)
            "gone" -> FilesResult.Nothing(NoFile.Gone)
            "denied" -> FilesResult.Nothing(NoFile.Denied)
            "outside" -> FilesResult.Nothing(NoFile.Outside)
            "broken" -> FilesResult.Nothing(NoFile.BrokenLink)
            "many" -> FilesResult.Nothing(NoFile.TooMany)
            "special" -> FilesResult.Nothing(NoFile.Special)
            else -> FAILED
        }
    }

    private val FAILED = FilesResult.Nothing(NoFile.Failed)

    /** [bytes] has one character for each byte, so that two names which are not UTF-8 stay two names. */
    private fun folder(bytes: String): FilesResult {
        fun utf8(s: String) = String(s.toByteArray(Charsets.ISO_8859_1), Charsets.UTF_8)
        val r = bytes.split('\u0000').dropLast(1)
        // Without the end mark the answer broke off, and a short list must not look like the whole one.
        val cut = when (r.lastOrNull()) { "=0" -> false; "=1" -> true; else -> return FAILED }
        val got = ArrayList<FileEntry>()
        val names = ArrayList<String>()
        var sizes = emptyList<String>()
        var i = 0
        while (i < r.size - 1) {
            val rec = r[i++]
            val raw = rec.drop(1)
            val name = utf8(raw)
            if (rec.firstOrNull() != 's') names += raw
            when (rec.firstOrNull()) {
                'd' -> got += FileEntry(name, FileKind.Folder)
                'f' -> got += FileEntry(name, FileKind.File)
                'o' -> got += FileEntry(name, FileKind.Special)
                'l' -> {
                    val to = utf8(r.getOrNull(i++).orEmpty())   // ends with a line break unless it was cut
                    got += FileEntry(name, FileKind.Link, target = if (to.isEmpty()) null else if (to.endsWith('\n')) to.dropLast(1) else "$to…")
                }
                's' -> sizes = name.split('\n')
                else -> return FAILED
            }
        }
        var file = 0
        val sized = got.map { if (it.kind == FileKind.File) it.copy(size = sizes.getOrNull(file++)?.trim()?.toLongOrNull()) else it }
        // An entry that turned from a folder into a file while it was read came twice.
        val once = HashSet<String>()
        return FilesResult.Folder(sorted(sized.filterIndexed { at, _ -> once.add(names[at]) }), cut)
    }

    /** Folders first, then by name as people sort. */
    fun sorted(entries: List<FileEntry>): List<FileEntry> =
        entries.sortedWith(compareBy({ it.kind != FileKind.Folder }, { it.name.lowercase() }, { it.name }))

    private val END = Regex("\u0000=rc(\\d+)$")

    private fun file(out: ByteArray, from: Int): FilesResult {
        var at = from
        while (at < out.size && out[at] != 0.toByte()) at++
        if (at >= out.size) return FAILED
        val size = String(out, from, at - from, Charsets.UTF_8).trim().toLongOrNull() ?: 0
        val start = at + 1
        // Only the mark at the very end counts: the file may hold one too.
        val tail = String(out, maxOf(start, out.size - 8), out.size - maxOf(start, out.size - 8), Charsets.ISO_8859_1)
        val mark = END.find(tail) ?: return FAILED
        if (mark.groupValues[1] != "0") return FAILED
        return text(out.copyOfRange(start, out.size - mark.value.length), size)
    }

    /** The preview of a file that starts with [bytes]; more than [MAX_TEXT] of them means that it goes on. */
    fun text(bytes: ByteArray, size: Long): FilesResult {
        if (bytes.contains(0)) return FilesResult.Nothing(NoFile.Binary)
        var cut = bytes.size > MAX_TEXT
        val text = String(bytes, 0, if (cut) whole(bytes, MAX_TEXT) else bytes.size, Charsets.UTF_8)
        // Some stray bytes are an old encoding or a coloured log. Many are not text.
        if (text.count { it == '\uFFFD' || it < ' ' && it !in "\t\n\r\u000C\u001B" } * 10 > text.length) return FilesResult.Nothing(NoFile.Binary)
        val lines = text.split('\n', limit = MAX_LINES + 1).toMutableList()
        if (lines.size > MAX_LINES) { if (lines.removeAt(MAX_LINES).isNotEmpty()) cut = true } else if (lines.last().isEmpty()) lines.removeAt(lines.lastIndex)
        // A Windows line end is dropped when every line has one; the last line may have none, or be cut before it.
        val ended = if (text.endsWith('\n')) lines else lines.dropLast(1)
        val windows = ended.isNotEmpty() && ended.all { it.endsWith('\r') }
        val rows = ArrayList<TextRow>()
        lines.forEachIndexed { i, l -> rows(i + 1, Visible.text(if (windows) l.removeSuffix("\r") else l), rows) }
        return FilesResult.Text(rows, maxOf(size, bytes.size.toLong()), cut)
    }

    private fun rows(number: Int, line: String, to: MutableList<TextRow>) {
        var at = 0
        do {
            var end = minOf(at + MAX_CHARS, line.length)
            if (end < line.length && line[end - 1].isHighSurrogate()) end--
            to += TextRow(number.takeIf { at == 0 }, line.substring(at, end))
            at = end
        } while (at < line.length)
    }

    /** [max], or a little less when that would end inside a character. */
    private fun whole(bytes: ByteArray, max: Int): Int {
        var lead = max - 1
        while (lead > max - 4 && bytes[lead].toInt() and 0xC0 == 0x80) lead--
        val b = bytes[lead].toInt() and 0xFF
        val length = when { b >= 0xF0 -> 4; b >= 0xE0 -> 3; b >= 0xC0 -> 2; else -> 1 }
        return if (lead + length > max) lead else max
    }
}
