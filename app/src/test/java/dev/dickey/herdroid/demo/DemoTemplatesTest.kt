package dev.dickey.herdroid.demo

import dev.dickey.herdroid.backend.TemplateRead
import dev.dickey.herdroid.backend.TemplateSave
import kotlinx.coroutines.test.runTest
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

/** The demo machine has templates, so the New session screen's template actions are reachable without a machine. */
class DemoTemplatesTest {
    @Test fun `the demo lists its templates with their descriptions`() = runTest {
        val b = DemoBackend("demo-a")
        val names = b.templates().map { it.name }
        assertTrue(names.toString(), "reviewer" in names && "fix-issue" in names)
        assertEquals("Read-only review of a change", b.templates().first { it.name == "reviewer" }.description)
        assertEquals(names.sorted(), b.templateNames().sorted())
    }

    @Test fun `reading gives the file and a save shows up in the list`() = runTest {
        val b = DemoBackend("demo-a")
        val text = (b.templateText("reviewer") as TemplateRead.Text).text
        assertTrue(text, text.startsWith("---\nname: reviewer"))
        assertTrue(text, text.contains("Review the diff"))
        assertEquals(TemplateSave.Saved, b.writeTemplate("reviewer", text + "\nAnd say why.\n"))
        assertEquals(text + "\nAnd say why.\n", (b.templateText("reviewer") as TemplateRead.Text).text)
        assertEquals(TemplateRead.Gone, b.templateText("nothing"))
    }
}