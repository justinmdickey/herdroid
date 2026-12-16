package dev.dickey.herdroid.backend.detect

/**
 * The named slices of a screen that detection rules look at ("the bottom 8 non-empty lines", "after the last horizontal rule", ...).
 * A port of the region functions in Herdr's `src/detect/manifest.rs` (Apache-2.0, see NOTICE); same names, same cuts.
 * Everything works on one `\n`-separated string, the way [lines] splits it.
 */
object ScreenRegions {
    /** What the rules are matched against: the screen text and the terminal's title and progress report. */
    data class Input(val screen: String, val oscTitle: String = "", val oscProgress: String = "")

    /** Rust's `str::lines`: split on `\n`, and no empty last element for a trailing newline. */
    fun lines(content: String): List<String> {
        if (content.isEmpty()) return emptyList()
        val l = content.split('\n')
        return if (l.last().isEmpty()) l.dropLast(1) else l
    }

    private val COUNTED = Regex("^(bottom_lines|bottom_non_empty_lines|top_non_empty_lines)\\((\\d+)\\)$")

    private val PLAIN = setOf(
        "whole_recent", "after_last_prompt_marker", "before_current_prompt_marker", "whole_recent_without_current_prompt_marker",
        "current_prompt_block_marker", "after_current_prompt_block_marker", "prompt_box_body", "above_prompt_box",
        "last_non_empty_above_prompt_box", "after_last_horizontal_rule", "osc_title", "osc_progress",
    )

    fun isValid(spec: String): Boolean {
        val t = spec.trim()
        if (t in PLAIN) return true
        val m = COUNTED.matchEntire(t) ?: return false
        val n = m.groupValues[2]
        return if (m.groupValues[1] == "top_non_empty_lines") !n.startsWith("0") && n.toIntOrNull()?.let { it <= 65535 } == true else n.toIntOrNull() != null
    }

    fun region(input: Input, spec: String): String {
        val t = spec.trim()
        when (t) {
            "osc_title" -> return input.oscTitle
            "osc_progress" -> return input.oscProgress
        }
        val c = input.screen.replace("\r\n", "\n")
        return when (t) {
            "whole_recent" -> c
            "after_last_prompt_marker" -> afterLastPromptMarker(c)
            "before_current_prompt_marker" -> beforeCurrentPromptMarker(c)
            "whole_recent_without_current_prompt_marker" -> if (currentPromptIndex(lines(c)) != null) "" else c
            "current_prompt_block_marker" -> currentPromptBlockMarker(c).orEmpty()
            "after_current_prompt_block_marker" -> afterCurrentPromptBlockMarker(c).orEmpty()
            "prompt_box_body" -> promptBoxBody(c).orEmpty()
            "above_prompt_box" -> abovePromptBox(c)
            "last_non_empty_above_prompt_box" -> lines(abovePromptBox(c)).lastOrNull { it.isNotBlank() }.orEmpty()
            "after_last_horizontal_rule" -> afterLastHorizontalRule(c)
            else -> {
                val m = COUNTED.matchEntire(t) ?: return ""
                val n = m.groupValues[2].toIntOrNull() ?: return ""
                when (m.groupValues[1]) {
                    "bottom_lines" -> bottomLines(c, n)
                    "bottom_non_empty_lines" -> bottomNonEmptyLines(c, n)
                    else -> topNonEmptyLines(c, n)
                }
            }
        }
    }

    private fun offset(l: List<String>, index: Int, max: Int): Int = minOf(max, l.take(index.coerceIn(0, l.size)).sumOf { it.length + 1 })

    private fun fromLine(c: String, l: List<String>, index: Int) = c.substring(offset(l, index, c.length).coerceAtMost(c.length))

    private fun bottomLines(c: String, n: Int): String {
        val l = lines(c)
        return fromLine(c, l, maxOf(0, l.size - n))
    }

    private fun bottomNonEmptyLines(c: String, n: Int): String {
        val l = lines(c)
        var seen = 0
        var start = -1
        for (idx in l.indices.reversed()) {
            if (l[idx].isBlank()) continue
            seen++; start = idx
            if (seen == n) break
        }
        return if (start < 0 || n <= 0) "" else fromLine(c, l, start)
    }

    private fun topNonEmptyLines(c: String, n: Int): String {
        val l = lines(c)
        var seen = 0
        var end = -1
        for (idx in l.indices) {
            if (l[idx].isBlank()) continue
            seen++; end = idx
            if (seen == n) break
        }
        return if (end < 0 || n <= 0) "" else c.substring(0, offset(l, end + 1, c.length))
    }

    private fun codexPromptLine(line: String) = line == "›" || line.startsWith("› ")
    private fun codexBlockMarker(line: String) = line.startsWith('•') || line.startsWith('■') || line.startsWith('✗') || line.startsWith('✓')

    private fun afterLastPromptMarker(c: String): String {
        val l = lines(c)
        val i = l.indexOfLast(::codexPromptLine)
        return if (i < 0) c else fromLine(c, l, i + 1)
    }

    private fun currentPromptIndex(l: List<String>): Int? {
        val p = l.indexOfLast(::codexPromptLine)
        if (p < 0) return null
        return if (l.drop(p + 1).any(::codexBlockMarker)) null else p
    }

    private fun beforeCurrentPromptMarker(c: String): String {
        val l = lines(c)
        val i = currentPromptIndex(l) ?: return c
        return c.substring(0, minOf(l.take(i).sumOf { it.length + 1 }, c.length))
    }

    private fun currentPromptBlockMarker(c: String): String? {
        val l = lines(c)
        val p = currentPromptIndex(l) ?: return null
        return l.take(p).lastOrNull(::codexBlockMarker)
    }

    private fun afterCurrentPromptBlockMarker(c: String): String? {
        val l = lines(c)
        val p = currentPromptIndex(l) ?: return null
        val b = l.take(p).indexOfLast(::codexBlockMarker)
        return if (b < 0) null else fromLine(c, l, b)
    }

    private fun isHorizontalRule(line: String): Boolean {
        val t = line.trim()
        if (t.isEmpty()) return false
        val n = t.takeWhile { it == '─' }.length
        if (n == 0) return false
        return t.substring(n).trimStart().isEmpty() || n >= 3
    }

    private fun boxTopBorder(l: List<String>): Int? {
        var count = 0
        for (idx in l.indices.reversed()) if (isHorizontalRule(l[idx])) { count++; if (count == 2) return idx }
        return null
    }

    private fun promptBoxBody(c: String): String? {
        val l = lines(c)
        val top = boxTopBorder(l) ?: return null
        val start = offset(l, top + 1, c.length)
        val rel = l.drop(top + 1).indexOfFirst(::isHorizontalRule)
        val endIndex = if (rel < 0) l.size else top + 1 + rel
        val end = offset(l, endIndex, c.length)
        return c.substring(minOf(start, c.length), maxOf(minOf(start, c.length), minOf(end, c.length)))
    }

    private fun abovePromptBox(c: String): String {
        val l = lines(c)
        val top = boxTopBorder(l) ?: return c
        return c.substring(0, minOf(offset(l, top, c.length), c.length))
    }

    private fun afterLastHorizontalRule(c: String): String {
        var lastEnd = 0
        var off = 0
        for (line in lines(c)) {
            val next = off + line.length + 1
            if (isHorizontalRule(line)) lastEnd = minOf(next, c.length)
            off = next
        }
        return c.substring(lastEnd)
    }
}
