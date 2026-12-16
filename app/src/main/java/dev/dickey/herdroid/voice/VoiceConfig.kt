package dev.dickey.herdroid.voice

import dev.dickey.herdroid.data.KeyValueStore
import dev.dickey.herdroid.data.SecretCipher
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.combine
import kotlinx.coroutines.flow.first

/** Where speech turns into text: the phone's own recogniser, or an OpenAI-compatible `/audio/transcriptions` service the user typed in. */
enum class VoiceService(val label: String) { OnDevice("On device"), Custom("Custom") }

/** The saved voice settings. There is no default endpoint: [baseUrl] stays empty until the user types one. */
data class VoiceConfig(
    val service: VoiceService = VoiceService.OnDevice,
    val baseUrl: String = "",
    val model: String = "",
    /** Comma-separated names and terms, sent as the request's prompt so they are spelled right. */
    val keywords: String = "",
    /** A language code ("en"), or empty for the service's own detection. */
    val language: String = "",
    /** An API key is saved (never the key itself: it stays in [VoiceStore]). */
    val hasKey: Boolean = false,
) {
    /** Custom is usable once it has an address and a model. */
    val customReady: Boolean get() = service == VoiceService.Custom && baseUrl.isNotBlank() && model.isNotBlank()
}

/** Voice settings. The API key is sealed with the Android Keystore and only ever read to build the one request to the configured host. */
class VoiceStore(private val kv: KeyValueStore, private val cipher: SecretCipher) {
    val config: Flow<VoiceConfig> = combine(
        kv.flow(SERVICE), kv.flow(URL), kv.flow(MODEL), kv.flow(KEYWORDS), kv.flow(LANG),
    ) { s, u, m, k, l -> VoiceConfig(if (s == "custom") VoiceService.Custom else VoiceService.OnDevice, u.orEmpty(), m.orEmpty(), k.orEmpty(), l.orEmpty()) }
        .combine(kv.flow(KEY)) { c, sealed -> c.copy(hasKey = !sealed.isNullOrEmpty()) }

    suspend fun current(): VoiceConfig = config.first()

    suspend fun setService(s: VoiceService) = kv.put(SERVICE, if (s == VoiceService.Custom) "custom" else null)
    suspend fun setBaseUrl(v: String) = kv.put(URL, v.trim().ifEmpty { null })
    suspend fun setModel(v: String) = kv.put(MODEL, v.trim().ifEmpty { null })
    suspend fun setKeywords(v: String) = kv.put(KEYWORDS, v.trim().ifEmpty { null })
    suspend fun setLanguage(v: String) = kv.put(LANG, v.trim().ifEmpty { null })

    suspend fun saveKey(plain: String) = kv.put(KEY, cleanKey(plain).takeIf { it.isNotEmpty() }?.let(cipher::encrypt))
    suspend fun removeKey() = kv.put(KEY, null)

    /** The key in the clear, for the request only; null when none is saved or it cannot be read back. */
    suspend fun key(): String? = kv.get(KEY)?.takeIf { it.isNotEmpty() }?.let(cipher::decrypt)

    companion object {
        /** A key as pasted: without surrounding whitespace or a "Bearer " prefix (the request adds its own). */
        fun cleanKey(raw: String): String = raw.trim().replace(Regex("^bearer\\s+", RegexOption.IGNORE_CASE), "").trim()

        private const val SERVICE = "voice_service"; private const val URL = "voice_url"; private const val MODEL = "voice_model"
        private const val KEYWORDS = "voice_keywords"; private const val LANG = "voice_lang"; private const val KEY = "voice_key"
    }
}

/** What a dictated [spoken] text does to the draft: appended after what is there, on its own space, never sent. */
fun insertDictation(draft: String, spoken: String): String {
    val t = spoken.trim()
    if (t.isEmpty()) return draft
    if (draft.isEmpty()) return t
    return if (draft.last().isWhitespace()) draft + t else "$draft $t"
}
