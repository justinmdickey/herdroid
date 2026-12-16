package dev.dickey.herdroid.data

/** The folders the New session sheet offers: pure list handling, so a JVM test can pin it. */
object Recents {
    const val MAX = 5

    /** [dir] moved to the front of [list] (no duplicates), at most [max] long. A blank [dir] changes nothing. */
    fun push(list: List<String>, dir: String, max: Int = MAX): List<String> {
        val d = dir.trim().trimEnd('/').ifEmpty { if (dir.isBlank()) return list else "/" }
        return (listOf(d) + list.filter { it != d }).take(max)
    }

    /** The folders to offer: the remembered ones first, then the folders of sessions already running on that machine, no duplicates. */
    fun offer(saved: List<String>, live: List<String>, max: Int = MAX): List<String> =
        (saved + live.map { it.trim().trimEnd('/') }.filter { it.isNotEmpty() }).distinct().take(max)

    /** "/home/me/work/app" with home "/home/me" is "~/work/app"; the home folder itself is "~"; anything else is left as it is. */
    fun short(path: String, home: String): String {
        val p = path.trim()
        val h = home.trimEnd('/')
        return when {
            p.isEmpty() -> "~"
            h.isNotEmpty() && p == h -> "~"
            h.isNotEmpty() && p.startsWith("$h/") -> "~" + p.substring(h.length)
            else -> p
        }
    }
}
