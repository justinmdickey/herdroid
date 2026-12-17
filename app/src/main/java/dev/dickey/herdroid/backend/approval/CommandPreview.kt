package dev.dickey.herdroid.backend.approval

/** How a line of a preview is drawn. [Note] is the app's own words about the command ("writes Tax.kt"). */
enum class LineKind { Plain, Note, Add, Remove }

/** One thing the request does, and the lines of the full text it stands for. */
data class Step(val text: String, val lines: IntRange, val kind: LineKind = LineKind.Plain)

data class PreviewLine(val text: String, val kind: LineKind = LineKind.Plain, val mark: Boolean = false)

/** The few lines a card shows, and what it left out in words ("38 more lines"; empty = nothing). */
data class Preview(val lines: List<PreviewLine>, val cut: String)

/** The line of the full text the reason is about: its [index], the words to show ([line]) and the part that matched ([phrase]). */
data class Mark(val index: Int, val line: String, val phrase: String)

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
    private val CAT_TO = Regex("^cat\\s+(>>?)\\s*$PATH\\s*<<-?\\s*\\S+$")
    private val CAT_FROM = Regex("^cat\\s+<<-?\\s*\\S+\\s*(>>?)\\s*$PATH$")
    private val TEE = Regex("^tee\\s+(-a\\s+)?$PATH\\s*(?:>\\s*/dev/null\\s*)?<<-?\\s*\\S+(?:\\s*>\\s*/dev/null)?$")

    class Script(val steps: List<Step>, /** Part of a shown line was left out (a `cd`, a variable). */ val trimmed: Boolean, /** Body lines of heredocs that write a file, and that file. */ val written: Map<Int, String>)

    /** Past the variables, `cd` and `set` that [line] starts with. PATH and the loader's variables change what runs, so they stay. */
    internal fun skipSetup(line: String): String {
        var t = line.trim()
        while (true) {
            val a = ASSIGN.find(t)
            val m = if (a != null && a.groupValues[1].let { it != "PATH" && !it.startsWith("LD_") && !it.startsWith("DYLD_") }) a else CD.find(t) ?: SET.find(t) ?: return t
            if (m.value.isEmpty()) return t
            t = t.substring(m.range.last + 1)
        }
    }

    fun read(command: String): Script {
        val src = command.lines()
        val steps = ArrayList<Step>()
        val written = HashMap<Int, String>()
        var trimmed = false
        var i = 0
        while (i < src.size) {
            val whole = src[i].trim()
            val t = if (steps.isEmpty()) skipSetup(whole) else whole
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

    private fun target(line: String): Pair<String, Boolean>? {
        CAT_TO.find(line)?.let { return it.groupValues[2].trim('\'', '"') to (it.groupValues[1] == ">>") }
        CAT_FROM.find(line)?.let { return it.groupValues[2].trim('\'', '"') to (it.groupValues[1] == ">>") }
        TEE.find(line)?.let { return it.groupValues[2].trim('\'', '"') to it.groupValues[1].isNotEmpty() }
        return null
    }

    /** "app/…/backend/Tax.kt": the start and the last two parts of a long path, so the place stays clear. */
    fun shortPath(p: String, max: Int = 44): String {
        if (p.length <= max) return p
        val parts = p.split('/')
        if (parts.size < 5) return p
        val head = if (parts[0].isEmpty()) "/" + parts[1] else parts[0]
        return head + "/…/" + parts.takeLast(2).joinToString("/")
    }

    fun count(n: Int, what: String) = if (n == 1) "1 $what" else "$n ${what}s"

    /** The first [max] steps, with the [mark]ed line among them, and how many lines of [full] they leave out. */
    fun preview(steps: List<Step>, full: String, max: Int, trimmed: Boolean = false, mark: Mark? = null, risky: Set<Int> = emptySet()): Preview {
        val src = full.lines()
        var shown = steps.take(max)
        val out = ArrayList<PreviewLine>()
        var short = false
        fun clip(t: String, about: Boolean = false): String {
            if (t.length <= LINE_MAX) return t
            short = true
            val hit = if (about && mark != null) t.indexOf(mark.phrase, ignoreCase = true).coerceAtLeast(0) else 0
            val from = (hit - 30).coerceAtLeast(0).let { if (it + LINE_MAX > t.length) (t.length - LINE_MAX).coerceAtLeast(0) else it }
            return (if (from > 0) "…" else "") + t.substring(from, minOf(t.length, from + LINE_MAX)).trim() + (if (from + LINE_MAX < t.length) "…" else "")
        }
        val marked = mark?.let { m -> steps.indexOfFirst { m.index in it.lines && it.kind != LineKind.Note } }
        val covered = HashSet<Int>()
        // Little room: start at the line it asks about. What stands before it is in the count.
        val few = max <= FEW && mark != null
        if (few && marked != null && marked >= 0) shown = steps.drop(marked).take(max)
        else if (marked != null && marked >= shown.size) shown = steps.take((max - 1).coerceAtLeast(0)) + steps[marked]
        fun inFile() { if (mark != null && marked == -1) { out += PreviewLine(clip(mark.line, about = true), mark = true); covered += mark.index } }
        if (few) { inFile(); if (marked == -1) shown = shown.take(max - 1) }
        shown.forEachIndexed { k, s ->
            if (marked != null && marked >= 0 && s === steps[marked] && k > 0 && shown[k - 1] !== steps.getOrNull(marked - 1)) out += PreviewLine("…", LineKind.Note)
            out += PreviewLine(clip(s.text, about = marked != null && marked >= 0 && s === steps[marked]), s.kind, s.kind != LineKind.Note && (marked != null && marked >= 0 && s === steps[marked] || s.lines.first in risky))
            covered += s.lines
        }
        // The line is inside a file the script writes: say it right there.
        if (!few) inFile()
        val more = src.indices.count { src[it].isNotBlank() && it !in covered }
        return Preview(out, when { more > 0 -> count(more, "more line"); short -> "Long line shortened"; trimmed -> "Setup not shown"; else -> "" })
    }
}
