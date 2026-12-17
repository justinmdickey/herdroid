package dev.dickey.herdroid.backend.approval

/**
 * Lines of a command that are hard to undo or reach far: deleting, rewriting history, running a download, acting as root. Only a pointer for
 * the eye. A line that is not found here is not safe because of that, so the app never says so.
 */
object RiskyLines {
    private const val GIT = "\\bgit\\s+(?:-\\S+\\s+(?:[^-\\s]\\S*\\s+)?)*"
    private const val ARGS = "[^;&|]*?\\s"

    private val RISKY = listOf(
        Regex("\\brm\\s+(?:-\\S+\\s+)*(?:-[a-zA-Z]*[rRf][a-zA-Z]*|--recursive|--force)(?=\\s|$)"),
        Regex(GIT + "push\\b" + ARGS + "(?:-[a-z]*f[a-z]*|--force(?:-with-lease)?(?:=\\S+)?|--delete|-d|--mirror|\\+\\S+)(?=\\s|$)"),
        Regex(GIT + "reset\\b" + ARGS + "--hard\\b"),
        Regex(GIT + "clean\\b" + ARGS + "(?:-[a-zA-Z]*f[a-zA-Z]*|--force)(?=\\s|$)"),
        Regex(GIT + "branch\\b" + ARGS + "-D(?=\\s|$)"),
        Regex(GIT + "(?:checkout|restore)\\s+(?:--\\s+)?\\.(?=\\s|$)"),
        Regex(GIT + "(?:filter-branch|filter-repo)\\b|" + GIT + "stash\\s+(?:drop|clear)\\b"),
        Regex("(?:^|[;&|(]\\s*)(?:sudo|doas)\\s"),
        Regex("\\|\\s*(?:sudo\\s+)?(?:/\\S*/)?(?:ba|z|da|k|fi)?sh\\b|\\|\\s*(?:python3?|perl|ruby|node)\\s*(?:-\\s*)?(?:$|[;&|])"),
        Regex("\\b(?:ba|z|da)?sh\\s+<\\(|(?:\\bsource|(?:^|\\s)\\.)\\s+<\\(|(?:^|[;&|(]\\s*)eval\\s"),
        Regex("\\s-exec(?:dir)?\\s+(?:\\S*/)?(?:rm|sh|bash)\\b|\\bxargs\\b[^;&|]*\\b(?:rm|sh|bash)\\b"),
        Regex(GIT + "push\\b"),
        Regex("(?:^|[;&|(]\\s*)(?:ssh|scp|sftp|nc|ncat)\\s"),
        Regex(">>?\\s*[\"']?(?:/etc/|\\S*/\\.(?:ssh/|bashrc|zshrc|profile|bash_profile))"),
        Regex("\\bfind\\b[^;&|]*\\s-delete\\b|\\bdd\\s[^;&|]*\\bof=|\\bmkfs\\b|\\bshred\\s|>\\s*/dev/(?:sd|nvme|disk)"),
        Regex("\\bch(?:mod|own)\\s+(?:-\\S+\\s+)*-[a-zA-Z]*R"),
        Regex("(?i)\\bdrop\\s+(?:table|database|schema)\\b|\\btruncate\\s+table\\b|\\bdelete\\s+from\\b"),
        Regex("\\bkubectl\\s[^;&|]*\\bdelete\\b|\\bterraform\\s[^;&|]*\\b(?:destroy|apply)\\b"),
        Regex("\\bdocker\\s+(?:\\w+\\s+)?prune\\b|\\bdocker\\s+volume\\s+rm\\b"),
        Regex("\\b(?:npm|pnpm|yarn|cargo)\\s+publish\\b"),
    )

    /** The risky lines of [command] in order. Text [written] into a file counts too: a later line can run that file. */
    fun find(command: String, written: Map<Int, String> = emptyMap()): List<Mark> = command.lines().mapIndexedNotNull { i, l ->
        if (l.trimStart().startsWith("#")) null
        else RISKY.firstNotNullOfOrNull { it.find(l) }?.let { Mark(i, (written[i]?.let { f -> "in $f: " } ?: "") + l.trim(), it.value.trim()) }
    }
}
