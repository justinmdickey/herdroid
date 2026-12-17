package dev.dickey.herdroid.ui.files

import androidx.activity.ComponentActivity
import androidx.compose.runtime.getValue
import androidx.compose.runtime.setValue
import androidx.compose.ui.test.assertIsDisplayed
import androidx.compose.ui.test.junit4.createAndroidComposeRule
import androidx.compose.ui.test.onNodeWithContentDescription
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.performClick
import androidx.compose.ui.test.performTouchInput
import androidx.compose.ui.test.swipeDown
import dev.dickey.herdroid.backend.AgentRow
import dev.dickey.herdroid.backend.FileEntry
import dev.dickey.herdroid.backend.FileKind
import dev.dickey.herdroid.backend.FilesProbe
import dev.dickey.herdroid.backend.FilesResult
import dev.dickey.herdroid.backend.NoFile
import dev.dickey.herdroid.demo.DemoBackend
import dev.dickey.herdroid.demo.DemoFiles
import dev.dickey.herdroid.ui.ComposeRule
import dev.dickey.herdroid.ui.Format
import dev.dickey.herdroid.ui.Shots.shot
import dev.dickey.herdroid.ui.agent.AgentCallbacks
import dev.dickey.herdroid.ui.agent.AgentContent
import dev.dickey.herdroid.ui.agent.AgentUi
import dev.dickey.herdroid.ui.theme.HerdroidTheme
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config
import org.robolectric.annotation.GraphicsMode

@RunWith(RobolectricTestRunner::class)
@GraphicsMode(GraphicsMode.Mode.NATIVE)
@Config(sdk = [36], qualifiers = "w393dp-h851dp-xxhdpi")
class FilesScreenTest {
    @get:Rule val rule: ComposeRule = createAndroidComposeRule<ComponentActivity>()

    private val billing = "~/work/billing"
    private fun ComposeRule.picture(name: String, path: String, r: FilesResult?, dir: String = billing) = shot(name) { FilesContent(dir, path, r, {}, {}, {}) }

    @Before fun fresh() = OpenPath.set("", "")

    @Test fun list() = with(rule) { picture("files-list", "", DemoFiles.open(billing, "")) }
    @Test fun preview() = with(rule) { picture("files-preview", "src/billing/Tax.kt", DemoFiles.open(billing, "src/billing/Tax.kt")) }
    @Test fun previewThatIsCut() = with(rule) { picture("files-cut", "logs/server.log", DemoFiles.open(billing, "logs/server.log")) }
    @Test fun binary() = with(rule) { picture("files-binary", "assets/logo.png", DemoFiles.open("~/work/app", "assets/logo.png"), "~/work/app") }
    @Test fun emptyFile() = with(rule) { picture("files-empty", "logs/.keep", DemoFiles.open(billing, "logs/.keep")) }
    @Test fun failed() = with(rule) { picture("files-failed", "src", FilesResult.Nothing(NoFile.Failed)) }
    @Test fun linkThatLeaves() = with(rule) { picture("files-outside", "shared", DemoFiles.open(billing, "shared")) }

    @Test fun longNamesAndLimit() = with(rule) {
        val e = listOf(
            FileEntry("a-folder-with-a-name-that-does-not-fit-on-one-line-of-a-phone", FileKind.Folder),
            FileEntry("AccountSettingsViewModelFactoryProviderImplementationTest.kt", FileKind.File, 48_211),
            FileEntry("current", FileKind.Link, target = "/srv/releases/2026-03-02T09-14-00/a-very-long-folder-name/server/app"),
            FileEntry("line\nbreak \u202Etxt.exe", FileKind.File, 0), FileEntry("agent.sock", FileKind.Special), FileEntry("dump.sql", FileKind.File, 38_400_000_000),
        )
        picture("files-long-names", "app/src/main/java/org/example/application/feature/settings/presentation", FilesResult.Folder(e, cut = true))
    }

    private fun text(t: String) = rule.onNodeWithText(t, substring = true)

    @Test fun `every reason has its words`() {
        assertEquals(NoFile.entries.size, NoFile.entries.map(::words).toSet().size)
        assertEquals("No text preview", words(NoFile.Binary))
    }

    @Test fun `the heading names the file and the folders above it`() {
        assertEquals("Files" to "billing", heading(billing, ""))
        assertEquals("src" to "billing", heading(billing, "src"))
        assertEquals("a\\nb" to "billing/src/x", heading(billing, "src/x/a\nb"))
    }

    @Test fun `sizes are short`() {
        assertEquals(listOf("0 B", "999 B", "1 KB", "1.4 KB", "10 KB", "256 KB", "1 MB", "5 MB", "38 GB"), listOf(0L, 999, 1_000, 1_440, 9_960, 256_000, 999_900, 5_000_000, 38_400_000_000).map(Format::size))
    }

    @Test fun `the agent's menu opens the files, and hides them without a folder`() {
        var opened = 0
        val a = DemoBackend("demo-a").agents.value.first()
        var has by androidx.compose.runtime.mutableStateOf(true)
        rule.setContent { HerdroidTheme { AgentContent(AgentUi(AgentRow(a, "Laptop"), "", true, ""), AgentCallbacks(onFiles = if (has) ({ opened++ }) else null)) } }
        rule.onNodeWithContentDescription("More").performClick()
        text("Files").performClick()
        assertEquals(1, opened)
        has = false
        rule.onNodeWithContentDescription("More").performClick()
        rule.onNodeWithText("Files").assertDoesNotExist()
    }

    private val asked = ArrayList<String>()
    private var left = 0
    private fun walk(read: suspend (String) -> FilesResult = { DemoFiles.open(billing, it) }) =
        rule.setContent { HerdroidTheme { FilesWalk("m|$billing", billing, { asked += it; read(it) }, onBack = { left++ }) } }

    @Test fun `down into a file, back up step by step, and out`() {
        walk()
        rule.onNodeWithText("src").performClick()
        rule.onNodeWithContentDescription("Folder").performClick()
        rule.onNodeWithText("Tax.kt").performClick()
        text("class Tax(").assertIsDisplayed()
        assertEquals("a folder is read when it is opened, not before", listOf("", "src", "src/billing", "src/billing/Tax.kt"), asked)
        rule.runOnUiThread { rule.activity.onBackPressedDispatcher.onBackPressed() }
        rule.onNodeWithText("Cents.kt").assertIsDisplayed()
        rule.onNodeWithContentDescription("Back").performClick()
        rule.onNodeWithContentDescription("Back").performClick()
        rule.onNodeWithText("README.md").assertIsDisplayed()
        assertEquals("going up shows what was there", 4, asked.size)
        assertEquals(0, left)
        rule.onNodeWithContentDescription("Back").performClick()
        assertEquals(1, left)
    }

    @Test fun `a pull and Try again read once more`() {
        var works = false
        walk { if (works) FilesResult.Folder(listOf(FileEntry("there", FileKind.File, 1))) else FilesResult.Nothing(NoFile.Failed) }
        works = true
        rule.onNodeWithText("Try again").performClick()
        rule.onNodeWithText("there").assertIsDisplayed()
        rule.onNodeWithText("there").performTouchInput { swipeDown(startY = centerY, endY = centerY + 1_500f) }
        rule.waitForIdle()
        assertEquals(listOf("", "", ""), asked)
    }

    @Test fun `a link out of the folder says so, and a cut list and file say so at the top`() {
        walk { p ->
            when (p) {
                "" -> FilesResult.Folder((0 until 500).map { FileEntry("f%03d".format(it), FileKind.File, 1) }, cut = true)
                else -> FilesProbe.text("a line\n".repeat(100_000).toByteArray().copyOf(FilesProbe.MAX_TEXT + 1), 5_000_000)
            }
        }
        text("Only the first 500 are shown").assertIsDisplayed()
        rule.onNodeWithText("f000").performClick()
        text("The file is 5 MB").assertIsDisplayed()
        assertEquals("This link leads outside the folder", words((DemoFiles.open(billing, "shared") as FilesResult.Nothing).why))
    }

    @Test fun `names that look the same are separate rows, and say that they do not open`() {
        val twin = FileEntry("a\uFFFD.sh", FileKind.File, 1)
        assertEquals(3, rowKeys(listOf(twin, twin, FileEntry("b", FileKind.File))).toSet().size)
        walk { p -> FilesProbe.known(p) ?: FilesResult.Folder(listOf(twin, twin.copy(size = 22))) }
        rule.onNodeWithText("1 B").assertIsDisplayed()
        rule.onNodeWithText("22 B").performClick()
        text("This name cannot be opened").assertIsDisplayed()
    }

    @Test fun `every entry of the demo opens`() {
        for (dir in listOf(billing, "~/work/app", "~/work/docs", "~/infra")) {
            fun all(path: String): Int = when (val r = DemoFiles.open(dir, path)) {
                is FilesResult.Folder -> { assertTrue("$dir/$path", r.entries.isNotEmpty()); r.entries.sumOf { e -> all(if (path.isEmpty()) e.name else "$path/${e.name}") } }
                is FilesResult.Text -> 1
                is FilesResult.Nothing -> { assertTrue("$dir/$path", r.why == NoFile.Binary || r.why == NoFile.Outside); 1 }
            }
            assertTrue(all("") > 0)
        }
        assertTrue((DemoFiles.open(billing, "latest.log") as FilesResult.Text).cut)
    }
}
