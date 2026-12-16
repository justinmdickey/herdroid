package dev.dickey.herdroid.backend.chat

import dev.dickey.herdroid.backend.AgentProgram
import dev.dickey.herdroid.ssh.ShellQuote

/** A transcript file found on the machine. */
data class TranscriptRef(val path: String, val size: Long, val mtimeSec: Long, /** What picks the conversation inside [path] when the file is a database. */ val key: String? = null)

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
            AgentProgram.Pi -> if (id != null)
                run("d=\"\${PI_CODING_AGENT_DIR:-\$HOME/.pi/agent}\"; f=\$(ls -t \"\$d\"/sessions/*/*_\"\$1\".jsonl 2>/dev/null | head -n 1); [ -n \"\$f\" ] || exit 0; $emit", id)
            else if (cwd.isBlank()) null
            else run(
                // Pi names the folder `--<path without its first slash, with / \ : as ->--`.
                "d=\"\${PI_CODING_AGENT_DIR:-\$HOME/.pi/agent}\"; e=\$(printf %s \"\$1\" | sed 's|^/||; s|[/\\\\:]|-|g'); f=\$(ls -t \"\$d/sessions/--\$e--\"/*.jsonl 2>/dev/null | head -n 1); [ -n \"\$f\" ] || exit 0; $emit",
                cwd.trimEnd('/'),
            )
            AgentProgram.Hermes -> if (cwd.isBlank() && id == null) null else runPy(HERMES_LOCATE, cwd.trimEnd('/'), id.orEmpty())
            else -> null
        }
    }

    /** Programs whose conversation is rows in a database: read by [rowsCommand] (an id offset), not by byte range. */
    fun usesRows(program: AgentProgram?): Boolean = program == AgentProgram.Hermes

    private fun runPy(py: String, vararg args: String): String =
        run("command -v python3 >/dev/null 2>&1 || exit 0; py=\"\$1\"; shift; exec python3 -c \"\$py\" \"\$@\"", py, *args)

    private val HERMES_LOCATE = """
import os, sqlite3, sys
db = os.path.join(os.environ.get('HERMES_HOME') or os.path.expanduser('~/.hermes'), 'state.db')
if not os.path.exists(db): sys.exit(0)
c = sqlite3.connect('file:' + db + '?mode=ro', uri=True, timeout=2)
cwd, sid = sys.argv[1], sys.argv[2]
if sid: r = c.execute('select id from sessions where id=?', (sid,)).fetchone()
else: r = c.execute('select id from sessions where cwd=? order by coalesce(last_activity_at, started_at) desc limit 1', (cwd,)).fetchone()
if r: print('T\t%s\t0\t%d\t%s' % (db, int(os.path.getmtime(db)), r[0]))
""".trim()

    private val HERMES_ROWS = """
import json, sqlite3, sys
db, sid, off = sys.argv[1], sys.argv[2], int(sys.argv[3])
try:
    c = sqlite3.connect('file:' + db + '?mode=ro', uri=True, timeout=2)
    c.row_factory = sqlite3.Row
    top = c.execute('select coalesce(max(id), 0) from messages where session_id=?', (sid,)).fetchone()[0]
    if off < 0: rows = c.execute('select * from (select * from messages where session_id=? and active=1 order by id desc limit 300) order by id', (sid,)).fetchall()
    else: rows = c.execute('select * from messages where session_id=? and active=1 and id>? order by id limit 500', (sid, off)).fetchall()
except Exception:
    print('E'); sys.exit(0)
keep = ('id', 'role', 'content', 'tool_call_id', 'tool_calls', 'tool_name', 'timestamp', 'reasoning')
last = rows[-1]['id'] if rows else max(off, 0)
print('S %d 0 %d' % (top, last))
for r in rows:
    d = {k: r[k] for k in keep if k in r.keys()}
    sys.stdout.write(json.dumps(d, ensure_ascii=False, default=str) + '\n')
""".trim()

    /** Output: a header `S <newest id> 0 <last id sent>` then one JSON line per message row; `E` when unreadable. Offset -1 = the last 300 rows. */
    fun rowsCommand(r: TranscriptRef, offset: Long): String = runPy(HERMES_ROWS, r.path, r.key.orEmpty(), offset.toString())

    fun parse(lines: List<String>): TranscriptRef? = lines.firstNotNullOfOrNull { l ->
        val f = l.split('\t')
        if (f.size !in 4..5 || f[0] != "T" || f[1].isBlank()) return@firstNotNullOfOrNull null
        TranscriptRef(f[1], f[2].trim().toLongOrNull() ?: return@firstNotNullOfOrNull null, f[3].trim().toLongOrNull() ?: 0, f.getOrNull(4)?.trim()?.ifBlank { null })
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
    data class Chunk(val size: Long, val start: Long, val bytes: ByteArray, /** Row mode only: the id of the last row in [bytes]. */ val lastRow: Long = 0)

    fun parseRead(out: ByteArray): Chunk? {
        val nl = out.indexOf('\n'.code.toByte())
        if (nl < 0) return null
        val head = String(out, 0, nl, Charsets.UTF_8).split(' ')
        if ((head.size != 3 && head.size != 4) || head[0] != "S") return null
        val size = head[1].toLongOrNull() ?: return null
        val start = head[2].toLongOrNull() ?: return null
        return Chunk(size, start, out.copyOfRange(nl + 1, out.size), head.getOrNull(3)?.toLongOrNull() ?: 0)
    }

    private fun jsonEscape(s: String): String = buildString {
        for (c in s) when (c) {
            '"' -> append("\\\""); '\\' -> append("\\\\"); '\n' -> append("\\n"); '\r' -> append("\\r"); '\t' -> append("\\t")
            else -> if (c < ' ') append(String.format("\\u%04x", c.code)) else append(c)
        }
    }
}
