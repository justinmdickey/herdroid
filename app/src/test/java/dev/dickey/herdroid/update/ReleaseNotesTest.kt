package dev.dickey.herdroid.update

import androidx.test.core.app.ApplicationProvider
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config
import java.io.File

@RunWith(RobolectricTestRunner::class)
@Config(sdk = [32])
class ReleaseNotesTest {
    private fun root(path: String) = File(path).takeIf { it.exists() } ?: File("../$path")

    @Test fun `sections keep their order and bullets`() {
        val n = ReleaseNotesParser.parse("# Release notes\n\n## 0.2.0\n\n- One.\n- Two.\n\n## 0.1.0\n* First.\n")
        assertEquals(listOf("0.2.0", "0.1.0"), n.map { it.version })
        assertEquals(listOf("One.", "Two."), n[0].bullets)
        assertEquals(listOf("First."), n[1].bullets)
    }

    @Test fun `malformed input gives no crash and no empty sections`() {
        assertTrue(ReleaseNotesParser.parse("").isEmpty())
        assertTrue(ReleaseNotesParser.parse("just prose\n- a bullet before any heading").isEmpty())
        val n = ReleaseNotesParser.parse("## 0.3.0\nno bullets here\n## 0.2.0\n-\n- \n- Real.\n##\n- orphan")
        assertEquals(listOf("0.2.0"), n.map { it.version })
        assertEquals(listOf("Real."), n[0].bullets)
    }

    @Test fun `a release body footer after the rule is ignored`() {
        val n = ReleaseNotesParser.fromBody("0.5.0", "- Faster.\n- Calmer.\n\n---\nAPK size: 12M\nsha256: `abc`\n")
        assertEquals("0.5.0", n?.version)
        assertEquals(listOf("Faster.", "Calmer."), n?.bullets)
        assertEquals("0.5.0", ReleaseNotesParser.fromBody("0.5.0", "## 0.5.0\n- Only.\n")?.version)
        assertNull(ReleaseNotesParser.fromBody("0.5.0", "Herdroid 0.5.0"))
        assertNull(ReleaseNotesParser.fromBody("0.5.0", ""))
    }

    @Test fun `the installed version is marked and Unreleased is hidden`() {
        val notes = ReleaseNotesParser.parse("## Unreleased\n- Soon.\n## 0.2.0\n- B.\n## 0.1.0\n- A.\n")
        val e = ReleaseNotesParser.entries(notes, "0.2.0")
        assertEquals(listOf("0.2.0", "0.1.0"), e.map { it.note.version })
        assertEquals(listOf(true, false), e.map { it.isCurrent })
        assertTrue(ReleaseNotesParser.entries(notes, "0.0.0-dev").none { it.isCurrent })
    }

    @Test fun `a waiting update's notes go on top unless the bundle already has them`() {
        val notes = ReleaseNotesParser.parse("## 0.2.0\n- B.\n")
        val incoming = ReleaseNote("0.3.0", listOf("C."))
        val e = ReleaseNotesParser.entries(notes, "0.2.0", incoming)
        assertEquals(listOf("0.3.0", "0.2.0"), e.map { it.note.version })
        assertTrue(e[0].isNew); assertFalse(e[0].isCurrent); assertTrue(e[1].isCurrent)
        assertEquals(1, ReleaseNotesParser.entries(notes, "0.2.0", ReleaseNote("0.2.0", listOf("B."))).size)
    }

    @Test fun `the repo's notes list every changelog version, newest first, with short bullets`() {
        val notes = ReleaseNotesParser.parse(root("RELEASE_NOTES.md").readText())
        val log = Regex("""(?m)^## (\d+\.\d+\.\d+)$""").findAll(root("CHANGELOG.md").readText()).map { it.groupValues[1] }.toList()
        val released = notes.map { it.version }.filter { it != "Unreleased" }
        assertEquals("every CHANGELOG version needs a notes section, in the same order", log, released)
        notes.forEach { n ->
            assertTrue("${n.version}: 1-5 bullets", n.bullets.size in 1..5)
            n.bullets.forEach { assertTrue("${n.version}: bullet too long: $it", it.length <= 130) }
        }
    }

    @Test fun `the notes inside the app are the root file`() {
        val bundled = ApplicationProvider.getApplicationContext<android.content.Context>().assets.open("RELEASE_NOTES.md").bufferedReader().use { it.readText() }
        assertNotNull(bundled)
        assertEquals(root("RELEASE_NOTES.md").readText(), bundled)
    }
}
