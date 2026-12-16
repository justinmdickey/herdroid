package dev.dickey.herdroid.ui.settings

import androidx.activity.compose.BackHandler
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import dev.dickey.herdroid.LocalContainer
import dev.dickey.herdroid.ui.theme.TextMuted
import dev.dickey.herdroid.voice.ConnectionResult
import dev.dickey.herdroid.voice.Transcriber
import dev.dickey.herdroid.voice.VoiceConfig
import dev.dickey.herdroid.voice.VoiceService
import kotlinx.coroutines.launch

/** What Save stores: the four plain fields together. The key has its own Save and Remove. */
data class VoiceDraft(val baseUrl: String, val model: String, val keywords: String, val language: String)

class VoiceCallbacks(
    val onService: (VoiceService) -> Unit = {},
    val onSave: (VoiceDraft) -> Unit = {},
    val onSaveKey: (String) -> Unit = {},
    val onRemoveKey: () -> Unit = {},
    /** Sends one second of silence with the SAVED settings and key; the answer is plain words. */
    val onTest: suspend () -> ConnectionResult = { ConnectionResult(true, "") },
)

/** Settings > Voice input: where dictation turns into text. The fields save together on Save; the key has its own Save and Remove. */
@Composable
fun VoiceSettingsRoute(onBack: () -> Unit) {
    val c = LocalContainer.current
    val scope = rememberCoroutineScope()
    BackHandler(onBack = onBack)
    val loaded by c.voice.config.collectAsState(initial = null)
    Column(Modifier.fillMaxSize()) {
        SettingsHeader("Voice input", onBack = onBack)
        // The fields keep their own text while typing, so wait for the saved values first.
        val cfg = loaded ?: return@Column
        VoiceSettingsContent(
            cfg,
            VoiceCallbacks(
                onService = { scope.launch { c.voice.setService(it) } },
                onSave = { d -> scope.launch { c.voice.setBaseUrl(d.baseUrl); c.voice.setModel(d.model); c.voice.setKeywords(d.keywords); c.voice.setLanguage(d.language) } },
                onSaveKey = { scope.launch { c.voice.saveKey(it) } },
                onRemoveKey = { scope.launch { c.voice.removeKey() } },
                onTest = { Transcriber(c.http).test(c.voice.current(), c.voice.key()) },
            ),
        )
    }
}

@Composable
fun VoiceSettingsContent(cfg: VoiceConfig, cb: VoiceCallbacks) {
    var picking by remember { mutableStateOf(false) }
    var url by remember { mutableStateOf(cfg.baseUrl) }
    var model by remember { mutableStateOf(cfg.model) }
    var words by remember { mutableStateOf(cfg.keywords) }
    var lang by remember { mutableStateOf(cfg.language) }
    var key by remember { mutableStateOf("") }
    var testing by remember { mutableStateOf(false) }
    var result by remember { mutableStateOf<ConnectionResult?>(null) }
    val scope = rememberCoroutineScope()
    val dirty = url.trim() != cfg.baseUrl || model.trim() != cfg.model || words.trim() != cfg.keywords || lang.trim() != cfg.language
    Column(Modifier.fillMaxSize().verticalScroll(rememberScrollState()).padding(bottom = 24.dp)) {
        SettingsSection("Service") {
            ChoiceRow(
                "Speech to text", cfg.service.label,
                second = if (cfg.service == VoiceService.OnDevice) "Android's own recogniser" else "An OpenAI-compatible /audio/transcriptions service you run",
                onClick = { picking = true },
            )
        }
        if (cfg.service == VoiceService.Custom) {
            SettingsSection("Custom service") {
                Column(Modifier.padding(horizontal = 16.dp, vertical = 4.dp), verticalArrangement = androidx.compose.foundation.layout.Arrangement.spacedBy(10.dp)) {
                    SettingsField(url, { url = it; result = null }, "Base URL", placeholder = "https://stt.example.com/v1", keyboard = exactKeyboard(KeyboardType.Uri))
                    SettingsField(model, { model = it; result = null }, "Model", placeholder = "whisper-1", keyboard = exactKeyboard())
                    SettingsField(words, { words = it }, "Keywords", placeholder = "Herdr, Claude, Kubernetes")
                    SettingsField(lang, { lang = it; result = null }, "Language", placeholder = "en (empty = automatic)", keyboard = exactKeyboard())
                    Text("Keywords are sent as the request's prompt so names are spelled right. Needs an https address.", color = TextMuted, fontSize = 13.sp, lineHeight = 18.sp)
                    PillButton("Save", enabled = dirty) { cb.onSave(VoiceDraft(url.trim(), model.trim(), words.trim(), lang.trim())); result = null }
                    if (dirty) Text("Not saved yet.", color = TextMuted, fontSize = 13.sp)
                }
            }
            SettingsSection("API key") {
                Column(Modifier.padding(horizontal = 16.dp, vertical = 4.dp), verticalArrangement = androidx.compose.foundation.layout.Arrangement.spacedBy(10.dp)) {
                    if (cfg.hasKey) Text("A key is saved on this phone, encrypted. It is sent only to the address above.", color = TextMuted, fontSize = 13.sp, lineHeight = 18.sp)
                    SettingsField(key, { key = it }, if (cfg.hasKey) "Replace key" else "Key", secret = true)
                    PillButton(if (cfg.hasKey) "Replace key" else "Save key", enabled = key.isNotBlank()) { cb.onSaveKey(key); key = "" }
                }
                if (cfg.hasKey) ActionRow("Remove key", destructive = true, onClick = cb.onRemoveKey)
            }
            SettingsSection("Test") {
                Column(Modifier.padding(horizontal = 16.dp, vertical = 4.dp), verticalArrangement = androidx.compose.foundation.layout.Arrangement.spacedBy(10.dp)) {
                    Text("Sends one second of silence with the saved address, model and key, and shows what the service answers.", color = TextMuted, fontSize = 13.sp, lineHeight = 18.sp)
                    PillButton(if (testing) "Testing..." else "Test connection", enabled = !dirty && !testing && cfg.customReady) {
                        testing = true; result = null
                        scope.launch { result = cb.onTest(); testing = false }
                    }
                    if (dirty) Text("Save first: the test uses what is saved.", color = TextMuted, fontSize = 13.sp)
                    result?.let { Text(it.message, color = if (it.ok) dev.dickey.herdroid.ui.theme.Success else dev.dickey.herdroid.ui.theme.Error, fontSize = 14.sp, lineHeight = 19.sp) }
                }
            }
        }
    }
    if (picking) PickerDialog("Speech to text", VoiceService.entries, cfg.service, { it.label }, cb.onService, { picking = false })
}
