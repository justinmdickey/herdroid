package dev.dickey.herdroid.data

import dev.dickey.herdroid.backend.AgentRef

/**
 * The reply box text per agent, kept across process death. Written as the user types (the screen debounces), cleared when the
 * message is sent. A blank draft is removed rather than stored.
 */
class DraftStore(private val kv: KeyValueStore) {
    suspend fun load(ref: AgentRef): String = kv.get(key(ref)).orEmpty()

    suspend fun save(ref: AgentRef, text: String) {
        kv.put(key(ref), text.takeIf { it.isNotBlank() })
    }

    suspend fun clear(ref: AgentRef) = kv.put(key(ref), null)

    private fun key(ref: AgentRef) = "draft:" + ref.encode()
}
