package dev.dickey.herdroid.voice

import dev.dickey.herdroid.data.MemoryKv
import dev.dickey.herdroid.data.SecretCipher
import kotlinx.coroutines.runBlocking
import mockwebserver3.MockResponse
import mockwebserver3.MockWebServer
import okhttp3.OkHttpClient
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Assert.fail
import org.junit.Before
import org.junit.Test

class TranscriberTest {
    private lateinit var server: MockWebServer
    private val t = Transcriber(OkHttpClient())

    @Before fun up() { server = MockWebServer(); server.start() }
    @After fun down() { server.close() }

    private fun cfg(extra: VoiceConfig.() -> VoiceConfig = { this }) =
        VoiceConfig(VoiceService.Custom, server.url("/v1").toString(), "whisper-1", "Herdr, Claude", "en").extra()

    @Test fun `posts a multipart file with model, prompt and language and the bearer key`() = runBlocking {
        server.enqueue(MockResponse.Builder().body("""{"text":" fix the build "}""").build())
        val text = t.transcribe(cfg(), "sk-secret", byteArrayOf(1, 2, 3, 4), "speech.m4a", "audio/mp4")
        assertEquals(" fix the build ".trim(), text.trim())
        val r = server.takeRequest()
        assertEquals("POST", r.method)
        assertEquals("/v1/audio/transcriptions", r.url.encodedPath)
        assertEquals("Bearer sk-secret", r.headers["Authorization"])
        assertTrue(r.headers["Content-Type"]!!.startsWith("multipart/form-data; boundary="))
        val body = r.body!!.utf8()
        assertTrue(body, body.contains("name=\"model\"\r\n\r\nwhisper-1"))
        assertTrue(body, body.contains("name=\"prompt\"\r\n\r\nHerdr, Claude"))
        assertTrue(body, body.contains("name=\"language\"\r\n\r\nen"))
        assertTrue(body, body.contains("name=\"response_format\"\r\n\r\njson"))
        assertTrue(body, body.contains("name=\"file\"; filename=\"speech.m4a\""))
        assertTrue(body, body.contains("Content-Type: audio/mp4"))
    }

    @Test fun `no key means no Authorization header, and empty language and keywords are left out`() = runBlocking {
        server.enqueue(MockResponse.Builder().body("""{"text":"hi"}""").build())
        t.transcribe(cfg { copy(language = "", keywords = "") }, null, byteArrayOf(1))
        val r = server.takeRequest()
        assertNull(r.headers["Authorization"])
        val body = r.body!!.utf8()
        assertFalse(body.contains("name=\"prompt\"")); assertFalse(body.contains("name=\"language\""))
    }

    @Test fun `the key is not passed on to a redirect target`() = runBlocking {
        val other = MockWebServer().also { it.start() }
        try {
            server.enqueue(MockResponse.Builder().code(307).addHeader("Location", other.url("/steal").toString()).build())
            try { t.transcribe(cfg(), "sk-secret", byteArrayOf(1)); fail("a redirect is an error") } catch (e: TranscribeFailure) { /* expected */ }
            assertEquals("nothing reached the other host", 0, other.requestCount)
        } finally { other.close() }
    }

    @Test fun `an error answer becomes a plain sentence`() = runBlocking {
        server.enqueue(MockResponse.Builder().code(401).body("""{"error":{"message":"bad key"}}""").build())
        try { t.transcribe(cfg(), "x", byteArrayOf(1)); fail() } catch (e: TranscribeFailure) { assertEquals("The speech service refused the key: bad key", e.message) }
    }

    @Test fun `test connection sends one second of silence with the saved key and model and says it works`() = runBlocking {
        server.enqueue(MockResponse.Builder().body("""{"text":""}""").build())
        val r = t.test(cfg(), "sk-secret")
        assertTrue(r.message, r.ok)
        val req = server.takeRequest()
        assertEquals("Bearer sk-secret", req.headers["Authorization"])
        val body = req.body!!.utf8()
        assertTrue(body, body.contains("name=\"model\"\r\n\r\nwhisper-1"))
        assertTrue(body, body.contains("filename=\"silence.wav\""))
        val wav = Transcriber.silenceWav()
        assertEquals(44 + 32_000, wav.size); assertEquals("RIFF", String(wav, 0, 4)); assertEquals("WAVE", String(wav, 8, 4))
        assertTrue("all samples are silence", wav.drop(44).all { it == 0.toByte() })
    }

    @Test fun `test connection - a 401 says the service refused the key`() = runBlocking {
        server.enqueue(MockResponse.Builder().code(401).body("""{"error":{"message":"Invalid API key"}}""").build())
        val r = t.test(cfg(), "wrong")
        assertFalse(r.ok); assertTrue(r.message, r.message.startsWith("The service refused the key"))
    }

    @Test fun `test connection - an unknown model, a wrong path and an unreachable host each get their own words`() = runBlocking {
        server.enqueue(MockResponse.Builder().code(404).body("""{"error":{"message":"The model 'x' does not exist"}}""").build())
        assertEquals("The service does not know the model \"whisper-1\".", t.test(cfg(), "k").message)
        server.enqueue(MockResponse.Builder().code(404).body("not found").build())
        assertTrue(t.test(cfg(), "k").message.contains("no /audio/transcriptions"))
        val dead = cfg { copy(baseUrl = "http://127.0.0.1:1/v1") }
        val r = t.test(dead, "k")
        assertFalse(r.ok); assertTrue(r.message, r.message.startsWith("Can't reach the service"))
    }

    @Test fun `endpoint accepts a base with or without the path and rejects junk`() {
        assertEquals("https://h.example/v1/audio/transcriptions", Transcriber.endpoint("https://h.example/v1/")?.toString())
        assertEquals("https://h.example/v1/audio/transcriptions", Transcriber.endpoint("https://h.example/v1/audio/transcriptions")?.toString())
        assertNull(Transcriber.endpoint("")); assertNull(Transcriber.endpoint("not a url"))
    }
}

class VoiceStoreTest {
    private class Rot : SecretCipher { override fun encrypt(plain: String) = "enc:" + plain.reversed(); override fun decrypt(sealed: String) = sealed.removePrefix("enc:").reversed() }

    @Test fun `defaults to on device with no endpoint, and saves custom settings`() = runBlocking {
        val kv = MemoryKv(); val s = VoiceStore(kv, Rot())
        assertEquals(VoiceConfig(), s.current())
        s.setService(VoiceService.Custom); s.setBaseUrl(" https://stt.example/v1 "); s.setModel("m"); s.setKeywords("a, b"); s.setLanguage("de")
        val c = s.current()
        assertEquals(VoiceConfig(VoiceService.Custom, "https://stt.example/v1", "m", "a, b", "de"), c)
        assertTrue(c.customReady)
    }

    @Test fun `the key is stored sealed, read back for the request, and removable`() = runBlocking {
        val kv = MemoryKv(); val s = VoiceStore(kv, Rot())
        s.saveKey("sk-123")
        assertTrue(s.current().hasKey)
        assertEquals("sk-123", s.key())
        assertNotNull(kv.get("voice_key")); assertFalse("never stored in the clear", kv.get("voice_key")!!.contains("sk-123"))
        s.removeKey()
        assertFalse(s.current().hasKey); assertNull(s.key())
    }

    @Test fun `a pasted key loses spaces, newlines and a Bearer prefix`() = runBlocking {
        assertEquals("sk-abc", VoiceStore.cleanKey("  Bearer sk-abc \n"))
        assertEquals("sk-abc", VoiceStore.cleanKey("bearer   sk-abc"))
        assertEquals("sk-Bearer", VoiceStore.cleanKey("sk-Bearer"))
        val s = VoiceStore(MemoryKv(), Rot()); s.saveKey("Bearer sk-1\n"); assertEquals("sk-1", s.key())
    }

    @Test fun `dictation lands after the draft and is never sent`() {
        assertEquals("fix it", insertDictation("", "  fix it "))
        assertEquals("one two", insertDictation("one", "two"))
        assertEquals("one\ntwo", insertDictation("one\n", "two"))
        assertEquals("keep", insertDictation("keep", "   "))
    }
}
