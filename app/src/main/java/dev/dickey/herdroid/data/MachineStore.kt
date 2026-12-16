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

    /** Passwords the user chose not to save: kept for this run of the app only. */
    private val inMemory = java.util.concurrent.ConcurrentHashMap<String, String>()

    /**
     * Adds or replaces by id. [password] null keeps the saved one; "" removes it; a value is sealed in the Keystore, or, when the
     * machine's `rememberPassword` is off, kept in memory only. [key] is the same for a pasted private key.
     */
    suspend fun save(machine: Machine, password: String? = null, key: String? = null): Machine {
        val old = list().firstOrNull { it.id == machine.id }
        val keepPassword = machine.rememberPassword
        val sealed = when {
            password == null -> if (keepPassword) machine.sealedPassword ?: old?.sealedPassword else null
            password.isEmpty() -> { inMemory.remove(machine.id); null }
            keepPassword -> { inMemory.remove(machine.id); cipher.encrypt(password) }
            else -> { inMemory[machine.id] = password; null }
        }
        val sealedKey = when {
            key == null -> machine.sealedKey ?: old?.sealedKey
            key.isEmpty() -> null
            else -> cipher.encrypt(key)
        }
        val m = machine.copy(sealedPassword = sealed, sealedKey = sealedKey)
        val all = list()
        val next = if (all.any { it.id == m.id }) all.map { if (it.id == m.id) m else it } else all + m
        kv.put(KEY, json.encodeToString(serializer, next))
        return m
    }

    suspend fun remove(id: String) {
        inMemory.remove(id)
        kv.put(KEY, json.encodeToString(serializer, list().filterNot { it.id == id }))
    }

    /** Records the host key the user trusted. */
    suspend fun trust(id: String, hostKey: String) {
        val m = get(id) ?: return
        save(m.copy(hostKey = hostKey))
    }

    fun password(m: Machine): String? = m.sealedPassword?.let { cipher.decrypt(it) } ?: inMemory[m.id]

    /** The pasted private key of a machine, or null when none is saved or it cannot be read back. */
    fun importedKey(m: Machine): String? = m.sealedKey?.let { cipher.decrypt(it) }

    private fun decode(raw: String?): List<Machine> =
        if (raw.isNullOrBlank()) emptyList() else runCatching { json.decodeFromString(serializer, raw) }.getOrDefault(emptyList())

    companion object {
        const val KEY = "machines"
        fun newId(): String = UUID.randomUUID().toString().take(8)
    }
}
