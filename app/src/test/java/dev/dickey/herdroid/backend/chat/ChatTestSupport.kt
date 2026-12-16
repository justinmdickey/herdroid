package dev.dickey.herdroid.backend.chat

import dev.dickey.herdroid.backend.chat.ChatItem

/** Reads a fixture from src/test/resources/transcripts and runs it through a parser, the way the source does. */
object Fixtures {
    fun text(name: String): String = checkNotNull(Fixtures::class.java.getResource("/transcripts/$name")) { "missing fixture $name" }.readText()

    class Run(val items: List<ChatItem>, val health: ParseHealth)

    fun run(parser: TranscriptParser, name: String): Run {
        val reducer = ChatReducer(); val health = ParseHealth()
        var at = 0L
        val raw = ArrayList<Pair<String, Long>>()
        text(name).lineSequence().forEach { l -> raw += l to at; at += l.toByteArray().size + 1 }
        // a record-per-line format ignores blank lines; Aider's markdown needs them for its joiner
        val lines = if (parser.program == dev.dickey.herdroid.backend.AgentProgram.Aider) parser.join(raw) else raw.filter { it.first.isNotBlank() }
        lines.forEach { (l, pos) -> val r = parser.parse(l, pos); health.add(r); r.events.forEach(reducer::apply) }
        return Run(reducer.snapshot(), health)
    }
}
