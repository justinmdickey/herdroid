package dev.dickey.herdroid.backend.detect

/**
 * A reader for the small part of TOML that Herdr's agent-detection manifests use: `key = value` pairs, `[table]` and `[[array of
 * tables]]` headers, basic and literal strings, integers, booleans, arrays and inline tables (both may span lines and carry comments
 * and trailing commas). Not a general TOML library: dates, floats and dotted keys are refused with an error.
 * Values come back as String, Long, Boolean, List and Map.
 */
object Toml {
    class TomlException(message: String) : Exception(message)

    fun parse(text: String): Map<String, Any?> = Reader(text).document()

    private class Reader(val s: String) {
        var i = 0

        fun document(): Map<String, Any?> {
            val root = LinkedHashMap<String, Any?>()
            var current: MutableMap<String, Any?> = root
            while (true) {
                skipBlank()
                if (i >= s.length) return root
                if (s[i] == '[') {
                    val array = s.startsWith("[[", i)
                    i += if (array) 2 else 1
                    val name = key()
                    skipInline()
                    expect(']'); if (array) expect(']')
                    endOfLine()
                    if (array) {
                        @Suppress("UNCHECKED_CAST")
                        val list = root.getOrPut(name) { ArrayList<Any?>() } as? MutableList<Any?> ?: fail("$name is not an array of tables")
                        current = LinkedHashMap<String, Any?>().also(list::add)
                    } else {
                        @Suppress("UNCHECKED_CAST")
                        current = root.getOrPut(name) { LinkedHashMap<String, Any?>() } as? MutableMap<String, Any?> ?: fail("$name is not a table")
                    }
                } else {
                    val k = key()
                    skipInline(); expect('='); skipInline()
                    if (k in current) fail("duplicate key $k")
                    current[k] = value()
                    endOfLine()
                }
            }
        }

        fun fail(m: String): Nothing = throw TomlException("$m at ${line()}")
        fun line() = "line " + (s.take(i).count { it == '\n' } + 1)

        fun expect(c: Char) { if (i >= s.length || s[i] != c) fail("expected '$c'"); i++ }

        /** Spaces and tabs only. */
        fun skipInline() { while (i < s.length && (s[i] == ' ' || s[i] == '\t')) i++ }

        /** Whitespace, newlines and comments. */
        fun skipBlank() {
            while (i < s.length) {
                val c = s[i]
                when {
                    c == ' ' || c == '\t' || c == '\n' || c == '\r' -> i++
                    c == '#' -> while (i < s.length && s[i] != '\n') i++
                    else -> return
                }
            }
        }

        fun endOfLine() {
            skipInline()
            if (i < s.length && s[i] == '#') while (i < s.length && s[i] != '\n') i++
            if (i < s.length && s[i] == '\r') i++
            if (i < s.length && s[i] != '\n') fail("unexpected '${s[i]}'")
        }

        fun key(): String {
            skipInline()
            if (i < s.length && (s[i] == '"' || s[i] == '\'')) return string()
            val st = i
            while (i < s.length && (s[i].isLetterOrDigit() || s[i] == '_' || s[i] == '-')) i++
            if (st == i) fail("expected a key")
            return s.substring(st, i)
        }

        fun value(): Any? {
            if (i >= s.length) fail("expected a value")
            return when (val c = s[i]) {
                '"', '\'' -> string()
                '[' -> array()
                '{' -> inlineTable()
                else -> when {
                    s.startsWith("true", i) -> { i += 4; true }
                    s.startsWith("false", i) -> { i += 5; false }
                    c == '-' || c == '+' || c.isDigit() -> integer()
                    else -> fail("unexpected '$c'")
                }
            }
        }

        fun integer(): Long {
            val st = i
            if (s[i] == '-' || s[i] == '+') i++
            while (i < s.length && (s[i].isDigit() || s[i] == '_')) i++
            if (i < s.length && (s[i] == '.' || s[i] == '-' || s[i] == ':' || s[i] == 'e' || s[i] == 'E')) fail("floats and dates are not supported")
            return s.substring(st, i).replace("_", "").toLongOrNull() ?: fail("bad integer")
        }

        fun string(): String {
            val q = s[i]
            if (s.startsWith("$q$q$q", i)) return multiLine(q)
            i++
            val b = StringBuilder()
            while (true) {
                if (i >= s.length || s[i] == '\n') fail("unterminated string")
                val c = s[i++]
                if (c == q) return b.toString()
                if (q == '\'' || c != '\\') { b.append(c); continue }
                if (i >= s.length) fail("unterminated string")
                when (val e = s[i++]) {
                    'n' -> b.append('\n'); 't' -> b.append('\t'); 'r' -> b.append('\r'); 'b' -> b.append('\b'); 'f' -> b.append('\u000C')
                    '"' -> b.append('"'); '\\' -> b.append('\\')
                    'u', 'U' -> {
                        val n = if (e == 'u') 4 else 8
                        val hex = s.substring(i, minOf(s.length, i + n))
                        if (hex.length != n) fail("bad unicode escape")
                        b.appendCodePoint(hex.toIntOrNull(16) ?: fail("bad unicode escape")); i += n
                    }
                    else -> fail("bad escape \\$e")
                }
            }
        }

        /** A triple-quoted string, literal or basic: a newline right after the opening quotes is dropped; a basic string reads escapes. */
        fun multiLine(q: Char): String {
            val close = "$q$q$q"
            i += 3
            if (s.startsWith("\r\n", i)) i += 2 else if (i < s.length && s[i] == '\n') i++
            val b = StringBuilder()
            while (true) {
                if (i >= s.length) fail("unterminated string")
                if (s.startsWith(close, i)) {
                    // Up to two quotes may sit right before the closing three.
                    var extra = 0
                    while (extra < 2 && s.startsWith(close, i + 1)) { b.append(q); i++; extra++ }
                    i += 3
                    return b.toString()
                }
                val c = s[i++]
                if (q == '\'' || c != '\\') { b.append(c); continue }
                if (i >= s.length) fail("unterminated string")
                when (val e = s[i++]) {
                    'n' -> b.append('\n'); 't' -> b.append('\t'); 'r' -> b.append('\r'); '"' -> b.append('"'); '\\' -> b.append('\\')
                    '\n' -> while (i < s.length && s[i].isWhitespace()) i++
                    else -> fail("bad escape \\$e")
                }
            }
        }

        fun array(): List<Any?> {
            expect('[')
            val out = ArrayList<Any?>()
            while (true) {
                skipBlank()
                if (i < s.length && s[i] == ']') { i++; return out }
                out.add(value())
                skipBlank()
                if (i < s.length && s[i] == ',') i++ else if (i < s.length && s[i] != ']') fail("expected ',' or ']'")
            }
        }

        fun inlineTable(): Map<String, Any?> {
            expect('{')
            val out = LinkedHashMap<String, Any?>()
            while (true) {
                skipBlank()
                if (i < s.length && s[i] == '}') { i++; return out }
                val k = key()
                skipInline(); expect('='); skipInline()
                if (k in out) fail("duplicate key $k")
                out[k] = value()
                skipBlank()
                if (i < s.length && s[i] == ',') i++ else if (i < s.length && s[i] != '}') fail("expected ',' or '}'")
            }
        }
    }
}
