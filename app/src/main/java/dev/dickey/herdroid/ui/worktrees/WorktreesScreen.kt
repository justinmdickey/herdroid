package dev.dickey.herdroid.ui.worktrees

import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.defaultMinSize
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.Icon
import androidx.compose.material3.ModalBottomSheet
import androidx.compose.material3.Text
import androidx.compose.material3.rememberModalBottomSheetState
import androidx.compose.foundation.layout.size
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.ui.text.SpanStyle
import androidx.compose.ui.text.buildAnnotatedString
import androidx.compose.ui.text.withStyle
import kotlinx.coroutines.launch
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.role
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import dev.dickey.herdroid.LocalContainer
import dev.dickey.herdroid.backend.Agent
import dev.dickey.herdroid.backend.Folders
import dev.dickey.herdroid.backend.HerdrBackend
import dev.dickey.herdroid.backend.NoChanges
import dev.dickey.herdroid.backend.Worktree
import dev.dickey.herdroid.backend.WorktreeSlugs
import dev.dickey.herdroid.backend.WorktreeWrite
import dev.dickey.herdroid.backend.WorktreesLogic
import dev.dickey.herdroid.backend.WorktreesResult
import dev.dickey.herdroid.ui.changes.Message
import dev.dickey.herdroid.ui.changes.Waiting
import dev.dickey.herdroid.ui.components.IconAction
import dev.dickey.herdroid.ui.components.ScreenHeader
import dev.dickey.herdroid.ui.components.TextAction
import dev.dickey.herdroid.ui.settings.ConfirmDialog
import dev.dickey.herdroid.ui.settings.SettingsField
import dev.dickey.herdroid.ui.agents.PullRefresh
import dev.dickey.herdroid.ui.theme.AccentText
import dev.dickey.herdroid.ui.theme.Error
import dev.dickey.herdroid.ui.theme.HerdroidIcons
import dev.dickey.herdroid.ui.theme.Scrim
import dev.dickey.herdroid.ui.theme.Surface
import dev.dickey.herdroid.ui.theme.TextMuted
import dev.dickey.herdroid.ui.theme.TextPrimary
import dev.dickey.herdroid.ui.theme.TextSecondary
import dev.dickey.herdroid.ui.theme.Warning
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext

/** The new-worktree sheet as plain data: the branch being typed, its folder, and what the sheet knows about the branch. */
data class NewWorktreeSheet(
    val branch: String,
    val folder: String,
    /** Null = not asked yet, true = a branch with that name exists, false = it will be a new branch. */
    val branchExists: Boolean?,
    val busy: Boolean,
    val error: String?,
)

/** The remove ask: the worktree, the terminals inside it, and which step of the ask this is (0 first, 1 the clearer second). */
data class RemoveAsk(val wt: Worktree, val terminals: List<Agent>, val second: Boolean)

/** What the worktrees screen draws. [result] null = still reading; [created] is the worktree just made, until it is dismissed. */
data class WorktreesUi(
    val folder: String,
    val result: WorktreesResult?,
    val creating: NewWorktreeSheet?,
    val removing: RemoveAsk?,
    /** The plain reason a remove was refused (the main checkout, a locked worktree). */
    val refused: String?,
    val created: Worktree?,
    val busy: Boolean,
)

data class WorktreesCallbacks(
    val onBack: () -> Unit = {},
    val onRefresh: () -> Unit = {},
    val onNew: () -> Unit = {},
    val onBranch: (String) -> Unit = {},
    val onFolder: (String) -> Unit = {},
    val onCreate: () -> Unit = {},
    val onCreateDismiss: () -> Unit = {},
    val onRemove: (Worktree) -> Unit = {},
    /** The confirm of the remove ask; the terminals it lists travel with it (the ask may already be dismissed). [force] on the second, clearer one. */
    val onRemoveConfirm: (Worktree, List<Agent>, Boolean) -> Unit = { _, _, _ -> },
    val onRemoveContinue: (Worktree, List<Agent>) -> Unit = { _, _ -> },
    val onRemoveDismiss: () -> Unit = {},
    val onRefusedDismiss: () -> Unit = {},
    /** "Start session here" after a create. */
    val onStartSession: () -> Unit = {},
    val onCreatedDismiss: () -> Unit = {},
)

/** The name and the marks of a worktree row, in plain words. */
internal fun title(w: Worktree): String = w.branch ?: if (w.bare) "Bare" else "Detached"

/** The marks under the path: which checkout it is, whether it is locked or prunable, whether it has changes. */
internal fun marks(w: Worktree): List<Pair<String, Boolean>> = listOfNotNull(
    if (w.main) "main checkout" to false else null,
    if (w.locked) "locked" to false else null,
    if (w.prunable) "prunable" to false else null,
    if (w.dirty) "changes" to true else null,
)

/** One worktree row: the branch over its path and the marks; "changes" carries the warning colour. */
@Composable
private fun WorktreeRow(w: Worktree, onRemove: () -> Unit) {
    Row(
        Modifier.fillMaxWidth().defaultMinSize(minHeight = 64.dp).padding(start = 16.dp, end = 4.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        Column(Modifier.weight(1f).padding(vertical = 10.dp)) {
            Text(title(w), color = TextPrimary, fontSize = 15.sp, lineHeight = 20.sp, fontWeight = FontWeight.Medium, maxLines = 1, overflow = TextOverflow.Ellipsis)
            Text(
                buildAnnotatedString {
                    withStyle(SpanStyle(color = TextSecondary)) { append(Folders.short(w.path)) }
                    for ((mark, warn) in marks(w)) withStyle(SpanStyle(color = if (warn) Warning else TextSecondary)) { append(" · $mark") }
                },
                fontSize = 13.sp, lineHeight = 18.sp, maxLines = 1, overflow = TextOverflow.Ellipsis,
            )
        }
        // The main checkout is never removed, so it offers nothing to tap; a locked one still says why when tapped.
        if (!w.main) TextAction("Remove", onClick = onRemove)
    }
}

/** The words of a failed list. */
internal fun words(why: NoChanges): String = when (why) {
    NoChanges.NoFolder -> "This folder is gone"
    NoChanges.NoGit -> "Git is not installed"
    NoChanges.NotARepo -> "Not a git repository"
    NoChanges.Untrusted -> "Git does not trust this folder: it belongs to another user"
    NoChanges.Failed -> "Couldn't read the worktrees"
}

/** What the sheet says about the branch: which one it will make. */
internal fun branchNote(sheet: NewWorktreeSheet): String? = when {
    sheet.branch.isBlank() -> null
    sheet.branchExists == null -> "Checking the branches…"
    sheet.branchExists -> "Uses the existing branch '${sheet.branch}'"
    else -> "New branch '${sheet.branch}' from the main checkout's latest commit"
}

/** The sheet: a branch name and its folder, both editable, and git's own words when the add fails. */
@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun NewWorktreeSheetContent(sheet: NewWorktreeSheet, cb: WorktreesCallbacks) {
    val state = rememberModalBottomSheetState(skipPartiallyExpanded = false)
    ModalBottomSheet(onDismissRequest = { if (!sheet.busy) cb.onCreateDismiss() }, sheetState = state, containerColor = Surface, scrimColor = Scrim) {
        Column(Modifier.fillMaxWidth().padding(start = 16.dp, end = 16.dp, bottom = 24.dp)) {
            Text("New worktree", color = TextPrimary, fontSize = 18.sp, fontWeight = FontWeight.Bold)
            Spacer(Modifier.height(12.dp))
            SettingsField(sheet.branch, cb.onBranch, "Branch", placeholder = "fix/login")
            Spacer(Modifier.height(8.dp))
            branchNote(sheet)?.let {
                Text(it, color = TextSecondary, fontSize = 13.sp, lineHeight = 18.sp, modifier = Modifier.padding(bottom = 8.dp))
            }
            SettingsField(sheet.folder, cb.onFolder, "Folder")
            Spacer(Modifier.height(4.dp))
            sheet.error?.let {
                Text(it, color = Error, fontSize = 13.sp, lineHeight = 18.sp, modifier = Modifier.padding(bottom = 8.dp))
            }
            Row(Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically) {
                Spacer(Modifier.weight(1f))
                TextAction("Cancel", color = TextSecondary, onClick = cb.onCreateDismiss)
                TextAction("Add", enabled = !sheet.busy && sheet.branch.isNotBlank() && sheet.folder.isNotBlank(), onClick = cb.onCreate)
            }
        }
    }
}

/** The remove ask: a plain refusal, or the confirmation with the terminals it will stop and, for changes, the clearer second step. */
@Composable
private fun RemoveDialog(ask: RemoveAsk, cb: WorktreesCallbacks) {
    val w = ask.wt
    val names = ask.terminals.joinToString(", ") { dev.dickey.herdroid.ui.Format.displayName(it) }
    when {
        ask.second -> ConfirmDialog(
            title = "Remove ${title(w)} anyway?",
            text = "The changes in it go with it." + if (names.isNotEmpty()) " Sessions inside stop too: $names." else "",
            confirm = "Remove",
            onConfirm = { cb.onRemoveConfirm(w, ask.terminals, true) },
            onDismiss = cb.onRemoveDismiss,
        )
        else -> ConfirmDialog(
            title = "Remove ${title(w)}?",
            text = if (names.isNotEmpty()) "Sessions inside it stop first: $names." else Folders.short(w.path),
            confirm = if (w.dirty) "Continue" else "Remove",
            onConfirm = { if (w.dirty) cb.onRemoveContinue(w, ask.terminals) else cb.onRemoveConfirm(w, ask.terminals, false) },
            onDismiss = cb.onRemoveDismiss,
        )
    }
}

/** The worktrees of one repository folder. [ui] holds all of it; the route wires the machine. */
@Composable
fun WorktreesContent(ui: WorktreesUi, cb: WorktreesCallbacks) {
    Column(Modifier.fillMaxSize()) {
        ScreenHeader(
            "Worktrees",
            Folders.short(ui.folder),
            onBack = cb.onBack,
        ) { IconAction(HerdroidIcons.Plus, "New worktree", onClick = cb.onNew) }
        PullRefresh(cb.onRefresh) {
            LazyColumn(Modifier.fillMaxSize()) {
                when (val r = ui.result) {
                    null -> item { Waiting(Modifier.fillParentMaxSize(), "Reading worktrees") }
                    is WorktreesResult.Nothing -> item { Message(words(r.why), Modifier.fillParentMaxSize()) }
                    is WorktreesResult.Ok -> items(r.worktrees) { w -> WorktreeRow(w) { cb.onRemove(w) } }
                }
                ui.created?.let { made ->
                    item {
                        Row(Modifier.fillMaxWidth().padding(horizontal = 16.dp, vertical = 8.dp), verticalAlignment = Alignment.CenterVertically) {
                            Text("${title(made)} is ready.", color = TextSecondary, fontSize = 13.sp, modifier = Modifier.weight(1f))
                            TextAction("Start session here", onClick = cb.onStartSession)
                            Icon(
                                HerdroidIcons.Close, null, tint = TextMuted,
                                modifier = Modifier.size(40.dp).clip(RoundedCornerShape(10.dp))
                                    .clickable(role = Role.Button, onClick = cb.onCreatedDismiss)
                                    .semantics { contentDescription = "Dismiss"; role = Role.Button }.padding(8.dp),
                            )
                        }
                    }
                }
            }
        }
    }
    ui.creating?.let { NewWorktreeSheetContent(it, cb) }
    ui.removing?.let { RemoveDialog(it, cb) }
    ui.refused?.let { reason ->
        ConfirmDialog(title = "Cannot remove", text = reason, confirm = "OK", onConfirm = cb.onRefusedDismiss, onDismiss = cb.onRefusedDismiss)
    }
}

/**
 * The worktrees of [folder] on [machineId], wired to its connection. Read on opening and on a pull, never on a timer.
 * "Start session here" opens the New session screen with the new worktree's folder filled in.
 */
@Composable
fun WorktreesRoute(machineId: String, folder: String, onBack: () -> Unit) {
    val c = LocalContainer.current
    val scope = androidx.compose.runtime.rememberCoroutineScope()
    suspend fun <T> withBackend(failed: T, ask: suspend (HerdrBackend) -> T): T = withContext(Dispatchers.Default) {
        try { c.connections.awaitBackend(machineId, 5_000)?.let { ask(it) } ?: failed } catch (e: CancellationException) { throw e } catch (e: Exception) { failed }
    }
    var pulls by remember { mutableStateOf(0) }
    var result by remember(machineId, folder) { mutableStateOf<WorktreesResult?>(null) }
    LaunchedEffect(machineId, folder, pulls) { result = withBackend<WorktreesResult?>(WorktreesResult.Nothing(NoChanges.Failed)) { it.worktrees(folder) } ?: WorktreesResult.Nothing(NoChanges.Failed) }
    var creating by remember { mutableStateOf<NewWorktreeSheet?>(null) }
    var removeAsk by remember { mutableStateOf<RemoveAsk?>(null) }
    var refused by remember { mutableStateOf<String?>(null) }
    var created by remember { mutableStateOf<Worktree?>(null) }
    var busy by remember { mutableStateOf(false) }
    var sessionHere by rememberSaveable { mutableStateOf<String?>(null) }
    if (sessionHere != null) {
        dev.dickey.herdroid.ui.newsession.NewSessionRoute(
            initialMachineId = machineId, initialFolder = sessionHere, onBack = { sessionHere = null },
            onStarted = { _, _ -> sessionHere = null; pulls++ },
        )
        return
    }
    val rows by c.connections.rows.collectAsState()
    WorktreesContent(
        WorktreesUi(folder, result, creating, removeAsk, refused, created, busy),
        WorktreesCallbacks(
            onBack = onBack,
            onRefresh = { pulls++; created = null },
            onNew = { creating = NewWorktreeSheet("", WorktreeSlugs.folder(folder, ""), null, busy = false, error = null) },
            onBranch = { branch ->
                val s = creating ?: return@WorktreesCallbacks
                val untouchedFolder = s.folder.isBlank() || s.folder == WorktreeSlugs.folder(folder, "")
                creating = s.copy(
                    branch = branch,
                    folder = if (untouchedFolder) WorktreeSlugs.folder(folder, branch) else s.folder,
                    branchExists = null,
                )
                scope.launch {
                    val known = branch.isNotBlank() && withBackend(false) { it.branchExists(folder, branch) }
                    if (creating?.branch == branch) creating = creating?.copy(branchExists = known)
                }
            },
            onFolder = { newFolder -> creating?.let { s -> creating = s.copy(folder = newFolder) } },
            onCreate = {
                val s = creating ?: return@WorktreesCallbacks
                if (busy) return@WorktreesCallbacks
                busy = true
                creating = s.copy(busy = true)
                scope.launch {
                    when (val r = withBackend<WorktreeWrite>(WorktreeWrite.Failed("Couldn't reach the machine")) { it.addWorktree(folder, s.branch.trim(), s.folder.trim()) }) {
                        is WorktreeWrite.Done -> {
                            busy = false; creating = null
                            created = Worktree(s.folder.trim(), s.branch.trim())
                            pulls++
                        }
                        is WorktreeWrite.Failed -> { busy = false; creating = s.copy(busy = false, error = r.message) }
                    }
                }
            },
            onCreateDismiss = { creating = null },
            onRemove = { w ->
                val why = WorktreesLogic.refusal(w)
                if (why != null) refused = why
                else removeAsk = RemoveAsk(w, WorktreesLogic.terminalsInside(w, rows.filter { it.agent.machineId == machineId }.map { it.agent }), second = false)
            },
            onRemoveContinue = { w, inside -> removeAsk = RemoveAsk(w, inside, second = true) },
            onRemoveConfirm = { w, inside, force ->
                if (busy) return@WorktreesCallbacks
                busy = true
                removeAsk = null
                scope.launch {
                    val backend = c.connections.awaitBackend(machineId, 5_000)
                    val r = backend?.let { WorktreesLogic.remove(it, folder, w, inside, force) } ?: WorktreeWrite.Failed("Couldn't reach the machine")
                    busy = false
                    when (r) {
                        is WorktreeWrite.Done -> { pulls++; created = null }
                        is WorktreeWrite.Failed -> refused = r.message
                    }
                }
            },
            onRemoveDismiss = { removeAsk = null },
            onRefusedDismiss = { refused = null },
            onStartSession = { sessionHere = created?.path },
            onCreatedDismiss = { created = null },
        ),
    )
}