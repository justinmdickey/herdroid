package dev.dickey.herdroid.backend

/**
 * For the start of every script that goes into a folder of the user's and starts programs there, before its first `cd`: takes the entries
 * out of PATH that are not absolute. With `.` or an empty entry in it, a file named `stat` or `head` in that folder would run. The order
 * stays: it decides which git is used, for example on a Mac.
 *
 * Uses the names `p` and `d`. It starts no program itself, and leaves `"$@"` alone.
 */
internal object SafePath {
    const val SET = "p=\$PATH:; PATH=; while [ -n \"\$p\" ]; do d=\${p%%:*}; p=\${p#*:}; " +
        "case \"\$d\" in /*) PATH=\${PATH:+\$PATH:}\$d;; esac; done; [ -n \"\$PATH\" ] || PATH=/usr/local/bin:/usr/bin:/bin; export PATH; "
}
