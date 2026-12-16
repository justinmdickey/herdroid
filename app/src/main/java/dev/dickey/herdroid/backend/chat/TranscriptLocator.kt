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
     * With [notBeforeSec] a newest file last written before it is not taken (file-based programs; the database ones ignore it).
     * Null for a program with no parser.
     */
    fun command(program: AgentProgram, cwd: String, sessionId: String?, notBeforeSec: Long? = null): String? {
        val id = sessionId?.takeIf { validId(it) }
        // A folder lookup (no id) may only take a file written since the terminal started, or a fresh Claude in ~ would open the
        // last conversation held there. The cutoff is a number, so it goes into the script text safely.
        val since = if (id == null) notBeforeSec?.takeIf { it > 0 }?.let { "[ \"\${t#* }\" -ge $it ] || exit 0; " }.orEmpty() else ""
        val emit = STAT + since + "[ -n \"\$t\" ] && printf 'T\\t%s\\t%s\\t%s\\n' \"\$f\" \"\${t% *}\" \"\${t#* }\"; true"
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
            AgentProgram.Qwen -> if (id != null)
                run("q=\"\${QWEN_HOME:-\$HOME/.qwen}\"; f=\$(ls -t \"\$q\"/projects/*/chats/\"\$1\".jsonl 2>/dev/null | head -n 1); [ -n \"\$f\" ] || exit 0; $emit", id)
            else if (cwd.isBlank()) null
            else run(
                // Qwen names the folder after the path with every non-alphanumeric character as `-`; `.ledger.jsonl` files are bookkeeping.
                "q=\"\${QWEN_HOME:-\$HOME/.qwen}\"; e=\$(printf %s \"\$1\" | sed 's/[^A-Za-z0-9]/-/g'); f=\$(ls -t \"\$q/projects/\$e/chats\"/*.jsonl 2>/dev/null | grep -v '[.]ledger[.]jsonl\$' | head -n 1); [ -n \"\$f\" ] || exit 0; $emit",
                cwd.trimEnd('/'),
            )
            AgentProgram.Gemini -> if (id != null)
                run("f=\$(ls -t \"\$HOME\"/.gemini/tmp/*/chats/session-*-\"\$(printf %s \"\$1\" | cut -c1-8)\".jsonl 2>/dev/null | head -n 1); [ -n \"\$f\" ] || exit 0; $emit", id)
            else if (cwd.isBlank()) null
            else run(
                // The project folder is the sha256 of the path (older Gemini) or the short name projects.json gives it (newer).
                "g=\"\$HOME/.gemini\"; h=\$(printf %s \"\$1\" | { sha256sum 2>/dev/null || shasum -a 256; } | cut -d' ' -f1); " +
                    "s=\$(grep -F -- \"\\\"\$1\\\":\" \"\$g/projects.json\" 2>/dev/null | head -n 1 | sed 's/.*: *\"\\([a-z0-9-]*\\)\".*/\\1/'); " +
                    "f=\$(ls -t \"\$g/tmp/\$h\"/chats/session-*.jsonl \"\$g/tmp/\${s:-none}\"/chats/session-*.jsonl 2>/dev/null | head -n 1); [ -n \"\$f\" ] || exit 0; $emit",
                cwd.trimEnd('/'),
            )
            AgentProgram.Kimi -> if (id != null)
                run("k=\"\${KIMI_SHARE_DIR:-\$HOME/.kimi}\"; f=\$(ls -t \"\$k\"/sessions/*/\"\$1\"/context.jsonl 2>/dev/null | head -n 1); [ -n \"\$f\" ] || exit 0; $emit", id)
            else if (cwd.isBlank()) null
            else run(
                "k=\"\${KIMI_SHARE_DIR:-\$HOME/.kimi}\"; h=\$(printf %s \"\$1\" | { md5sum 2>/dev/null || md5 -q; } | cut -d' ' -f1); f=\$(ls -t \"\$k/sessions/\$h\"/*/context.jsonl 2>/dev/null | head -n 1); [ -n \"\$f\" ] || exit 0; $emit",
                cwd.trimEnd('/'),
            )
            // Aider has no session ids: its history file sits in the folder it was started in (the git root), so walk up a few levels.
            AgentProgram.Aider -> if (cwd.isBlank()) null else run(
                "d=\"\$1\"; f=; n=0; while [ \$n -lt 6 ]; do if [ -f \"\$d/.aider.chat.history.md\" ]; then f=\"\$d/.aider.chat.history.md\"; break; fi; " +
                    "if [ \"\$d\" = / ] || [ -z \"\$d\" ]; then break; fi; d=\$(dirname \"\$d\"); n=\$((n+1)); done; [ -n \"\$f\" ] || exit 0; $emit",
                cwd.trimEnd('/').ifEmpty { "/" },
            )
            AgentProgram.Crush -> if (cwd.isBlank()) null else runPy(CRUSH_LOCATE, cwd.trimEnd('/'), id.orEmpty())
            AgentProgram.Goose -> if (cwd.isBlank() && id == null) null else runPy(GOOSE_LOCATE, cwd.trimEnd('/'), id.orEmpty())
            else -> null
        }
    }

    /** Programs whose conversation is rows in a database: read by [rowsCommand] (an id offset), not by byte range. */
    fun usesRows(program: AgentProgram?): Boolean = program == AgentProgram.Hermes || program == AgentProgram.Crush || program == AgentProgram.Goose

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

    /** Crush keeps one database per project (`<folder>/.crush/crush.db`) with no folder column: the newest top-level session in it. */
    private val CRUSH_LOCATE = """
import os, sqlite3, sys, urllib.parse
cwd, sid = sys.argv[1], sys.argv[2]
db = os.path.join(cwd, '.crush', 'crush.db')
if not os.path.exists(db): sys.exit(0)
c = sqlite3.connect('file:' + urllib.parse.quote(db) + '?mode=ro', uri=True, timeout=2)
if sid: r = c.execute('select id from sessions where id=?', (sid,)).fetchone()
else: r = c.execute('select id from sessions where parent_session_id is null order by updated_at desc limit 1').fetchone()
if r: print('T\t%s\t0\t%d\t%s' % (db, int(os.path.getmtime(db)), r[0]))
""".trim()

    /**
     * Crush rewrites a message row while the reply streams in, so rows are followed by `updated_at`, not by id: every message from the
     * earliest one changed since the last read is sent again (the parser replaces what it showed). Header `S <newest update> 0 <same>`.
     */
    private val CRUSH_ROWS = """
import json, sqlite3, sys, urllib.parse
db, sid, off = sys.argv[1], sys.argv[2], int(sys.argv[3])
try:
    c = sqlite3.connect('file:' + urllib.parse.quote(db) + '?mode=ro', uri=True, timeout=2)
    c.row_factory = sqlite3.Row
    top = c.execute('select coalesce(max(updated_at), 0) from messages where session_id=?', (sid,)).fetchone()[0]
    if off < 0: rows = c.execute('select * from (select * from messages where session_id=? order by created_at desc, rowid desc limit 300) order by created_at, rowid', (sid,)).fetchall()
    else: rows = c.execute('select * from messages where session_id=? and created_at >= coalesce((select min(created_at) from messages where session_id=? and updated_at >= ?), 9223372036854775807) order by created_at, rowid limit 500', (sid, sid, off)).fetchall()
except Exception:
    print('E'); sys.exit(0)
keep = ('id', 'role', 'parts', 'created_at', 'model')
print('S %d 0 %d' % (top, max(top, off)))
for r in rows:
    d = {k: r[k] for k in keep if k in r.keys()}
    if isinstance(d.get('parts'), str) and len(d['parts']) > 6000000: d['parts'] = '[]'
    sys.stdout.write(json.dumps(d, ensure_ascii=False, default=str) + '\n')
""".trim()

    /** goose: `<data dir>/sessions/sessions.db`, the data dir being `GOOSE_PATH_ROOT/data`, the XDG data home, or macOS's Application Support. */
    private val GOOSE_LOCATE = """
import os, sqlite3, sys, urllib.parse
cwd, sid = sys.argv[1], sys.argv[2]
h = os.path.expanduser('~'); e = os.environ
roots = []
if e.get('GOOSE_PATH_ROOT'): roots.append(os.path.join(e['GOOSE_PATH_ROOT'], 'data'))
roots += [os.path.join(e.get('XDG_DATA_HOME') or os.path.join(h, '.local', 'share'), 'goose'), os.path.join(h, 'Library', 'Application Support', 'Block', 'goose')]
db = next((os.path.join(r, 'sessions', 'sessions.db') for r in roots if os.path.exists(os.path.join(r, 'sessions', 'sessions.db'))), None)
if not db: sys.exit(0)
c = sqlite3.connect('file:' + urllib.parse.quote(db) + '?mode=ro', uri=True, timeout=2)
if sid: r = c.execute('select id from sessions where id=?', (sid,)).fetchone()
else: r = c.execute('select id from sessions where working_dir=? order by updated_at desc limit 1', (cwd,)).fetchone()
if r: print('T\t%s\t0\t%d\t%s' % (db, int(os.path.getmtime(db)), r[0]))
""".trim()

    private val GOOSE_ROWS = """
import json, sqlite3, sys, urllib.parse
db, sid, off = sys.argv[1], sys.argv[2], int(sys.argv[3])
try:
    c = sqlite3.connect('file:' + urllib.parse.quote(db) + '?mode=ro', uri=True, timeout=2)
    c.row_factory = sqlite3.Row
    top = c.execute('select coalesce(max(id), 0) from messages where session_id=?', (sid,)).fetchone()[0]
    if off < 0: rows = c.execute('select * from (select * from messages where session_id=? order by id desc limit 300) order by id', (sid,)).fetchall()
    else: rows = c.execute('select * from messages where session_id=? and id>? order by id limit 500', (sid, off)).fetchall()
except Exception:
    print('E'); sys.exit(0)
keep = ('id', 'role', 'content_json', 'created_timestamp', 'metadata_json')
last = rows[-1]['id'] if rows else max(off, 0)
print('S %d 0 %d' % (top, last))
for r in rows:
    d = {k: r[k] for k in keep if k in r.keys()}
    if isinstance(d.get('content_json'), str) and len(d['content_json']) > 6000000: d['content_json'] = '[]'
    sys.stdout.write(json.dumps(d, ensure_ascii=False, default=str) + '\n')
""".trim()

    /** Output: a header `S <newest id> 0 <last id sent>` then one JSON line per message row; `E` when unreadable. Offset -1 = the last 300 rows. */
    fun rowsCommand(r: TranscriptRef, offset: Long, program: AgentProgram = AgentProgram.Hermes): String =
        runPy(when (program) { AgentProgram.Crush -> CRUSH_ROWS; AgentProgram.Goose -> GOOSE_ROWS; else -> HERMES_ROWS }, r.path, r.key.orEmpty(), offset.toString())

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
