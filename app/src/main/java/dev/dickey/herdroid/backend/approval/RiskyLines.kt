package dev.dickey.herdroid.backend.approval

/**
 * Lines of a command that are hard to undo or reach far: deleting, rewriting history, running a download, acting as root. Only a pointer for
 * the eye. A line that is not found here is not safe because of that, so the app never says so. Each pattern carries its own plain words for
 * the card's "why it asks" line.
 */
object RiskyLines {
    private const val GIT = "\\bgit\\s+(?:-\\S+\\s+(?:[^-\\s]\\S*\\s+)?)*"
    private const val ARGS = "[^;&|]*?\\s"

    /** A pattern and the plain words for what it does. */
    private class Rule(val rx: Regex, val words: String)

    private val RISKY = listOf(
        Rule(Regex("\\brm\\s+(?:-\\S+\\s+)*(?:-[a-zA-Z]*[rRf][a-zA-Z]*|--recursive|--force)(?=\\s|$)"), "Deletes files"),
        Rule(Regex(GIT + "push\\b" + ARGS + "(?:-[a-z]*f[a-z]*|--force(?:-with-lease)?(?:=\\S+)?|\\+\\S+)(?=\\s|$)"), "Force push"),
        Rule(Regex(GIT + "push\\b" + ARGS + "(?:--delete|-d|--mirror)(?=\\s|$)"), "Deletes a remote branch"),
        Rule(Regex(GIT + "reset\\b" + ARGS + "--hard\\b"), "Discards changes"),
        Rule(Regex(GIT + "clean\\b" + ARGS + "(?:-[a-zA-Z]*f[a-zA-Z]*|--force)(?=\\s|$)"), "Deletes untracked files"),
        Rule(Regex(GIT + "branch\\b" + ARGS + "-D(?=\\s|$)"), "Deletes a branch that may not be merged"),
        Rule(Regex(GIT + "(?:checkout|restore)\\s+(?:--\\s+)?\\.(?=\\s|$)"), "Discards local changes"),
        Rule(Regex(GIT + "(?:filter-branch|filter-repo)\\b"), "Rewrites history"),
        Rule(Regex(GIT + "stash\\s+(?:drop|clear)\\b"), "Drops the stash"),
        Rule(Regex("(?:^|[;&|(]\\s*)(?:sudo|doas)\\s"), "Runs as root"),
        Rule(Regex("^(?:curl|wget)\\b[^|]*\\|\\s*(?:sudo\\s+)?(?:\\S*/)?(?:ba|z|da|k|fi)?sh\\b"), "Runs a downloaded script"),
        Rule(Regex("\\|\\s*(?:sudo\\s+)?(?:/\\S*/)?(?:ba|z|da|k|fi)?sh\\b"), "Runs a script"),
        Rule(Regex("\\|\\s*(?:python3?|perl|ruby|node)\\s*(?:-\\s*)?(?:$|[;&|])"), "Runs a script"),
        Rule(Regex("\\b(?:ba|z|da)?sh\\s+<\\(|(?:\\bsource|(?:^|\\s)\\.)\\s+<\\(|(?:^|[;&|(]\\s*)eval\\s"), "Runs generated code"),
        Rule(Regex("\\s-exec(?:dir)?\\s+(?:\\S*/)?(?:rm|sh|bash)\\b|\\bxargs\\b[^;&|]*\\b(?:rm|sh|bash)\\b"), "Deletes files"),
        Rule(Regex(GIT + "push\\b"), "Pushes to the remote"),
        Rule(Regex("(?:^|[;&|(]\\s*)(?:ssh|scp|sftp|nc|ncat)\\s"), "Talks to another machine"),
        Rule(Regex(">>?\\s*[\"']?(?:/etc/|\\S*/\\.(?:ssh/|bashrc|zshrc|profile|bash_profile))"), "Writes a config file"),
        Rule(Regex("\\bfind\\b[^;&|]*\\s-delete\\b|\\bshred\\s"), "Deletes files"),
        Rule(Regex("\\bdd\\s[^;&|]*\\bof=|\\bmkfs\\b|>\\s*/dev/(?:sd|nvme|disk)"), "Writes a disk"),
        Rule(Regex("\\bch(?:mod|own)\\s+(?:-\\S+\\s+)*-[a-zA-Z]*R"), "Changes permissions recursively"),
        Rule(Regex("(?i)\\bdrop\\s+(?:table|database|schema)\\b|\\btruncate\\s+table\\b|\\bdelete\\s+from\\b"), "Deletes rows"),
        Rule(Regex("\\bkubectl\\s[^;&|]*\\bdelete\\b|\\bterraform\\s[^;&|]*\\b(?:destroy|apply)\\b"), "Changes infrastructure"),
        Rule(Regex("\\bdocker\\s+(?:\\w+\\s+)?prune\\b|\\bdocker\\s+volume\\s+rm\\b"), "Removes unused Docker data"),
        Rule(Regex("\\b(?:npm|pnpm|yarn|cargo)\\s+publish\\b"), "Publishes a package"),
    )

    /** The risky lines of [command] in order, each with its plain words. Text [written] into a file counts too: a later line can run that file. */
    fun find(command: String, written: Map<Int, String> = emptyMap()): List<Mark> = command.lines().mapIndexedNotNull { i, l ->
        if (l.trimStart().startsWith("#")) null
        else RISKY.firstNotNullOfOrNull { r -> r.rx.find(l)?.let { it to r.words } }?.let { (m, words) ->
            Mark(i, (written[i]?.let { f -> "in $f: " } ?: "") + l.trim(), m.value.trim(), words)
        }
    }
}