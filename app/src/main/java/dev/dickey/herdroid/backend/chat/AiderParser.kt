package dev.dickey.herdroid.backend.chat

import dev.dickey.herdroid.backend.AgentProgram
import dev.dickey.herdroid.backend.chat.J.str
import kotlinx.serialization.json.buildJsonObject
import kotlinx.serialization.json.put

/**
 * Aider's `.aider.chat.history.md`, in the folder aider was started in (the git root): markdown, not records. aider writes a
 * `# aider chat started at <time>` header per launch, the user's words as lines `#### text` each ending in two spaces, tool output as
 * lines `> text` each ending in two spaces, and the model's reply as plain markdown in between. [join] folds the raw lines of one read
 * into one record per run of the same kind (user, model, tool, start) as a JSON line, and [parse] reads those. A model heading that
 * happens to start `####` has no trailing two spaces, which is how it is told from the user's lines.
 * Verified from source (aider/io.py: user_input, ai_output, append_chat_history, tool output as blockquote in Aider's Paul Gauthier repo),
 * not from a captured file.
 */
object AiderParserV1 : TranscriptParser {
    override val program = AgentProgram.Aider
    override val version = 1
    override val basis = Basis.Source

    private fun isStart(l: String) = l.startsWith("# aider chat started at")
    private fun isUser(l: String) = l.startsWith("####") && (l.endsWith("  ") || l == "####")
    private fun isTool(l: String) = l.startsWith(">") && (l.endsWith("  ") || l == ">")

    override fun sniff(lines: List<String>): Boolean = lines.any { val l = it.trimEnd('\r'); isStart(l) || isUser(l) }

    /** Tool lines that are bookkeeping, not events in the conversation. */
    private val QUIET = listOf("Tokens:", "Aider v", "Main model:", "Weak model:", "Editor model:", "Git repo:", "Repo-map:", "Cost:", "Use /help", "You can use")

    override fun join(lines: List<Pair<String, Long>>): List<Pair<String, Long>> {
        val out = ArrayList<Pair<String, Long>>()
        var kind: String? = null
        var at = 0L
        val buf = ArrayList<String>()
        fun flush() {
            val k = kind ?: return
            var text = buf.joinToString("\n")
            if (k == "ai") text = text.trim('\n').trimEnd()
            if (text.isNotBlank() || k == "user") out += buildJsonObject { put("k", k); put("t", text) }.toString() to at
            kind = null; buf.clear()
        }
        for ((raw, pos) in lines) {
            val l = raw.trimEnd('\r')
            val (k, text) = when {
                isStart(l) -> "start" to l.removePrefix("# aider chat started at ").trim()
                isUser(l) -> "user" to l.removePrefix("####").removePrefix(" ").removeSuffix("  ")
                isTool(l) -> "tool" to l.removePrefix(">").removePrefix(" ").removeSuffix("  ")
                else -> "ai" to l
            }
            if (k == "ai" && l.isBlank() && kind != "ai") { flush(); continue }   // a blank line outside the model's text ends the block before it
            if (k != kind || k == "start") { flush(); kind = k; at = pos }
            buf += text
        }
        flush()
        return out
    }

    override fun parse(line: String, at: Long): LineResult {
        val o = J.obj(line) ?: return LineResult.BAD
        val t = o.str("t").orEmpty()
        val id = "o$at"
        return when (o.str("k")) {
            "start" -> LineResult.chat(ChatEvent.Note(id, "New aider session", null))
            "user" -> if (t.isBlank() || t == "<blank>") LineResult.noise("user") else LineResult.chat(ChatEvent.Say(id, Speaker.User, t.trim()))
            "ai" -> LineResult.chat(ChatEvent.Say(id, Speaker.Agent, t, group = "aider"))
            "tool" -> {
                val shown = t.lineSequence().map { it.trim() }.filter { l -> l.isNotEmpty() && QUIET.none { l.startsWith(it) } }.take(6).toList()
                if (shown.isEmpty()) LineResult.noise("tool") else LineResult.chat(shown.mapIndexed { i, l -> ChatEvent.Note("$id:$i", l.take(200)) })
            }
            else -> LineResult.unknown(o.str("k"))
        }
    }
}
