package dev.dickey.herdroid.ui.agent.chat

import dev.dickey.herdroid.backend.chat.AgentMsg
import dev.dickey.herdroid.backend.chat.ChatItem
import dev.dickey.herdroid.backend.chat.Notice
import dev.dickey.herdroid.backend.chat.Thinking
import dev.dickey.herdroid.backend.chat.ToolCall
import dev.dickey.herdroid.backend.chat.Unsupported
import dev.dickey.herdroid.backend.chat.UserMsg
import java.time.Instant
import java.time.ZoneId
import java.time.format.DateTimeFormatter
import java.util.Locale

/** What the list draws: items grouped and spaced for reading. Pure, so a JVM test pins it. */
sealed interface ChatRow {
    val key: String

    data class Time(override val key: String, val label: String) : ChatRow
    data class User(val item: UserMsg) : ChatRow { override val key get() = item.id }
    /** [first] = the first agent bubble since the user last spoke: it carries the logo. */
    data class Agent(val item: AgentMsg, val first: Boolean) : ChatRow { override val key get() = item.id }
    data class Think(val item: Thinking) : ChatRow { override val key get() = item.id }
    /** Consecutive tool calls, shown as one card. */
    data class Tools(val calls: List<ToolCall>) : ChatRow { override val key get() = "tools-" + calls.first().id }
    data class Note(val item: Notice) : ChatRow { override val key get() = item.id }
    data class Chip(val item: Unsupported) : ChatRow { override val key get() = item.id }
}

object ChatRows {
    /** A time label goes in when this many ms passed between two items. */
    const val GAP_MS = 30 * 60_000L

    fun build(items: List<ChatItem>, zone: ZoneId = ZoneId.systemDefault()): List<ChatRow> {
        val out = ArrayList<ChatRow>()
        var prevAt = Long.MIN_VALUE
        var agentSinceUser = false
        var tools: ArrayList<ToolCall>? = null
        fun flush() { tools?.let { out += ChatRow.Tools(it.toList()) }; tools = null }
        for (item in items) {
            val at = item.atMs
            if (item !is ToolCall) flush()
            if (at != null && prevAt != Long.MIN_VALUE && at - prevAt > GAP_MS && !(item is ToolCall && tools != null)) {
                flush()
                out += ChatRow.Time("time-" + item.id, label(at, prevAt, zone))
            }
            if (at != null) prevAt = at
            when (item) {
                is UserMsg -> { out += ChatRow.User(item); agentSinceUser = false }
                is AgentMsg -> { out += ChatRow.Agent(item, first = !agentSinceUser); agentSinceUser = true }
                is Thinking -> out += ChatRow.Think(item)
                is ToolCall -> (tools ?: ArrayList<ToolCall>().also { tools = it }).add(item)
                is Notice -> out += ChatRow.Note(item)
                is Unsupported -> out += ChatRow.Chip(item)
            }
        }
        flush()
        return out
    }

    private val CLOCK = DateTimeFormatter.ofPattern("h:mm a", Locale.US)
    private val DAY = DateTimeFormatter.ofPattern("EEE h:mm a", Locale.US)

    private fun label(at: Long, prev: Long, zone: ZoneId): String {
        val t = Instant.ofEpochMilli(at).atZone(zone)
        val p = Instant.ofEpochMilli(prev).atZone(zone)
        return (if (t.toLocalDate() == p.toLocalDate()) CLOCK else DAY).format(t)
    }
}
