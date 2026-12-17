package dev.dickey.herdroid.backend

import dev.dickey.herdroid.ssh.ShellQuote

enum class FileMark { Changed, New, Deleted, Renamed, Conflict }

/**
 * One file that differs from the last commit, staged or not. [path] and [from] (the old name of a renamed file) start at the top of the
 * repository. [added] and [removed] are null when the lines were not counted (a binary file, a very large one).
 */
data class ChangedFile(
    val path: String,
    val mark: FileMark,
    val from: String? = null,
    val added: Int? = null,
    val removed: Int? = null,
    /** Git does not follow the file yet, so there is no older version. */
    val untracked: Boolean = false,
) {
    /** Another repository inside this one: git lists only its folder. */
    val isFolder: Boolean get() = path.endsWith('/')

    /** False when the name is not valid UTF-8: it cannot be sent back to the machine. */
    val nameReadable: Boolean get() = '\uFFFD' !in path && from?.contains('\uFFFD') != true
}

/** Why there is nothing to show for a folder. */
enum class NoChanges { NoFolder, NoGit, NotARepo, Untrusted, Failed }

sealed interface ChangesResult {
    /** [cut]: there are more files than these. */
    data class Files(val branch: String, val files: List<ChangedFile>, val cut: Boolean = false) : ChangesResult
    data class Nothing(val why: NoChanges) : ChangesResult
}

enum class DiffKind { Same, Added, Removed, Gap, Note }

/** One line of a diff with its line number before and after. A [DiffKind.Gap] starts each changed part; its text is the function git names. */
data class DiffLine(val kind: DiffKind, val text: String, val old: Int? = null, val new: Int? = null)

sealed interface DiffResult {
    /** [cut]: the diff goes on after these lines. No lines = no difference. */
    data class Lines(val lines: List<DiffLine>, val cut: Boolean = false) : DiffResult
    data object Binary : DiffResult
    data object TooLarge : DiffResult
    data object Gone : DiffResult
    data object Folder : DiffResult
    data object BadName : DiffResult
    data object Failed : DiffResult
}

/** The files of a repository that differ from the last commit: the script and its parser. See [SafeGit] for what it never does. */
object ChangesProbe {
    const val MAX_FILES = 500
    /** New files whose lines are counted; each one takes a few small processes on the machine. */
    const val MAX_COUNTED = 50
    private const val COUNT_BYTES = 2_000_000
    private const val PART_BYTES = 200_000
    const val MAX_BYTES = 3 * PART_BYTES + 1_000
    private const val NUMBERS = "=numbers"
    private const val NEW = "=new"
    private const val END = "=end"

    // Git has no line counts for files it does not follow. Only plain files are opened: reading a pipe would wait for ever.
    private val COUNT = "i=0; for f; do i=\$((i+1)); [ \$i -le $MAX_COUNTED ] || exit 255; f=./\$f; [ -f \"\$f\" ] && [ ! -L \"\$f\" ] || continue; " +
        "s=\$(wc -c <\"\$f\" | tr -d ' '); [ -n \"\$s\" ] && [ \"\$s\" -le $COUNT_BYTES ] || continue; h=\$((s<8000?s:8000)); " +
        "[ \$((\$(head -c 8000 \"\$f\" | tr -d '\\000' | wc -c))) -eq \$h ] || continue; " +
        "printf '%s\\t%s\\000' \"\$(awk 'END{print NR}' <\"\$f\")\" \"\${f#./}\"; done"

    private val BODY = "printf 'ok\\000'; " +
        "git \"\$@\" status --porcelain=v1 -b -z --untracked-files=all ${SafeGit.SUBMODULES} | head -c $PART_BYTES; printf '\\000\\000$NUMBERS\\000'; " +
        "git \"\$@\" diff --numstat -z ${SafeGit.DIFF} \"\$base\" -- | head -c $PART_BYTES; printf '\\000\\000$NEW\\000'; " +
        "git \"\$@\" ls-files -z -o --exclude-standard | head -c $PART_BYTES | xargs -0 sh -c ${ShellQuote.single(COUNT)} sh | head -c $PART_BYTES; printf '\\000\\000$END\\000'"

    fun command(dir: String): String = SafeGit.command(BODY, dir)

    fun parse(out: ByteArray): ChangesResult {
        val text = String(out, Charsets.UTF_8)
        val first = text.substringBefore('\u0000')
        stop(first)?.let { return ChangesResult.Nothing(it) }
        // Without the end mark the answer broke off, and a file that is missing must not look unchanged.
        if (first != "ok" || !text.endsWith("\u0000\u0000$END\u0000")) return ChangesResult.Nothing(NoChanges.Failed)
        val body = text.substring(first.length + 1)
        val numbersAt = body.indexOf("\u0000\u0000$NUMBERS\u0000")
        val newAt = body.indexOf("\u0000\u0000$NEW\u0000", numbersAt + 1)
        if (numbersAt < 0 || newAt < 0) return ChangesResult.Nothing(NoChanges.Failed)
        // The parts are split by two NULs: no record is empty, so a file cannot be named like a mark. A whole record ends in NUL. What is left after the last one was cut by the size limit.
        fun records(part: String): List<String> = part.split('\u0000').dropLast(1)
        val status = body.substring(0, numbersAt)
        val numstat = body.substring(numbersAt + NUMBERS.length + 3, newAt)
        val counted = body.substring(newAt + NEW.length + 3, body.length - END.length - 3)

        val st = records(status)
        val branch = st.firstOrNull()?.let(GitProbe::branch) ?: return ChangesResult.Nothing(NoChanges.Failed)
        val numbers = numbers(records(numstat))
        val lines = records(counted).associate { it.substringAfter('\t') to it.substringBefore('\t').trim().toIntOrNull() }

        val files = ArrayList<ChangedFile>()
        var i = 1
        while (i < st.size) {
            val r = st[i++]
            if (r.length < 4) continue
            val xy = r.substring(0, 2)
            val path = r.substring(3)
            val moved = 'R' in xy || 'C' in xy
            val from = if (moved) st.getOrNull(i++) else null
            if (xy == "??") { files += ChangedFile(path, FileMark.New, added = lines[path], removed = lines[path]?.let { 0 }, untracked = true); continue }
            // Git may pair a rename in one list and not in the other: then the old name has its own numbers.
            val n = numbers[path]
            val o = from?.let { numbers[it] }
            val sum = if (n == null && o == null) Pair(0, 0) else Pair(plus(n, o) { it.first }, plus(n, o) { it.second })
            files += ChangedFile(path, mark(xy), from, sum.first, sum.second)
        }
        return ChangesResult.Files(branch, files.sortedBy { it.path }.take(MAX_FILES), cut = files.size > MAX_FILES || !status.endsWith('\u0000'))
    }

    private fun plus(a: Pair<Int?, Int?>?, b: Pair<Int?, Int?>?, of: (Pair<Int?, Int?>) -> Int?): Int? {
        val all = listOfNotNull(a, b).map(of)
        return if (null in all) null else all.filterNotNull().sum()
    }

    private fun mark(xy: String): FileMark = when {
        'U' in xy || xy == "AA" || xy == "DD" -> FileMark.Conflict
        'D' in xy -> FileMark.Deleted
        'R' in xy -> FileMark.Renamed
        'A' in xy || 'C' in xy -> FileMark.New
        else -> FileMark.Changed
    }

    /** `git diff --numstat -z`: "12 TAB 3 TAB path", or for a rename "12 TAB 3 TAB", old name, new name. Binary files have "-". */
    private fun numbers(records: List<String>): Map<String, Pair<Int?, Int?>> = buildMap {
        var i = 0
        while (i < records.size) {
            val p = records[i++].split('\t', limit = 3)
            if (p.size < 3) continue
            val path = p[2].ifEmpty { i += 2; records.getOrNull(i - 1) ?: return@buildMap }
            put(path, Pair(p[0].toIntOrNull(), p[1].toIntOrNull()))
        }
    }

    internal fun stop(word: String): NoChanges? = when (word) {
        "no-folder" -> NoChanges.NoFolder
        "no-git" -> NoChanges.NoGit
        "no-repo" -> NoChanges.NotARepo
        "untrusted" -> NoChanges.Untrusted
        "failed" -> NoChanges.Failed
        else -> null
    }
}

/** The diff of one file against the last commit, staged and unstaged changes together: the script and its parser. */
object DiffProbe {
    private const val PATCH_BYTES = 400_000
    const val MAX_BYTES = PATCH_BYTES + 1_000
    const val MAX_LINES = 4_000
    /** A longer line (a minified file) is cut. */
    const val MAX_CHARS = 1_000

    // Answers "ok", the size of the larger version, then the patch.
    private val BODY = "new=0; old=0; [ -f \"./\$a2\" ] && [ ! -L \"./\$a2\" ] && new=\$(wc -c <\"./\$a2\" | tr -d ' '); new=\${new:-0}; " +
        "if [ \"\$a4\" = new ]; then " +
        "if [ -L \"./\$a2\" ]; then printf 'ok\\000%s\\000@@ -0,0 +1 @@\\n+%s\\n' 0 \"\$(readlink \"./\$a2\")\"; " +
        "elif [ -f \"./\$a2\" ]; then printf 'ok\\000%s\\000' \"\$new\"; git \"\$@\" diff --no-index ${SafeGit.DIFF} -- /dev/null \"./\$a2\" | head -c $PATCH_BYTES; " +
        "else stop gone; fi; exit 0; fi; " +
        "old=\$(git \"\$@\" cat-file -s \"\$base:\${a3:-\$a2}\") || old=0; [ \"\$old\" -le \"\$new\" ] || new=\$old; printf 'ok\\000%s\\000' \"\$new\"; " +
        "if [ -n \"\$a3\" ]; then git \"\$@\" diff ${SafeGit.DIFF} \"\$base\" -- \"\$a3\" \"\$a2\"; else git \"\$@\" diff ${SafeGit.DIFF} \"\$base\" -- \"\$a2\"; fi | head -c $PATCH_BYTES"

    fun command(dir: String, file: ChangedFile): String = SafeGit.command(BODY, dir, file.path, file.from.orEmpty(), if (file.untracked) "new" else "known")

    /** What can be said without asking the machine. */
    fun known(file: ChangedFile): DiffResult? = when {
        !file.nameReadable -> DiffResult.BadName
        file.isFolder -> DiffResult.Folder
        else -> null
    }

    fun parse(out: ByteArray): DiffResult {
        val end = out.indexOf(0)
        if (end < 0) return DiffResult.Failed
        val word = String(out, 0, end, Charsets.UTF_8)
        if (word == "gone") return DiffResult.Gone
        if (word != "ok") return DiffResult.Failed
        var at = end + 1
        while (at < out.size && out[at] != 0.toByte()) at++
        if (at >= out.size) return DiffResult.Failed
        val size = String(out, end + 1, at - end - 1, Charsets.UTF_8).trim().toLongOrNull() ?: 0
        val bytes = out.size - at - 1
        return patch(String(out, at + 1, bytes, Charsets.UTF_8), cut = bytes >= PATCH_BYTES, tooLarge = size > SafeGit.BIG_FILE)
    }

    private val HUNK = Regex("^@@ -(\\d+)(?:,(\\d+))? \\+(\\d+)(?:,(\\d+))? @@ ?(.*)$", RegexOption.DOT_MATCHES_ALL)

    /** Reads a unified diff. Lines inside a part are counted, so nothing a file contains can pass for a header. */
    fun patch(text: String, cut: Boolean = false, tooLarge: Boolean = false): DiffResult {
        val raw = text.split('\n').dropLast(1)   // what follows the last line break is nothing, or a line that was cut
        val out = ArrayList<DiffLine>()
        var old = 0
        var new = 0
        var oldLeft = 0
        var newLeft = 0
        var oldMode: String? = null
        var binary = false
        for (l in raw) {
            if (out.size >= MAX_LINES) return DiffResult.Lines(plain(out), cut = true)
            if (oldLeft > 0 || newLeft > 0) {
                val t = l.drop(1)
                when (l.firstOrNull()) {
                    '+' -> { out += DiffLine(DiffKind.Added, t, new = new++); newLeft-- }
                    '-' -> { out += DiffLine(DiffKind.Removed, t, old = old++); oldLeft-- }
                    '\\' -> out += DiffLine(DiffKind.Note, NO_LINE_END)
                    else -> { out += DiffLine(DiffKind.Same, t, old++, new++); oldLeft--; newLeft-- }
                }
                continue
            }
            val h = HUNK.find(l)
            when {
                h != null -> {
                    val g = h.groupValues
                    old = g[1].toIntOrNull() ?: 0; new = g[3].toIntOrNull() ?: 0
                    oldLeft = if (g[2].isEmpty()) 1 else g[2].toIntOrNull() ?: 0
                    newLeft = if (g[4].isEmpty()) 1 else g[4].toIntOrNull() ?: 0
                    out += DiffLine(DiffKind.Gap, g[5])
                }
                l.startsWith("\\") -> out += DiffLine(DiffKind.Note, NO_LINE_END)
                l.startsWith("old mode ") -> oldMode = l.removePrefix("old mode ")
                l.startsWith("new mode ") -> out += DiffLine(DiffKind.Note, "Permissions: ${oldMode?.takeLast(3)} to ${l.takeLast(3)}")
                l.startsWith("Binary files ") -> binary = true
            }
        }
        return when {
            binary && tooLarge -> DiffResult.TooLarge
            binary -> DiffResult.Binary
            else -> DiffResult.Lines(plain(out), cut)
        }
    }

    private const val NO_LINE_END = "No line break at the end"

    /** Text safe to draw. A Windows line end is dropped when every line has one; when only some do, it is part of what changed. */
    private fun plain(lines: List<DiffLine>): List<DiffLine> {
        val code = lines.filter { it.kind != DiffKind.Gap && it.kind != DiffKind.Note }
        val windows = code.isNotEmpty() && code.all { it.text.endsWith('\r') }
        return lines.map {
            val t = if (windows) it.text.removeSuffix("\r") else it.text
            it.copy(text = Visible.text(if (t.length > MAX_CHARS) t.take(MAX_CHARS) + "…" else t))
        }
    }
}

/**
 * Text from a repository made safe to look at: control characters, and the ones that turn the writing direction or are invisible, are
 * written out as codes. Without it a file can show other code than it holds.
 */
object Visible {
    fun text(s: String): String {
        if (s.none(::hidden)) return s
        return buildString {
            for (c in s) when {
                c == '\t' -> append("    ")
                c == '\n' -> append("\\n")
                c == '\r' -> append("\\r")
                hidden(c) -> append("\\u").append(c.code.toString(16).uppercase().padStart(4, '0'))
                else -> append(c)
            }
        }
    }

    private fun hidden(c: Char): Boolean = c.isISOControl() || c == '\u061C' || c == '\uFEFF' || c in '\u200B'..'\u200F' || c in '\u2028'..'\u202E' || c in '\u2060'..'\u2069'
}
