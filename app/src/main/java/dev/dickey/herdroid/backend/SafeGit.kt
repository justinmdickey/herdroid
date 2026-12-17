package dev.dickey.herdroid.backend

import dev.dickey.herdroid.ssh.ShellQuote

/**
 * Runs git on a machine so that reading a repository changes nothing in it and starts no program its config names. A plain `git status`
 * already does both: it rewrites the index, and it runs `core.fsmonitor` and the clean filters of `.gitattributes`.
 *
 * What can start a program, and what stops it here:
 * - fsmonitor, hooks, pager: switched off by option.
 * - `filter.<name>.clean` / `.process`: there is no switch for all of them, so every name in the config is set to empty. A name that cannot
 *   be written as an option ends the script.
 * - external diff and textconv: [DIFF] on every diff.
 * - submodules have a config of their own, and git would run `git status` inside them: their work trees are not looked into.
 * - a partial clone fetches missing objects (ssh, remote helpers): no transport is allowed.
 *
 * A program named `git` or `head` in the repository does not run either: [SafePath].
 *
 * The long calls go through `g`, a git that ends by itself: closing the SSH channel does not end a program that is not writing.
 *
 * The scripts are constant; folder and file names are separate quoted arguments. Nothing is written to stderr.
 */
internal object SafeGit {
    /** For every `git status` and `git diff`. */
    const val SUBMODULES = "--ignore-submodules=dirty"
    const val DIFF = "--no-ext-diff --no-textconv --no-color --submodule=short $SUBMODULES -M --src-prefix=a/ --dst-prefix=b/"

    /** For a diff whose text is wanted. Never for counts: `-U` makes git print the whole text after them. */
    const val PATCH = "$DIFF -U3"

    /** The git calls of one script end after this long together: a little before the app stops waiting (20 s), which ends nothing over there. */
    const val SECONDS = 18

    /** Files above this are "binary" to git: it does not load them. */
    const val BIG_FILE = 10L * 1024 * 1024

    /**
     * Goes to the top of the repository that holds `$1` and leaves git's safe options in `"$@"`; [args] are kept as a1, a2, ...
     * When there is nothing to read it prints one word of [STOPS], a NUL, and ends.
     */
    private fun prelude(args: Int, seconds: Int): String = buildString {
        append("exec 2>/dev/null; ${SafePath.SET}export LC_ALL=C GIT_OPTIONAL_LOCKS=0 GIT_NO_LAZY_FETCH=1 GIT_ALLOW_PROTOCOL=none GIT_TERMINAL_PROMPT=0; ")
        for (i in 1..args) append("a$i=\$$i; ")
        append("stop() { printf '%s\\000' \"\$1\"; exit 0; }; ")
        append("[ \"\$a1\" != - ] || a1=./-; cd -P -- \"\$a1\" >/dev/null || stop no-folder; ")
        append("command -v git >/dev/null || stop no-git; ")
        append("inside=\$(git rev-parse --is-inside-work-tree 2>&1); ")
        append("case \"\$inside\" in true) ;; false|*'not a git repository'*) stop no-repo;; *ownership*|*unsafe*) stop untrusted;; *) stop failed;; esac; ")
        append("up=\$(git rev-parse --show-cdup); [ -z \"\$up\" ] || cd -P -- \"\$up\" >/dev/null || stop failed; ")
        append("set -- --no-pager --no-optional-locks --literal-pathspecs -c core.fsmonitor=false -c diff.autoRefreshIndex=false ")
        append("-c core.hooksPath=/dev/null -c core.quotePath=false -c core.bigFileThreshold=$BIG_FILE -c status.renames=true -c diff.relative=false -c diff.orderFile=/dev/null ")
        // The second: a file that is there although a sparse checkout leaves it out is compared like any other.
        append("-c diff.renameLimit=1000 -c status.renameLimit=1000 -c sparse.expectFilesOutsideOfPatterns=false; ")
        // `timeout` is missing on macOS and takes other options in an old BusyBox: then a second process does the waiting.
        append("end=\$((\$(date +%s)+$seconds)); limit=; timeout 5 true && limit=1; ")
        append("g() { left=\$((end-\$(date +%s))); [ \$left -gt 0 ] || return 124; if [ -n \"\$limit\" ]; then timeout \$left git \"\$@\"; return \$?; fi; ")
        append("git \"\$@\" & p=\$!; ( trap 'kill \$s; exit' TERM; sleep \$left & s=\$!; wait \$s; kill \$p ) >/dev/null 2>&1 & w=\$!; wait \$p; r=\$?; kill \$w; return \$r; }; ")
        // A name cannot hold a newline (git refuses it), so one name per line is safe to split.
        append("keys=\$(git config --name-only --get-regexp '^filter[.]'); set -f; IFS=\$(printf '\\nx'); IFS=\${IFS%x}; ")
        append("for k in \$keys; do case \"\$k\" in *=*) stop failed;; *.required) set -- \"\$@\" -c \"\$k=false\";; *) set -- \"\$@\" -c \"\$k=\";; esac; done; ")
        // What the files are compared with: the last commit, or nothing when there is none (the id of the empty tree; nothing is stored).
        append("base=\$(git rev-parse -q --verify 'HEAD^{commit}') || base=\$(git hash-object -t tree /dev/null); ")
    }

    val STOPS = setOf("no-folder", "no-git", "no-repo", "untrusted", "failed")

    /** [body] after the [prelude], as one command line. It calls `g "$@"` for git with its options, and uses `$base` and [args] as `$a1` (the folder), `$a2`, ... */
    fun command(body: String, vararg args: String, seconds: Int = SECONDS): String =
        "sh -c " + ShellQuote.single(prelude(args.size, seconds) + body) + " sh " + args.joinToString(" ") { ShellQuote.single(it) }
}
