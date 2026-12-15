package dev.dickey.herdroid.data

import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.map
import kotlinx.serialization.builtins.ListSerializer
import kotlinx.serialization.json.Json
import java.util.UUID

/** The saved machines, in the order the user added them. Persisted as one JSON list. */
class MachineStore(private val kv: KeyValueStore, private val cipher: SecretCipher) {
    private val json = Json { ignoreUnknownKeys = true; encodeDefaults = true }
    private val serializer = ListSerializer(Machine.serializer())

    val machines: Flow<List<Machine>> = kv.flow(KEY).map { decode(it) }

    suspend fun list(): List<Machine> = decode(kv.get(KEY))

    suspend fun get(id: String): Machine? = list().firstOrNull { it.id == id }

    /** Adds or replaces by id. [password] null keeps the saved one; "" removes it. */
    suspend fun save(machine: Machine, password: String? = null): Machine {
        val sealed = when {
            password == null -> machine.sealedPassword ?: list().firstOrNull { it.id == machine.id }?.sealedPassword
            password.isEmpty() -> null
            else -> cipher.encrypt(password)
        }
        val m = machine.copy(sealedPassword = sealed)
        val all = list()
        val next = if (all.any { it.id == m.id }) all.map { if (it.id == m.id) m else it } else all + m
        kv.put(KEY, json.encodeToString(serializer, next))
        return m
    }

    suspend fun remove(id: String) {
        kv.put(KEY, json.encodeToString(serializer, list().filterNot { it.id == id }))
    }

    /** Records the host key the user trusted. */
    suspend fun trust(id: String, hostKey: String) {
        val m = get(id) ?: return
        save(m.copy(hostKey = hostKey))
    }

    fun password(m: Machine): String? = m.sealedPassword?.let { cipher.decrypt(it) }

    private fun decode(raw: String?): List<Machine> =
        if (raw.isNullOrBlank()) emptyList() else runCatching { json.decodeFromString(serializer, raw) }.getOrDefault(emptyList())

    companion object {
        const val KEY = "machines"
        fun newId(): String = UUID.randomUUID().toString().take(8)
    }
}
