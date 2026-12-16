package dev.dickey.herdroid.data

/** The folders the New session sheet offers: pure list handling, so a JVM test can pin it. */
object Recents {
    const val MAX = 12

    /** [dir] moved to the front of [list] (no duplicates), at most [max] long. A blank [dir] changes nothing. */
    fun push(list: List<String>, dir: String, max: Int = MAX): List<String> {
        val d = dir.trim().trimEnd('/').ifEmpty { if (dir.isBlank()) return list else "/" }
        return (listOf(d) + list.filter { it != d }).take(max)
    }

    /** The folders to offer: the pinned ones first, then the remembered ones, then the folders of sessions already running on that machine, no duplicates. */
    fun offer(saved: List<String>, live: List<String>, max: Int = MAX, pinned: List<String> = emptyList()): List<String> {
        val pins = pinned.map { it.trim().trimEnd('/') }.filter { it.isNotEmpty() }.distinct()
        val rest = (saved + live.map { it.trim().trimEnd('/') }.filter { it.isNotEmpty() }).distinct().filter { it !in pins }
        // Pinned folders always come first and are never cut off by the cap.
        return pins + rest.take((max - pins.size).coerceAtLeast(0))
    }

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

/** How often each agent was started on a machine, and the order the New session tiles use because of it. Pure, so a JVM test can pin it. */
object AgentUse {
    /** Most used first; equal counts keep the order the app lists them in. */
    fun sorted(names: List<String>, uses: Map<String, Int>): List<String> =
        names.withIndex().sortedWith(compareBy({ -(uses[it.value] ?: 0) }, { it.index })).map { it.value }

    fun bump(uses: Map<String, Int>, name: String): Map<String, Int> =
        if (name.isBlank()) uses else uses + (name to ((uses[name] ?: 0) + 1))

    fun encode(uses: Map<String, Int>): String = uses.entries.filter { it.value > 0 }.joinToString("\n") { "${it.key}=${it.value}" }

    fun decode(raw: String?): Map<String, Int> =
        raw.orEmpty().lines().mapNotNull { l -> l.split('=', limit = 2).takeIf { it.size == 2 && it[0].isNotBlank() }?.let { p -> p[1].trim().toIntOrNull()?.let { p[0] to it } } }.toMap()
}
