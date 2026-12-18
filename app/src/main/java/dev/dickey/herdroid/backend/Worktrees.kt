package dev.dickey.herdroid.backend

/**
 * One worktree as `git worktree list --porcelain` says it is, plus whether it has changes (`git status --porcelain` in it is not empty).
 * [branch] null means a detached head or a bare repository; [main] is the repository's own checkout, which git lists first.
 */
data class Worktree(
    val path: String,
    val branch: String?,
    val bare: Boolean = false,
    val locked: Boolean = false,
    val prunable: Boolean = false,
    val main: Boolean = false,
    val dirty: Boolean = false,
)

/** What a worktree screen shows: the list, or why there is none. */
sealed interface WorktreesResult {
    data class Ok(val worktrees: List<Worktree>) : WorktreesResult
    data class Nothing(val why: NoChanges) : WorktreesResult
}

/** What `git worktree add` or `remove` did. [WorktreeWrite.Failed.message] is git's own words, never ours. */
sealed interface WorktreeWrite {
    data class Done(val note: String?) : WorktreeWrite
    data class Failed(val message: String) : WorktreeWrite
}

/**
 * The repository's worktrees over the machine's SSH login: one read-only script (`git worktree list --porcelain`, then
 * `git status --porcelain` inside each, [SafeGit]) that answers blocks of porcelain lines and a `---dirty---` marked list of the
 * paths that have changes. Writing (`add`, `remove`) goes through [WorktreeProbe.add] and [WorktreeProbe.remove]; both capture
 * git's own output and exit code so its error text can be shown as it came.
 */
object WorktreesProbe {
    private const val DIRTY_MARK = "---dirty---"

    /** Lines of git's output kept from a write; the app reads at most [WRITE_LINES]. */
    private const val TAIL = 20
    const val WRITE_LINES = TAIL + 5

    /** How long the app waits for a write: a big checkout takes a while, and it goes on over there either way. */
    const val WRITE_WAIT_MS = 180_000L

    private val LIST_BODY = "w=\$(g \"\$@\" worktree list --porcelain 2>&1); rc=\$?; printf '%s\\n' \"\$w\"; echo rc=\$rc; echo $DIRTY_MARK; " +
        "printf '%s\\n' \"\$w\" | while read -r l; do case \"\$l\" in \"worktree \"*) p=\${l#worktree }; " +
        "s=\$(g \"\$@\" -C \"\$p\" status --porcelain 2>/dev/null | head -n 1); [ -n \"\$s\" ] && printf '%s\\n' \"\$p\";; esac; done"

    /** Expands a leading `~` in the folder argument (a3) the user may have typed, on the machine itself. */
    private const val HOME_EXPAND = "case \"\$a3\" in '~') a3=\"\$HOME\";; '~/'*) a3=\"\$HOME/\${a3#\"~/\"}\";; esac; "

    /**
     * a1 the repository, a2 the branch, a3 the folder. Writes run the user's own plain `git`, not the read-only safe options and not
     * under their time limit: a checkout must run its filters (Git LFS) and hooks as it would on the computer, and is never cut off
     * halfway. Only the last lines of git's output come back, so a chatty hook cannot push the exit code out of reach.
     */
    private val ADD_BODY = HOME_EXPAND +
        "if git show-ref --verify --quiet \"refs/heads/\$a2\"; then " +
        "o=\$(git worktree add \"\$a3\" \"\$a2\" 2>&1); r=\$?; else " +
        "o=\$(git worktree add -b \"\$a2\" \"\$a3\" HEAD 2>&1); r=\$?; fi; printf '%s\\n' \"\$o\" | tail -n $TAIL; echo rc=\$r"

    /** a1 the repository, a2 the force flag (empty without it, so the word vanishes), a3 the worktree path. */
    private val REMOVE_BODY = HOME_EXPAND + "o=\$(git worktree remove \$a2 \"\$a3\" 2>&1); r=\$?; printf '%s\\n' \"\$o\" | tail -n $TAIL; echo rc=\$r"

    /** Whether a local branch with this exact name exists ("yes"/"no"); the new-worktree sheet says which it will make. a1 the repository, a2 the branch. */
    fun branchCommand(dir: String, branch: String): String =
        SafeGit.command("g \"\$@\" show-ref --verify --quiet \"refs/heads/\$a2\" && echo yes || echo no", dir, branch, seconds = 7)

    fun listCommand(dir: String): String = SafeGit.command(LIST_BODY, dir, seconds = 7)

    /** Adds a worktree on [folder] (expanded there, `~` allowed) for [branch]: the existing branch if it has one, else a new branch off the main checkout's HEAD. */
    fun addCommand(dir: String, branch: String, folder: String): String = SafeGit.command(ADD_BODY, dir, branch, folder, seconds = 7)

    /** Removes the worktree at [path]; [force] also takes uncommitted changes. */
    fun removeCommand(dir: String, path: String, force: Boolean): String =
        SafeGit.command(REMOVE_BODY, dir, if (force) "--force" else "", path, seconds = 7)

    /** Porcelain blocks to worktrees. The first is the main checkout. A block without a path is skipped. */
    fun parsePorcelain(out: String): List<Worktree> {
        val all = ArrayList<Worktree>()
        var path: String? = null
        var branch: String? = null
        var bare = false
        var locked = false
        var prunable = false
        var count = 0
        fun flush() {
            val p = path ?: return
            all += Worktree(p, branch, bare, locked, prunable, main = count == 0)
            count++
            path = null; branch = null; bare = false; locked = false; prunable = false
        }
        for (line in out.split('\n')) {
            when {
                line.startsWith("worktree ") -> { flush(); path = line.removePrefix("worktree ").trim() }
                line.startsWith("branch ") -> branch = line.removePrefix("branch ").removePrefix("refs/heads/").trim().ifEmpty { null }
                line == "bare" -> bare = true
                line == "locked" || line.startsWith("locked ") -> locked = true
                line == "prunable" || line.startsWith("prunable ") -> prunable = true
            }
        }
        flush()
        return all
    }

    /** [WorktreesProbe.listCommand]'s answer: porcelain blocks, a `rc=` line and the dirty paths after [DIRTY_MARK]. Null when it did not run. */
    fun parse(lines: List<String>): WorktreesResult? {
        val cut = lines.indexOf(DIRTY_MARK)
        val head = if (cut < 0) lines else lines.take(cut)
        val dirty = if (cut < 0) emptyList() else lines.drop(cut + 1).map { it.trim() }.filter { it.isNotEmpty() }.toSet()
        val rc = head.firstOrNull { it.startsWith("rc=") }?.removePrefix("rc=")?.toIntOrNull()
        if (rc == 0) return WorktreesResult.Ok(parsePorcelain(head.filter { !it.startsWith("rc=") }.joinToString("\n")).map { it.copy(dirty = it.path in dirty) })
        // The script's own reasons for giving up, then git's words.
        val stop = head.firstOrNull { it in STOPS }
        return WorktreesResult.Nothing(
            when (stop) {
                "no-folder" -> NoChanges.NoFolder
                "no-git" -> NoChanges.NoGit
                "untrusted" -> NoChanges.Untrusted
                else -> NoChanges.NotARepo
            },
        )
    }

    private val STOPS = SafeGit.STOPS

    /** [WorktreeProbe.addCommand]'s or [WorktreeProbe.removeCommand]'s answer: git's own output and its exit code. Null when it did not run. */
    fun parseWrite(lines: List<String>): WorktreeWrite? {
        val rc = lines.lastOrNull { it.startsWith("rc=") }?.removePrefix("rc=")?.toIntOrNull() ?: return null
        val text = lines.filter { !it.startsWith("rc=") }.joinToString("\n").trim()
        return if (rc == 0) WorktreeWrite.Done(text.lineSequence().firstOrNull()) else WorktreeWrite.Failed(text.ifEmpty { "Git ended with $rc" })
    }
}

/** The branch name a folder gets in the worktrees directory: lower case, only [a-z0-9._-], runs of other characters one dash. */
object WorktreeSlugs {
    fun of(branch: String): String {
        val mapped = branch.lowercase().map { c -> if (c in 'a'..'z' || c in '0'..'9' || c == '.' || c == '_' || c == '-') c else '-' }
        val collapsed = String(mapped.toCharArray()).replace(Regex("-{2,}"), "-").trim('-')
        return collapsed.ifEmpty { "branch" }
    }

    /** The default folder for a branch of [repoFolder]: `~/.herdr/worktrees/<repo>/<branch-slug>`. */
    fun folder(repoFolder: String, branch: String): String = "~/.herdr/worktrees/${Folders.name(repoFolder).ifEmpty { "repo" }}/${of(branch)}"

    /**
     * The folder field after the branch changes from [oldBranch] to [newBranch]: it follows the branch while it still holds the
     * default for the old one (or is empty), and keeps what the user typed otherwise.
     */
    fun follow(repoFolder: String, oldBranch: String, newBranch: String, current: String): String =
        if (current.isBlank() || current == folder(repoFolder, oldBranch)) folder(repoFolder, newBranch) else current
}

/** What the screen decides before it acts: the plain reason a worktree cannot be removed, and the terminals inside it. */
object WorktreesLogic {
    /** Why [wt] cannot be removed, in plain words; null when it can. */
    fun refusal(wt: Worktree): String? = when {
        wt.main -> "This is the main checkout. It stays."
        wt.locked -> "It is locked. Unlock it on the computer first."
        else -> null
    }

    /** The terminals whose folder is [wt.path] or inside it. */
    fun terminalsInside(wt: Worktree, agents: List<Agent>): List<Agent> {
        val root = wt.path.trimEnd('/').ifEmpty { return emptyList() }
        return agents.filter { a -> a.cwd.isNotBlank() && (a.cwd == root || a.cwd.startsWith("$root/")) }
    }

    /** Stops the terminals inside first, then removes: a running program keeps the folder busy otherwise. */
    suspend fun remove(backend: HerdrBackend, dir: String, wt: Worktree, inside: List<Agent>, force: Boolean): WorktreeWrite {
        for (a in inside) backend.kill(a.id)
        return backend.removeWorktree(dir, wt.path, force)
    }
}