package dev.dickey.herdroid.backend

/** What git says about a project folder: the branch, how many files differ from the last commit, and the line counts. */
data class GitInfo(val branch: String, val dirty: Int = 0, val added: Int = 0, val removed: Int = 0) {
    val changed: Boolean get() = dirty > 0 || added > 0 || removed > 0
}

/**
 * Reads a folder's git state with two read-only git calls ([SafeGit]) over the machine's existing SSH link (nothing is installed there):
 * `git status --porcelain -b` for the branch and the number of changed files, `git diff --shortstat HEAD` for +N -N.
 * Anything that is not a repository, or a failure, parses to null and the UI hides the line.
 */
object GitProbe {
    private const val MARK = "---diff---"
    private const val COMMIT_MARK = "---commit---"

    // The short commit is read only when the head is detached (one extra git call, and only then); attached heads do not pay for it.
    private val BODY = "s=\$(g \"\$@\" status --porcelain -b --no-ahead-behind ${SafeGit.SUBMODULES} | head -n 400); printf '%s\\n' \"\$s\"; echo $MARK; " +
        "g \"\$@\" diff --shortstat ${SafeGit.DIFF} \"\$base\" --; echo $COMMIT_MARK; " +
        "case \"\$s\" in \"## HEAD (no branch)\"*) g \"\$@\" rev-parse --short HEAD;; esac"

    /** The app waits 8 seconds for it. */
    fun command(dir: String): String = SafeGit.command(BODY, dir, seconds = 7)

    /** The branch in the "## " line of `git status -b`; null when it is not that line. */
    internal fun branch(line: String): String? {
        if (!line.startsWith("## ")) return null
        val b = line.removePrefix("## ")
        val name = when {
            b.startsWith("HEAD (no branch)") -> "detached"
            else -> b.removePrefix("No commits yet on ").removePrefix("Initial commit on ")
        }
        return name.substringBefore("...").substringBefore(" [").trim().ifEmpty { null }
    }

    fun parse(lines: List<String>): GitInfo? {
        var branch = lines.firstOrNull { it.startsWith("## ") }?.let(::branch) ?: return null
        val cut = lines.indexOf(MARK).let { if (it < 0) lines.size else it }
        val dirty = lines.take(cut).count { it.isNotBlank() && !it.startsWith("## ") }
        var added = 0
        var removed = 0
        lines.drop(cut + 1).firstOrNull { it.contains("changed") }?.let { s ->
            Regex("(\\d+) insertion").find(s)?.let { added = it.groupValues[1].toInt() }
            Regex("(\\d+) deletion").find(s)?.let { removed = it.groupValues[1].toInt() }
        }
        // A detached head is named by its commit: "detached at 1a2b3c4", or the plain word when the commit is missing.
        val m = lines.indexOf(COMMIT_MARK)
        if (branch == "detached" && m >= 0) {
            val hash = lines.drop(m + 1).firstOrNull { it.isNotBlank() }?.trim()
            if (!hash.isNullOrEmpty()) branch = "detached at $hash"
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
