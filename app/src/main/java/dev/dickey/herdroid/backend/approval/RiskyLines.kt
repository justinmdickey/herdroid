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
        Regex("\\b(?:curl|wget)\\b[^;&]*\\|\\s*(?:sudo\\s+)?(?:ba|z|da)?sh\\b"),
        Regex("\\bfind\\b[^;&|]*\\s-delete\\b|\\bdd\\s[^;&|]*\\bof=|\\bmkfs\\b|\\bshred\\s|>\\s*/dev/(?:sd|nvme|disk)"),
        Regex("\\bch(?:mod|own)\\s+(?:-\\S+\\s+)*-[a-zA-Z]*R"),
        Regex("(?i)\\bdrop\\s+(?:table|database|schema)\\b|\\btruncate\\s+table\\b|\\bdelete\\s+from\\b"),
        Regex("\\bkubectl\\s[^;&|]*\\bdelete\\b|\\bterraform\\s[^;&|]*\\b(?:destroy|apply)\\b"),
        Regex("\\bdocker\\s+(?:\\w+\\s+)?prune\\b|\\bdocker\\s+volume\\s+rm\\b"),
        Regex("\\b(?:npm|pnpm|yarn|cargo)\\s+publish\\b"),
    )

    /** The risky lines of [command] in order. Text that is only [written] into a file does not run, so it does not count. */
    fun find(command: String, written: Map<Int, String> = emptyMap()): List<Mark> = command.lines().mapIndexedNotNull { i, l ->
        if (i in written || l.trimStart().startsWith("#")) null
        else RISKY.firstNotNullOfOrNull { it.find(l) }?.let { Mark(i, l.trim(), it.value.trim()) }
    }
}
