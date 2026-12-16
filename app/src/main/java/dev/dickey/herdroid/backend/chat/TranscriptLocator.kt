package dev.dickey.herdroid.backend.chat

import dev.dickey.herdroid.backend.AgentProgram
import dev.dickey.herdroid.ssh.ShellQuote

/** A transcript file found on the machine. */
data class TranscriptRef(val path: String, val size: Long, val mtimeSec: Long)

/**
 * The read-only shell commands that find and read a transcript. Every changing value (folder, id, path, offset) goes in as a
 * separate quoted argument of a constant `sh -c` script, never into the script text, so a folder named `x'; rm -rf ~` is only a name.
 */
object TranscriptLocator {
    /** A session id the program prints: letters, digits, dashes and underscores. Anything else is not used to pick a file. */
    private val ID = Regex("[A-Za-z0-9_-]{8,80}")

    fun validId(id: String?): Boolean = id != null && ID.matches(id)

    private fun run(script: String, vararg args: String): String = "sh -c " + ShellQuote.single(script) + " sh " + args.joinToString(" ") { ShellQuote.single(it) }

    private const val STAT = "t=\$(stat -c '%s %Y' \"\$f\" 2>/dev/null || stat -f '%z %m' \"\$f\" 2>/dev/null); "

    /**
     * Prints `T<TAB>path<TAB>size<TAB>mtime` for the newest transcript of [program] in [cwd] (or the one with [sessionId]); nothing when none.
     * Null for a program with no parser.
     */
    fun command(program: AgentProgram, cwd: String, sessionId: String?): String? {
        val id = sessionId?.takeIf { validId(it) }
        val emit = STAT + "[ -n \"\$t\" ] && printf 'T\\t%s\\t%s\\t%s\\n' \"\$f\" \"\${t% *}\" \"\${t#* }\"; true"
        return when (program) {
            AgentProgram.Claude -> if (id != null)
                run("f=\$(ls -t \"\$HOME\"/.claude/projects/*/\"\$1\".jsonl 2>/dev/null | head -n 1); [ -n \"\$f\" ] || exit 0; $emit", id)
            else if (cwd.isBlank()) null
            else run(
                "e=\$(printf %s \"\$1\" | sed 's/[^A-Za-z0-9]/-/g'); f=\$(ls -t \"\$HOME/.claude/projects/\$e\"/*.jsonl 2>/dev/null | head -n 1); [ -n \"\$f\" ] || exit 0; $emit",
                cwd.trimEnd('/'),
            )
            AgentProgram.Codex -> if (id != null)
                run("f=\$(ls -t \"\$HOME\"/.codex/sessions/*/*/*/rollout-*-\"\$1\".jsonl 2>/dev/null | head -n 1); [ -n \"\$f\" ] || exit 0; $emit", id)
            else if (cwd.isBlank()) null
            else run(
                "f=; for c in \$(ls -t \"\$HOME\"/.codex/sessions/*/*/*/rollout-*.jsonl 2>/dev/null | head -n 30); do " +
                    "if head -n 1 \"\$c\" | grep -qF -- \"\$1\"; then f=\$c; break; fi; done; [ -n \"\$f\" ] || exit 0; $emit",
                "\"cwd\":\"" + jsonEscape(cwd.trimEnd('/')) + "\"",
            )
            else -> null
        }
    }

    fun parse(lines: List<String>): TranscriptRef? = lines.firstNotNullOfOrNull { l ->
        val f = l.split('\t')
        if (f.size != 4 || f[0] != "T" || f[1].isBlank()) return@firstNotNullOfOrNull null
        TranscriptRef(f[1], f[2].trim().toLongOrNull() ?: return@firstNotNullOfOrNull null, f[3].trim().toLongOrNull() ?: 0)
    }

    private const val READ_SCRIPT =
        "f=\"\$1\"; o=\"\$2\"; cap=\"\$3\"; chunk=\"\$4\"; [ -r \"\$f\" ] || { echo E; exit 0; }; " +
            "s=\$(wc -c < \"\$f\" | tr -d ' '); if [ \"\$o\" -lt 0 ]; then if [ \"\$s\" -gt \"\$cap\" ]; then o=\$((s-cap)); else o=0; fi; fi; " +
            "printf 'S %s %s\\n' \"\$s\" \"\$o\"; if [ \"\$o\" -lt \"\$s\" ]; then tail -c +\$((o+1)) \"\$f\" | head -c \"\$chunk\"; fi"

    /**
     * Reads [path] from byte [offset] (negative = the last [INITIAL_CAP] bytes). Output: a header `S <size> <startOffset>` then up to
     * [CHUNK] bytes from there; or `E` when the file cannot be read.
     */
    fun readCommand(path: String, offset: Long): String = run(READ_SCRIPT, path, offset.toString(), INITIAL_CAP.toString(), CHUNK.toString())

    const val INITIAL_CAP = 2_000_000
    const val CHUNK = 1_000_000

    /** What [readCommand] printed: the header and the bytes after it. Null when unreadable. */
    data class Chunk(val size: Long, val start: Long, val bytes: ByteArray)

    fun parseRead(out: ByteArray): Chunk? {
        val nl = out.indexOf('\n'.code.toByte())
        if (nl < 0) return null
        val head = String(out, 0, nl, Charsets.UTF_8).split(' ')
        if (head.size != 3 || head[0] != "S") return null
        val size = head[1].toLongOrNull() ?: return null
        val start = head[2].toLongOrNull() ?: return null
        return Chunk(size, start, out.copyOfRange(nl + 1, out.size))
    }

    private fun jsonEscape(s: String): String = buildString {
        for (c in s) when (c) {
            '"' -> append("\\\""); '\\' -> append("\\\\"); '\n' -> append("\\n"); '\r' -> append("\\r"); '\t' -> append("\\t")
            else -> if (c < ' ') append(String.format("\\u%04x", c.code)) else append(c)
        }
    }
}
