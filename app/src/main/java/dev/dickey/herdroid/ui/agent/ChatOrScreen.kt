package dev.dickey.herdroid.ui.agent

import dev.dickey.herdroid.backend.AgentProgram
import dev.dickey.herdroid.backend.AgentRef
import dev.dickey.herdroid.backend.chat.ChatSnapshot
import dev.dickey.herdroid.backend.chat.ChatStatus

/** What the middle of the agent screen shows. */
enum class AgentBody { Chat, Loading, Screen }

/** How long the chat may load before the screen text shows instead. A chat that comes later still takes over. */
const val CHAT_WAIT_MS = 15_000L

/** There is a conversation to draw (maybe one that has no messages yet). */
val ChatSnapshot.readable: Boolean get() = status == ChatStatus.Ready && (items.isNotEmpty() || newConversation)

/**
 * The screen text is for someone who chose it ([enabled] = the setting, [wanted] = the Chat/Screen choice), or when there is no chat
 * to show. Not knowing yet is neither: a setting that has not been read (null) and a chat still loading show [AgentBody.Loading], until [waited].
 */
fun agentBody(enabled: Boolean?, wanted: Boolean?, chat: ChatSnapshot, waited: Boolean): AgentBody = when {
    enabled == false || wanted == false -> AgentBody.Screen
    enabled != null && wanted != null && chat.readable -> AgentBody.Chat
    (enabled == null || wanted == null || chat.status == ChatStatus.Loading) && !waited -> AgentBody.Loading
    else -> AgentBody.Screen
}

/** One conversation of one agent. A terminal that starts again, or a new session in it, is another one. */
data class ChatKey(val ref: AgentRef, val program: AgentProgram?, val cwd: String, val sessionId: String?, val createdMs: Long?)

/** The chats of the sessions opened last, so one opened again shows at once while it is read anew. In memory only. */
class LastChats(private val max: Int = 8) {
    private val chats = LinkedHashMap<ChatKey, ChatSnapshot>(16, 0.75f, true)

    @Synchronized operator fun get(key: ChatKey): ChatSnapshot? = chats[key]

    /** Keeps what a read gave. A lost link says nothing about the chat; any other "no chat" means the kept one is wrong. */
    @Synchronized fun read(key: ChatKey, s: ChatSnapshot) {
        if (s.readable) { chats[key] = s; if (chats.size > max) chats.remove(chats.keys.first()) }
        else if (s.status == ChatStatus.Unavailable && s.reason != "link") chats.remove(key)
    }
}
