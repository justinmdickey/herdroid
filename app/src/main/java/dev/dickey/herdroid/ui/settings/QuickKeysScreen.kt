package dev.dickey.herdroid.ui.settings

import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.defaultMinSize
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.BasicTextField
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.runtime.rememberCoroutineScope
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
import dev.dickey.herdroid.data.QuickKey
import dev.dickey.herdroid.data.QuickKeys
import dev.dickey.herdroid.ui.components.IconAction
import dev.dickey.herdroid.ui.theme.Accent
import dev.dickey.herdroid.ui.theme.AccentText
import dev.dickey.herdroid.ui.theme.HerdroidIcons
import dev.dickey.herdroid.ui.theme.OnAccent
import dev.dickey.herdroid.ui.theme.Raised
import dev.dickey.herdroid.ui.theme.TextMuted
import dev.dickey.herdroid.ui.theme.TextPrimary
import dev.dickey.herdroid.ui.theme.TextSecondary
import dev.dickey.herdroid.ui.theme.Track
import kotlinx.coroutines.launch

/** Which of the two saved lists a change is about: the agent screen's or the live terminal's. */
enum class QuickKeyList { Screen, Terminal }

/** Plain values, so the screenshot tests need no container. */
data class QuickKeysUi(val screen: List<QuickKey>, val terminal: List<QuickKey>)

class QuickKeysCallbacks(
    /** [entry] moved to index [to]; the route applies it to the stored list and ignores it when the entry is gone. */
    val onMove: (QuickKeyList, QuickKey, Int) -> Unit = { _, _, _ -> },
    val onRemove: (QuickKeyList, QuickKey) -> Unit = { _, _ -> },
    val onAdd: (QuickKeyList, QuickKey) -> Unit = { _, _ -> },
    val onReset: (QuickKeyList) -> Unit = {},
)

/** Settings > Quick keys: the two lists, each reordered, pruned, added to or put back. */
@Composable
fun QuickKeysRoute(onBack: () -> Unit) {
    val c = LocalContainer.current
    val scope = rememberCoroutineScope()
    val screen by c.settings.quickScreen.collectAsState(initial = QuickKeys.DEFAULT_SCREEN)
    val terminal by c.settings.quickTerminal.collectAsState(initial = QuickKeys.DEFAULT_TERMINAL)
    // Every edit names the entry and lands on the list the settings hold, under its own lock: two fast taps apply in order,
    // and one whose entry is gone changes nothing instead of touching the wrong row.
    fun edit(which: QuickKeyList, change: (List<QuickKey>) -> List<QuickKey>) = scope.launch {
        if (which == QuickKeyList.Screen) c.settings.editQuickScreen(change) else c.settings.editQuickTerminal(change)
    }
    QuickKeysContent(
        QuickKeysUi(screen, terminal),
        QuickKeysCallbacks(
            onMove = { which, entry, to -> edit(which) { QuickKeys.moved(it, entry, to) } },
            onRemove = { which, entry -> edit(which) { QuickKeys.removed(it, entry) } },
            onAdd = { which, k -> edit(which) { QuickKeys.added(it, k) } },
            onReset = { which -> scope.launch { if (which == QuickKeyList.Screen) c.settings.clearQuickScreen() else c.settings.clearQuickTerminal() } },
        ),
        onBack,
    )
}

@Composable
fun QuickKeysContent(ui: QuickKeysUi, cb: QuickKeysCallbacks, onBack: (() -> Unit)? = null) {
    var adding by remember { mutableStateOf<QuickKeyList?>(null) }
    Column(Modifier.fillMaxSize()) {
        SettingsHeader("Quick keys", onBack)
        Column(Modifier.fillMaxSize().verticalScroll(rememberScrollState()).padding(bottom = 24.dp)) {
            listSection("Screen", ui.screen, QuickKeyList.Screen, cb) { adding = it }
            listSection("Live terminal", ui.terminal, QuickKeyList.Terminal, cb) { adding = it }
        }
    }
    val which = adding
    if (which != null) AddKeyDialog(
        which,
        onAdd = { k -> cb.onAdd(which, k); adding = null },
        onDismiss = { adding = null },
    )
}

@Composable
private fun listSection(title: String, list: List<QuickKey>, which: QuickKeyList, cb: QuickKeysCallbacks, onAddTap: (QuickKeyList) -> Unit) {
    SettingsSection(title) {
        if (list.isEmpty()) Text("No keys", color = TextMuted, fontSize = 14.sp, modifier = Modifier.padding(horizontal = 16.dp, vertical = 14.dp))
        list.forEachIndexed { i, k ->
            Row(
                Modifier.fillMaxWidth().heightIn(min = 48.dp).padding(start = 16.dp, end = 4.dp),
                verticalAlignment = Alignment.CenterVertically,
            ) {
                Text(QuickKeys.label(k), color = TextPrimary, fontSize = 16.sp, maxLines = 1, overflow = TextOverflow.Ellipsis, modifier = Modifier.weight(1f))
                IconAction(HerdroidIcons.ArrowUp, "Move ${QuickKeys.chipSpeech(k)} up", enabled = i > 0) { cb.onMove(which, k, i - 1) }
                IconAction(HerdroidIcons.ArrowDown, "Move ${QuickKeys.chipSpeech(k)} down", enabled = i < list.size - 1) { cb.onMove(which, k, i + 1) }
                IconAction(HerdroidIcons.Close, "Remove ${QuickKeys.chipSpeech(k)}") { cb.onRemove(which, k) }
            }
        }
        ActionRow("Add key", enabled = list.size < QuickKeys.MAX_ENTRIES) { onAddTap(which) }
        val def = if (which == QuickKeyList.Screen) QuickKeys.DEFAULT_SCREEN else QuickKeys.DEFAULT_TERMINAL
        ActionRow("Reset", enabled = list != def) { cb.onReset(which) }
    }
}

private val LETTERS = ('a'..'z').map { it.toString() }
private val DIGITS = ('0'..'9').map { it.toString() }

/** The add sheet: modifier chips, then the named keys, letters and digits, or (live terminal) the specials, or a text snippet. */
@Composable
internal fun AddKeyDialog(which: QuickKeyList, onAdd: (QuickKey) -> Unit, onDismiss: () -> Unit) {
    var mods by remember { mutableStateOf(0) }
    var snippet by remember { mutableStateOf<String?>(null) }
    val text = snippet
    AlertDialog(
        onDismissRequest = onDismiss, containerColor = Raised,
        title = { Text("Add key", color = TextPrimary, fontWeight = FontWeight.SemiBold) },
        text = {
            if (text != null) {
                Column {
                    Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.End) {
                        Text(
                            "Back", color = AccentText, fontSize = 13.sp, fontWeight = FontWeight.Medium,
                            modifier = Modifier.clip(RoundedCornerShape(8.dp)).clickable { snippet = null }.padding(horizontal = 8.dp, vertical = 4.dp)
                                .semantics { role = Role.Button; contentDescription = "Back to the keys" },
                        )
                    }
                    // A pasted line break becomes a space: a snippet is one line everywhere.
                    BasicTextField(
                        value = text,
                        onValueChange = { if (it.length <= QuickKeys.MAX_TEXT) snippet = it.replace('\n', ' ').replace('\r', ' ') },
                        singleLine = true, textStyle = androidx.compose.ui.text.TextStyle(color = TextPrimary, fontSize = 16.sp),
                        cursorBrush = androidx.compose.ui.graphics.SolidColor(AccentText),
                        modifier = Modifier.fillMaxWidth().padding(vertical = 8.dp),
                        decorationBox = { inner -> Box { if (text.isEmpty()) Text("Text", color = TextMuted, fontSize = 16.sp); inner() } },
                    )
                    Text(if (text.isBlank()) "Up to ${QuickKeys.MAX_TEXT} characters" else "${text.length} of ${QuickKeys.MAX_TEXT}", color = TextMuted, fontSize = 13.sp)
                }
            } else {
                Column(Modifier.verticalScroll(rememberScrollState())) {
                    if (which == QuickKeyList.Terminal) {
                        KeyGrid(listOf("Ctrl, then a key" to QuickKey.StickyCtrl, "Paste" to QuickKey.Paste)) { k -> onAdd(k) }
                    }
                    ActionRow("Text snippet\u2026") { snippet = "" }
                    Row(horizontalArrangement = Arrangement.spacedBy(8.dp), verticalAlignment = Alignment.CenterVertically) {
                        ModChip("Ctrl", mods and QuickKeys.MOD_CTRL != 0) { mods = if (mods and QuickKeys.MOD_CTRL != 0) mods and QuickKeys.MOD_CTRL.inv() else mods or QuickKeys.MOD_CTRL }
                        ModChip("Alt", mods and QuickKeys.MOD_ALT != 0) { mods = if (mods and QuickKeys.MOD_ALT != 0) mods and QuickKeys.MOD_ALT.inv() else mods or QuickKeys.MOD_ALT }
                        ModChip("Shift", mods and QuickKeys.MOD_SHIFT != 0) { mods = if (mods and QuickKeys.MOD_SHIFT != 0) mods and QuickKeys.MOD_SHIFT.inv() else mods or QuickKeys.MOD_SHIFT }
                    }
                    Spacer(Modifier.height(4.dp))
                    KeyGrid(QuickKeys.NAMED.map { QuickKeys.label(QuickKey.Key(it)) to QuickKey.Key(it) }) { k -> onAdd((k as? QuickKey.Key)?.copy(mods = mods) ?: k) }
                    KeyGrid((LETTERS + DIGITS).map { it.uppercase() to QuickKey.Key(it) }) { k -> onAdd((k as? QuickKey.Key)?.copy(mods = mods) ?: k) }
                }
            }
        },
        confirmButton = {
            // "Add" sits where the dialog's confirm goes and only takes a snippet that passes the rules.
            if (text != null) Text(
                "Add", color = AccentText, fontWeight = FontWeight.SemiBold,
                modifier = Modifier.clip(RoundedCornerShape(8.dp)).clickable(enabled = QuickKeys.valid(QuickKey.Text(text))) {
                    onAdd(QuickKey.Text(text))
                }.padding(horizontal = 12.dp, vertical = 10.dp)
                    .semantics { role = Role.Button; contentDescription = "Add the snippet" },
            )
        },
        dismissButton = {
            Text(
                if (text != null) "Cancel" else "Done", color = if (text != null) TextSecondary else AccentText, fontWeight = FontWeight.SemiBold,
                modifier = Modifier.clip(RoundedCornerShape(8.dp)).clickable { onDismiss() }.padding(horizontal = 12.dp, vertical = 10.dp)
                    .semantics { role = Role.Button; contentDescription = if (text != null) "Cancel" else "Close" },
            )
        },
    )
}

@Composable
private fun ModChip(label: String, on: Boolean, onClick: () -> Unit) {
    Box(
        Modifier.defaultMinSize(minWidth = 48.dp, minHeight = 48.dp).clip(RoundedCornerShape(17.dp))
            .then(if (on) Modifier.background(Accent, RoundedCornerShape(17.dp)) else Modifier.border(1.dp, Track, RoundedCornerShape(17.dp)))
            .clickable(onClick = onClick).padding(horizontal = 12.dp),
        contentAlignment = Alignment.Center,
    ) {
        Text(label, color = if (on) OnAccent else TextSecondary, fontSize = 13.sp, fontWeight = FontWeight.Medium, modifier = Modifier.padding(vertical = 6.dp))
    }
}

/** Chips for a set of (label, key) pairs; tapping one hands the key over. 48 dp tall, 4 dp between the rows. */
@Composable
private fun KeyGrid(entries: List<Pair<String, QuickKey>>, onPick: (QuickKey) -> Unit) {
    FlowRow(
        Modifier.fillMaxWidth().padding(horizontal = 4.dp),
        horizontalArrangement = Arrangement.spacedBy(4.dp),
        verticalArrangement = Arrangement.spacedBy(4.dp),
    ) {
        entries.forEach { (label, key) ->
            Box(
                Modifier.defaultMinSize(minWidth = 44.dp, minHeight = 48.dp).clip(RoundedCornerShape(10.dp)).border(1.dp, Track, RoundedCornerShape(10.dp))
                    .clickable { onPick(key) }.padding(horizontal = 8.dp),
                contentAlignment = Alignment.Center,
            ) {
                Text(label, color = TextPrimary, fontSize = 13.sp, maxLines = 1, modifier = Modifier.padding(vertical = 6.dp))
            }
        }
    }
}
