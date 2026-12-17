package dev.dickey.herdroid.ui.reply

import androidx.compose.runtime.Stable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import dev.dickey.herdroid.backend.chat.ChatItem
import dev.dickey.herdroid.backend.chat.PendingSends

/** Shows a message in the chat from the tap on Send until the transcript has it. [ReplyState] says how the send goes, the chat says what it read. */
@Stable
class SendEcho(private val nowMs: () -> Long = System::currentTimeMillis) {
    var pending by mutableStateOf(PendingSends())
        private set
    private var items: List<ChatItem> = emptyList()

    internal fun start(text: String, answer: Boolean): Int { pending = pending.start(text, items, answer); return pending.list.last().id }
    internal fun sent(id: Int) { pending = pending.sent(id, nowMs()) }
    internal fun failed(id: Int) { pending = pending.failed(id) }

    /** The transcript was read: [read] is the chat now, null when it could not be read. Call it together with showing it, so no frame has both or neither. */
    fun onChat(read: List<ChatItem>?, busy: Boolean) { if (read != null) items = read; pending = pending.settle(items, nowMs(), busy) }
}
