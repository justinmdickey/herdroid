package dev.dickey.herdroid.ui.files

import androidx.activity.compose.BackHandler
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.defaultMinSize
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.LazyListState
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.lazy.itemsIndexed
import androidx.compose.foundation.lazy.rememberLazyListState
import androidx.compose.material3.Icon
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateMapOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import dev.dickey.herdroid.LocalContainer
import dev.dickey.herdroid.backend.FileEntry
import dev.dickey.herdroid.backend.FileKind
import dev.dickey.herdroid.backend.FilesResult
import dev.dickey.herdroid.backend.Folders
import dev.dickey.herdroid.backend.NoFile
import dev.dickey.herdroid.backend.TextRow
import dev.dickey.herdroid.backend.Visible
import dev.dickey.herdroid.ui.Format
import dev.dickey.herdroid.ui.agents.PullRefresh
import dev.dickey.herdroid.ui.changes.Message
import dev.dickey.herdroid.ui.changes.Notice
import dev.dickey.herdroid.ui.changes.Waiting
import dev.dickey.herdroid.ui.changes.middle
import dev.dickey.herdroid.ui.components.ScreenHeader
import dev.dickey.herdroid.ui.theme.HerdroidIcons
import dev.dickey.herdroid.ui.theme.TextMuted
import dev.dickey.herdroid.ui.theme.TextPrimary
import dev.dickey.herdroid.ui.theme.TextSecondary
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext

internal fun words(n: NoFile): String = when (n) {
    NoFile.Gone -> "No longer there"
    NoFile.Denied -> "No permission to read this"
    NoFile.Outside -> "This link leads outside the folder"
    NoFile.BrokenLink -> "This link leads nowhere"
    NoFile.Special -> "Not a file"
    NoFile.Binary -> "No text preview"
    NoFile.BadName -> "This name cannot be opened"
    NoFile.TooMany -> "Too many files to show"
    NoFile.Failed -> "Couldn't read this"
}

/** A key for each row. Names that are not UTF-8 can look the same; a NUL is in no name. */
internal fun rowKeys(entries: List<FileEntry>): List<String> {
    val seen = HashMap<String, Int>()
    return entries.map { e -> val n = seen.merge(e.name, 1, Int::plus)!!; if (n == 1) e.name else "${e.name}\u0000$n" }
}

/** Title and the line under it: the name, and the folders above it from the agent's folder on. */
internal fun heading(folder: String, path: String): Pair<String, String> {
    val root = Folders.name(folder)
    if (path.isEmpty()) return "Files" to Visible.text(root)
    val above = path.substringBeforeLast('/', "")
    return Visible.text(path.substringAfterLast('/')) to Visible.text(if (above.isEmpty()) root else "$root/$above")
}

/** One folder or one file under [folder]. [result] null = still reading. */
@Composable
fun FilesContent(folder: String, path: String, result: FilesResult?, onBack: () -> Unit, onOpen: (FileEntry) -> Unit, onRefresh: () -> Unit, state: LazyListState = rememberLazyListState()) {
    val (title, above) = heading(folder, path)
    val keys = remember(result) { rowKeys((result as? FilesResult.Folder)?.entries.orEmpty()) }
    val size = (result as? FilesResult.Text)?.takeIf { it.rows.isNotEmpty() && !it.cut }?.let { Format.size(it.size) }
    Column(Modifier.fillMaxSize()) {
        ScreenHeader(title, listOfNotNull(size, above.ifEmpty { null }).joinToString(" · "), onBack = onBack, overflow = TextOverflow.MiddleEllipsis)
        PullRefresh(onRefresh) {
            LazyColumn(Modifier.fillMaxSize(), state, contentPadding = PaddingValues(bottom = 24.dp)) {
                when (result) {
                    null -> item { Waiting(Modifier.fillParentMaxSize(), "Reading files") }
                    is FilesResult.Nothing -> item { Message(words(result.why), Modifier.fillParentMaxSize(), onRefresh.takeIf { result.why == NoFile.Failed }) }
                    is FilesResult.Folder ->
                        if (result.entries.isEmpty()) item { Message("Empty folder", Modifier.fillParentMaxSize()) }
                        else {
                            // At the top: nobody scrolls past 500 entries to learn that there are more.
                            if (result.cut) item { Notice("Only the first ${result.entries.size} are shown") }
                            itemsIndexed(result.entries, key = { i, _ -> keys[i] }) { _, e -> EntryRow(e) { onOpen(e) } }
                        }
                    is FilesResult.Text ->
                        if (result.rows.isEmpty()) item { Message("Empty file", Modifier.fillParentMaxSize()) }
                        else {
                            if (result.cut) item { Notice("Only the start is shown. The file is ${Format.size(result.size)}.") }
                            val digits = (result.rows.lastOrNull { it.number != null }?.number ?: 1).toString().length
                            items(result.rows) { Line(it, digits) }
                            if (result.cut) item { Notice("The file goes on after this") }
                        }
                }
            }
        }
    }
}

/** A name is shown whole, over as many lines as it takes: its end says what kind of file it is. */
@Composable
private fun EntryRow(e: FileEntry, onClick: () -> Unit) {
    Row(Modifier.fillMaxWidth().clickable(onClick = onClick).defaultMinSize(minHeight = 52.dp).padding(horizontal = 16.dp, vertical = 8.dp), verticalAlignment = Alignment.CenterVertically) {
        val (icon, kind) = when (e.kind) {
            FileKind.Folder -> HerdroidIcons.Folder to "Folder"
            FileKind.Link -> HerdroidIcons.Link to "Link"
            else -> HerdroidIcons.File to null
        }
        Icon(icon, kind, tint = TextSecondary, modifier = Modifier.size(20.dp))
        Spacer(Modifier.width(12.dp))
        Column(Modifier.weight(1f)) {
            Text(Visible.text(e.name), color = TextPrimary, fontSize = 15.sp, lineHeight = 20.sp, fontWeight = FontWeight.Medium)
            val note = when (e.kind) { FileKind.Link -> e.target?.let { "to ${middle(Visible.text(it))}" }; FileKind.Special -> "Not a file"; else -> null }
            if (note != null) Text(note, color = TextSecondary, fontSize = 13.sp, lineHeight = 18.sp)
        }
        if (e.size != null) Text(Format.size(e.size), color = TextSecondary, fontSize = 13.sp, softWrap = false, modifier = Modifier.padding(start = 12.dp))
    }
}

/** Long lines wrap, as in Changes: a sideways drag would hide the start of the lines. */
@Composable
private fun Line(r: TextRow, digits: Int) {
    Row(Modifier.fillMaxWidth().padding(horizontal = 8.dp)) {
        Text(r.number?.toString().orEmpty().padStart(digits), color = TextMuted, fontSize = 11.sp, lineHeight = 18.sp, fontFamily = FontFamily.Monospace, softWrap = false)
        Text(r.text, color = TextPrimary, fontSize = 13.sp, lineHeight = 18.sp, fontFamily = FontFamily.Monospace, modifier = Modifier.weight(1f).padding(start = 8.dp))
    }
}

/**
 * Which path is open, for when the phone is turned. Only in memory, and only the last one: names from a machine do not go into the saved
 * state of the app.
 */
internal object OpenPath {
    private var place = ""
    private var path = ""
    fun of(place: String): String = if (place == this.place) path else ""
    fun set(place: String, path: String) { this.place = place; this.path = path }
}

/** Walks through one folder. [place] says which one; [read] opens a path in it. Up shows the folder above as it was left; a pull reads again. */
@Composable
internal fun FilesWalk(place: String, folder: String, read: suspend (String) -> FilesResult, onBack: () -> Unit) {
    var path by remember(place) { mutableStateOf(OpenPath.of(place)) }
    val seen = remember(place) { mutableStateMapOf<String, FilesResult>() }
    val lists = remember(place) { HashMap<String, LazyListState>() }
    var pulls by remember(place, path) { mutableIntStateOf(0) }
    LaunchedEffect(place, path, pulls) {
        val at = path
        if (pulls > 0 || at !in seen) { val r = read(at); seen[at] = r }
    }
    fun go(to: String) { path = to; OpenPath.set(place, to) }
    fun up() {
        if (path.isEmpty()) { onBack(); return }
        val left = path
        go(left.substringBeforeLast('/', ""))
        seen.remove(left); lists.remove(left)
    }
    BackHandler(enabled = path.isNotEmpty()) { up() }
    FilesContent(folder, path, seen[path], onBack = ::up, onOpen = { go(if (path.isEmpty()) it.name else "$path/${it.name}") }, onRefresh = { pulls++ }, state = lists.getOrPut(path) { LazyListState() })
}

/** The files of [folder] on a machine, wired to its connection. A folder is read when it is opened, never on a timer. */
@Composable
fun FilesRoute(machineId: String, folder: String, onBack: () -> Unit) {
    val c = LocalContainer.current
    val failed = FilesResult.Nothing(NoFile.Failed)
    FilesWalk("$machineId|$folder", folder, onBack = onBack, read = { path ->
        withContext(Dispatchers.Default) {
            try { c.connections.awaitBackend(machineId, 5_000)?.files(folder, path) ?: failed } catch (e: CancellationException) { throw e } catch (e: Exception) { failed }
        }
    })
}
