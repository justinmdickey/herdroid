package dev.dickey.herdroid.ui.terminal.font

import androidx.test.core.app.ApplicationProvider
import mockwebserver3.MockResponse
import mockwebserver3.MockWebServer
import okhttp3.OkHttpClient
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertTrue
import org.junit.Assert.fail
import org.junit.Before
import org.junit.Rule
import org.junit.Test
import org.junit.rules.TemporaryFolder
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import java.io.File

@RunWith(RobolectricTestRunner::class)
class FontStoreTest {
    @get:Rule val tmp = TemporaryFolder()
    private lateinit var server: MockWebServer
    private lateinit var store: FontStore
    private val regular = "regular bytes".toByteArray()
    private val bold = "bold bytes".toByteArray()

    @Before fun up() {
        server = MockWebServer(); server.start()
        store = FontStore(File(tmp.root, "fonts"), OkHttpClient())
    }
    @After fun down() { server.close() }

    private fun sha(b: ByteArray) = FontStore.sha256(b.inputStream())
    private fun font(regularSha: String = sha(regular), boldSha: String = sha(bold)) = TerminalFont(
        "fake", "Fake Mono",
        FontSource.Download(FontFile("fake-regular.ttf", server.url("/r.ttf").toString(), regularSha), FontFile("fake-bold.ttf", server.url("/b.ttf").toString(), boldSha)),
        "SIL OFL 1.1",
    )
    private fun serve(r: ByteArray = regular, b: ByteArray = bold) {
        server.enqueue(MockResponse.Builder().body(okio.Buffer().write(r)).build())
        server.enqueue(MockResponse.Builder().body(okio.Buffer().write(b)).build())
    }

    @Test fun `a download that matches its checksum is kept and reported as installed`() {
        serve()
        val f = font(); val seen = mutableListOf<Float>()
        assertFalse(store.isInstalled(f))
        store.download(f) { seen += it }
        assertTrue(store.isInstalled(f))
        assertEquals(1f, seen.last(), 0f)
        assertEquals("regular bytes", File(tmp.root, "fonts/fake-regular.ttf").readText())
    }

    @Test fun `a file with the wrong checksum is refused and nothing is kept`() {
        serve(r = "tampered".toByteArray())
        try { store.download(font()); fail("expected a verification failure") } catch (e: FontVerificationFailed) { assertTrue(e.message!!.contains("checksum")) }
        assertFalse(store.isInstalled(font()))
        assertEquals(emptyList<String>(), File(tmp.root, "fonts").list()?.toList().orEmpty())
    }

    @Test fun `a server error is a plain failure and leaves nothing behind`() {
        server.enqueue(MockResponse.Builder().code(404).build())
        try { store.download(font()); fail("expected an error") } catch (e: java.io.IOException) { assertTrue(e.message!!.contains("404")) }
        assertFalse(store.isInstalled(font()))
    }

    @Test fun `a font that is missing falls back to the bundled one instead of failing`() {
        val context = ApplicationProvider.getApplicationContext<android.content.Context>()
        // Not downloaded, and a custom font nobody imported: both still give a usable typeface.
        assertNotNull(store.typeface(context, font(), null))
        assertNotNull(store.typeface(context, FontCatalog.custom, null))
        assertNotNull(store.typeface(context, null, null))
    }

    @Test fun `removing a downloaded font takes both files off the phone`() {
        serve(); val f = font(); store.download(f); store.remove(f)
        assertFalse(store.isInstalled(f))
    }

    @Test fun `an imported file that is not a font is refused`() {
        try { store.importCustom("not a font".byteInputStream()); fail("expected an error") } catch (e: java.io.IOException) { }
        assertFalse(store.isInstalled(FontCatalog.custom))
    }

    @Test fun `the picker row states`() {
        val f = FontCatalog.all.first()
        assertEquals(FontRowState.Selected, fontRowState(f, f.id, installed = true, downloading = false))
        assertEquals(FontRowState.Usable, fontRowState(f, "other", installed = true, downloading = false))
        assertEquals(FontRowState.NeedsDownload, fontRowState(f, "other", installed = false, downloading = false))
        assertEquals(FontRowState.Downloading, fontRowState(f, f.id, installed = false, downloading = true))
    }

    @Test fun `every offered font is open-licensed, has checksums, and ids are unique`() {
        assertEquals(FontCatalog.all.size, FontCatalog.all.map { it.id }.toSet().size)
        FontCatalog.all.forEach { f ->
            assertTrue(f.name, f.licence.startsWith("SIL OFL") || f.licence.startsWith("MIT") || f.licence.startsWith("Apache") || f.licence == "Android")
            (f.source as? FontSource.Download)?.let { s -> listOf(s.regular, s.bold).forEach { assertEquals(64, it.sha256.length); assertTrue(it.url.startsWith(FontCatalog.RELEASE_BASE)) } }
        }
        assertTrue(FontCatalog.all.any { it.id == "jetbrains-mono" } && FontCatalog.all.any { it.id == "iosevka-term" })
    }
}
