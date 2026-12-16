package dev.dickey.herdroid.backend.chat

import dev.dickey.herdroid.backend.chat.ChatItem

/** Reads a fixture from src/test/resources/transcripts and runs it through a parser, the way the source does. */
object Fixtures {
    fun text(name: String): String = checkNotNull(Fixtures::class.java.getResource("/transcripts/$name")) { "missing fixture $name" }.readText()

    class Run(val items: List<ChatItem>, val health: ParseHealth)

    fun run(parser: TranscriptParser, name: String): Run {
        val reducer = ChatReducer(); val health = ParseHealth()
        var at = 0L
        text(name).lineSequence().filter { it.isNotBlank() }.forEach { l ->
            val r = parser.parse(l, at); health.add(r); r.events.forEach(reducer::apply)
            at += l.toByteArray().size + 1
        }
        return Run(reducer.snapshot(), health)
    }
}
