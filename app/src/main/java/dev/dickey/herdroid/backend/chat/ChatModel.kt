package dev.dickey.herdroid.backend.chat

import kotlinx.serialization.json.JsonObject

/** What the chat view draws. Ids are stable (the transcript's own id, else the byte offset of the line), so the list can key on them. */
sealed interface ChatItem {
    val id: String
    val atMs: Long?
}

data class UserMsg(override val id: String, val text: String, override val atMs: Long? = null, val attachments: List<String> = emptyList(), val images: List<ImageRef> = emptyList()) : ChatItem

/** The agent's words, as markdown. */
data class AgentMsg(override val id: String, val markdown: String, override val atMs: Long? = null) : ChatItem

data class Thinking(override val id: String, val text: String, override val atMs: Long? = null) : ChatItem

enum class ToolStatus { Running, Ok, Error }

/** One tool use and, once it came back, its result. [summary] is the one line shown collapsed. */
data class ToolCall(
    override val id: String,
    val callId: String,
    val name: String,
    val summary: String,
    val input: String? = null,
    val output: String? = null,
    val status: ToolStatus = ToolStatus.Running,
    override val atMs: Long? = null,
    val images: List<ImageRef> = emptyList(),
) : ChatItem

/** A grey line. [detail] = the whole text behind it, opened by a tap. */
data class Notice(override val id: String, val text: String, override val atMs: Long? = null, val detail: String? = null) : ChatItem

/** A content block this client does not know: shown as a chip so nothing disappears silently. */
data class Unsupported(override val id: String, val kind: String, override val atMs: Long? = null) : ChatItem

enum class Speaker { User, Agent }

/** What a parser reads out of one transcript line. The reducer turns a stream of these into [ChatItem]s. */
sealed interface ChatEvent {
    data class Say(val id: String, val who: Speaker, val text: String, val atMs: Long? = null, val group: String? = null, val attachments: List<String> = emptyList(), val images: List<ImageRef> = emptyList()) : ChatEvent
    data class Think(val id: String, val text: String, val atMs: Long? = null) : ChatEvent
    data class ToolUse(val id: String, val callId: String, val name: String, val args: JsonObject, val atMs: Long? = null) : ChatEvent
    data class ToolOut(val callId: String, val output: String, val isError: Boolean, val images: List<ImageRef> = emptyList()) : ChatEvent
    data class Note(val id: String, val text: String, val atMs: Long? = null) : ChatEvent
    data class Unknown(val id: String, val kind: String, val atMs: Long? = null) : ChatEvent
    /** Removes what an earlier line made: the items of [id] (its own id and `id:` children), or with [toEnd] everything from there on. A rewound or rewritten message. */
    data class Cut(val id: String, val toEnd: Boolean = false) : ChatEvent
}

/** Caps on what is kept in memory of a tool's input and output. */
object ChatLimits {
    const val INPUT = 2_000
    const val OUTPUT = 4_000
    const val ITEMS = 500
    fun clip(s: String, max: Int): String = if (s.length <= max) s else s.take(max) + "\n… (" + (s.length - max) + " more characters)"
}
