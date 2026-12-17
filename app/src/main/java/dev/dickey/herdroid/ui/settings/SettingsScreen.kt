package dev.dickey.herdroid.ui.settings

import android.content.Intent
import androidx.activity.compose.BackHandler
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.runtime.Composable
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.unit.dp
import androidx.core.net.toUri
import dev.dickey.herdroid.BuildConfig
import dev.dickey.herdroid.LocalContainer
import dev.dickey.herdroid.ui.rememberNotificationAsker
import dev.dickey.herdroid.ui.theme.ThemeMode
import dev.dickey.herdroid.ui.theme.ThemeState
import dev.dickey.herdroid.update.UpdateState
import kotlinx.coroutines.launch

/** Where the public source lives. */
const val SOURCE_URL = "https://github.com/justinmdickey/herdroid"

/** What the Settings root shows. Plain values, so the screenshot tests need no container. */
data class SettingsUi(
    val showAll: Boolean,
    val alerts: Boolean = true,
    val alertsDone: Boolean = false,
    val alertsDetails: Boolean = true,
    val terminalViewOnly: Boolean = false,
    val theme: ThemeMode,
    val version: String,
    val update: UpdateState,
    val terminalImages: Boolean = true,
    val chatView: Boolean = true,
    /** The saved machines (no demo) and whether each one alerts. */
    val alertMachines: List<MachineAlerts> = emptyList(),
    /** How the live terminal is coloured. */
    val terminalLook: dev.dickey.herdroid.ui.theme.TerminalLook = dev.dickey.herdroid.ui.theme.TerminalLook.APP,
    /** The live terminal's text size, so the preview shows what the person will see. */
    val terminalSizeSp: Int = dev.dickey.herdroid.data.TERM_FONT_DEFAULT,
)

/** One machine's alert switch. */
data class MachineAlerts(val id: String, val name: String, val on: Boolean)

class SettingsCallbacks(
    val onShowAll: (Boolean) -> Unit = {},
    val onAlerts: (Boolean) -> Unit = {},
    val onAlertsDone: (Boolean) -> Unit = {},
    val onAlertsDetails: (Boolean) -> Unit = {},
    val onTerminalViewOnly: (Boolean) -> Unit = {},
    val onTerminalLook: (dev.dickey.herdroid.ui.theme.TerminalLook) -> Unit = {},
    val onTerminalImages: (Boolean) -> Unit = {},
    val onChatView: (Boolean) -> Unit = {},
    val onMachineAlerts: (String, Boolean) -> Unit = { _, _ -> },
    val onAlertSound: () -> Unit = {},
    val onTestAlert: () -> Unit = {},
    val onBattery: () -> Unit = {},
    val onTheme: (ThemeMode) -> Unit = {},
    val onAccent: (Int) -> Unit = {},
    val onUpdateTap: () -> Unit = {},
    val onWhatsNew: () -> Unit = {},
    val onSource: () -> Unit = {},
    val onKey: () -> Unit = {},
    val onLicences: () -> Unit = {},
    val onVoice: () -> Unit = {},
    val onFonts: () -> Unit = {},
    val onDiagnostics: () -> Unit = {},
    val onQuickKeys: () -> Unit = {},
)

private enum class Page { Root, Licences, Voice, Fonts, WhatsNew, QuickKeys }

/** Settings, to the suite standard: Agents, Access, Appearance, About. Everything saves at once. */
@Composable
fun SettingsRoute(onShowKey: () -> Unit, onDiagnostics: () -> Unit = {}, onSubPage: (Boolean) -> Unit = {}) {
    val c = LocalContainer.current
    val context = LocalContext.current
    val scope = rememberCoroutineScope()
    var page by rememberSaveable { mutableStateOf(Page.Root) }
    BackHandler(enabled = page != Page.Root) { page = Page.Root }
    // A pushed page owns the whole screen: the shell hides its bottom bar meanwhile.
    androidx.compose.runtime.LaunchedEffect(page) { onSubPage(page != Page.Root) }
    androidx.compose.runtime.DisposableEffect(Unit) { onDispose { onSubPage(false) } }
    val showAll by c.settings.showAll.collectAsState(initial = false)
    val update by c.updates.state.collectAsState()
    val alerts by c.settings.alerts.collectAsState(initial = true)
    val alertsDone by c.settings.alertsDone.collectAsState(initial = false)
    val alertsDetails by c.settings.alertsDetails.collectAsState(initial = true)
    val viewOnly by c.settings.terminalViewOnly.collectAsState(initial = false)
    val images by c.settings.terminalImages.collectAsState(initial = true)
    val chat by c.settings.chatView.collectAsState(initial = true)
    val look by c.settings.terminalLook.collectAsState(initial = dev.dickey.herdroid.ui.theme.TerminalLook.APP)
    val fontSp by c.settings.terminalFontSp.collectAsState(initial = dev.dickey.herdroid.data.TERM_FONT_DEFAULT)
    val askNotifications = rememberNotificationAsker(context)
    val sendTest = rememberNotificationAsker(context) { may -> if (may) c.notifier.test() else android.widget.Toast.makeText(context, "Notifications are off for Herdroid", android.widget.Toast.LENGTH_SHORT).show() }
    val machines by c.connections.machines.collectAsState()
    val off by c.settings.alertsOffMachines.collectAsState(initial = emptySet())
    when (page) {
        Page.Licences -> LicencesScreen { page = Page.Root }
        Page.WhatsNew -> WhatsNewRoute(BuildConfig.VERSION_NAME, incomingNote(update)) { page = Page.Root }
        Page.Voice -> VoiceSettingsRoute { page = Page.Root }
        Page.Fonts -> dev.dickey.herdroid.ui.terminal.font.TerminalFontScreen { page = Page.Root }
        Page.QuickKeys -> QuickKeysRoute { page = Page.Root }
        Page.Root -> SettingsContent(
            SettingsUi(showAll, alerts, alertsDone, alertsDetails, viewOnly, ThemeState.mode, BuildConfig.VERSION_NAME, update, images, chatView = chat, alertMachines = machines.filter { !it.demo }.map { MachineAlerts(it.id, it.name, it.id !in off) }, terminalLook = look, terminalSizeSp = fontSp),
            SettingsCallbacks(
                onShowAll = { v -> scope.launch { c.settings.setShowAll(v) } },
                onAlerts = { v -> scope.launch { c.settings.setAlerts(v) }; if (v) askNotifications() },
                onAlertsDone = { v -> scope.launch { c.settings.setAlertsDone(v) } },
                onAlertsDetails = { v -> scope.launch { c.settings.setAlertsDetails(v) } },
                onTerminalViewOnly = { v -> scope.launch { c.settings.setTerminalViewOnly(v) } },
                onTerminalLook = { l -> scope.launch { c.settings.setTerminalLook(l) } },
                onTerminalImages = { v -> scope.launch { c.settings.setTerminalImages(v) } },
                onChatView = { v -> scope.launch { c.settings.setChatView(v) } },
                onMachineAlerts = { id, v -> scope.launch { c.settings.setMachineAlerts(id, v) } },
                onAlertSound = {
                    dev.dickey.herdroid.notify.AlertIds.channels(context)   // Android has no page for a channel that was never made
                    runCatching { context.startActivity(dev.dickey.herdroid.notify.AlertIds.soundSettings(context)) }
                },
                onTestAlert = sendTest,
                onBattery = { runCatching { context.startActivity(Intent(android.provider.Settings.ACTION_IGNORE_BATTERY_OPTIMIZATION_SETTINGS).addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)) } },
                onTheme = { m -> scope.launch { c.settings.saveTheme(m) } },
                onAccent = { a -> scope.launch { c.settings.saveAccent(a) } },
                onUpdateTap = { if (update is UpdateState.AwaitingConfirmation) c.updates.launchConfirm() else c.updates.onTap() },
                onWhatsNew = { page = Page.WhatsNew },
                onSource = { runCatching { context.startActivity(Intent(Intent.ACTION_VIEW, SOURCE_URL.toUri()).addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)) } },
                onKey = onShowKey,
                onLicences = { page = Page.Licences },
                onVoice = { page = Page.Voice },
                onFonts = { page = Page.Fonts },
                onDiagnostics = onDiagnostics,
                onQuickKeys = { page = Page.QuickKeys },
            ),
        )
    }
}

@Composable
fun SettingsContent(ui: SettingsUi, cb: SettingsCallbacks) {
    var pickingTheme by remember { mutableStateOf(false) }
    var pickingOpen by remember { mutableStateOf(false) }
    var pickingLook by remember { mutableStateOf(false) }
    Column(Modifier.fillMaxSize()) {
        SettingsHeader("Settings")
        Column(Modifier.fillMaxSize().verticalScroll(rememberScrollState()).padding(bottom = 24.dp)) {
            SettingsSection("Agents") {
                ToggleRow("Show finished terminals", ui.showAll, second = "Keep ended terminals in the list", onChange = cb.onShowAll)
                ToggleRow("Chat view", ui.chatView, second = "Show the conversation as chat when the agent's transcript can be read", onChange = cb.onChatView)
                ChoiceRow("Open terminals as", if (ui.terminalViewOnly) "View only" else "Take control", second = "Resizes the session on your other screens.", onClick = { pickingOpen = true })
            }
            SettingsSection("Terminal") {
                ChoiceRow("Terminal colours", ui.terminalLook.label, onClick = { pickingLook = true })
                OpenRow("Terminal font", onClick = cb.onFonts)
                OpenRow("Quick keys", onClick = cb.onQuickKeys)
                ToggleRow("Show images", ui.terminalImages, second = "Pictures a program draws, such as Claude Code. Images from before you opened the terminal do not show.", onChange = cb.onTerminalImages)
            }
            AlertSections(ui, cb)
            SettingsSection("Access") {
                OpenRow("SSH key", onClick = cb.onKey)
            }
            SettingsSection("Voice") {
                OpenRow("Voice input", onClick = cb.onVoice)
            }
            SettingsSection("Appearance") {
                ChoiceRow("Theme", ui.theme.label) { pickingTheme = true }
                AccentRow(cb.onAccent)
            }
            SettingsSection("About") {
                InfoRow("Version", ui.version)
                if (ui.update != UpdateState.Disabled) {
                    ActionRow(updateTitle(ui.update), updateSummary(ui.update), secondIsError = updateIsError(ui.update), enabled = updateEnabled(ui.update), onClick = cb.onUpdateTap)
                }
                OpenRow("What's new", onClick = cb.onWhatsNew)
                OpenRow("Diagnostics", onClick = cb.onDiagnostics)
                OpenRow("Source", onClick = cb.onSource)
                OpenRow("Licences", onClick = cb.onLicences)
            }
        }
    }
    if (pickingOpen) PickerDialog("Open terminals as", listOf(false, true), ui.terminalViewOnly, { if (it) "View only" else "Take control" }, cb.onTerminalViewOnly, { pickingOpen = false })
    if (pickingLook) TerminalLookPicker(ui.terminalLook, ui.terminalSizeSp, cb.onTerminalLook, { pickingLook = false })
    if (pickingTheme) PickerDialog("Theme", ThemeMode.entries, ui.theme, { it.label }, cb.onTheme, { pickingTheme = false })
}

/** The Alerts card, and under it a switch per machine. With one machine the Alerts switch says it all, unless that one is off. */
@Composable
internal fun AlertSections(ui: SettingsUi, cb: SettingsCallbacks) {
    SettingsSection("Alerts") {
        ToggleRow("Alerts", ui.alerts, second = "Notifies you when an agent is blocked.", onChange = cb.onAlerts)
        if (ui.alerts) {
            ToggleRow("Also when done", ui.alertsDone, onChange = cb.onAlertsDone)
            ToggleRow("Show details on lock screen", ui.alertsDetails, second = "Off: a locked phone only says an agent needs you.", onChange = cb.onAlertsDetails)
            OpenRow("Sound and vibration", onClick = cb.onAlertSound)
            OpenRow("Battery", onClick = cb.onBattery)
            ActionRow("Send test alert", onClick = cb.onTestAlert)
        }
    }
    if (ui.alerts && (ui.alertMachines.size > 1 || ui.alertMachines.any { !it.on })) SettingsSection("Alerts from") {
        ui.alertMachines.forEach { m -> ToggleRow(m.name, m.on) { cb.onMachineAlerts(m.id, it) } }
    }
}

/** The notes of an update that is waiting, from its GitHub release body; null when there is none or it has no bullets. */
private fun incomingNote(s: UpdateState): dev.dickey.herdroid.update.ReleaseNote? {
    val info = when (s) {
        is UpdateState.Available -> s.info
        is UpdateState.Downloading -> s.info
        is UpdateState.NeedsInstallPermission -> s.info
        is UpdateState.Installing -> s.info
        is UpdateState.AwaitingConfirmation -> s.info
        else -> return null
    }
    return dev.dickey.herdroid.update.ReleaseNotesParser.fromBody(info.version, info.notes)
}
