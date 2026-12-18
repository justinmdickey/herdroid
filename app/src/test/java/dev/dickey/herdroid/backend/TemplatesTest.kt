package dev.dickey.herdroid.backend

import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Assume.assumeTrue
import org.junit.Before
import org.junit.Test
import java.io.File
import java.nio.file.Files
import java.util.concurrent.TimeUnit

/**
 * Runs the real commands of [TemplatesProbe] on a throwaway folder, under every shell there is, with hostile names and a big file.
 * The captured answers at the end are what the throwaway core host answered (same scripts, `hc 0.1.23`).
 */
class TemplatesTest {
    private lateinit var box: File
    private lateinit var xdg: File
    private lateinit var folder: File
    private lateinit var shells: List<File>

    @Before fun setUp() {
        box = Files.createTempDirectory("templates").toFile().canonicalFile
        xdg = File(box, "xdg").apply { mkdirs() }
        folder = File(xdg, "herdr-core/templates").apply { mkdirs() }
        shells = listOf("/bin/sh", "/bin/dash", "/bin/bash", "/bin/busybox", "/usr/bin/busybox").map(::File).filter { it.canExecute() }.map { sh ->
            File(box, "shell-" + sh.path.replace('/', '_')).apply { mkdirs(); Files.createSymbolicLink(File(this, "sh").toPath(), sh.toPath()) }
        }
        assertTrue(shells.isNotEmpty())
    }

    @After fun tearDown() { Files.walk(box.toPath()).use { s -> s.toArray().map { it as java.nio.file.Path }.asReversed().forEach { Files.delete(it) } } }

    /** Runs the command with [input] on its stdin and the machine's own environment cut back to PATH and the throwaway folder. */
    private fun run(shell: File, command: String, input: ByteArray? = null, home: File = box, config: File = xdg): ByteArray {
        val err = File(box, "stderr")
        val pb = ProcessBuilder(File(shell, "sh").path, "-c", command).directory(box).redirectError(err)
        pb.environment().clear()
        pb.environment() += mapOf(
            "PATH" to "${shell.path}:/usr/local/bin:/usr/bin:/bin", "HOME" to home.path,
            "XDG_CONFIG_HOME" to config.path, "LC_ALL" to "C",
        )
        val p = pb.start()
        if (input != null) { p.outputStream.write(input); p.outputStream.close() } else p.outputStream.close()
        val out = p.inputStream.readBytes()
        assertTrue(p.waitFor(30, TimeUnit.SECONDS))
        assertEquals("stderr stays empty", "", err.readText())
        return out
    }

    /** Every shell the machine has must give the same answer. */
    private fun each(command: String, input: ByteArray? = null, home: File = box, config: File = xdg) = shells.map { run(it, command, input, home, config) }

    private fun put(name: String, text: String) = File(folder, "$name.md").writeText(text)

    @Test fun `the list is every template file, in the machine's order, without the extension`() {
        put("reviewer", "---\nname: reviewer\n---\n")
        put("two words", "---\nname: two words\n---\n")
        put("it's \$(fine)", "x")
        put("a line\nbreak", "x")
        File(folder, "notes.txt").writeText("not a template")
        File(folder, "sub").mkdirs()
        for (out in each(TemplatesProbe.listCommand())) assertEquals(listOf("a line\nbreak", "it's \$(fine)", "reviewer", "two words"), TemplatesProbe.parseNames(out))
    }

    @Test fun `a machine with no template folder lists nothing`() {
        // No XDG_CONFIG_HOME either: then the folder is $HOME/.config, which this home does not have.
        for (out in each(TemplatesProbe.listCommand(), config = File(box, "nowhere"))) assertEquals(emptyList<String>(), TemplatesProbe.parseNames(out))
    }

    @Test fun `a file that is not readable is refused, and so is a missing one`() {
        put("open", "text")
        File(folder, "closed.md").writeText("x")
        File(folder, "closed.md").setReadable(false)
        val r = each(TemplatesProbe.readCommand("closed")).map(TemplatesProbe::parseRead)
        assumeTrue("chmod means something here (a root sees every file)", r.all { it == TemplateRead.Denied })
        assertEquals(TemplateRead.Gone, TemplatesProbe.parseRead(each(TemplatesProbe.readCommand("nope")).first()))
    }

    @Test fun `a read gives the file exactly, with its line ends`() {
        val text = "---\nname: hostile\ndescription: it has 'quotes' and \"doubles\" and \$(whoami) and `tick`\ncommand: pi\n---\n\nBody with $(stuff) and a back tick.\n"
        put("hostile", text)
        for (out in each(TemplatesProbe.readCommand("hostile"))) assertEquals(text, (TemplatesProbe.parseRead(out) as TemplateRead.Text).text)
        put("two words", "---\nname: two words\n---\n")
        for (out in each(TemplatesProbe.readCommand("two words"))) assertEquals("---\nname: two words\n---\n", (TemplatesProbe.parseRead(out) as TemplateRead.Text).text)
    }

    @Test fun `a write goes through a file of its own and lands as the template`() {
        val text = "---\nname: new\n---\n\nNew \$(body) with 'quotes' and \"doubles\".\n"
        for (out in each(TemplatesProbe.writeCommand("copy me"), input = text.toByteArray())) assertEquals(TemplateSave.Saved, TemplatesProbe.parseSave(out))
        assertEquals(text, File(folder, "copy me.md").readText())
        assertEquals(listOf("copy me"), TemplatesProbe.parseNames(each(TemplatesProbe.listCommand()).first()))
        // Nothing of the temp file is left beside it.
        assertEquals(listOf("copy me.md"), folder.listFiles()!!.map { it.name })
    }

    @Test fun `a 20 KB file with quotes, substitutions and line breaks comes back as it went in`() {
        val body = (1..500).joinToString("") { "line $it: \$(echo hi) and 'quotes' and \"doubles\"\n" }
        val text = "---\nname: big\n---\n\n$body"
        assertTrue("the file is about 20 KB", text.toByteArray().size in 20_000..30_000)
        put("big", text)
        for (out in each(TemplatesProbe.writeCommand("big"), input = text.toByteArray())) assertEquals(TemplateSave.Saved, TemplatesProbe.parseSave(out))
        val read = TemplatesProbe.parseRead(each(TemplatesProbe.readCommand("big")).first())
        assertEquals(text, (read as TemplateRead.Text).text)
        assertEquals(text.toByteArray().size, File(folder, "big.md").readBytes().size)
    }

    @Test fun `a write with no folder says so, and a broken answer is a failure`() {
        for (out in each(TemplatesProbe.writeCommand("big"), input = "x".toByteArray(), config = File(box, "nowhere"))) assertEquals(TemplateSave.NoFolder, TemplatesProbe.parseSave(out))
        assertEquals(TemplateSave.Failed, TemplatesProbe.parseSave(byteArrayOf()))
        assertEquals(TemplateRead.Failed, TemplatesProbe.parseRead("file".toByteArray()))
        assertEquals(TemplateRead.Failed, TemplatesProbe.parseRead("wat\u0000x\u0000".toByteArray()))
        assertEquals(emptyList<String>(), TemplatesProbe.parseNames("a\u0000".toByteArray()))
    }

    @Test fun `a name the machine can hold is one word, and a slash is not a name`() {
        assertTrue(TemplatesProbe.usable("reviewer"))
        assertTrue(TemplatesProbe.usable("it's \$(fine)"))
        assertTrue("a line break in a name is still one word", TemplatesProbe.usable("two\nwords"))
        assertEquals(false, TemplatesProbe.usable("a/b"))
        assertEquals(false, TemplatesProbe.usable(""))
        // The commands quote every name, so a hostile one is read back as one word: the real proof is running them.
        put("it's \$(fine)", "one")
        put("two\nwords", "two")
        assertEquals(TemplateRead.Text("one"), TemplatesProbe.parseRead(each(TemplatesProbe.readCommand("it's \$(fine)")).first()))
        assertEquals(TemplateRead.Text("two"), TemplatesProbe.parseRead(each(TemplatesProbe.readCommand("two\nwords")).first()))
        assertEquals(TemplateRead.Gone, TemplatesProbe.parseRead(each(TemplatesProbe.readCommand("it's other")).first()))
    }

    @Test fun `the save check refuses a file that changed or went on the machine`() {
        assertNull(TemplateEdit.check("old", "old", "new"))
        assertEquals(TemplateEdit.Refused.Changed, TemplateEdit.check("old", "changed elsewhere", "new"))
        assertEquals(TemplateEdit.Refused.Gone, TemplateEdit.check("old", null, "new"))
        assertNull(TemplateEdit.check("old", "old", "old"))
    }

    @Test fun `a new name may not be empty, hold a slash, or already be taken`() {
        val taken = listOf("reviewer", "two words")
        assertEquals(TemplateEdit.NameProblem.Empty, TemplateEdit.nameProblem(taken, "   "))
        assertEquals(TemplateEdit.NameProblem.Slash, TemplateEdit.nameProblem(taken, "a/b"))
        assertEquals(TemplateEdit.NameProblem.Slash, TemplateEdit.nameProblem(taken, "/"))
        assertEquals(TemplateEdit.NameProblem.Taken, TemplateEdit.nameProblem(taken, "reviewer"))
        assertNull(TemplateEdit.nameProblem(taken, " fresh "))
        assertNull(TemplateEdit.nameProblem(taken, "a/b/c".replace('/', ' ')))
    }

    @Test fun `a copy gets a free name, counting up while the ones before it are taken`() {
        assertEquals("reviewer copy", TemplateEdit.copyName(listOf("reviewer"), "reviewer"))
        assertEquals("reviewer copy 2", TemplateEdit.copyName(listOf("reviewer", "reviewer copy"), "reviewer"))
        assertEquals("reviewer copy 3", TemplateEdit.copyName(listOf("reviewer", "reviewer copy", "reviewer copy 2"), "reviewer"))
    }

    // ---- The answers of the throwaway core host, taken with the same scripts (hc 0.1.23, a Debian box, bash and sh). ----

    private fun b64(s: String) = java.util.Base64.getDecoder().decode(s)

    @Test fun `what the core host answered parses the same way`() {
        assertEquals(
            listOf("big", "copy-me", "fix-issue", "hostile", "reviewer", "two words"),
            TemplatesProbe.parseNames(b64("YmlnAGNvcHktbWUAZml4LWlzc3VlAGhvc3RpbGUAcmV2aWV3ZXIAdHdvIHdvcmRzAD0A")),
        )
        assertEquals(
            TemplateRead.Text("---\nname: hostile\n---\n\nNew \$(body) with 'quotes'.\n"),
            TemplatesProbe.parseRead(b64("ZmlsZQAtLS0KbmFtZTogaG9zdGlsZQotLS0KCk5ldyAkKGJvZHkpIHdpdGggJ3F1b3RlcycuCgA=")),
        )
        assertEquals(
            TemplateRead.Text("---\nname: two words\n---\n"),
            TemplatesProbe.parseRead(b64("ZmlsZQAtLS0KbmFtZTogdHdvIHdvcmRzCi0tLQoA")),
        )
        assertEquals(TemplateRead.Gone, TemplatesProbe.parseRead(b64("Z29uZQA=")))
        assertEquals(TemplateSave.Saved, TemplatesProbe.parseSave(b64("c2F2ZWQA")))
        assertEquals(TemplateSave.NoFolder, TemplatesProbe.parseSave(b64("bm8tZm9sZGVyAA==")))
        assertEquals(emptyList<String>(), TemplatesProbe.parseNames(b64("PQA=")))
    }

    @Test fun aFileLongerThanTheLimitIsNotOfferedForEditing() {
        // The read asks for one byte past the limit; getting it means the text is cut, and saving it would cut the file.
        val atLimit = "file\u0000".toByteArray() + ByteArray(TemplatesProbe.MAX_TEXT) { 'a'.code.toByte() } + byteArrayOf(0)
        assertTrue(TemplatesProbe.parseRead(atLimit) is TemplateRead.Text)
        val over = "file\u0000".toByteArray() + ByteArray(TemplatesProbe.MAX_TEXT + 1) { 'a'.code.toByte() } + byteArrayOf(0)
        assertEquals(TemplateRead.TooBig, TemplatesProbe.parseRead(over))
    }
}
