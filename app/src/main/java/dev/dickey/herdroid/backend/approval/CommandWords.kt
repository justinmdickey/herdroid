package dev.dickey.herdroid.backend.approval

/**
 * What a shell command does, in plain words, from what its text plainly shows: the first steps that run, each named by a rule, and how many
 * more there are. A unit no rule can name stops the summary, so anything the rules do not cover stays as the command itself. Pure.
 */
object CommandWords {
    /** The plain words for [s]'s first steps, or null when the first one that runs has no rule. */
    fun summarize(s: CommandPreview.Script): String? {
        val units = units(s)
        if (units.isEmpty()) return null
        val named = ArrayList<String>()
        var i = 0
        while (i < units.size && named.size < 2) {
            val w = describe(units[i]) ?: break
            named += w
            i++
        }
        if (named.isEmpty()) return null
        val more = units.size - named.size
        val joined = named.mapIndexed { k, w -> if (k == 0) w else w.replaceFirstChar { it.lowercase() } }.joinToString(", ")
        return if (more > 0) "$joined and " + (if (more == 1) "1 more step" else "$more more steps") else joined
    }

    /** One unit per command: the top-level `&&` chain of a line, and a file a script writes as the one line [CommandPreview] makes of it. */
    private fun units(s: CommandPreview.Script): List<String> {
        val out = ArrayList<String>()
        for (st in s.steps) {
            if (st.kind == LineKind.Note) {
                val w = st.text.substringBefore(" · ")
                when { w.startsWith("adds to ") -> out += "adds to " + w.drop(8); w.startsWith("writes ") -> out += w }
                continue
            }
            if (st.lines.first in s.written) continue
            var t = CommandPreview.skipSetup(st.text)
            while (t.isNotEmpty()) {
                val b = CommandPreview.chainBreak(t)
                out += t.substring(0, b).trim()
                if (b >= t.length) break
                t = t.substring(b + 2).trim()
            }
        }
        return out
    }

    private val ROOT = Regex("^(?:sudo|doas)\\s+")
    private val REDIR = Regex("\\s*(>>?)\\s*(\"[^\"]+\"|\\S+)$")
    private val RM = Regex("^rm\\s+((?:-\\S+\\s+)*)(\\S.*)$")
    private val GIT = Regex("^git\\s+(?:-\\S+\\s+)*(?:-C\\s+\\S+\\s+)*(\\S+)(?:\\s+(\\S.*))?$")
    private val MV = Regex("^mv\\s+(?:-\\S+\\s+)*(\\S+)\\s+(\\S+)$")
    private val CHMOD = Regex("^(?:chmod|chown)\\s+(?:(?:-|\\+|=)\\S*\\s+)*([^\\s+-][^\\s]*)(?:\\s+\\S.*)?$")
    private val INSTALL = Regex("^(?:npm|pnpm|yarn|bun|pip3?|uv|apt-get|apt|brew|cargo|go|dnf|pacman)\\s+(?:install|add|i)\\b\\s*(\\S.*)?$")
    private val CURL_SH = Regex("^(?:curl|wget)\\b[^|]*\\|\\s*(?:sudo\\s+)?(?:\\S*/)?(?:ba|z|da|k|fi)?sh\\b")
    private val ANY_SH = Regex("\\|\\s*(?:sudo\\s+)?(?:/\\S*/)?(?:ba|z|da|k|fi)?sh\\b")
    private val INTERP = Regex("\\|\\s*(?:python3?|perl|ruby|node)\\s*(?:-\\s*)?(?:$|[;&|])")

    /** The words for one command, or null when no rule can name it. */
    private fun describe(unit: String): String? {
        val t = unit.trim()
        // A file a script writes is already a plain line: it is only its case that changes here.
        if (t.startsWith("writes ") || t.startsWith("adds to ")) return t.replaceFirstChar { it.uppercase() }
        val root = ROOT.find(t)
        if (root != null) return describe(t.substring(root.value.length))?.let { "$it as root" }
        val redir = REDIR.find(t)
        val body = if (redir != null) t.removeRange(redir.range).trim() else t
        val w = verb(body) ?: return null
        return if (redir != null) "$w and writes " + redir.groupValues[2].trim('"') else w
    }

    /** Text that hides more commands than one rule can name: `;`, `||`, a lone `&`, backticks, `$(`. */
    private val MORE_THAN_ONE = Regex(";|\\|\\||(?<![&>])&(?!&)|`|\\$\\(")
    private val PIPE = Regex("(?<!\\|)\\|(?!\\|)")

    private fun verb(body: String): String? {
        // Never name one part of a line that does more: the rest could be what matters (a force push after a delete).
        if (MORE_THAN_ONE.containsMatchIn(body)) return null
        if (PIPE.containsMatchIn(body)) return CURL_SH.find(body)?.let { "Runs a downloaded script" }
            ?: ANY_SH.find(body)?.let { "Runs a script" } ?: INTERP.find(body)?.let { "Runs a script" }
        RM.find(body)?.let { m ->
            val args = m.groupValues[2].split(Regex("\\s+")).filter { it.isNotBlank() && !it.startsWith("-") }
            if (args.isEmpty()) return null
            val names = join(args.take(3)) + if (args.size > 3) " and ${args.size - 3} more" else ""
            return "Deletes $names"
        }
        GIT.find(body)?.let { m -> git(m.groupValues[1], m.groupValues.getOrNull(2).orEmpty())?.let { return it } }
        INSTALL.find(body)?.let { m ->
            val pkgs = m.groupValues[1].split(Regex("\\s+")).map { it.trim('"', '\'') }.filter { it.isNotBlank() && !it.startsWith("-") && it != "." }
            return if (pkgs.isEmpty()) "Installs packages" else "Installs " + join(pkgs.take(2)) + if (pkgs.size > 2) " and ${pkgs.size - 2} more" else ""
        }
        MV.find(body)?.let { return "Moves " + it.groupValues[1] + " to " + it.groupValues[2].trimEnd('/') }
        CHMOD.find(body)?.let { return "Changes permissions on " + it.groupValues[1] }
        CURL_SH.find(body)?.let { return "Runs a downloaded script" }
        ANY_SH.find(body)?.let { return "Runs a script" }
        INTERP.find(body)?.let { return "Runs a script" }
        return null
    }

    /** "a", "a and b", "a, b and c". */
    private fun join(xs: List<String>) = when (xs.size) {
        1 -> xs[0]
        2 -> xs[0] + " and " + xs[1]
        else -> xs.dropLast(1).joinToString(", ") + " and " + xs.last()
    }

    private fun git(sub: String, rest: String): String? = when (sub) {
        "worktree" -> if (Regex("^(?:remove|rm)\\b").containsMatchIn(rest.trim())) path(rest) else null
        "branch" -> branch(rest)
        "push" -> push(rest)
        "reset" -> if (Regex("--hard\\b").containsMatchIn(rest)) { val c = plain(rest).firstOrNull(); if (c != null) "Resets to $c" else "Discards changes" } else null
        "clean" -> if (rest.isNotBlank()) "Deletes untracked files" else null
        "checkout", "restore" -> if (plain(rest).contains(".")) "Discards local changes" else null
        "stash" -> if (rest.trimStart().startsWith("drop") || rest.trimStart().startsWith("clear")) "Drops the stash" else null
        "filter-branch", "filter-repo" -> "Rewrites history"
        else -> null
    }

    /** The first non-flag word of [rest]. */
    private fun plain(rest: String) = rest.split(Regex("\\s+")).filter { it.isNotBlank() && !it.startsWith("-") }

    private fun path(rest: String): String? {
        val r = Regex("^(?:remove|rm)\\b\\s*(\\S.*)?$").find(rest.trim()) ?: return null
        val p = plain(r.groupValues[1] ?: "")
        return if (p.isEmpty()) "Removes a worktree" else "Removes worktree " + p.first()
    }

    private fun branch(rest: String): String? {
        val toks = rest.split(Regex("\\s+")).filter { it.isNotBlank() }
        val del = toks.any { it == "--delete" || (it.startsWith("-") && !it.startsWith("--") && Regex("^-[a-zA-Z]*[dD][a-zA-Z]*$").matches(it)) }
        if (!del) return null
        val name = toks.firstOrNull { !it.startsWith("-") && it != "--delete" }
        return if (name == null) "Deletes a branch" else "Deletes branch $name"
    }

    private fun push(rest: String): String? {
        val toks = rest.split(Regex("\\s+")).filter { it.isNotBlank() }
        val flags = toks.filter { it.startsWith("-") }
        val words = toks.filterNot { it.startsWith("-") }
        if (flags.any { it == "--delete" || it == "-d" }) return "Deletes " + (words.drop(1).joinToString(", ").ifEmpty { "a branch" }) + (words.getOrNull(0)?.let { " on $it" } ?: "")
        val force = flags.any { it.matches(Regex("-[a-zA-Z]*f[a-zA-Z]*")) || it.startsWith("--force") }
        val base = if (force) "Force pushes" else "Pushes"
        val remote = words.getOrNull(0)
        val ref = words.getOrNull(1)
        return when {
            ref != null && ref.startsWith(":") -> "Deletes " + ref.drop(1) + (remote?.let { " on $it" } ?: "")
            ref != null && remote != null -> "$base $ref to $remote"
            remote != null -> "$base to $remote"
            else -> base
        }
    }
}