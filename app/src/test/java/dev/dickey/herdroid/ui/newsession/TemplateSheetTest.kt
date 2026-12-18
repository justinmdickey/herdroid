package dev.dickey.herdroid.ui.newsession

import androidx.activity.ComponentActivity
import androidx.compose.ui.test.junit4.createAndroidComposeRule
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import androidx.compose.ui.test.hasSetTextAction
import androidx.compose.ui.test.onNodeWithContentDescription
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.performClick
import androidx.compose.ui.test.performTextInput
import androidx.compose.ui.test.performTextClearance
import dev.dickey.herdroid.backend.HerdrBackend
import dev.dickey.herdroid.backend.HostProbe
import dev.dickey.herdroid.backend.NewSessionForm
import dev.dickey.herdroid.backend.StartTemplate
import dev.dickey.herdroid.backend.TemplateEdit
import dev.dickey.herdroid.backend.TemplateRead
import dev.dickey.herdroid.backend.TemplateSave
import dev.dickey.herdroid.demo.DemoBackend
import dev.dickey.herdroid.ui.Shots.shot
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import org.junit.Assert.assertEquals
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config
import org.robolectric.annotation.GraphicsMode

/** A machine whose template folder holds [files]: what was read and what was written is kept, so a save can be checked. */
private class Machine(var files: Map<String, String>, var changed: String? = null) : HerdrBackend by DemoBackend("m") {
    val written = mutableListOf<Pair<String, String>>()

    override suspend fun templates() = files.keys.sorted().map { StartTemplate(it, "") }

    override suspend fun templateNames() = files.keys.sorted()

    override suspend fun templateText(name: String): TemplateRead = (files[name] ?: return TemplateRead.Gone).let { TemplateRead.Text(changed ?: it) }

    override suspend fun writeTemplate(name: String, text: String): TemplateSave {
        written += name to text
        files = files + (name to text)
        return TemplateSave.Saved
    }
}

@RunWith(RobolectricTestRunner::class)
@Config(sdk = [36])
class TemplateSheetTest {
    @get:Rule val rule = createAndroidComposeRule<ComponentActivity>()

    /** The editor's save runs in the app's own scope; an unconfined one runs it where the tap happens. */
    private val scope: CoroutineScope = CoroutineScope(Dispatchers.Unconfined)
    private val file = "---\nname: reviewer\ncommand: pi\n---\n\nReview the diff.\n"

    @Test fun `the editor shows the file, and a save writes it and closes`() {
        val m = Machine(mapOf("reviewer" to file))
        var closed = 0; var saved = 0
        rule.setContent { TemplateEditor("m", "reviewer", { m }, scope, onClose = { closed++ }, onSaved = { saved++ }) }
        rule.waitForIdle()
        rule.onNodeWithText(file).assertExists()
        rule.onNodeWithText("Save").performClick()
        rule.waitForIdle()
        assertEquals(listOf("reviewer" to file), m.written)
        assertEquals(1, saved); assertEquals(1, closed)
    }

    @Test fun `what was typed is what gets written`() {
        val m = Machine(mapOf("reviewer" to file))
        rule.setContent { TemplateEditor("m", "reviewer", { m }, scope, onClose = {}, onSaved = {}) }
        rule.waitForIdle()
        rule.onNodeWithText(file).performTextInput(" And say why.")
        rule.onNodeWithText("Save").performClick()
        rule.waitForIdle()
        // The cursor sits where the field opens it, at the front: what was typed lands there.
        assertEquals(listOf("reviewer" to (" And say why." + file)), m.written)
    }

    @Test fun `a save refuses when the machine holds something else`() {
        val m = Machine(mapOf("reviewer" to file))
        var closed = 0; var saved = 0
        rule.setContent { TemplateEditor("m", "reviewer", { m }, scope, onClose = { closed++ }, onSaved = { saved++ }) }
        rule.waitForIdle()
        // Somebody else saves their own version while this one is open.
        m.changed = "---\nname: reviewer\n---\n\nSomebody else changed it.\n"
        rule.waitForIdle()
        rule.onNodeWithText("Save").performClick()
        rule.waitForIdle()
        assertEquals("nothing was written over it", emptyList<Pair<String, String>>(), m.written)
        assertEquals(0, saved); assertEquals(0, closed)
        rule.onNodeWithText("It changed on the machine. Copy the text again first.").assertExists()
    }

    @Test fun `a template that is gone says so`() {
        val m = Machine(emptyMap())
        rule.setContent { TemplateEditor("m", "reviewer", { m }, scope, onClose = {}, onSaved = {}) }
        rule.waitForIdle()
        rule.onNodeWithText("This template is gone on the machine.").assertExists()
    }

    @Test fun `cancel closes without writing`() {
        val m = Machine(mapOf("reviewer" to file))
        var closed = 0
        rule.setContent { TemplateEditor("m", "reviewer", { m }, scope, onClose = { closed++ }, onSaved = {}) }
        rule.waitForIdle()
        rule.onNodeWithText("Cancel").performClick()
        assertEquals(1, closed)
        assertEquals(emptyList<Pair<String, String>>(), m.written)
    }

    @Test fun `the new-name dialog hands over what was typed`() {
        var shown by mutableStateOf("reviewer copy")
        var submitted: String? = null; var dismissed = 0
        rule.setContent {
            DuplicateTemplateContent(DuplicateTemplateUi("reviewer", shown), onName = { shown = it }, onSubmit = { submitted = shown }, onDismiss = { dismissed++ })
        }
        rule.onNode(hasSetTextAction()).performTextClearance()
        rule.onNode(hasSetTextAction()).performTextInput("fresh")
        rule.onNodeWithText("Duplicate").performClick()
        assertEquals("fresh", submitted)
        assertEquals(0, dismissed)
    }

    @Test fun `a refused name says why, and the dialog stays up`() {
        var dismissed = 0
        rule.setContent {
            DuplicateTemplateContent(DuplicateTemplateUi("reviewer", "reviewer", "That name is taken."), onName = {}, onSubmit = {}, onDismiss = { dismissed++ })
        }
        rule.onNodeWithText("That name is taken.").assertExists()
        rule.onNodeWithContentDescription("Name problem").assertExists()
        assertEquals(0, dismissed)
    }

    @Test fun `the words a refused name gets`() {
        assertEquals("Give it a name.", TemplateEdit.NameProblem.Empty.words())
        assertEquals("No slash in a name.", TemplateEdit.NameProblem.Slash.words())
        assertEquals("That name is taken.", TemplateEdit.NameProblem.Taken.words())
    }

    @Test fun `the new session screen offers the file of the chosen template, and nothing without one`() {
        var edited = 0; var duplicated = 0
        val cb = NewSessionCallbacks(onEditTemplate = { edited++ }, onDuplicateTemplate = { duplicated++ })
        val chosen = NewSessionUi(
            machines = listOf(MachineChoice("a", "Laptop")), machineId = "a", probe = HostProbe("/home/me"),
            templates = listOf(StartTemplate("reviewer", "Read-only review")),
            form = NewSessionForm(text = "", cwd = "/home/me", template = "reviewer"),
        )
        var ui by mutableStateOf(chosen)
        rule.setContent { NewSessionContent(ui, cb) }
        rule.onNodeWithText("Edit template").performClick()
        rule.onNodeWithText("Duplicate…").performClick()
        assertEquals(1, edited); assertEquals(1, duplicated)
        // A machine with no templates offers neither: no template can be chosen there.
        ui = chosen.copy(templates = emptyList(), form = chosen.form.copy(template = null))
        rule.waitForIdle()
        rule.onNodeWithText("Edit template").assertDoesNotExist()
        rule.onNodeWithText("Duplicate…").assertDoesNotExist()
    }

    // One picture per test: a shot sets the content once, and the rule allows one.
    private val chosen = NewSessionUi(
        machines = listOf(MachineChoice("a", "Laptop")), machineId = "a", probe = HostProbe("/home/me", listOf("claude")),
        templates = listOf(StartTemplate("reviewer", "Read-only review")),
        form = NewSessionForm(text = "", cwd = "/home/me", template = "reviewer"),
        recents = listOf("/home/me"),
    )

    @Test @GraphicsMode(GraphicsMode.Mode.NATIVE) @Config(sdk = [36], qualifiers = "w393dp-h851dp-xxhdpi") fun templateView() = with(rule) { shot("template-view") { NewSessionContent(chosen, NewSessionCallbacks()) } }

    @Test @GraphicsMode(GraphicsMode.Mode.NATIVE) @Config(sdk = [36], qualifiers = "w393dp-h851dp-xxhdpi") fun templateEditor() = with(rule) { shot("template-editor") { TemplateEditorContent(TemplateEditorUi("reviewer", file, false, null), onText = {}, onSave = {}, onCancel = {}) } }

    @Test @GraphicsMode(GraphicsMode.Mode.NATIVE) @Config(sdk = [36], qualifiers = "w393dp-h851dp-xxhdpi") fun templateEditorRefused() = with(rule) {
        shot("template-editor-refused") {
            TemplateEditorContent(TemplateEditorUi("reviewer", file, false, "It changed on the machine. Copy the text again first."), onText = {}, onSave = {}, onCancel = {})
        }
    }

    @Test @GraphicsMode(GraphicsMode.Mode.NATIVE) @Config(sdk = [36], qualifiers = "w393dp-h851dp-xxhdpi") fun templateDuplicate() = with(rule) { shot("template-duplicate") { DuplicateTemplateContent(DuplicateTemplateUi("reviewer", "reviewer copy"), onName = {}, onSubmit = {}, onDismiss = {}) } }
}