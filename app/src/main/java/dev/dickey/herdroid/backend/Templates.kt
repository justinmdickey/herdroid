package dev.dickey.herdroid.backend

import dev.dickey.herdroid.ssh.ShellQuote

/** What a read of a template file answered. */
sealed interface TemplateRead {
    /** The whole file, line ends kept. */
    data class Text(val text: String) : TemplateRead
    /** No such file. */
    object Gone : TemplateRead
    /** It is there but cannot be read. */
    object Denied : TemplateRead
    /** Longer than [TemplatesProbe.MAX_TEXT]: only its start came back, and saving that would cut the file. */
    object TooBig : TemplateRead
    /** The answer did not arrive, or was cut. */
    object Failed : TemplateRead
}

/** What a write of a template file answered. */
enum class TemplateSave { Saved, NoFolder, Failed }

/**
 * The template files of one machine: `herdr-core` keeps them as markdown in `$XDG_CONFIG_HOME/herdr-core/templates/<name>.md`
 * (its own words: "Templates are Markdown files in `~/.config/herdr-core/templates/<name>.md`: frontmatter has `name`, `description`,
 * `command` (including model); the body supplies instructions"). `templates.list` names the usable ones; these commands read and write
 * the files themselves, broken ones included, so a template that Herdr cannot run can still be looked at and fixed.
 *
 * The scripts follow the other probes: the script text is constant and every name is its own quoted argument ([ShellQuote]), so a
 * name with a quote, a `$(...)` or a line break is one word. The folder is resolved on the machine (`$XDG_CONFIG_HOME`, else
 * `$HOME/.config`), never here. Names and text travel NUL-separated, so nothing inside them can end an answer early, and the write
 * takes the text on **stdin** rather than in the command line.
 *
 * Every script keeps stderr empty on success (the SSH reader throws the answer away otherwise) and ends after [SECONDS].
 */
object TemplatesProbe {
    /** A template longer than this is cut: the editor is for a role's instructions, not for a book. */
    const val MAX_TEXT = 262_144
    /** The answer plus the marks around it. Above it there is no end mark, so it counts as failed. */
    const val MAX_BYTES = MAX_TEXT + 8_192
    /** More template files than this are not listed (there are never near this many). */
    const val MAX_NAMES = 500
    /** A little before the app stops waiting (20 s). */
    const val SECONDS = 18

    private const val DIR = "d=\"\${XDG_CONFIG_HOME:-\$HOME/.config}/herdr-core/templates\""

    private const val LIST = "exec 2>/dev/null; export LC_ALL=C; $DIR; " +
        "[ -d \"\$d\" ] || { printf '=\\000'; exit 0; }; " +
        "c=0; for f in \"\$d\"/*.md; do [ -f \"\$f\" ] || continue; " +
        "c=\$((c+1)); [ \$c -le $MAX_NAMES ] || break; n=\${f##*/}; printf '%s\\000' \"\${n%%.md}\"; done; " +
        "printf '=\\000'"

    private const val READ = "exec 2>/dev/null; $DIR; f=\"\$d/\$1.md\"; " +
        "[ -f \"\$f\" ] || { printf 'gone\\000'; exit 0; }; [ -r \"\$f\" ] || { printf 'denied\\000'; exit 0; }; " +
        "printf 'file\\000'; head -c ${MAX_TEXT + 1} \"\$f\"; printf '\\000'"

    /** Writes to a file of its own in the same folder and renames it over the template, so a reader sees the old or the new. */
    private const val WRITE = "exec 2>/dev/null; $DIR; [ -d \"\$d\" ] || { printf 'no-folder\\000'; exit 0; }; " +
        "t=\"\$d/.\$1.tmp.\$\$\"; cat > \"\$t\" || { printf 'failed\\000'; exit 0; }; " +
        "mv -- \"\$t\" \"\$d/\$1.md\" && printf 'saved\\000' || { rm -f -- \"\$t\"; printf 'failed\\000'; }"

    /** Runs the script with [args], and ends it after a time (as [FilesProbe] does: closing the SSH channel does not stop it). */
    private fun limited(body: String, vararg args: String): String {
        val outer = "exec 2>/dev/null; ${SafePath.SET}b=\$1; shift; " +
            "if timeout 5 true; then timeout $SECONDS sh -c \"\$b\" sh \"\$@\"; exit 0; fi; " +
            "sh -c \"\$b\" sh \"\$@\" & p=\$!; ( trap 'kill \$s; exit' TERM; sleep $SECONDS & s=\$!; wait \$s; kill \$p ) >/dev/null 2>&1 & w=\$!; wait \$p; kill \$w; exit 0"
        return "sh -c " + ShellQuote.single(outer) + " sh " + listOf(body, *args).joinToString(" ") { ShellQuote.single(it) }
    }

    fun listCommand(): String = limited(LIST)

    fun readCommand(name: String): String = limited(READ, name)

    /** [text] goes in on the command's own stdin. */
    fun writeCommand(name: String): String = limited(WRITE, name)

    /** A name worth sending: not empty, no slash, no NUL (one that is not UTF-8 would come back changed). */
    fun usable(name: String): Boolean = name.isNotEmpty() && '\u0000' !in name && '/' !in name && '\uFFFD' !in name

    /** NUL-separated names, sorted by the machine's own shell, and an `=` end mark. No end mark = it broke off. */
    fun parseNames(bytes: ByteArray): List<String> {
        // A trailing NUL leaves an empty last part, so the end mark is the part before it.
        val recs = String(bytes, Charsets.ISO_8859_1).split('\u0000')
        if (recs.size < 2 || recs[recs.size - 2] != "=") return emptyList()
        return recs.dropLast(2).map { utf8(it) }.filter { it.isNotEmpty() }
    }

    fun parseRead(bytes: ByteArray): TemplateRead {
        val text = String(bytes, Charsets.ISO_8859_1)
        val end = text.indexOf('\u0000')
        if (end < 0) return TemplateRead.Failed
        val head = String(bytes, 0, end, Charsets.ISO_8859_1)
        // A refusal stands on its own: only a file has text after the mark.
        when (head) { "gone" -> return TemplateRead.Gone; "denied" -> return TemplateRead.Denied; "file" -> {} else -> return TemplateRead.Failed }
        val body = text.substring(end + 1)
        val last = body.indexOf('\u0000')
        if (last < 0) return TemplateRead.Failed
        // The script reads one byte more than the limit: when it is there, the text is only the start of the file.
        if (last > MAX_TEXT) return TemplateRead.TooBig
        return TemplateRead.Text(utf8(body.substring(0, last)))
    }

    fun parseSave(bytes: ByteArray): TemplateSave = when (String(bytes, Charsets.ISO_8859_1).trimEnd('\u0000')) {
        "saved" -> TemplateSave.Saved
        "no-folder" -> TemplateSave.NoFolder
        else -> TemplateSave.Failed
    }

    /** One character per byte, so two names that are not UTF-8 stay two names (as in [FilesProbe]). */
    private fun utf8(s: String) = String(s.toByteArray(Charsets.ISO_8859_1), Charsets.UTF_8)
}

/**
 * The decisions of the template editor, without a machine: whether a save may go through, and what a new name must not be.
 *
 * A save is refused when the file changed on the machine since it was opened, or went away. **Content** is what is compared (the
 * file is read again before the write); a modification time would need a second program and differs between machines.
 */
object TemplateEdit {
    enum class Refused { Changed, /** The file is gone on the machine. */ Gone }

    /** Whether [edited] may be written over a file that held [opened] and now holds [onMachine] (null: it is gone). */
    fun check(opened: String, onMachine: String?, edited: String): Refused? = when {
        onMachine == null -> Refused.Gone
        onMachine != opened -> Refused.Changed
        else -> null
    }

    enum class NameProblem { /** Nothing was typed. */ Empty, /** A slash: the name is one file of one folder. */ Slash, /** Another template already has it. */ Taken }

    /** Why [proposed] cannot be a new template name, or null when it can. [existing] holds the names as the machine knows them. */
    fun nameProblem(existing: List<String>, proposed: String): NameProblem? {
        val n = proposed.trim()
        return when {
            n.isEmpty() -> NameProblem.Empty
            '/' in n -> NameProblem.Slash
            !TemplatesProbe.usable(n) -> NameProblem.Slash
            n in existing -> NameProblem.Taken
            else -> null
        }
    }

    /** The name a copy starts with: "<name> copy", or "<name> copy 2" and so on while that one is taken. */
    fun copyName(existing: List<String>, name: String): String {
        var i = 1
        while (true) {
            val candidate = if (i == 1) "$name copy" else "$name copy $i"
            if (candidate !in existing) return candidate
            i++
        }
    }
}