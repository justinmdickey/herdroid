package dev.dickey.herdroid.data

import android.content.Context
import androidx.datastore.core.DataStore
import androidx.datastore.preferences.core.Preferences
import androidx.datastore.preferences.core.edit
import androidx.datastore.preferences.core.stringPreferencesKey
import androidx.datastore.preferences.preferencesDataStore
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.flow.map

/** Small string storage behind every store, so JVM tests can swap it and a real DataStore proves persistence. */
interface KeyValueStore {
    fun flow(key: String): Flow<String?>
    suspend fun get(key: String): String?
    suspend fun put(key: String, value: String?)
}

private val Context.herdroidStore: DataStore<Preferences> by preferencesDataStore(name = "herdroid")

/** DataStore-backed storage: one file, survives process death. */
class DataStoreKv(private val store: DataStore<Preferences>) : KeyValueStore {
    constructor(context: Context) : this(context.applicationContext.herdroidStore)

    override fun flow(key: String): Flow<String?> = store.data.map { it[stringPreferencesKey(key)] }

    override suspend fun get(key: String): String? = store.data.first()[stringPreferencesKey(key)]

    override suspend fun put(key: String, value: String?) {
        store.edit { p -> if (value == null) p.remove(stringPreferencesKey(key)) else p[stringPreferencesKey(key)] = value }
    }
}

/** In-memory storage for tests and previews. */
class MemoryKv : KeyValueStore {
    private val state = MutableStateFlow<Map<String, String>>(emptyMap())
    override fun flow(key: String): Flow<String?> = state.map { it[key] }
    override suspend fun get(key: String): String? = state.value[key]
    override suspend fun put(key: String, value: String?) {
        state.value = if (value == null) state.value - key else state.value + (key to value)
    }
}
