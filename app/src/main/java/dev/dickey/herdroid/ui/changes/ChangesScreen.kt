package dev.dickey.herdroid.ui.changes

import androidx.activity.compose.BackHandler
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Box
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
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.Icon
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.SpanStyle
import androidx.compose.ui.text.buildAnnotatedString
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.text.withStyle
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import dev.dickey.herdroid.LocalContainer
import dev.dickey.herdroid.backend.ChangedFile
import dev.dickey.herdroid.backend.ChangesProbe
import dev.dickey.herdroid.backend.ChangesResult
import dev.dickey.herdroid.backend.DiffKind
import dev.dickey.herdroid.backend.DiffLine
import dev.dickey.herdroid.backend.DiffResult
import dev.dickey.herdroid.backend.FileMark
import dev.dickey.herdroid.backend.Folders
import dev.dickey.herdroid.backend.GitInfo
import dev.dickey.herdroid.backend.HerdrBackend
import dev.dickey.herdroid.backend.NoChanges
import dev.dickey.herdroid.backend.Visible
import dev.dickey.herdroid.ui.Format
import dev.dickey.herdroid.ui.agents.PullRefresh
import dev.dickey.herdroid.ui.components.DiffStat
import dev.dickey.herdroid.ui.components.ScreenHeader
import dev.dickey.herdroid.ui.components.TextAction
import dev.dickey.herdroid.ui.theme.AccentText
import dev.dickey.herdroid.ui.theme.Error
import dev.dickey.herdroid.ui.theme.HerdroidIcons
import dev.dickey.herdroid.ui.theme.Info
import dev.dickey.herdroid.ui.theme.Success
import dev.dickey.herdroid.ui.theme.TextMuted
import dev.dickey.herdroid.ui.theme.TextPrimary
import dev.dickey.herdroid.ui.theme.TextSecondary
import dev.dickey.herdroid.ui.theme.Warning
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.delay
import kotlinx.coroutines.withContext

/** "+61 -9 Changes >" on an open agent: the way to the changes of its folder. */
@Composable
fun ChangesLink(git: GitInfo?, onClick: () -> Unit) {
    Row(
        Modifier.clip(RoundedCornerShape(10.dp)).clickable(role = Role.Button, onClick = onClick).defaultMinSize(minHeight = 40.dp).padding(start = 8.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        if (git != null) DiffStat(git, Modifier.padding(end = 8.dp))
        Text("Changes", color = AccentText, fontSize = 14.sp, fontWeight = FontWeight.SemiBold)
        Icon(HerdroidIcons.ChevronRight, null, tint = AccentText, modifier = Modifier.size(16.dp))
    }
}

internal fun word(m: FileMark): String = when (m) {
    FileMark.Changed -> "Changed"
    FileMark.New -> "New"
    FileMark.Deleted -> "Deleted"
    FileMark.Renamed -> "Renamed"
    FileMark.Conflict -> "Conflict"
}

@Composable
private fun color(m: FileMark): Color = when (m) {
    FileMark.Changed -> TextSecondary
    FileMark.New -> Success
    FileMark.Deleted -> Error
    FileMark.Renamed -> Info
    FileMark.Conflict -> Warning
}

internal fun words(n: NoChanges): String = when (n) {
    NoChanges.NoFolder -> "This folder is gone"
    NoChanges.NoGit -> "Git is not installed"
    NoChanges.NotARepo -> "Not a git repository"
    NoChanges.Untrusted -> "Git does not trust this folder: it belongs to another user"
    NoChanges.Failed -> FAILED
}

/** Null = there are lines to draw. */
internal fun words(d: DiffResult): String? = when (d) {
    is DiffResult.Lines -> if (d.lines.isEmpty()) "Same text as in the last commit" else null
    DiffResult.Binary -> "Not a text file"
    DiffResult.TooLarge -> "Too large to show"
    DiffResult.Gone -> "This file is gone"
    DiffResult.Folder -> "Its own repository, not checked"
    DiffResult.BadName -> "This file name cannot be read"
    DiffResult.Failed -> FAILED
}

private const val FAILED = "Couldn't read the changes"

/** The name of a file and the folder it is in, "" at the top. Another repository ("lib/") keeps its slash. */
internal fun nameAndFolder(path: String): Pair<String, String> {
    val cut = path.trimEnd('/').lastIndexOf('/')
    return Visible.text(path.substring(cut + 1)) to Visible.text(if (cut < 0) "" else path.substring(0, cut))
}

/** What the list cannot show, in one line; null when there is nothing to say. */
internal fun notShown(r: ChangesResult.Files): String? {
    val hidden = when (val n = r.hidden) {
        null, 0 -> null
        1 -> "1 file hidden from git"
        ChangesProbe.MAX_HIDDEN -> "$n+ files hidden from git"
        else -> "$n files hidden from git"
    }
    val inner = when (r.inner) { 0 -> null; 1 -> "1 inner repository"; else -> "${r.inner} inner repositories" }
    val known = listOfNotNull(hidden, inner).joinToString(", ").ifEmpty { null }?.let { "Not shown: $it" }
    return listOfNotNull("Couldn't check for hidden files".takeIf { r.hidden == null }, known).joinToString(" · ").ifEmpty { null }
}

/** A very long path without its middle: the start and, above all, the end stay. */
internal fun middle(s: String): String = if (s.length <= MAX_PATH) s else s.take(MAX_PATH / 2).trimEnd { it.isHighSurrogate() } + "…" + s.takeLast(MAX_PATH / 2).trimStart { it.isLowSurrogate() }

private const val MAX_PATH = 200

private fun key(f: ChangedFile) = f.mark.name + ":" + f.path

/** One key for each row: names that are not UTF-8 can look the same, and a list with the same key twice crashes. */
internal fun rowKeys(files: List<ChangedFile>): List<String> {
    val seen = HashMap<String, Int>()
    return files.map { f -> key(f).let { k -> val n = seen.merge(k, 1, Int::plus)!!; if (n == 1) k else "$k\u0000$n" } }
}

/** The files that differ from the last commit. [result] null = still reading. */
@Composable
fun ChangesContent(folder: String, result: ChangesResult?, onBack: () -> Unit, onOpen: (ChangedFile) -> Unit, onRefresh: () -> Unit, state: LazyListState = rememberLazyListState(), nowMs: Long = System.currentTimeMillis()) {
    val files = result as? ChangesResult.Files
    val keys = remember(result) { rowKeys(files?.files.orEmpty()) }
    Column(Modifier.fillMaxSize()) {
        ScreenHeader("Changes", listOfNotNull(Folders.name(folder).ifEmpty { null }, files?.branch, files?.commit?.let { "commit ${it.id} ${Format.ago(nowMs, it.atMs)}" }).joinToString(" · ", transform = Visible::text), onBack = onBack)
        PullRefresh(onRefresh) {
            LazyColumn(Modifier.fillMaxSize(), state, contentPadding = PaddingValues(bottom = 24.dp)) {
                when {
                    result == null -> item { Waiting(Modifier.fillParentMaxSize()) }
                    result is ChangesResult.Nothing -> item { Message(words(result.why), Modifier.fillParentMaxSize(), onRefresh.takeIf { result.why == NoChanges.Failed }) }
                    files!!.files.isEmpty() -> item { Message("No changes", Modifier.fillParentMaxSize(), note = notShown(files)) }
                    else -> {
                        // At the top: nobody scrolls past 500 files to learn that there are more.
                        val missing = listOfNotNull("Only the first ${files.files.size} files".takeIf { files.cut }, notShown(files))
                        if (missing.isNotEmpty()) item { Notice(missing.joinToString("\n")) }
                        itemsIndexed(files.files, key = { i, _ -> keys[i] }) { _, f -> FileRow(f) { onOpen(f) } }
                        if (files.cut) item { Notice("Only the first ${files.files.size} files") }
                    }
                }
            }
        }
    }
}

/** A name is shown whole, over as many lines as it takes: its end says what kind of file it is. */
@Composable
private fun FileRow(f: ChangedFile, onClick: () -> Unit) {
    val (name, folder) = nameAndFolder(f.path)
    Row(Modifier.fillMaxWidth().clickable(onClick = onClick).defaultMinSize(minHeight = 56.dp).padding(horizontal = 16.dp, vertical = 8.dp), verticalAlignment = Alignment.CenterVertically) {
        Column(Modifier.weight(1f)) {
            Text(name, color = TextPrimary, fontSize = 15.sp, lineHeight = 20.sp, fontWeight = FontWeight.Medium)
            Text(
                buildAnnotatedString {
                    withStyle(SpanStyle(color = color(f.mark), fontWeight = FontWeight.Medium)) { append(word(f.mark)) }
                    if (f.from != null) append(" from " + middle(Visible.text(f.from)))
                    if (folder.isNotEmpty()) append(" · ${middle(folder)}")
                },
                color = TextSecondary, fontSize = 13.sp, lineHeight = 18.sp,
            )
        }
        Spacer(Modifier.width(12.dp))
        DiffStat(GitInfo("", added = f.added ?: 0, removed = f.removed ?: 0))
    }
}

/** One file's diff. [result] null = still reading. */
@Composable
fun DiffContent(file: ChangedFile, result: DiffResult?, onBack: () -> Unit, onRefresh: () -> Unit) {
    val (name, folder) = nameAndFolder(file.path)
    Column(Modifier.fillMaxSize()) {
        ScreenHeader(name, listOf(word(file.mark), folder).filter { it.isNotEmpty() }.joinToString(" · "), onBack = onBack, overflow = TextOverflow.MiddleEllipsis) {
            DiffStat(GitInfo("", added = file.added ?: 0, removed = file.removed ?: 0), Modifier.padding(end = 16.dp))
        }
        PullRefresh(onRefresh) {
            LazyColumn(Modifier.fillMaxSize(), contentPadding = PaddingValues(bottom = 24.dp)) {
                val message = result?.let(::words)
                when {
                    result == null -> item { Waiting(Modifier.fillParentMaxSize()) }
                    message != null -> item { Message(message, Modifier.fillParentMaxSize(), onRefresh.takeIf { result == DiffResult.Failed }) }
                    result is DiffResult.Lines -> {
                        if (result.cut) item { Notice("Too long to show in full") }
                        val digits = result.lines.maxOf { maxOf(it.old ?: 0, it.new ?: 0) }.toString().length
                        items(result.lines) { Line(it, digits) }
                        if (result.cut) item { Notice("Too long to show in full. It goes on after this.") }
                    }
                }
            }
        }
    }
}

/**
 * One line of the diff. Long lines wrap: what does not fit must not be out of sight while somebody decides on it, and a sideways drag would
 * hide the start of the lines. One column of numbers for the same reason, the new number, or the old one of a removed line.
 */
@Composable
private fun Line(l: DiffLine, digits: Int) {
    if (l.kind == DiffKind.Gap || l.kind == DiffKind.Note) {
        Text(if (l.kind == DiffKind.Gap) "⋯ ${l.text}".trim() else l.text, color = TextMuted, fontSize = 12.sp, lineHeight = 16.sp, fontFamily = if (l.kind == DiffKind.Gap) FontFamily.Monospace else null,
            modifier = Modifier.fillMaxWidth().padding(horizontal = 12.dp, vertical = 8.dp))
        return
    }
    val tint = when (l.kind) { DiffKind.Added -> Success; DiffKind.Removed -> Error; else -> null }
    val said = when (l.kind) { DiffKind.Added -> "Added: "; DiffKind.Removed -> "Removed: "; else -> "" } + l.text
    Row(Modifier.fillMaxWidth().background(tint?.copy(alpha = 0.14f) ?: Color.Transparent).padding(start = 8.dp, end = 8.dp).semantics(mergeDescendants = true) { contentDescription = said }) {
        Text((l.new ?: l.old).toString().padStart(digits), color = TextMuted, fontSize = 11.sp, lineHeight = 18.sp, fontFamily = FontFamily.Monospace, softWrap = false)
        Text(when (l.kind) { DiffKind.Added -> "+"; DiffKind.Removed -> "-"; else -> " " }, color = tint ?: TextMuted, fontSize = 13.sp, lineHeight = 18.sp, fontFamily = FontFamily.Monospace, fontWeight = FontWeight.Bold, modifier = Modifier.padding(horizontal = 4.dp))
        Text(l.text, color = TextPrimary, fontSize = 13.sp, lineHeight = 18.sp, fontFamily = FontFamily.Monospace, modifier = Modifier.weight(1f))
    }
}

@Composable
internal fun Message(text: String, modifier: Modifier, onRetry: (() -> Unit)? = null, note: String? = null) {
    Column(modifier.padding(24.dp), horizontalAlignment = Alignment.CenterHorizontally, verticalArrangement = androidx.compose.foundation.layout.Arrangement.Center) {
        Text(text, color = TextSecondary, fontSize = 15.sp, lineHeight = 22.sp, textAlign = TextAlign.Center)
        if (note != null) Text(note, color = Warning, fontSize = 13.sp, lineHeight = 18.sp, textAlign = TextAlign.Center, modifier = Modifier.padding(top = 8.dp))
        if (onRetry != null) TextAction("Try again", onClick = onRetry)
    }
}

@Composable
internal fun Notice(text: String) = Text(text, color = Warning, fontSize = 13.sp, lineHeight = 18.sp, modifier = Modifier.fillMaxWidth().padding(16.dp))

/** A small grey spinner, and only once it takes a moment. */
@Composable
internal fun Waiting(modifier: Modifier, what: String = "Reading changes") {
    var slow by remember { mutableStateOf(false) }
    LaunchedEffect(Unit) { delay(400); slow = true }
    Box(modifier.semantics { contentDescription = what }, contentAlignment = Alignment.Center) {
        if (slow) CircularProgressIndicator(Modifier.size(20.dp), color = TextMuted, strokeWidth = 2.dp)
    }
}

/**
 * The changes of [folder] on a machine, wired to its connection. Read on opening and on a pull, never on a timer. One file open = its diff,
 * and Back returns to the list where it was.
 */
@Composable
fun ChangesRoute(machineId: String, folder: String, onBack: () -> Unit) {
    val c = LocalContainer.current
    suspend fun <T> read(failed: T, ask: suspend (HerdrBackend) -> T?): T = withContext(Dispatchers.Default) {
        try { c.connections.awaitBackend(machineId, 5_000)?.let { ask(it) } ?: failed } catch (e: CancellationException) { throw e } catch (e: Exception) { failed }
    }
    var list by remember(machineId, folder) { mutableStateOf<ChangesResult?>(null) }
    var pulls by remember { mutableIntStateOf(0) }
    LaunchedEffect(machineId, folder, pulls) { list = read<ChangesResult>(ChangesResult.Nothing(NoChanges.Failed)) { it.changes(folder) } }
    var openKey by rememberSaveable(machineId, folder) { mutableStateOf<String?>(null) }
    val open = openKey?.let { k -> (list as? ChangesResult.Files)?.files?.firstOrNull { key(it) == k } }
    val at = rememberLazyListState()
    if (open == null) { ChangesContent(folder, list, onBack, onOpen = { openKey = key(it) }, onRefresh = { pulls++ }, state = at); return }
    var diff by remember(open) { mutableStateOf<DiffResult?>(null) }
    var diffPulls by remember(open) { mutableIntStateOf(0) }
    LaunchedEffect(open, diffPulls) { diff = read<DiffResult>(DiffResult.Failed) { it.fileDiff(folder, open) } }
    BackHandler { openKey = null }
    DiffContent(open, diff, onBack = { openKey = null }, onRefresh = { diffPulls++ })
}
