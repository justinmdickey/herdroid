package dev.dickey.herdroid.backend.detect

import java.util.regex.Pattern

/**
 * Herdr's agent-detection manifests: per agent, a list of rules, each naming a screen region, some matchers and the state it means.
 * This is the evaluator, a port of the matching half of Herdr's `src/detect/manifest.rs` (Apache-2.0, see NOTICE). The data files
 * are Herdr's own, bundled unchanged under `resources/agent-detection`.
 *
 * A rule matches when its region satisfies every matcher in it: `contains` (case blind), `regex`, `line_regex` (some line), `all`,
 * `any` (one of the nested gates) and `not` (none of them). Of all matching rules the one with the highest priority decides; on a
 * tie the earlier rule in the file.
 */
class DetectionManifest private constructor(
    val id: String,
    val version: String,
    val minEngine: Int,
    val aliases: List<String>,
    val rules: List<Rule>,
) {
    enum class State { Idle, Working, Blocked, Unknown }

    class Rule internal constructor(
        val id: String, val state: State, val priority: Int, val region: String, val skipStateUpdate: Boolean, internal val gate: Gate,
    )

    internal class Gate(
        val all: List<Gate>, val any: List<Gate>, val not: List<Gate>,
        val contains: List<String>, val regex: List<Pattern>, val lineRegex: List<Pattern>, val literals: List<String>,
    )

    /** What won: the [rule], and the screen region it matched in. */
    data class Match(val rule: Rule, val regionText: String) {
        val state get() = rule.state
        val skipped get() = rule.skipStateUpdate
    }

    /** The winning rule for [input], or null when none matched. */
    fun evaluate(input: ScreenRegions.Input): Match? {
        var best: Match? = null
        for (r in rules) {
            val text = ScreenRegions.region(input, r.region)
            if (!matches(r.gate, text, text.lowercase())) continue
            if (best != null && best.rule.priority >= r.priority) continue
            best = Match(r, text)
        }
        return best
    }

    /** Every literal the rule looks for ("contains" needles anywhere in its gates), for showing what the screen asked. */
    fun literals(rule: Rule): List<String> = rule.gate.literals

    private fun matches(g: Gate, text: String, lower: String): Boolean {
        if (!g.contains.all { lower.contains(it) }) return false
        if (!g.regex.all { it.matcher(text).find() }) return false
        if (g.lineRegex.isNotEmpty()) {
            val lines = ScreenRegions.lines(text)
            if (!g.lineRegex.all { p -> lines.any { p.matcher(it).find() } }) return false
        }
        if (!g.all.all { matches(it, text, lower) }) return false
        if (g.any.isNotEmpty() && g.any.none { matches(it, text, lower) }) return false
        if (g.not.any { matches(it, text, lower) }) return false
        return true
    }

    companion object {
        /** The newest rule layout this evaluator understands (Herdr's `min_engine_version`). */
        const val ENGINE = 3

        private const val MAX_RULES = 128
        private const val MAX_DEPTH = 8

        /**
         * Rust's `regex` syntax to a java Pattern: `.` and anchors only know `\n`, `\s`, `\w`, `\d` and `\b` are Unicode aware
         * (as they are in Rust). Every pattern shipped in the manifests compiles (a unit test).
         */
        internal fun compile(p: String): Pattern = try {
            Pattern.compile(translate(p), Pattern.UNIX_LINES or Pattern.UNICODE_CHARACTER_CLASS)
        } catch (e: IllegalArgumentException) {
            // Android's regex engine (ICU) is Unicode-aware already and refuses the flag the JVM needs for that.
            Pattern.compile(translate(p), Pattern.UNIX_LINES)
        }

        /** The two spellings Rust has and Java does not: `\u{fe0f}` (Java: `\x{fe0f}`) and `\p{Alphabetic}` (Java: `\p{IsAlphabetic}`). */
        internal fun translate(p: String): String {
            val b = StringBuilder()
            var i = 0
            while (i < p.length) {
                val c = p[i]
                if (c != '\\' || i + 1 >= p.length) { b.append(c); i++; continue }
                val n = p[i + 1]
                when {
                    n == 'u' && p.startsWith("{", i + 2) -> { b.append("\\x"); i += 2 }
                    (n == 'p' || n == 'P') && p.startsWith("{Alphabetic}", i + 2) -> { b.append('\\').append(n).append("{IsAlphabetic}"); i += 2 + "{Alphabetic}".length }
                    else -> { b.append(c).append(n); i += 2 }
                }
            }
            return b.toString()
        }

        /** Parses one manifest file. Throws [IllegalArgumentException] naming the problem for a file this evaluator cannot use. */
        fun parse(text: String): DetectionManifest {
            val doc = try { Toml.parse(text) } catch (e: Toml.TomlException) { throw IllegalArgumentException(e.message, e) }
            val id = doc["id"] as? String ?: throw IllegalArgumentException("manifest has no id")
            val minEngine = (doc["min_engine_version"] as? Long)?.toInt() ?: 1
            require(minEngine <= ENGINE) { "$id needs engine $minEngine, this is $ENGINE" }
            val rawRules = doc["rules"] as? List<*> ?: emptyList<Any?>()
            require(rawRules.isNotEmpty()) { "$id has no rules" }
            require(rawRules.size <= MAX_RULES) { "$id has too many rules" }
            val seen = HashSet<String>()
            val rules = rawRules.map { raw ->
                @Suppress("UNCHECKED_CAST") val m = raw as? Map<String, Any?> ?: throw IllegalArgumentException("$id: rule is not a table")
                val rid = m["id"] as? String ?: throw IllegalArgumentException("$id: rule without id")
                require(seen.add(rid)) { "$id: duplicate rule id $rid" }
                val region = m["region"] as? String ?: "whole_recent"
                require(ScreenRegions.isValid(region)) { "$id/$rid: unknown region $region" }
                val state = when (val s = m["state"] as? String) {
                    null, "unknown" -> State.Unknown
                    "idle" -> State.Idle; "working" -> State.Working; "blocked" -> State.Blocked
                    else -> throw IllegalArgumentException("$id/$rid: unknown state $s")
                }
                Rule(rid, state, (m["priority"] as? Long)?.toInt() ?: 0, region, m["skip_state_update"] as? Boolean ?: false, gate(m, "$id/$rid", 0))
            }
            @Suppress("UNCHECKED_CAST")
            return DetectionManifest(id, doc["version"]?.toString().orEmpty(), minEngine, (doc["aliases"] as? List<String>).orEmpty(), rules)
        }

        private fun strings(m: Map<String, Any?>, key: String, where: String): List<String> {
            val v = m[key] ?: return emptyList()
            val l = v as? List<*> ?: throw IllegalArgumentException("$where: $key is not a list")
            return l.map { it as? String ?: throw IllegalArgumentException("$where: $key holds a non-string") }
        }

        private fun gates(m: Map<String, Any?>, key: String, where: String, depth: Int): List<Gate> {
            val v = m[key] ?: return emptyList()
            val l = v as? List<*> ?: throw IllegalArgumentException("$where: $key is not a list")
            return l.map { g ->
                @Suppress("UNCHECKED_CAST")
                gate(g as? Map<String, Any?> ?: throw IllegalArgumentException("$where: $key holds a non-table"), where, depth + 1)
            }
        }

        private fun gate(m: Map<String, Any?>, where: String, depth: Int): Gate {
            require(depth <= MAX_DEPTH) { "$where: gates nest too deep" }
            val contains = strings(m, "contains", where).map { it.lowercase() }
            val nested = gates(m, "all", where, depth) + gates(m, "any", where, depth)
            return Gate(
                gates(m, "all", where, depth), gates(m, "any", where, depth), gates(m, "not", where, depth),
                contains,
                strings(m, "regex", where).map { runCatching { compile(it) }.getOrElse { e -> throw IllegalArgumentException("$where: bad regex: ${e.message}") } },
                strings(m, "line_regex", where).map { runCatching { compile(it) }.getOrElse { e -> throw IllegalArgumentException("$where: bad regex: ${e.message}") } },
                contains + nested.flatMap { it.literals },
            )
        }
    }
}
