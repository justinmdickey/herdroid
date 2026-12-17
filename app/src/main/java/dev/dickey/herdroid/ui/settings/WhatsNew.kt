package dev.dickey.herdroid.ui.settings

import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.remember
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import dev.dickey.herdroid.ui.theme.AccentText
import dev.dickey.herdroid.ui.theme.Surface
import dev.dickey.herdroid.ui.theme.TextMuted
import dev.dickey.herdroid.ui.theme.TextPrimary
import dev.dickey.herdroid.ui.theme.TextSecondary
import dev.dickey.herdroid.update.NotesEntry
import dev.dickey.herdroid.update.ReleaseNote
import dev.dickey.herdroid.update.ReleaseNotesParser

/** The bundled RELEASE_NOTES.md (copied into assets by the build; the root file is the only source). Empty if unreadable. */
fun loadBundledNotes(context: android.content.Context): List<ReleaseNote> =
    runCatching { context.assets.open("RELEASE_NOTES.md").bufferedReader().use { ReleaseNotesParser.parse(it.readText()) } }.getOrDefault(emptyList())

@Composable
fun WhatsNewRoute(currentVersion: String, incoming: ReleaseNote?, onBack: () -> Unit) {
    val context = LocalContext.current
    val entries = remember(currentVersion, incoming) { ReleaseNotesParser.entries(loadBundledNotes(context), currentVersion, incoming) }
    WhatsNewScreen(entries, onBack)
}

/** Versions newest first, each a card of short bullets; the installed one says "Installed", a waiting update "New". */
@Composable
fun WhatsNewScreen(entries: List<NotesEntry>, onBack: () -> Unit) {
    Column(Modifier.fillMaxSize()) {
        SettingsHeader("What's new", onBack)
        Column(Modifier.verticalScroll(rememberScrollState()).padding(bottom = 24.dp)) {
            if (entries.isEmpty()) {
                Text("No notes yet", color = TextMuted, fontSize = 14.sp, modifier = Modifier.padding(16.dp))
            }
            entries.forEach { e ->
                val tag = when { e.isNew -> "New"; e.isCurrent -> "Installed"; else -> "" }
                SettingsSection(e.note.version + if (tag.isEmpty()) "" else " · $tag") {
                    Column(Modifier.fillMaxWidth().background(Surface).padding(horizontal = 16.dp, vertical = 12.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
                        e.note.bullets.forEach { b ->
                            Row(verticalAlignment = androidx.compose.ui.Alignment.Top) {
                                Text("·", color = if (e.isCurrent || e.isNew) AccentText else TextMuted, fontSize = 16.sp, lineHeight = 22.sp, fontWeight = FontWeight.Bold, modifier = Modifier.padding(end = 10.dp))
                                Text(b, color = if (e.isCurrent || e.isNew) TextPrimary else TextSecondary, fontSize = 15.sp, lineHeight = 22.sp)
                            }
                        }
                    }
                }
            }
        }
    }
}
