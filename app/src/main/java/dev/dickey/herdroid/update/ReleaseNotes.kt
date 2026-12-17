package dev.dickey.herdroid.update

/** One release's brief notes: a version heading and its bullets. */
data class ReleaseNote(val version: String, val bullets: List<String>)

/** What the What's new screen shows: the notes list, newest first, with the installed version marked. */
data class NotesEntry(val note: ReleaseNote, val isCurrent: Boolean, val isNew: Boolean = false)

/**
 * Parses RELEASE_NOTES.md (also a GitHub release body): `## X.Y.Z` sections of `- ` bullets. Anything else (a title,
 * prose, the APK footer after a `---` line) is skipped; a section with no bullets is dropped. Order is kept as written.
 */
object ReleaseNotesParser {
    fun parse(text: String): List<ReleaseNote> {
        val out = ArrayList<ReleaseNote>()
        var version: String? = null
        var bullets = ArrayList<String>()
        fun flush() { version?.let { v -> if (bullets.isNotEmpty()) out += ReleaseNote(v, bullets) }; bullets = ArrayList() }
        for (raw in text.lineSequence()) {
            val line = raw.trim()
            when {
                line == "##" || line.startsWith("## ") -> { flush(); version = line.removePrefix("##").trim().takeIf { it.isNotEmpty() } }
                line == "---" -> { flush(); version = null }
                version != null && (line.startsWith("- ") || line.startsWith("* ")) -> line.drop(2).trim().takeIf { it.isNotEmpty() }?.let(bullets::add)
            }
        }
        flush()
        return out
    }

    /** A GitHub release body is one section's bullets with no heading: wrap them under [version]. Null when it has none. */
    fun fromBody(version: String, body: String): ReleaseNote? {
        val parsed = parse(body).firstOrNull { Versions.parse(it.version) != null && !Versions.isNewer(it.version, version) && !Versions.isNewer(version, it.version) }
        if (parsed != null) return parsed
        return parse("## $version\n${body.substringBefore("\n---")}").firstOrNull()
    }

    /**
     * The list for the screen: released versions only ("Unreleased" is hidden), the installed one marked, and a waiting update's
     * notes put on top when the bundled file does not have them yet.
     */
    fun entries(notes: List<ReleaseNote>, currentVersion: String, incoming: ReleaseNote? = null): List<NotesEntry> {
        val released = notes.filter { Versions.parse(it.version) != null }
        val list = released.map { NotesEntry(it, isCurrent = sameVersion(it.version, currentVersion)) }
        if (incoming == null || released.any { sameVersion(it.version, incoming.version) }) return list
        return listOf(NotesEntry(incoming, isCurrent = false, isNew = true)) + list
    }

    private fun sameVersion(a: String, b: String): Boolean {
        val x = Versions.parse(a) ?: return false; val y = Versions.parse(b) ?: return false
        return !Versions.isNewer(a, b) && !Versions.isNewer(b, a) && x.isNotEmpty() && y.isNotEmpty()
    }
}
