package dev.dickey.herdroid.backend.approval

/** How a line of a preview is drawn. [Note] is the app's own words about the command ("writes Tax.kt"). */
enum class LineKind { Plain, Note, Add, Remove }

/** One thing the request does, and the lines of the full text it stands for. */
data class Step(val text: String, val lines: IntRange, val kind: LineKind = LineKind.Plain)

data class PreviewLine(val text: String, val kind: LineKind = LineKind.Plain, val mark: Boolean = false)

/** The few lines a card shows, and what it left out in words ("38 more lines"; empty = nothing). */
data class Preview(val lines: List<PreviewLine>, val cut: String)

/** The line of the full text the reason is about: its [index], the words to show ([line]) and the part that matched ([phrase]). [words] is the plain-words risk of a risky line, else empty. */
data class Mark(val index: Int, val line: String, val phrase: String, val words: String = "")

/** Reads a shell script the way a person skims it: past the setup, with a file written from a heredoc as one line. Pure. */
object CommandPreview {
    private const val LINE_MAX = 120
    private const val FEW = 3

    // No $( ), backticks or <( ) in a value that is skipped: those run something.
    private const val VALUE = "(?:'[^']*'|\"[^\"`$]*(?:\\$(?!\\()[^\"`$]*)*\"|[^\\s;&|'\"`$()<>]*(?:\\$(?!\\()[^\\s;&|'\"`$()<>]*)*)"
    private val ASSIGN = Regex("^(?:export\\s+)?([A-Za-z_]\\w*)=$VALUE\\s*(?:;|&&|$)\\s*")
    private val CD = Regex("^cd\\s+(?:--\\s+)?$VALUE\\s*(?:;|&&|$)\\s*")
    private val SET = Regex("^set\\s+[-+][\\w\\s-]*(?:;|&&|$)\\s*")
    private val HEREDOC = Regex("(?<!<)<<(-?)\\s*(['\"\\\\]?)(\\w+)['\"]?(?!<)")
    private const val PATH = "('[^']+'|\"[^\"]+\"|[^\\s;&|<>'\"]+)"
    private const val WORD = "<<-?\\s*(?:'\\w+'|\"\\w+\"|\\\\?\\w+)"   // the end word whole: with more to it the text would end elsewhere
    private val CAT_TO = Regex("^cat\\s+(>>?)\\s*$PATH\\s*$WORD$")
    private val CAT_FROM = Regex("^cat\\s+$WORD\\s*(>>?)\\s*$PATH$")
    private val TEE = Regex("^tee\\s+(-a\\s+)?$PATH\\s*(?:>\\s*/dev/null\\s*)?$WORD(?:\\s*>\\s*/dev/null)?$")

    class Script(val steps: List<Step>, /** Part of a shown line was left out (a `cd`, a variable). */ val trimmed: Boolean, /** Body lines of heredocs that write a file, and that file. */ val written: Map<Int, String>)

    /**
     * Past the variables, `cd` and `set` that [line] starts with. PATH and the loader's variables change what runs, so they stay. With
     * [keep] (a line is risky) so do `cd`, `export` and those variables: they say where and on what it runs.
     */
    internal fun skipSetup(line: String, keep: Set<String>? = null): String {
        var t = line.trim()
        while (true) {
            val a = ASSIGN.find(t)
            val free = a != null && a.groupValues[1].let { it != "PATH" && !it.startsWith("LD_") && !it.startsWith("DYLD_") && (keep == null || it !in keep) } && (keep == null || !t.startsWith("export"))
            val m = if (free) a!! else (if (keep == null) CD.find(t) else null) ?: SET.find(t) ?: return t
            if (m.value.isEmpty()) return t
            t = t.substring(m.range.last + 1)
        }
    }

    private val VAR = Regex("\\$\\{?([A-Za-z_]\\w*)")

    /** [command] with the setup that its [marked] lines depend on. */
    fun readAround(command: String, marked: Set<Int>): Script {
        val l = command.lines()
        val about = l.filterIndexed { i, t -> i in marked || isCd(t.trim()) }
        return read(command, about.flatMap { t -> VAR.findAll(t).map { it.groupValues[1] } }.toSet())
    }

    private fun isCd(t: String) = t == "cd" || t.startsWith("cd ")

    /** The quote that is still open after [line], which began inside [open]. */
    private fun quote(line: String, open: Char?): Char? {
        var q = open; var i = 0
        while (i < line.length) {
            val c = line[i]
            when {
                c == '\\' && q != '\'' -> i++
                q != null -> if (c == q) q = null
                c == '\'' || c == '"' -> q = c
                c == '#' && (i == 0 || line[i - 1].isWhitespace()) -> return null
            }
            i++
        }
        return q
    }

    fun read(command: String, keep: Set<String>? = null): Script {
        val src = command.lines()
        val steps = ArrayList<Step>()
        val written = HashMap<Int, String>()
        var trimmed = false
        var i = 0
        var open: Char? = null
        while (i < src.size) {
            val whole = src[i].trim()
            val inside = open != null
            open = quote(src[i], open)
            // Inside a quote that began on a line above, nothing is a comment or a heredoc: it is all text of that one command.
            if (inside) { if (whole.isNotEmpty()) steps += Step(whole, i..i); i++; continue }
            val t = if (steps.isEmpty()) skipSetup(whole, keep) else whole
            if (t.isEmpty() || t.startsWith("#")) { i++; continue }
            if (t != whole) trimmed = true
            val h = HEREDOC.find(t)
            if (h == null) { steps += Step(t, i..i); i++; continue }
            val end = (i + 1 until src.size).firstOrNull { k -> (if (h.groupValues[1].isEmpty()) src[k].trimEnd() else src[k].trim()) == h.groupValues[3] }
            val last = end ?: src.lastIndex
            val body = i + 1..(if (end == null) last else end - 1)
            val file = target(t)
            if (file != null && end != null) {
                val n = body.count()
                steps += Step((if (file.second) "adds to " else "writes ") + shortPath(file.first) + " · " + count(n, "line"), i..last, LineKind.Note)
                body.forEach { written[it] = file.first.substringAfterLast('/') }
                // An unquoted heredoc still runs what is inside $( ) while it writes.
                if (h.groupValues[2].isEmpty()) body.filter { "$(" in src[it] || '`' in src[it] }.forEach { steps += Step(src[it].trim(), it..it) }
            } else {
                // The body goes to a program (python, ssh, ...): it is what runs.
                steps += Step(t, i..i)
                body.filter { src[it].isNotBlank() }.forEach { steps += Step(src[it].trimEnd(), it..it) }
                if (end != null) steps[steps.lastIndex] = steps.last().let { it.copy(lines = it.lines.first..end) }
            }
            i = last + 1
        }
        if (steps.isEmpty()) src.forEachIndexed { k, l -> if (l.isNotBlank()) steps += Step(l.trim(), k..k) }   // only setup: then that is what it does
        return Script(steps, trimmed, written)
    }

    private fun target(line: String): Pair<String, Boolean>? = written(line)?.takeIf { "$(" !in it.first && '`' !in it.first }   // a path that runs something is shown as it is

    private fun written(line: String): Pair<String, Boolean>? {
        CAT_TO.find(line)?.let { return it.groupValues[2].trim('\'', '"') to (it.groupValues[1] == ">>") }
        CAT_FROM.find(line)?.let { return it.groupValues[2].trim('\'', '"') to (it.groupValues[1] == ">>") }
        TEE.find(line)?.let { return it.groupValues[2].trim('\'', '"') to it.groupValues[1].isNotEmpty() }
        return null
    }

    /** "app/…/backend/Tax.kt": the start and the last two parts of a long path, so the place stays clear. */
    fun shortPath(p: String, max: Int = 44): String {
        if (p.length <= max || "/.." in p || "../" in p || '$' in p || '`' in p) return p   // the middle matters there
        val parts = p.split('/')
        if (parts.size < 5) return p
        val head = if (parts[0].isEmpty()) "/" + parts[1] else parts[0]
        return head + "/…/" + parts.takeLast(2).joinToString("/")
    }

    fun count(n: Int, what: String) = if (n == 1) "1 $what" else "$n ${what}s"

    /** Cut at the end, at a word when one is near enough, and visibly. Never at the start: what runs is read from its beginning. */
    internal fun clipEnd(t: String, max: Int): String {
        if (t.length <= max) return t
        val s = t.take(max)
        val at = s.lastIndexOf(' ').takeIf { it > max / 2 } ?: s.length
        return s.take(at).trimEnd() + "…"
    }

    private const val TITLE_MAX = 80

    /** "Run git branch -D old and 17 more": the marked line, else the first that runs, and how many more there are. */
    fun title(s: Script, full: String, mark: Mark?): String {
        val all = full.lines()
        val nonBlank = all.count { it.isNotBlank() }
        fun restOf(step: Step?) = nonBlank - (step?.lines?.count { all[it].isNotBlank() } ?: 0)
        fun more(n: Int) = if (n > 0) " and $n more" else ""
        val run = s.steps.firstOrNull { it.kind != LineKind.Note && it.lines.first !in s.written && skipSetup(it.text).isNotEmpty() }
        val note = s.steps.firstOrNull { it.kind == LineKind.Note }
        // The first command of its line, cut at the end; with one line only, a chain of its own is counted.
        fun head(line: String, rest: Int) = clipEnd(firstCommand(line), TITLE_MAX) + more(if (nonBlank > 1) rest else chainSize(line) - 1)
        if (mark != null && mark.index !in s.written) return "Run " + head(mark.line, nonBlank - 1)
        if (run != null) return "Run " + head(run.text, restOf(run))
        if (note != null) {
            val n = note.text.substringBefore(" · ")
            return (if (n.startsWith("adds to ")) "Add to " + n.drop(8) else "Write " + n.removePrefix("writes ")) + more(restOf(note))
        }
        return s.steps.firstOrNull()?.let { "Run " + head(it.text, restOf(it)) } ?: "Run a command"
    }

    /** Where the first top-level `&&` of [line] is (outside quotes and brackets), or its end. */
    internal fun chainBreak(line: String): Int {
        var q: Char? = null; var i = 0; var depth = 0
        while (i < line.length) {
            val c = line[i]
            when {
                c == '\\' && q != '\'' -> i++
                q != null -> if (c == q) q = null
                c == '\'' || c == '"' -> q = c
                c == '(' || c == '[' || c == '{' -> depth++
                c == ')' || c == ']' || c == '}' -> depth--
                depth == 0 && c == '&' && i + 1 < line.length && line[i + 1] == '&' -> return i
                depth == 0 && c == '#' && i > 0 && line[i - 1] == ' ' -> return line.length
            }
            i++
        }
        return line.length
    }

    /** "git a && git b" -> "git a": what the card names first. */
    internal fun firstCommand(line: String) = line.substring(0, chainBreak(line)).trim()

    /** How many commands a line chains with top-level `&&`. */
    internal fun chainSize(line: String): Int {
        var n = 1; var t = line.trim()
        while (true) { val b = chainBreak(t); if (b >= t.length) return n; n++; t = t.substring(b + 2).trim() }
    }

    /**
     * The first [max] steps, with the [mark]ed line among them, and how many lines of [full] they leave out. With little room, or
     * [fromMark], it starts at the marked line. The lines of a file that a script writes always count as left out.
     */
    fun preview(steps: List<Step>, full: String, max: Int, trimmed: Boolean = false, mark: Mark? = null, marked: Set<Int> = emptySet(), fromMark: Boolean = false): Preview {
        val src = full.lines()
        val out = ArrayList<PreviewLine>()
        val covered = HashSet<Int>()
        var short = false
        val at = mark?.let { m -> steps.indexOfFirst { if (it.kind == LineKind.Note) m.index == it.lines.first else m.index in it.lines } } ?: -1
        fun line(text: String, kind: LineKind, hit: Boolean) { out += PreviewLine(clipEnd(text, LINE_MAX), kind, hit); if (text.length > LINE_MAX) short = true }
        fun add(s: Step) {
            val hit = at >= 0 && s === steps[at] || s.lines.first in marked
            line(s.text, s.kind, hit)
            if (s.kind == LineKind.Note) { covered += s.lines.first; covered += s.lines.last } else covered += s.lines
        }
        fun inFile() { if (mark != null && at < 0) { line(mark.line, LineKind.Plain, true); covered += mark.index } }
        val cd = if (at > 0) steps.subList(0, at).lastOrNull { isCd(it.text) } else null   // where the marked line runs
        if (mark != null && (fromMark || max <= FEW)) {
            if (at < 0) { inFile(); steps.take(max - 1).forEach(::add) } else {
                add(steps[at])
                if (cd != null) { line("after " + cd.text, LineKind.Note, false); covered += cd.lines }
                steps.drop(at + 1).take((max - out.size).coerceAtLeast(0)).forEach(::add)
            }
        } else {
            if (at < max) steps.take(max).forEach(::add) else {
                val tail = listOfNotNull(cd?.takeIf { c -> steps.take(max - 1).none { it === c } }, steps[at])
                val head = steps.take((max - tail.size).coerceAtLeast(0))
                head.forEach(::add)
                var prev = head.size - 1
                for (s in tail) { val k = steps.indexOfFirst { it === s }; if (k > prev + 1) out += PreviewLine("…", LineKind.Note); add(s); prev = k }
            }
            inFile()
        }
        val more = src.indices.count { src[it].isNotBlank() && it !in covered }
        val unseen = marked.count { it !in covered }
        return Preview(out, when {
            more > 0 -> count(more, "more line") + if (unseen > 0) ", $unseen marked" else ""
            short -> "Long line shortened"
            trimmed -> "Setup not shown"
            else -> ""
        })
    }
}
