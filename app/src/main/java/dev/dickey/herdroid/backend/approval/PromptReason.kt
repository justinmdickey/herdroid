package dev.dickey.herdroid.backend.approval

/** Why a prompt asks at all (a hook, a rule, a folder), in few words, and which line of the command that is about. Pure. */
object PromptReason {
    private const val MAX = 200
    private val START = Regex(
        "(?i)^hook \\S+|^permission rule |^ask rule |^reason:|\\brequires (confirmation|approval|permission)\\b|^claude requested permissions? |^(this )?(command|path|script) .*(contains|includes|requires|outside|could|may)|" +
            "^contains |\\boutside (of )?(the |your |its |allowed |current )*(working|workspace|project|director|folder)|^unhandled |\\bsuspicious\\b|\\bdangerous\\b",
    )
    private val SURE = Regex("^(Hook |Permission rule |Reason:)")
    /** Lines a dialog adds by itself that are no reason. */
    private val FILLER = Regex("(?i)^claude wants to |^(…|\\.\\.\\.|\\+\\d+ )|\\(ctrl\\+|^description:")
    private val HOOK = Regex("(?i)^hook \\S+?(?:\\s+\\[[^]]*])?:?\\s+requires (?:confirmation|approval|permission)(?: for this \\w+)?\\s*[:.]?\\s*(.*)$")
    private val RULE = Regex("(?i)^(?:permission|ask) rule (.+?) requires (?:confirmation|approval|permission)\\b.*$")
    private val MUST = Regex("(?i)^(the )?(user|you) (must|needs? to|should) (confirm|approve)\\.$|^please confirm\\.$")
    /** A bracketed list of the patterns a hook knows: "(force push / reset --hard / branch -D)". It is the hook's own notes, not the reason. */
    private val LIST = Regex("\\((?:[^()]*\\/[^()]*)\\)")

    internal fun starts(line: String) = START.containsMatchIn(line.trim())

    /**
     * The reason in a dialog's [body], as it stands there; empty when there is none. [own] says whether a line belongs to the request
     * itself (the command, its description).
     */
    fun find(body: List<String>, own: ((String) -> Boolean)?): String {
        if (own == null) {
            // Nothing tells the request from what is said about it: only the dialog's own openings count, at the start of a paragraph.
            val at = body.indices.firstOrNull { i -> if (i == 0) body[i].startsWith("Reason:") else body[i - 1].isBlank() && SURE.containsMatchIn(body[i].trim()) } ?: return ""
            return body.drop(at).takeWhile { it.isNotBlank() }.joinToString(" ") { it.trim() }
        }
        val at = body.indices.firstOrNull { i -> START.containsMatchIn(body[i].trim()) && !own(body[i]) }
        if (at != null) return body.drop(at).takeWhile { it.isNotBlank() }.joinToString(" ") { it.trim() }
        // Words we do not know: what stands last, right above the question, and is not part of the request.
        val last = body.takeLastWhile { it.isNotBlank() }
        return if (last.size == body.size || last.any { own(it) || FILLER.containsMatchIn(it.trim()) }) "" else last.joinToString(" ") { it.trim() }
    }

    /** [raw] without the words that say nothing. A hook's reason is its own first sentence (and its "you must confirm"), never the pattern list. Cut only at the end, and then visibly. */
    fun short(raw: String): String {
        val t = raw.trim()
        HOOK.find(t)?.let { m ->
            val msg = m.groupValues[1].trim()
            fun sentence(s: String) = Regex("[^.!?]*[.!?]").find(s)?.value?.trim() ?: s.trim()
            val one = sentence(msg)
            val first = one.replace(LIST, "").replace(Regex("\\s+"), " ").trim().removeSuffix(".").trim()
            if (first.isEmpty()) return clip("A hook asks you to confirm")
            val next = sentence(msg.substring(one.length).trim()).replace(Regex("\\s+"), " ").trim()
            return clip(if (MUST.matches(next)) "Hook: $first. $next" else "Hook: $first.")
        }
        RULE.find(t)?.let { return clip("Rule: ask before " + it.groupValues[1].trim()) }
        return clip(t.replace(Regex("(?i)^reason:\\s*"), "").trimEnd('.'))
    }

    private fun clip(t: String) = if (t.length <= MAX) t else t.take(MAX).substringBeforeLast(' ').trimEnd(',', ';', '/') + "…"

    private val QUOTED = Regex("[`\"“']([^`\"”']{2,60})[`\"”']")
    private val IN_RULE = Regex("\\w+\\(([^)]{2,80})\\)")
    private val PARENS = Regex("\\(([^)]{2,300})\\)")

    /** The line of [command] that [reason] names ("branch -D" in a hook's list), or null. Commands first, then text written into files. */
    fun mark(reason: String, command: String, written: Map<Int, String>): Mark? {
        if (reason.isBlank()) return null
        val lines = command.lines()
        val order = lines.indices.filter { it !in written } + lines.indices.filter { it in written }
        val exact = (QUOTED.findAll(reason) + IN_RULE.findAll(reason)).map { it.groupValues[1].trim().trimEnd('*', ':', ' ') }.filter { it.length > 1 }.toList()
        val lists = PARENS.findAll(reason).flatMap { it.groupValues[1].split(Regex("\\s+/\\s+|,|;|\\||\\bor\\b")) }.map { it.trim() }.filter { it.length > 2 }.toList()
        for (i in order) {
            val l = lines[i]
            val hit = exact.firstOrNull { l.contains(it, ignoreCase = true) } ?: lists.firstNotNullOfOrNull { p -> named(p, l) } ?: continue
            return Mark(i, (written[i]?.let { "in $it: " } ?: "") + l.trim(), hit)
        }
        return null
    }

    /** The first word of [phrase] as it stands in [line] when every word of it is there; flags count with their case. */
    private fun named(phrase: String, line: String): String? {
        val tokens = line.split(Regex("[\\s;&|()]+")).toSet()
        val words = phrase.split(Regex("\\s+"))
        if (words.any { it.trim('-', '.', '…').isEmpty() }) return null
        val all = words.all { w ->
            if (w.startsWith("-")) w in tokens
            else Regex("(?i)(?<![\\w])" + Regex.escape(w) + "(?![\\w])").containsMatchIn(line) || (w.equals("force", true) && "-f" in tokens)
        }
        return if (all) words.last() else null
    }
}
