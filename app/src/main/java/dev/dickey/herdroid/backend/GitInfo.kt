package dev.dickey.herdroid.backend

import dev.dickey.herdroid.ssh.ShellQuote

/** What git says about a project folder: the branch, how many files differ from the last commit, and the line counts. */
data class GitInfo(val branch: String, val dirty: Int = 0, val added: Int = 0, val removed: Int = 0) {
    val changed: Boolean get() = dirty > 0 || added > 0 || removed > 0
}

/**
 * Reads a folder's git state with two plain git calls over the machine's existing SSH link (nothing is installed there):
 * `git status --porcelain -b` for the branch and the number of changed files, `git diff --shortstat HEAD` for +N -N.
 * Anything that is not a repository, or a failure, parses to null and the UI hides the line.
 */
object GitProbe {
    private const val MARK = "---diff---"

    fun command(dir: String): String {
        val d = ShellQuote.single(dir)
        val script = "cd $d 2>/dev/null || exit 3; command -v git >/dev/null 2>&1 || exit 4; " +
            "git -c core.quotepath=off status --porcelain -b 2>/dev/null | head -n 400 || exit 5; echo $MARK; git diff --shortstat HEAD 2>/dev/null; true"
        return "sh -c " + ShellQuote.single(script)
    }

    fun parse(lines: List<String>): GitInfo? {
        val head = lines.firstOrNull { it.startsWith("## ") } ?: return null
        var branch = head.removePrefix("## ")
        branch = when {
            branch.startsWith("No commits yet on ") -> branch.removePrefix("No commits yet on ")
            branch.startsWith("HEAD (no branch)") -> "detached"
            branch.startsWith("Initial commit on ") -> branch.removePrefix("Initial commit on ")
            else -> branch
        }
        branch = branch.substringBefore("...").substringBefore(" [").trim()
        if (branch.isEmpty()) return null
        val cut = lines.indexOf(MARK).let { if (it < 0) lines.size else it }
        val dirty = lines.take(cut).count { it.isNotBlank() && !it.startsWith("## ") }
        var added = 0
        var removed = 0
        lines.drop(cut + 1).firstOrNull { it.contains("changed") }?.let { s ->
            Regex("(\\d+) insertion").find(s)?.let { added = it.groupValues[1].toInt() }
            Regex("(\\d+) deletion").find(s)?.let { removed = it.groupValues[1].toInt() }
        }
        return GitInfo(branch, dirty, added, removed)
    }
}

/** Folder names for display. */
object Folders {
    /** "/home/me/work/app" -> "~/work/app" (also /Users/me and /root); anything else unchanged. */
    fun short(path: String): String {
        val p = path.trimEnd('/').ifEmpty { return path }
        Regex("^(/home/[^/]+|/Users/[^/]+|/root)(/.*)?$").matchEntire(p)?.let { m -> return "~" + m.groupValues[2] }
        return p
    }

    /** The last part of the path ("app"), "~" for home itself, "" for no folder. */
    fun name(path: String): String {
        val s = short(path).trimEnd('/')
        return if (s == "~" || s.isEmpty()) s else s.substringAfterLast('/')
    }
}
