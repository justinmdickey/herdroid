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

data class LastCommit(val id: String, val atMs: Long)

/** Why there is nothing to show for a folder. */
enum class NoChanges { NoFolder, NoGit, NotARepo, Untrusted, Failed }

sealed interface ChangesResult {
    /**
     * [cut]: there are more files than these. What the list cannot show: [hidden] files git was told not to report (at most
     * [ChangesProbe.MAX_HIDDEN] are counted, null = the counting failed) and [inner] repositories inside this one. [commit] is the one the
     * files are compared with: what was committed since is in no list.
     */
    data class Files(
        val branch: String, val files: List<ChangedFile>, val cut: Boolean = false, val hidden: Int? = 0, val inner: Int = 0, val commit: LastCommit? = null,
    ) : ChangesResult
    data class Nothing(val why: NoChanges) : ChangesResult
}

enum class DiffKind { Same, Added, Removed, Gap, Note }

/** One line of a diff with its line number before and after. A [DiffKind.Gap] starts each changed part; its text is the function git names. */
data class DiffLine(val kind: DiffKind, val text: String, val old: Int? = null, val new: Int? = null)

sealed interface DiffResult {
    /** [cut]: the diff goes on after these lines. No lines = git finished and found the same text (a renamed file). */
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
    const val MAX_HIDDEN = 1_000
    private const val COUNT_BYTES = 2_000_000
    private const val PART_BYTES = 200_000
    const val MAX_BYTES = 3 * PART_BYTES + 2_000
    private const val NUMBERS = "=numbers"
    private const val NEW = "=new"
    private const val MORE = "=more"
    private const val END = "=end"
    /** Comes after the output of a git call, with how it ended. Missing = the output was cut by the size limit. */
    private const val CODE = "=rc"
    private const val SAY_CODE = "printf '\\000$CODE%s\\000' \$?"

    // Git has no line counts for files it does not follow. Only plain files are opened: reading a pipe would wait for ever.
    private val COUNT = "i=0; for f; do i=\$((i+1)); [ \$i -le $MAX_COUNTED ] || exit 255; f=./\$f; [ -f \"\$f\" ] && [ ! -L \"\$f\" ] || continue; " +
        "s=\$(wc -c <\"\$f\" | tr -d ' '); [ -n \"\$s\" ] && [ \"\$s\" -le $COUNT_BYTES ] || continue; h=\$((s<8000?s:8000)); " +
        "[ \$((\$(head -c 8000 \"\$f\" | tr -d '\\000' | wc -c))) -eq \$h ] || continue; " +
        "printf '%s\\t%s\\000' \"\$(awk 'END{print NR}' <\"\$f\")\" \"\${f#./}\"; done"

    // How many names came in, or x when git failed. The last one is git's own end.
    private const val HOW_MANY = "head -n ${MAX_HIDDEN + 2} | awk '{ l=\$0; if (l != \"\") n++ } END { if (l == \"${CODE}0\") print n-1; else if (n > $MAX_HIDDEN) print n; else print \"x\" }'"
    private const val LINES = "tr '\\n\\000' '?\\n'"

    // Files with a mark in the index that says "do not look" (S is normal where a sparse checkout leaves files out), and new files that are
    // ignored by a list no one sees: it is not a file of the repository. .gitignore is one, and the user's own list is the user's.
    private val HIDDEN = "skip=S; [ \"\$(git \"\$@\" config --bool core.sparseCheckout)\" != true ] || skip=; " +
        "marked=\$({ g \"\$@\" ls-files -v -z; $SAY_CODE; } | $LINES | grep -E \"^([a-z\$skip] |$CODE)\" | $HOW_MANY); " +
        "x=\$(git \"\$@\" rev-parse --git-path info/exclude); e=\$(git \"\$@\" config --local --path core.excludesFile); " +
        "ignored=\$({ set -- \"\$@\" ls-files -z -o -i; any=; for f in \"\$x\" \"\$e\"; do [ -f \"\$f\" ] && grep -q '^[^#]' \"\$f\" || continue; any=1; set -- \"\$@\" --exclude-from=\"\$f\"; done; " +
        "[ -z \"\$any\" ] || g \"\$@\"; $SAY_CODE; } | $LINES | $HOW_MANY); "

    // Repositories inside this one that are checked out.
    private val INNER = "inner=\$(g \"\$@\" ls-files -s -z | $LINES | awk -F '\\t' '/^160000 / { print \$2 }' | while IFS= read -r p; do [ ! -e \"./\$p/.git\" ] || echo; done | wc -l); "

    private val BODY = "printf 'ok\\000'; " +
        "{ g \"\$@\" status --porcelain=v1 -b -z --no-ahead-behind --untracked-files=all ${SafeGit.SUBMODULES}; $SAY_CODE; } | head -c $PART_BYTES; printf '\\000\\000$NUMBERS\\000'; " +
        "{ g \"\$@\" diff --numstat -z ${SafeGit.DIFF} \"\$base\" --; $SAY_CODE; } | head -c $PART_BYTES; printf '\\000\\000$NEW\\000'; " +
        "g \"\$@\" ls-files -z -o --exclude-standard | head -c $PART_BYTES | xargs -0 sh -c ${ShellQuote.single(COUNT)} sh | head -c $PART_BYTES; printf '\\000\\000$MORE\\000'; " +
        HIDDEN + INNER +
        "printf '%s\\000%s\\000%s\\000%s\\000' \"\$marked\" \"\$ignored\" \"\$inner\" \"\$(g \"\$@\" rev-list --timestamp -1 \"\$base\")\"; printf '\\000\\000$END\\000'"

    fun command(dir: String, seconds: Int = SafeGit.SECONDS): String = SafeGit.command(BODY, dir, seconds = seconds)

    /** The records of one git call, each ended by a NUL, and how git ended: 0 is good, null = the size limit cut it. */
    private class Part(text: String) {
        private val codeAt = if (text.endsWith('\u0000')) text.lastIndexOf("\u0000$CODE", text.length - 2) else -1
        val code: Int? = if (codeAt < 0) null else text.substring(codeAt + 1 + CODE.length, text.length - 1).toIntOrNull()
        val records: List<String> = (if (code == null) text else text.substring(0, codeAt)).split('\u0000').dropLast(1)
    }

    fun parse(out: ByteArray): ChangesResult {
        val text = String(out, Charsets.UTF_8)
        val first = text.substringBefore('\u0000')
        stop(first)?.let { return ChangesResult.Nothing(it) }
        // Without the end mark the answer broke off, and a file that is missing must not look unchanged.
        if (first != "ok" || !text.endsWith("\u0000\u0000$END\u0000")) return ChangesResult.Nothing(NoChanges.Failed)
        val body = text.substring(first.length + 1)
        val numbersAt = body.indexOf("\u0000\u0000$NUMBERS\u0000")
        val newAt = body.indexOf("\u0000\u0000$NEW\u0000", numbersAt + 1)
        val moreAt = body.indexOf("\u0000\u0000$MORE\u0000", newAt + 1)
        if (numbersAt < 0 || newAt < 0 || moreAt < 0) return ChangesResult.Nothing(NoChanges.Failed)
        // The parts are split by two NULs: no record is empty, so a file cannot be named like a mark.
        val status = Part(body.substring(0, numbersAt))
        val numstat = Part(body.substring(numbersAt + NUMBERS.length + 3, newAt))
        val counted = body.substring(newAt + NEW.length + 3, moreAt).split('\u0000').dropLast(1)
        val more = body.substring(moreAt + MORE.length + 3).split('\u0000')
        // A list git did not finish must not look like a short one, or like no changes.
        if (status.code != null && status.code != 0) return ChangesResult.Nothing(NoChanges.Failed)

        val st = status.records
        val branch = st.firstOrNull()?.let(GitProbe::branch) ?: return ChangesResult.Nothing(NoChanges.Failed)
        val numbers = numbers(numstat.records)
        val lines = counted.associate { it.substringAfter('\t') to it.substringBefore('\t').trim().toIntOrNull() }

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
            val sum = if (n == null && o == null) (if (numstat.code == 0) Pair(0, 0) else Pair(null, null)) else Pair(plus(n, o) { it.first }, plus(n, o) { it.second })
            files += ChangedFile(path, mark(xy), from, sum.first, sum.second)
        }
        // New files are easily made by the thousand: they are the ones that go when there are too many.
        val shown = if (files.size > MAX_FILES) files.sortedWith(compareBy({ it.untracked }, { it.path })).take(MAX_FILES) else files
        val marked = more.getOrNull(0)?.trim()?.toIntOrNull()
        val ignored = more.getOrNull(1)?.trim()?.toIntOrNull()
        return ChangesResult.Files(
            branch, shown.sortedBy { it.path }, cut = files.size > MAX_FILES || status.code == null,
            hidden = if (marked == null || ignored == null) null else minOf(marked + ignored, MAX_HIDDEN),
            inner = more.getOrNull(2)?.trim()?.toIntOrNull() ?: 0,
            commit = more.getOrNull(3)?.let(::commit),
        )
    }

    /** "1700000000 1a2b3c...": when it was made and its id. Null when there is no commit. */
    private fun commit(line: String): LastCommit? {
        val (at, id) = line.trim().split(' ').takeIf { it.size == 2 } ?: return null
        return at.toLongOrNull()?.let { LastCommit(id.take(7), it * 1000) }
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
            if (path !in this) put(path, Pair(p[0].toIntOrNull(), p[1].toIntOrNull()))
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

    private const val CODE = "\u0000=rc"

    // Answers "ok", the size of the larger version, the patch, then how git ended. "--text" shows a file that git was told (in a place nobody
    // sees) not to show; a file with a NUL at its start is not text, and a very large one is left to git, which does not load it.
    private val BODY = "nuls() { head -c 8000 | tr -dc '\\000' | wc -c; }; size() { printf 'ok\\000%s\\000' \"\$1\"; }; text=--text; " +
        "new=0; old=0; if [ -f \"./\$a2\" ] && [ ! -L \"./\$a2\" ]; then new=\$(wc -c <\"./\$a2\" | tr -d ' '); [ \$((\$(nuls <\"./\$a2\"))) -eq 0 ] || text=; fi; new=\${new:-0}; " +
        "if [ \"\$a4\" = new ]; then [ \"\$new\" -le ${SafeGit.BIG_FILE} ] || text=; " +
        // A link is written out here: git follows one to a folder. Its target may hold line breaks.
        "if [ -L \"./\$a2\" ]; then size 0; to=\$(readlink \"./\$a2\"); printf 'new file mode 120000\\n@@ -0,0 +1,%s @@\\n' \$((\$(printf '%s\\n' \"\$to\" | wc -l))); printf '%s\\n' \"\$to\" | sed 's/^/+/'; printf '\\000=rc0'; " +
        // Here git ends with 1 when the files differ, but also when one is missing.
        "elif [ -f \"./\$a2\" ]; then size \"\$new\"; { g \"\$@\" diff --no-index ${SafeGit.PATCH} \$text -- /dev/null \"./\$a2\"; r=\$?; [ \$r -ne 1 ] || [ ! -f \"./\$a2\" ] || r=0; printf '\\000=rc%s' \$r; } | head -c $PATCH_BYTES; " +
        "else stop gone; fi; exit 0; fi; " +
        "was=\"\$base:\${a3:-\$a2}\"; old=\$(g \"\$@\" cat-file -s \"\$was\") || old=0; [ \"\$old\" -le \"\$new\" ] || new=\$old; size \"\$new\"; " +
        "if [ \"\$new\" -gt ${SafeGit.BIG_FILE} ] || [ \$((\$(g \"\$@\" cat-file blob \"\$was\" | nuls))) -ne 0 ]; then text=; fi; " +
        "{ if [ -n \"\$a3\" ]; then g \"\$@\" diff ${SafeGit.PATCH} \$text \"\$base\" -- \"\$a3\" \"\$a2\"; else g \"\$@\" diff ${SafeGit.PATCH} \$text \"\$base\" -- \"\$a2\"; fi; printf '\\000=rc%s' \$?; } | head -c $PATCH_BYTES"

    fun command(dir: String, file: ChangedFile, seconds: Int = SafeGit.SECONDS): String =
        SafeGit.command(BODY, dir, file.path, file.from.orEmpty(), if (file.untracked) "new" else "known", seconds = seconds)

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
        val text = String(out, at + 1, bytes, Charsets.UTF_8)
        // Only the mark at the very end counts: the file may hold one too. A full answer has none when git had more to say.
        val codeAt = text.lastIndexOf(CODE)
        val code = if (codeAt < 0) null else text.substring(codeAt + CODE.length).toIntOrNull()
        if (code == null && bytes < PATCH_BYTES || code != null && code != 0) return DiffResult.Failed
        return patch(if (code == null) text else text.substring(0, codeAt), cut = code == null, tooLarge = size > SafeGit.BIG_FILE)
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
        var deleted: String? = null
        var whole = false   // the file was made or deleted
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
                l.startsWith("deleted file mode ") -> {
                    deleted = kind(l); whole = true
                    if (deleted == LINK) out += DiffLine(DiffKind.Note, IS_LINK)
                }
                l.startsWith("new file mode ") -> {
                    val runs = l.endsWith("755")
                    val now = kind(l); whole = true
                    when {
                        deleted != null -> out += DiffLine(DiffKind.Note, "Now a $now${if (runs) " that can be run" else ""}, was a $deleted")
                        now == LINK -> out += DiffLine(DiffKind.Note, IS_LINK)
                        now == REPOSITORY -> out += DiffLine(DiffKind.Note, IS_REPOSITORY)
                        runs -> out += DiffLine(DiffKind.Note, "New file, can be run")
                    }
                }
                l.startsWith("index ") -> when (kind(l)) {
                    LINK -> out += DiffLine(DiffKind.Note, IS_LINK)
                    REPOSITORY -> out += DiffLine(DiffKind.Note, IS_REPOSITORY)
                }
                l.startsWith("Binary files ") -> binary = true
            }
        }
        return when {
            binary && tooLarge -> DiffResult.TooLarge
            binary -> DiffResult.Binary
            whole && out.isEmpty() && !cut -> DiffResult.Lines(listOf(DiffLine(DiffKind.Note, "Empty file")))
            else -> DiffResult.Lines(plain(out), cut)
        }
    }

    private const val LINK = "link"
    private const val REPOSITORY = "repository"
    private const val IS_LINK = "A link, not a file"
    private const val IS_REPOSITORY = "Its own repository, not checked"

    /** What a header line that ends in a git mode is about. */
    private fun kind(line: String): String = when (line.takeLast(7)) { " 120000" -> LINK; " 160000" -> REPOSITORY; else -> "file" }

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
    /** Invisible, although Unicode files them under letters, accents or symbols: fillers, joiners, the empty Braille cell. */
    private val BLANK = setOf(0x034F, 0x115F, 0x1160, 0x17B4, 0x17B5, 0x2800, 0x3164, 0xFFA0)

    fun text(s: String): String {
        if (s.all { it in ' '..'~' }) return s
        return buildString {
            var i = 0
            var before = 0
            while (i < s.length) {
                val c = s.codePointAt(i)
                when {
                    c == '\t'.code -> append("    ")
                    c == '\n'.code -> append("\\n")
                    c == '\r'.code -> append("\\r")
                    !hidden(c, before) -> appendCodePoint(c)
                    c > 0xFFFF -> append("\\u{").append(c.toString(16).uppercase()).append('}')
                    else -> append("\\u").append(c.toString(16).uppercase().padStart(4, '0'))
                }
                i += Character.charCount(c)
                before = c
            }
        }
    }

    private fun hidden(c: Int, before: Int): Boolean = when (Character.getType(c).toByte()) {
        Character.CONTROL, Character.FORMAT, Character.LINE_SEPARATOR, Character.PARAGRAPH_SEPARATOR, Character.SURROGATE, Character.PRIVATE_USE, Character.UNASSIGNED -> true
        else -> c in BLANK || c in 0xE0100..0xE01EF || c in 0x180B..0x180F ||
            // The mark that picks the look of a symbol belongs after one, as in most emoji. Anywhere else it is a hidden character.
            c in 0xFE00..0xFE0F && Character.getType(before).toByte() != Character.OTHER_SYMBOL
    }
}
