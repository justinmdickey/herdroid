package dev.dickey.herdroid.backend.chat

/**
 * Folds parser events into chat items, in order: a tool result finds its call by id, consecutive agent text blocks of one message
 * join into one bubble. Keeps at most [ChatLimits.ITEMS] items (the oldest fall off).
 */
class ChatReducer(private val cap: Int = ChatLimits.ITEMS) {
    private val items = ArrayList<ChatItem>()
    private var lastGroup: String? = null

    fun clear() { items.clear(); lastGroup = null }

    fun snapshot(): List<ChatItem> = items.toList()

    fun apply(e: ChatEvent) {
        when (e) {
            is ChatEvent.Say -> if (e.who == Speaker.User) {
                // Herdr types its notices and other agents' messages into the session, so every program records them as the user's.
                val note = if (e.attachments.isEmpty() && e.images.isEmpty()) HerdrNote.of(e.text) else null
                items += if (note != null) Notice(e.id, note.line, e.atMs, note.detail) else UserMsg(e.id, e.text, e.atMs, e.attachments, (e.images + ImageRefs.pathsIn(e.text)).take(ImageRefs.MAX_PER_ITEM)); lastGroup = null
            } else {
                val last = items.lastOrNull()
                if (e.group != null && last is AgentMsg && lastGroup == e.group) items[items.lastIndex] = last.copy(markdown = last.markdown + "\n\n" + e.text)
                else items += AgentMsg(e.id, e.text, e.atMs)
                lastGroup = e.group
            }
            is ChatEvent.Think -> { items += Thinking(e.id, e.text, e.atMs); lastGroup = null }
            is ChatEvent.ToolUse -> {
                items += ToolCall(e.id, e.callId, e.name, ToolSummary.of(e.name, e.args), ToolSummary.inputText(e.name, e.args).ifBlank { null }, null, ToolStatus.Running, e.atMs, listOfNotNull(ImageRefs.fromToolArgs(e.name, e.args)))
                lastGroup = null
            }
            is ChatEvent.ToolOut -> {
                val from = (items.lastIndex downTo maxOf(0, items.size - 200)).firstOrNull { (items[it] as? ToolCall)?.callId == e.callId }
                if (from != null) {
                    val c = items[from] as ToolCall
                    items[from] = c.copy(output = ChatLimits.clip(e.output, ChatLimits.OUTPUT).ifBlank { null }, status = if (e.isError) ToolStatus.Error else ToolStatus.Ok, images = (c.images + e.images).distinctBy { it.key }.take(ImageRefs.MAX_PER_ITEM))
                }
            }
            is ChatEvent.Note -> { items += Notice(e.id, e.text, e.atMs); lastGroup = null }
            is ChatEvent.Unknown -> { items += Unsupported(e.id, e.kind, e.atMs); lastGroup = null }
            is ChatEvent.Cut -> {
                if (e.toEnd) {
                    val from = items.indexOfFirst { it.id == e.id || it.id.startsWith(e.id + ":") }
                    if (from >= 0) while (items.size > from) items.removeAt(items.lastIndex) else items.clear()
                } else items.removeAll { it.id == e.id || it.id.startsWith(e.id + ":") }
                lastGroup = null
            }
        }
        while (items.size > cap) items.removeAt(0)
    }
}
