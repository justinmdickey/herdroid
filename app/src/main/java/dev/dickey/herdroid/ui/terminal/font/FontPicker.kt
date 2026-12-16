package dev.dickey.herdroid.ui.terminal.font

import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.RadioButton
import androidx.compose.material3.Slider
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateMapOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import dev.dickey.herdroid.LocalContainer
import dev.dickey.herdroid.data.TERM_FONT_MAX
import dev.dickey.herdroid.data.TERM_FONT_MIN
import dev.dickey.herdroid.ui.settings.OpenRow
import dev.dickey.herdroid.ui.settings.SettingsHeader
import dev.dickey.herdroid.ui.settings.SettingsSection
import dev.dickey.herdroid.ui.theme.AccentText
import dev.dickey.herdroid.ui.theme.Error
import dev.dickey.herdroid.ui.theme.Raised
import dev.dickey.herdroid.ui.theme.TextMuted
import dev.dickey.herdroid.ui.theme.TextPrimary
import dev.dickey.herdroid.ui.theme.TextSecondary
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext

/** What a row of the font list offers. */
enum class FontRowState { Selected, Usable, NeedsDownload, Downloading }

/** The state of one row: the chosen one, one that can be picked now, one to download first, or one being fetched. */
fun fontRowState(font: TerminalFont, selectedId: String, installed: Boolean, downloading: Boolean): FontRowState = when {
    downloading -> FontRowState.Downloading
    font.id == selectedId && installed -> FontRowState.Selected
    installed -> FontRowState.Usable
    else -> FontRowState.NeedsDownload
}

/** What the preview line shows: letters, ligature pairs, and Nerd Font icons (branch, home, folder, check). */
const val FONT_PREVIEW = "~/proj   main ✓     -> => != >= ==  0Oo 1lI"

/** Settings > Terminal font: a live preview, the font list (bundled, on demand, your own file) and the size. */
@Composable
fun TerminalFontScreen(onBack: () -> Unit) {
    val c = LocalContainer.current
    val context = LocalContext.current
    val scope = rememberCoroutineScope()
    val selectedId by c.settings.terminalFont.collectAsState(initial = FontCatalog.DEFAULT_ID)
    val sp by c.settings.terminalFontSp.collectAsState(initial = 12)
    val progress = remember { mutableStateMapOf<String, Float>() }
    var error by remember { mutableStateOf<String?>(null) }
    var revision by remember { mutableStateOf(0) }   // bumps when a file arrives or goes, to re-read what is installed
    val fonts = FontCatalog.all + listOfNotNull(FontCatalog.custom.takeIf { c.fonts.isInstalled(it) })
    val selected = FontCatalog.byId(selectedId)?.takeIf { c.fonts.isInstalled(it) } ?: FontCatalog.byId(FontCatalog.DEFAULT_ID)
    val previewFamily = remember(selected?.id, revision) { FontFamily(c.fonts.typeface(context, selected, dev.dickey.herdroid.ui.terminal.symbolsFamily(context))) }
    val picker = rememberLauncherForActivityResult(ActivityResultContracts.OpenDocument()) { uri ->
        if (uri != null) scope.launch {
            error = null
            runCatching { withContext(Dispatchers.IO) { context.contentResolver.openInputStream(uri)!!.use { c.fonts.importCustom(it) } } }
                .onSuccess { revision++; c.settings.setTerminalFont(FontCatalog.CUSTOM_ID) }
                .onFailure { error = it.message ?: "Could not use that file" }
        }
    }

    Column(Modifier.fillMaxSize()) {
        SettingsHeader("Terminal font", onBack)
        Column(Modifier.fillMaxSize().verticalScroll(rememberScrollState()).padding(bottom = 24.dp)) {
            Column(Modifier.padding(horizontal = 16.dp, vertical = 8.dp).fillMaxWidth().background(Raised, androidx.compose.foundation.shape.RoundedCornerShape(14.dp))) {
                Text(FONT_PREVIEW, fontFamily = previewFamily, fontSize = sp.sp, color = TextPrimary, modifier = Modifier.padding(14.dp))
            }
            Row(Modifier.padding(horizontal = 16.dp), verticalAlignment = Alignment.CenterVertically) {
                Text("Size", color = TextSecondary, fontSize = 14.sp, modifier = Modifier.padding(end = 12.dp))
                Slider(
                    value = sp.toFloat(), onValueChange = { v -> scope.launch { c.settings.setTerminalFontSp(v.toInt()) } },
                    valueRange = TERM_FONT_MIN.toFloat()..TERM_FONT_MAX.toFloat(), modifier = Modifier.weight(1f),
                    colors = dev.dickey.herdroid.ui.settings.herdroidSliderColors(),
                )
                Text("$sp sp", color = TextMuted, fontSize = 13.sp, modifier = Modifier.padding(start = 12.dp))
            }
            error?.let { Text(it, color = Error, fontSize = 13.sp, modifier = Modifier.padding(horizontal = 16.dp, vertical = 4.dp)) }
            SettingsSection("Fonts") {
                fonts.forEach { f ->
                    val installed = revision >= 0 && c.fonts.isInstalled(f)
                    val st = fontRowState(f, selectedId, installed, f.id in progress)
                    Row(
                        Modifier.fillMaxWidth().clickable(enabled = st != FontRowState.Downloading) {
                            error = null
                            if (installed) scope.launch { c.settings.setTerminalFont(f.id) }
                            else scope.launch {
                                progress[f.id] = 0f
                                runCatching { withContext(Dispatchers.IO) { c.fonts.download(f) { p -> progress[f.id] = p } } }
                                    .onSuccess { revision++; c.settings.setTerminalFont(f.id) }
                                    .onFailure { error = if (it is FontVerificationFailed) it.message else "Could not download ${f.name}: ${it.message ?: "no connection"}" }
                                progress.remove(f.id)
                            }
                        }.padding(horizontal = 16.dp, vertical = 10.dp),
                        verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(12.dp),
                    ) {
                        Column(Modifier.weight(1f)) {
                            Text(f.name, color = TextPrimary, fontSize = 16.sp)
                            Text(listOf(f.note, f.licence).filter { it.isNotBlank() }.joinToString(" · "), color = TextMuted, fontSize = 12.sp)
                        }
                        when (st) {
                            FontRowState.Selected, FontRowState.Usable -> RadioButton(st == FontRowState.Selected, onClick = null)
                            FontRowState.Downloading -> CircularProgressIndicator(progress = { progress[f.id] ?: 0f }, modifier = Modifier.size(22.dp), strokeWidth = 2.dp)
                            FontRowState.NeedsDownload -> Text("Download", color = AccentText, fontSize = 14.sp)
                        }
                    }
                }
                OpenRow("Import a font file…", onClick = { picker.launch(arrayOf("*/*")) })
            }
            Text(
                "Fonts are the Nerd Font builds, so prompts and agent tools can draw their icons. Downloads are checked against a known checksum and kept on this phone.",
                color = TextMuted, fontSize = 12.sp, modifier = Modifier.padding(horizontal = 16.dp, vertical = 12.dp),
            )
        }
    }
}
