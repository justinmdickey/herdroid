package dev.dickey.herdroid.voice

import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import kotlinx.serialization.json.Json
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.contentOrNull
import kotlinx.serialization.json.jsonObject
import kotlinx.serialization.json.jsonPrimitive
import okhttp3.HttpUrl.Companion.toHttpUrlOrNull
import okhttp3.MediaType.Companion.toMediaType
import okhttp3.MultipartBody
import okhttp3.OkHttpClient
import okhttp3.Request
import okhttp3.RequestBody.Companion.toRequestBody
import java.io.IOException

/** Why a transcription did not come back, in words for the screen. */
class TranscribeFailure(message: String, val code: Int? = null, val detail: String = "") : Exception(message)

/** The answer to "Test connection", in words for the screen. */
data class ConnectionResult(val ok: Boolean, val message: String)

/**
 * Sends one recording to an OpenAI-compatible `POST {base}/audio/transcriptions` (multipart: `file`, `model`, `response_format`,
 * and `language` / `prompt` when set) and returns the text. The key goes out as a bearer token in that one request, to that
 * one host: redirects are not followed, so it can never be handed on to another address.
 */
class Transcriber(client: OkHttpClient) {
    private val http = client.newBuilder().followRedirects(false).followSslRedirects(false)
        .callTimeout(60, java.util.concurrent.TimeUnit.SECONDS).build()

    suspend fun transcribe(cfg: VoiceConfig, key: String?, audio: ByteArray, fileName: String = "speech.m4a", mime: String = "audio/mp4"): String {
        val url = endpoint(cfg.baseUrl) ?: throw TranscribeFailure("The speech address is not valid. Check Settings > Voice input.")
        val body = MultipartBody.Builder().setType(MultipartBody.FORM)
            .addFormDataPart("file", fileName, audio.toRequestBody(mime.toMediaType()))
            .addFormDataPart("model", cfg.model)
            .addFormDataPart("response_format", "json")
            .apply {
                if (cfg.language.isNotBlank()) addFormDataPart("language", cfg.language.trim())
                if (cfg.keywords.isNotBlank()) addFormDataPart("prompt", cfg.keywords.trim())
            }.build()
        val req = Request.Builder().url(url).post(body).apply { if (!key.isNullOrBlank()) header("Authorization", "Bearer $key") }.build()
        return withContext(Dispatchers.IO) {
            try {
                http.newCall(req).execute().use { r ->
                    val text = r.body.string()
                    if (!r.isSuccessful) throw TranscribeFailure(failureText(r.code, text), r.code, text)
                    parseText(text) ?: throw TranscribeFailure("The speech service answered, but not with text.")
                }
            } catch (e: TranscribeFailure) {
                throw e
            } catch (e: IOException) {
                throw TranscribeFailure("Could not reach the speech service (${e.message ?: "no connection"}).")
            }
        }
    }

    /**
     * Sends one second of silence with the saved key and model, so a wrong key, model or address shows up now instead of in the middle of
     * a sentence. Never throws: every outcome is a [ConnectionResult].
     */
    suspend fun test(cfg: VoiceConfig, key: String?): ConnectionResult = try {
        transcribe(cfg, key, silenceWav(), "silence.wav", "audio/wav")
        ConnectionResult(true, "It works. The service accepted the key and the model.")
    } catch (e: TranscribeFailure) {
        ConnectionResult(false, explain(e, cfg.model))
    }

    companion object {
        /** One [seconds]-long mono 16 kHz 16-bit WAV of silence. */
        fun silenceWav(seconds: Int = 1): ByteArray {
            val rate = 16_000; val data = rate * 2 * seconds
            val b = java.nio.ByteBuffer.allocate(44 + data).order(java.nio.ByteOrder.LITTLE_ENDIAN)
            b.put("RIFF".toByteArray()).putInt(36 + data).put("WAVE".toByteArray()).put("fmt ".toByteArray())
            b.putInt(16).putShort(1).putShort(1).putInt(rate).putInt(rate * 2).putShort(2).putShort(16)
            b.put("data".toByteArray()).putInt(data)
            return b.array()
        }

        internal fun explain(e: TranscribeFailure, model: String): String {
            val code = e.code ?: return "Can't reach the service. Check the address and your connection. ${e.message.orEmpty()}".trim()
            val mentionsModel = e.detail.contains("model", ignoreCase = true)
            return when {
                code == 401 || code == 403 -> "The service refused the key. Check it, or save it again."
                mentionsModel && code in listOf(400, 404, 422) -> "The service does not know the model \"$model\"."
                code == 404 -> "The service answered, but has no /audio/transcriptions at that address."
                else -> (e.message ?: "The service answered $code.")
            }
        }

        /** `{base}/audio/transcriptions`; a base that already ends that way is kept as typed. Null when it is not an http(s) address. */
        fun endpoint(base: String): okhttp3.HttpUrl? {
            val b = base.trim().trimEnd('/')
            if (b.isEmpty()) return null
            val full = if (b.endsWith("/audio/transcriptions")) b else "$b/audio/transcriptions"
            return full.toHttpUrlOrNull()
        }

        internal fun parseText(body: String): String? = runCatching {
            (Json.parseToJsonElement(body) as? JsonObject)?.get("text")?.jsonPrimitive?.contentOrNull
        }.getOrNull()

        internal fun failureText(code: Int, body: String): String {
            val detail = runCatching {
                val o = Json.parseToJsonElement(body).jsonObject
                (o["error"] as? JsonObject)?.get("message")?.jsonPrimitive?.contentOrNull ?: o["message"]?.jsonPrimitive?.contentOrNull ?: o["detail"]?.jsonPrimitive?.contentOrNull
            }.getOrNull()
            val head = when (code) {
                401, 403 -> "The speech service refused the key"
                404 -> "The speech service has no /audio/transcriptions there"
                else -> "The speech service answered $code"
            }
            return if (detail.isNullOrBlank()) "$head." else "$head: ${detail.take(160)}"
        }
    }
}
