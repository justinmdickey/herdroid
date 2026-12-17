package dev.dickey.herdroid.ui.links

import java.net.IDN

/**
 * A web address that may be opened: http or https, nothing else. [url] is both what is shown and what is opened. It is plain ASCII: a
 * host in other letters is in its `xn--` form and everything else unusual is percent-encoded, so look-alike letters, invisible
 * characters and right-to-left marks cannot hide in it.
 */
data class WebAddress(
    val url: String,
    /** Where it really goes, without `user@` and the port. */
    val host: String,
    /** Ask before opening: not encrypted, or written in a way that can fool the eye. */
    val ask: Boolean,
) {
    val encrypted: Boolean get() = url.startsWith("https:")

    /** Whether the words on the screen already say this address. Anything else is a link that names one thing and opens another. */
    fun shownAs(text: String): Boolean {
        val t = text.trim()
        // Look-alike letters and invisible marks turn into the same address, but what a person reads is another one.
        if (t.any { it.code > 127 }) return false
        return same(parse(t)) || encrypted && same(parse("https://$t"))
    }

    private fun same(o: WebAddress?) = o != null && o.url.removeSuffix("/") == url.removeSuffix("/")

    companion object {
        private val PARTS = Regex("^(https?)://([^/?#\\\\]*)(.*)$", setOf(RegexOption.IGNORE_CASE, RegexOption.DOT_MATCHES_ALL))
        private val HOST = Regex("[A-Za-z0-9_-]+(\\.[A-Za-z0-9_-]+)*\\.?")
        private val IPV6 = Regex("\\[[0-9A-Fa-f:.]+]")
        private val IPV4 = Regex("((25[0-5]|2[0-4]\\d|1\\d\\d|[1-9]?\\d)(\\.|$)){4}")
        /** A last part like this makes browsers read the whole host as a number: `https://3232235777` is an IP address in disguise. */
        private val NUMBER = Regex("(\\d+|0[xX][0-9A-Fa-f]*)\\.?")
        private const val SAFE = "-._~:/?#[]@!$&'()*+,;=%"

        /** Null for everything that is not a whole web address. */
        fun parse(raw: String): WebAddress? {
            if (raw.length > LinkFinder.MAX_URL) return null
            val (scheme, authority, rest) = PARTS.find(raw)?.destructured ?: return null
            // Browsers read a backslash as a slash, people do not.
            if (rest.startsWith("\\")) return null
            val at = authority.lastIndexOf('@')
            val hostPort = authority.substring(at + 1)
            val colon = if (hostPort.startsWith("[")) hostPort.indexOf(':', hostPort.indexOf(']').coerceAtLeast(0)) else hostPort.indexOf(':')
            val named = if (colon < 0) hostPort else hostPort.substring(0, colon)
            val port = if (colon < 0) "" else hostPort.substring(colon + 1)
            if (port.any { it !in '0'..'9' } || port.length > 5 || (port.toIntOrNull() ?: 0) > 65535) return null
            val foreign = named.any { it.code > 127 }
            val host = (if (foreign) runCatching { IDN.toASCII(named) }.getOrNull() ?: return null else named).lowercase()
            // Checked after the conversion: it can turn one odd letter into a slash.
            if (host.length > 253 || !(HOST.matches(host) && host.any { it.isLetterOrDigit() } || IPV6.matches(host))) return null
            val disguised = NUMBER.matches(host.trimEnd('.').substringAfterLast('.')) && !IPV4.matches(host)
            val secure = scheme.equals("https", ignoreCase = true)
            val url = buildString {
                append(if (secure) "https://" else "http://")
                if (at >= 0) append(encode(authority.substring(0, at))).append('@')
                append(host)
                if (port.isNotEmpty()) append(':').append(port)
                append(encode(rest))
            }
            return WebAddress(url, host, ask = !secure || at >= 0 || foreign || disguised)
        }

        private fun encode(s: String): String {
            if (s.all(::safe)) return s
            return buildString {
                for (b in s.toByteArray()) {
                    val c = b.toInt() and 0xFF
                    if (c < 128 && safe(c.toChar())) append(c.toChar()) else append('%').append(c.toString(16).uppercase().padStart(2, '0'))
                }
            }
        }

        private fun safe(c: Char) = c in 'a'..'z' || c in 'A'..'Z' || c in '0'..'9' || c in SAFE
    }
}
