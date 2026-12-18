package dev.dickey.herdroid.ui.machines

import androidx.activity.compose.BackHandler
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.OutlinedTextFieldDefaults
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.rotate
import dev.dickey.herdroid.ui.components.TextAction
import dev.dickey.herdroid.ui.settings.OutlinePillButton
import dev.dickey.herdroid.ui.theme.HerdroidIcons
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.role
import androidx.compose.ui.semantics.selected
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import dev.dickey.herdroid.LocalContainer
import dev.dickey.herdroid.backend.BackendKind
import dev.dickey.herdroid.backend.LinkLost
import dev.dickey.herdroid.conn.ServerScan
import dev.dickey.herdroid.conn.ServerScanner
import dev.dickey.herdroid.data.AuthMode
import dev.dickey.herdroid.data.Machine
import dev.dickey.herdroid.data.MachineInput
import dev.dickey.herdroid.data.MachineStore
import dev.dickey.herdroid.ssh.AuthFailed
import dev.dickey.herdroid.ssh.HostKeyChanged
import dev.dickey.herdroid.ssh.HostKeyUnknown
import dev.dickey.herdroid.ssh.Identity
import dev.dickey.herdroid.ssh.ImportedKey
import dev.dickey.herdroid.ssh.Reach
import dev.dickey.herdroid.ssh.Reachability
import dev.dickey.herdroid.ssh.SshTarget
import dev.dickey.herdroid.ui.rememberLocalNetworkAsker
import dev.dickey.herdroid.ui.settings.ActionRow
import dev.dickey.herdroid.ui.settings.ConfirmDialog
import dev.dickey.herdroid.ui.settings.InfoRow
import dev.dickey.herdroid.ui.settings.PillButton
import dev.dickey.herdroid.ui.settings.SettingsField
import dev.dickey.herdroid.ui.settings.SettingsHeader
import dev.dickey.herdroid.ui.settings.SettingsSection
import dev.dickey.herdroid.ui.settings.ToggleRow
import dev.dickey.herdroid.ui.theme.Accent
import dev.dickey.herdroid.ui.theme.AccentDim
import dev.dickey.herdroid.ui.theme.AccentText
import dev.dickey.herdroid.ui.theme.Error
import dev.dickey.herdroid.ui.theme.OnAccent
import dev.dickey.herdroid.ui.theme.Raised
import dev.dickey.herdroid.ui.theme.Success
import dev.dickey.herdroid.ui.theme.Surface
import dev.dickey.herdroid.ui.theme.TextMuted
import dev.dickey.herdroid.ui.theme.TextPrimary
import dev.dickey.herdroid.ui.theme.TextSecondary
import dev.dickey.herdroid.ui.theme.Track
import dev.dickey.herdroid.ui.theme.Warning
import kotlinx.coroutines.CompletableDeferred
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch

/** What step 2 is doing: probing a key, or waiting for the user to confirm one. */
sealed interface TrustState {
    data object Checking : TrustState
    /** [label] says whose key it is ("Jump host gate.example" or the machine's name). */
    data class Ask(val label: String, val fingerprint: String, val isJump: Boolean) : TrustState
    data class Failed(val message: String, val needsKey: Boolean) : TrustState
}

/** What step 3 is doing. */
sealed interface ScanState {
    data object Scanning : ScanState
    data class Done(val scan: ServerScan) : ScanState
    data class Failed(val message: String, val needsKey: Boolean) : ScanState
}

/**
 * Add or edit one machine, in three steps: Connect (where and how), Trust (the host's fingerprint, and the jump host's first when
 * there is one), Servers (what Herdr is there). Nothing is saved or sent past the host before its key is confirmed.
 */
@Composable
fun MachineEditScreen(machineId: String?, onBack: () -> Unit, onShowKey: () -> Unit) {
    val c = LocalContainer.current
    val context = androidx.compose.ui.platform.LocalContext.current
    val scope = rememberCoroutineScope()
    val existing = remember(machineId) { c.connections.machines.value.firstOrNull { it.id == machineId } }
    var form by rememberSaveable(stateSaver = WizardForm.Saver) {
        mutableStateOf(
            existing?.let {
                WizardForm(
                    it.name, it.host, it.username, if (it.port != 22) it.port.toString() else "", it.jump.orEmpty(), it.auth,
                    rememberPassword = it.rememberPassword, server = it.server,
                )
            } ?: WizardForm(),
        )
    }
    var step by rememberSaveable { mutableStateOf(0) }
    var more by rememberSaveable { mutableStateOf(existing?.jump != null) }
    var publicKey by remember { mutableStateOf("") }
    var reach by remember { mutableStateOf<Reach?>(null) }
    var trust by remember { mutableStateOf<TrustState>(TrustState.Checking) }
    var scan by remember { mutableStateOf<ScanState>(ScanState.Scanning) }
    var confirmDelete by remember { mutableStateOf(false) }
    var askRestart by remember { mutableStateOf(false) }
    /** The one line a finished restart left: a refusal's message, or "The core did not come back". */
    var restartNote by remember { mutableStateOf<String?>(null) }
    var saving by remember { mutableStateOf(false) }
    var runId by remember { mutableStateOf(0) }
    val answer = remember { arrayOfNulls<CompletableDeferred<Boolean>>(1) }
    // Keys confirmed in this run of the wizard; a saved machine's keys are reused while its address is unchanged.
    var jumpKey by remember { mutableStateOf<String?>(null) }
    var hostKey by remember { mutableStateOf<String?>(null) }

    LaunchedEffect(Unit) { publicKey = c.identity.publicKey() }
    val target = form.target()
    val jumpSpec = form.jumpSpec()
    LaunchedEffect(target, form.jump) {
        reach = null
        val t = target ?: return@LaunchedEffect
        if (form.jump.isNotBlank()) return@LaunchedEffect
        delay(600)
        reach = Reachability.check(t.first, t.second)
    }

    val hasSavedSecret = when (form.auth) {
        AuthMode.Password -> existing?.auth == AuthMode.Password && (existing.sealedPassword != null || !existing.rememberPassword)
        AuthMode.ImportedKey -> existing?.sealedKey != null
        AuthMode.Key -> false
    }
    val problem = form.connectProblem(hasSavedSecret)

    suspend fun credentials(): Pair<ByteArray?, String?> = when (form.auth) {
        AuthMode.Key -> c.identity.privateKey() to null
        AuthMode.ImportedKey -> ((ImportedKey.parse(form.keyText) as? ImportedKey.Ok)?.normalised ?: existing?.let { c.machines.importedKey(it) })?.toByteArray(Charsets.UTF_8) to null
        AuthMode.Password -> null to form.password.ifEmpty { existing?.let { c.machines.password(it) } }
    }

    suspend fun jumpTarget(): SshTarget? {
        val j = jumpSpec ?: return null
        val (k, pw) = credentials()
        return SshTarget(j.host, j.port, j.user, privateKey = k, password = pw, hostKey = jumpKey)
    }

    fun startTrust() {
        val myRun = ++runId
        step = 1; trust = TrustState.Checking
        val (h, p) = form.target() ?: return
        val moved = existing == null || existing.host != h || existing.port != p || existing.jump != jumpSpec?.text()
        jumpKey = if (existing != null && existing.jump == jumpSpec?.text()) existing.jumpHostKey else null
        hostKey = if (moved) null else existing?.hostKey
        scope.launch {
            suspend fun confirm(ask: TrustState.Ask): Boolean {
                val d = CompletableDeferred<Boolean>()
                answer[0] = d
                trust = ask
                return d.await()
            }
            try {
                if (jumpSpec != null && jumpKey == null) {
                    try { c.transport.probeHostKey(jumpSpec.host, jumpSpec.port) } catch (e: HostKeyUnknown) {
                        if (!confirm(TrustState.Ask("Jump host ${jumpSpec.host}", e.fingerprint, true))) { step = 0; return@launch }
                        jumpKey = e.hostKey
                    }
                    trust = TrustState.Checking
                }
                if (hostKey == null) {
                    try { c.transport.probeHostKey(h, p, via = jumpTarget()) } catch (e: HostKeyUnknown) {
                        if (!confirm(TrustState.Ask(form.name.trim().ifEmpty { h }, e.fingerprint, false))) { step = 0; return@launch }
                        hostKey = e.hostKey
                    }
                }
                if (myRun == runId) step = 2
            } catch (e: AuthFailed) {
                trust = TrustState.Failed(e.message ?: "Sign-in refused", true)
            } catch (e: LinkLost) {
                trust = TrustState.Failed("Can't reach $h" + (e.message?.takeIf { it.isNotBlank() }?.let { ": $it" } ?: ""), false)
            } catch (e: Exception) {
                trust = TrustState.Failed(e.message ?: "Failed", false)
            }
        }
    }

    fun startScan() {
        val (h, p) = form.target() ?: return
        scan = ScanState.Scanning
        scope.launch {
            try {
                val (k, pw) = credentials()
                val t = SshTarget(h, p, form.user.trim(), privateKey = k, password = pw, hostKey = hostKey, jump = jumpTarget())
                val session = c.transport.connect(t)
                try { scan = ScanState.Done(ServerScanner.scan(session)) } finally { session.close() }
            } catch (e: AuthFailed) {
                scan = ScanState.Failed(e.message ?: "Sign-in refused", true)
            } catch (e: HostKeyChanged) {
                scan = ScanState.Failed("The host now shows a different key. Nothing was sent.", false)
            } catch (e: HostKeyUnknown) {
                scan = ScanState.Failed("The host key is not trusted yet.", false)
            } catch (e: LinkLost) {
                scan = ScanState.Failed("Can't reach $h" + (e.message?.takeIf { it.isNotBlank() }?.let { ": $it" } ?: ""), false)
            } catch (e: Exception) {
                scan = ScanState.Failed(e.message ?: "Failed", false)
            }
        }
    }

    LaunchedEffect(step) { if (step == 2) startScan() }

    fun save() {
        val (h, p) = form.target() ?: return
        saving = true
        scope.launch {
            val m = (existing ?: Machine(MachineStore.newId(), form.name, h, p, form.user.trim())).copy(
                name = form.name.trim(), host = h, port = p, username = form.user.trim(), auth = form.auth, server = form.server,
                hostKey = hostKey, jump = jumpSpec?.text(), jumpHostKey = if (jumpSpec != null) jumpKey else null,
                rememberPassword = form.rememberPassword,
            )
            // A password that is not typed again is carried over (moved into memory when the user turned remembering off).
            val pw = when (form.auth) {
                AuthMode.Password -> form.password.ifEmpty { existing?.let { c.machines.password(it) } }
                else -> ""
            }
            val key = when (form.auth) {
                AuthMode.ImportedKey -> (ImportedKey.parse(form.keyText) as? ImportedKey.Ok)?.normalised
                else -> ""
            }
            c.machines.save(m, password = pw, key = key)
            // A stopped machine (sign-in refused, host key) only retries when asked: saving is that ask.
            c.connections.reconnect(m.id)
            onBack()
        }
    }

    val askLocalNetwork = rememberLocalNetworkAsker(context)
    // Machines a connected core knows that Herdroid does not have: only while adding, and filled in one tap each.
    val statuses = c.connections.status.collectAsState().value
    val savedMachines = c.connections.machines.collectAsState().value
    val suggestions = remember(existing, statuses, savedMachines) {
        if (existing != null) emptyList()
        else MachineSuggestions.of(savedMachines.associate { it.name to (statuses[it.id]?.knownMachines ?: emptyList()) }, savedMachines)
    }
    val back = {
        if (step > 0) { answer[0]?.complete(false); runId++; step -= 1 } else onBack()
    }
    BackHandler(enabled = step > 0) { back() }

    Column(Modifier.fillMaxSize()) {
        SettingsHeader(if (existing == null) "Add machine" else "Edit machine", back)
        StepBar(step)
        Column(Modifier.weight(1f).fillMaxWidth().verticalScroll(rememberScrollState()).padding(bottom = 24.dp)) {
            when (step) {
                0 -> {
                    ConnectStep(
                        form, { form = it }, more, { more = it }, publicKey, reach, problem, existing != null,
                        onCopyLine = { copyText(context, "authorized_keys line", WizardText.authorizedLine(publicKey)) },
                        hasSavedSecret = hasSavedSecret,
                        suggestions = suggestions, onPick = { form = MachineSuggestions.fill(it, form) },
                    )
                    if (existing != null) {
                        val st = machineId?.let { c.connections.status.collectAsState().value[it] }
                        MachineActions(existing, st, onRestart = { askRestart = true }, onDelete = { confirmDelete = true })
                        restartNote?.let { FieldNote(it, TextSecondary) }
                    }
                }
                1 -> TrustStep(trust, onTrust = { answer[0]?.complete(true) }, onCancel = { answer[0]?.complete(false) }, onRetry = { startTrust() }, onBack = { step = 0 })
                else -> ServersStep(
                    scan, form.server, { form = form.copy(server = it) }, saving, onSave = ::save, onRetry = { startScan() },
                    onBackToConnect = { step = 0 },
                    onCopyCommand = { copyText(context, "Authorize command", Identity.authorizeCommand(publicKey)) },
                    deviceKey = form.auth == AuthMode.Key,
                )
            }
        }
        if (step == 0) ConnectBar(
            problem = problem?.takeIf { form.name.isNotBlank() && form.host.isNotBlank() }, canCopy = form.auth == AuthMode.Key && publicKey.isNotEmpty(), canContinue = problem == null,
            onCopy = { copyText(context, "Authorize command", Identity.authorizeCommand(publicKey)) }, onContinue = { askLocalNetwork { startTrust() } },
        )
    }

    if (confirmDelete && existing != null) {
        ConfirmDialog("Delete ${existing.name}?", "Its saved sign-in and trusted host key go with it.", "Delete", onConfirm = { scope.launch { c.machines.remove(existing.id); onBack() } }, onDismiss = { confirmDelete = false })
    }

    if (askRestart && existing != null) {
        RestartConfirm(existing.name, onConfirm = {
            restartNote = null
            // The connection manager owns the restart: it runs in the app scope, past this screen.
            c.connections.restartCore(existing.id) { msg -> restartNote = msg }
        }, onDismiss = { askRestart = false })
    }
}

private fun copyText(context: android.content.Context, label: String, text: String) {
    (context.getSystemService(android.content.Context.CLIPBOARD_SERVICE) as android.content.ClipboardManager)
        .setPrimaryClip(android.content.ClipData.newPlainText(label, text))
}

/** "1 Connect  2 Trust  3 Servers": the current step in the accent, the finished ones marked. */
@Composable
fun StepBar(step: Int) {
    Row(Modifier.fillMaxWidth().padding(horizontal = 16.dp, vertical = 6.dp), verticalAlignment = Alignment.CenterVertically) {
        StepName.entries.forEachIndexed { i, n ->
            val on = i == step
            Box(
                Modifier.size(22.dp).clip(CircleShape).background(if (on) Accent else if (i < step) AccentDim else Track),
                contentAlignment = Alignment.Center,
            ) { Text(if (i < step) "✓" else "${i + 1}", color = if (on || i < step) OnAccent else TextMuted, fontSize = 12.sp, fontWeight = FontWeight.Medium) }
            Text(n.title, color = if (on) TextPrimary else TextMuted, fontSize = 13.sp, fontWeight = if (on) FontWeight.Medium else FontWeight.Normal, modifier = Modifier.padding(start = 6.dp, end = 14.dp))
        }
    }
}

/** Step 1: where the machine is and how to sign in. */
@Composable
fun ConnectStep(
    form: WizardForm, onForm: (WizardForm) -> Unit, more: Boolean, onMore: (Boolean) -> Unit, publicKey: String, reach: Reach?,
    problem: String?, editing: Boolean, onCopyLine: () -> Unit, hasSavedSecret: Boolean,
    suggestions: List<MachineSuggestion> = emptyList(), onPick: (MachineSuggestion) -> Unit = {},
) {
    Column(Modifier.padding(horizontal = 12.dp, vertical = 8.dp)) {
        SettingsField(form.name, { onForm(form.copy(name = it)) }, "Name", placeholder = "Workstation")
        Spacer(Modifier.height(10.dp))
        SettingsField(form.host, {
            val (u, h) = MachineInput.splitUserHost(it)
            onForm(if (u != null) form.copy(user = u, host = h) else form.copy(host = it))
        }, "Host", placeholder = "host or host:port", keyboard = KeyboardOptions(keyboardType = KeyboardType.Uri))
        MachineInput.hostError(form.host)?.let { FieldNote(it, Error) }
        if (MachineInput.looksSwapped(form.host, form.user)) FieldNote("Looks like host and user are swapped.", TextSecondary)
        ReachLine(form, reach)
        Spacer(Modifier.height(10.dp))
        SettingsField(form.user, { onForm(form.copy(user = it)) }, "User")
    }
    MoreOptionsRow(more) { onMore(!more) }
    if (more) {
        Column(Modifier.padding(horizontal = 12.dp, vertical = 10.dp)) {
            SettingsField(form.port, { onForm(form.copy(port = it.filter(Char::isDigit).take(5))) }, "Port", placeholder = "22", keyboard = KeyboardOptions(keyboardType = KeyboardType.Number))
            Spacer(Modifier.height(10.dp))
            SettingsField(form.jump, { onForm(form.copy(jump = it)) }, "Jump host", placeholder = "user@gateway or gateway:port", keyboard = KeyboardOptions(keyboardType = KeyboardType.Uri))
            FieldNote("Goes through this host first, with the same sign-in. Its key is confirmed in step 2.", TextSecondary)
        }
    }
    SeenMachinesSection(suggestions, onPick)
    SettingsSection("Sign in") {
        Row(Modifier.fillMaxWidth().padding(10.dp), horizontalArrangement = Arrangement.spacedBy(8.dp)) {
            Seg("Device key", form.auth == AuthMode.Key, Modifier.weight(1f)) { onForm(form.copy(auth = AuthMode.Key)) }
            Seg("Imported key", form.auth == AuthMode.ImportedKey, Modifier.weight(1f)) { onForm(form.copy(auth = AuthMode.ImportedKey)) }
            Seg("Password", form.auth == AuthMode.Password, Modifier.weight(1f)) { onForm(form.copy(auth = AuthMode.Password)) }
        }
    }
    when (form.auth) {
        AuthMode.Key -> DeviceKeyHelp(publicKey, onCopyLine)
        AuthMode.ImportedKey -> Column(Modifier.padding(horizontal = 12.dp, vertical = 10.dp)) {
            Text(WizardText.IMPORTED_KEY, color = TextSecondary, fontSize = 13.sp, lineHeight = 18.sp, modifier = Modifier.padding(horizontal = 4.dp, vertical = 4.dp))
            OutlinedTextField(
                value = form.keyText, onValueChange = { onForm(form.copy(keyText = it)) }, label = { Text("Private key") },
                placeholder = { Text(if (hasSavedSecret) "Saved. Paste to replace." else "-----BEGIN OPENSSH " + "PRIVATE KEY-----", color = TextMuted) },
                textStyle = androidx.compose.ui.text.TextStyle(fontFamily = FontFamily.Monospace, fontSize = 11.sp), minLines = 4, maxLines = 6,
                shape = RoundedCornerShape(10.dp), modifier = Modifier.fillMaxWidth(),
                keyboardOptions = dev.dickey.herdroid.ui.settings.exactKeyboard(),
                colors = OutlinedTextFieldDefaults.colors(focusedContainerColor = Surface, unfocusedContainerColor = Surface, unfocusedBorderColor = Track, focusedBorderColor = AccentText, focusedLabelColor = AccentText, cursorColor = AccentText),
            )
            if (form.keyText.isNotBlank()) when (val k = ImportedKey.parse(form.keyText)) {
                is ImportedKey.Ok -> FieldNote("${k.type} key recognised.", Success)
                ImportedKey.Encrypted -> FieldNote("Protected by a passphrase: not supported yet.", Error)
                ImportedKey.NotAKey -> FieldNote("That does not look like a private key.", Error)
            }
        }
        AuthMode.Password -> {
            Column(Modifier.padding(horizontal = 12.dp, vertical = 10.dp)) {
                SettingsField(form.password, { onForm(form.copy(password = it)) }, "Password", placeholder = if (hasSavedSecret) "Saved. Type to change." else null, secret = true)
            }
            SettingsSection("") {
                ToggleRow("Remember password", form.rememberPassword, second = if (form.rememberPassword) "Kept in the Keystore on this phone" else "Asked again after the app closes") { onForm(form.copy(rememberPassword = it)) }
            }
        }
    }
}

/** The machines a connected core knows that Herdroid does not have yet. One tap fills the form with the name and address; the key still has to be added there (the sign-in section below shows the line). */
@Composable
fun SeenMachinesSection(suggestions: List<MachineSuggestion>, onPick: (MachineSuggestion) -> Unit) {
    if (suggestions.isEmpty()) return
    suggestions.groupBy { it.source }.forEach { (source, list) ->
        SettingsSection("Seen by $source") {
            list.forEach { s -> ActionRow(s.name, s.target, onClick = { onPick(s) }) }
        }
    }
}

/** "More options" as a 48 dp text row right under User; the chevron turns when it is open. */
@Composable
private fun MoreOptionsRow(open: Boolean, onToggle: () -> Unit) {
    val rot by androidx.compose.animation.core.animateFloatAsState(if (open) 180f else 0f, label = "moreChevron")
    Row(
        Modifier.padding(horizontal = 12.dp).heightIn(min = 48.dp).clip(RoundedCornerShape(10.dp)).clickable(onClick = onToggle).padding(horizontal = 4.dp)
            .semantics { role = Role.Button },
        verticalAlignment = Alignment.CenterVertically,
    ) {
        Text(if (open) "Fewer options" else "More options", color = AccentText, fontSize = 14.sp, fontWeight = FontWeight.SemiBold)
        androidx.compose.material3.Icon(HerdroidIcons.ChevronDown, null, tint = AccentText, modifier = Modifier.padding(start = 4.dp).size(18.dp).rotate(rot))
    }
}

/** The bar pinned under step 1: "Copy command" (the device-key install line) and "Continue", side by side. [problem] is the one line why Continue waits. */
@Composable
fun ConnectBar(problem: String?, canCopy: Boolean, canContinue: Boolean, onCopy: () -> Unit, onContinue: () -> Unit) {
    Column(Modifier.fillMaxWidth().background(dev.dickey.herdroid.ui.theme.Background)) {
        Box(Modifier.fillMaxWidth().height(1.dp).background(dev.dickey.herdroid.ui.theme.Hairline))
        problem?.let { Text(it, color = TextSecondary, fontSize = 13.sp, modifier = Modifier.padding(start = 16.dp, end = 16.dp, top = 8.dp)) }
        Row(Modifier.fillMaxWidth().padding(horizontal = 12.dp, vertical = 8.dp), horizontalArrangement = Arrangement.spacedBy(8.dp)) {
            if (canCopy) Box(Modifier.weight(1f)) { OutlinePillButton("Copy command", onClick = onCopy) }
            Box(Modifier.weight(1f)) { PillButton("Continue", enabled = canContinue, onClick = onContinue) }
        }
    }
}

@Composable
private fun ReachLine(form: WizardForm, reach: Reach?) {
    if (form.target() == null) return
    val (color, text) = when {
        form.jump.isNotBlank() -> TextMuted to "Not checked: it is reached through the jump host"
        reach == null -> TextMuted to "Checking…"
        reach is Reach.Reachable -> Success to "Reachable"
        else -> Warning to (reach as Reach.Unreachable).why
    }
    Row(Modifier.padding(start = 4.dp, top = 6.dp), verticalAlignment = Alignment.CenterVertically) {
        Box(Modifier.size(8.dp).clip(CircleShape).background(color))
        Text(text, color = TextSecondary, fontSize = 13.sp, modifier = Modifier.padding(start = 8.dp))
    }
}

@Composable
private fun Seg(label: String, on: Boolean, modifier: Modifier, onClick: () -> Unit) {
    Box(
        modifier.heightIn(min = 44.dp).clip(RoundedCornerShape(10.dp)).background(if (on) Accent else Track).clickable(onClick = onClick)
            .semantics { role = Role.RadioButton; selected = on },
        contentAlignment = Alignment.Center,
    ) { Text(label, color = if (on) OnAccent else TextSecondary, fontSize = 13.sp, fontWeight = FontWeight.Medium, maxLines = 1) }
}

/** The device key, the line to copy and the plain instructions, including the Windows administrator path. */
@Composable
fun DeviceKeyHelp(publicKey: String, onCopyLine: () -> Unit) {
    var windows by androidx.compose.runtime.saveable.rememberSaveable { androidx.compose.runtime.mutableStateOf(false) }
    Column(Modifier.padding(horizontal = 12.dp, vertical = 10.dp)) {
        Text(WizardText.DEVICE_KEY, color = TextSecondary, fontSize = 13.sp, lineHeight = 18.sp, modifier = Modifier.padding(horizontal = 4.dp, vertical = 4.dp))
        Text(
            publicKey.ifEmpty { "…" }, color = TextPrimary, fontFamily = FontFamily.Monospace, fontSize = 11.sp, lineHeight = 16.sp,
            modifier = Modifier.fillMaxWidth().clip(RoundedCornerShape(12.dp)).background(Surface).padding(12.dp),
        )
        Row(Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically) {
            TextAction("Copy authorized_keys line", enabled = publicKey.isNotEmpty(), onClick = onCopyLine)
            Spacer(Modifier.weight(1f))
            TextAction("Using Windows?", color = TextSecondary) { windows = !windows }
        }
        if (windows) Text(WizardText.WINDOWS_ADMIN, color = TextSecondary, fontSize = 13.sp, lineHeight = 18.sp, modifier = Modifier.padding(horizontal = 4.dp, vertical = 4.dp))
    }
}

/** Step 2: confirm the fingerprint (the jump host's first, when there is one). */
@Composable
fun TrustStep(state: TrustState, onTrust: () -> Unit, onCancel: () -> Unit, onRetry: () -> Unit, onBack: () -> Unit) {
    Column(Modifier.padding(horizontal = 12.dp, vertical = 12.dp)) {
        when (state) {
            TrustState.Checking -> Text("Reading the host's key…", color = TextSecondary, fontSize = 14.sp, modifier = Modifier.padding(4.dp))
            is TrustState.Ask -> {
                Text("Trust ${state.label}?", color = TextPrimary, fontSize = 16.sp, fontWeight = FontWeight.Medium, modifier = Modifier.padding(4.dp))
                Text(
                    "This is the key it offered. Compare it with the one on the machine (ssh-keygen -lf /etc/ssh/ssh_host_ed25519_key.pub). Nothing is sent until you say yes.",
                    color = TextSecondary, fontSize = 13.sp, lineHeight = 18.sp, modifier = Modifier.padding(4.dp),
                )
                Text(
                    state.fingerprint, color = TextPrimary, fontFamily = FontFamily.Monospace, fontSize = 12.sp,
                    modifier = Modifier.fillMaxWidth().padding(vertical = 10.dp).clip(RoundedCornerShape(12.dp)).background(Surface).padding(14.dp),
                )
                PillButton("Trust and continue", onClick = onTrust)
                TextButton(onClick = onCancel, modifier = Modifier.fillMaxWidth()) { Text("Cancel", color = TextSecondary) }
            }
            is TrustState.Failed -> {
                Text(state.message, color = Error, fontSize = 14.sp, modifier = Modifier.padding(4.dp))
                PillButton("Try again", onClick = onRetry)
                TextButton(onClick = onBack, modifier = Modifier.fillMaxWidth()) { Text("Back", color = TextSecondary) }
            }
        }
    }
}

/** Step 3: what Herdr is on the machine, and which to use. */
@Composable
fun ServersStep(
    state: ScanState, server: BackendKind, onServer: (BackendKind) -> Unit, saving: Boolean, onSave: () -> Unit, onRetry: () -> Unit,
    onBackToConnect: () -> Unit, onCopyCommand: () -> Unit, deviceKey: Boolean,
) {
    when (state) {
        ScanState.Scanning -> Text("Looking for Herdr…", color = TextSecondary, fontSize = 14.sp, modifier = Modifier.padding(16.dp))
        is ScanState.Failed -> Column(Modifier.padding(horizontal = 12.dp, vertical = 12.dp)) {
            Text(state.message, color = Error, fontSize = 14.sp, modifier = Modifier.padding(4.dp))
            if (state.needsKey && deviceKey) {
                Text("The machine does not accept this phone's key yet. Copy the install command, run it on the machine, then try again.", color = TextSecondary, fontSize = 13.sp, lineHeight = 18.sp, modifier = Modifier.padding(4.dp))
                OutlinePillButton("Copy install command", onClick = onCopyCommand)
                Spacer(Modifier.height(4.dp))
            }
            PillButton("Try again", onClick = onRetry)
            TextButton(onClick = onBackToConnect, modifier = Modifier.fillMaxWidth()) { Text("Change sign-in", color = TextSecondary) }
            if (!state.needsKey) TextButton(onClick = onSave, modifier = Modifier.fillMaxWidth()) { Text("Save anyway", color = TextSecondary) }
        }
        is ScanState.Done -> {
            val scan = state.scan
            SettingsSection("Found") {
                InfoRow("herdr-core", scan.coreVersion?.let { "version $it" } ?: "not found")
                InfoRow("Herdr TUI", scan.tuiVersion?.let { "version $it" } ?: "not found")
            }
            if (scan.none) {
                Text("Neither answered. Install Herdr on the machine, or save it now and set it up later.", color = TextSecondary, fontSize = 13.sp, lineHeight = 18.sp, modifier = Modifier.padding(horizontal = 16.dp, vertical = 10.dp))
            }
            SettingsSection("Use") {
                scan.choices().forEach { k ->
                    val label = if (k == BackendKind.Auto) "Auto" + (scan.auto()?.let { " (${it.label})" } ?: "") else k.label
                    RadioRow(label, if (k == BackendKind.Auto) "Recommended: uses whatever answers" else null, server == k) { onServer(k) }
                }
            }
            Column(Modifier.padding(horizontal = 12.dp, vertical = 16.dp)) {
                PillButton(if (saving) "Saving…" else if (scan.none) "Save anyway" else "Save", enabled = !saving, onClick = onSave)
            }
        }
    }
}

@Composable
internal fun RadioRow(title: String, second: String?, selected: Boolean, onClick: () -> Unit) {
    Row(
        Modifier.fillMaxWidth().heightIn(min = 56.dp).clickable(onClick = onClick).semantics { role = Role.RadioButton; this.selected = selected }.padding(horizontal = 16.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        Column(Modifier.weight(1f).padding(vertical = 8.dp)) {
            Text(title, color = TextPrimary, fontSize = 15.sp)
            second?.let { Text(it, color = TextMuted, fontSize = 12.sp) }
        }
        Box(Modifier.size(20.dp).clip(CircleShape).background(if (selected) Accent else Track), contentAlignment = Alignment.Center) {
            if (selected) Box(Modifier.size(8.dp).clip(CircleShape).background(OnAccent))
        }
    }
}

@Composable
private fun FieldNote(text: String, color: androidx.compose.ui.graphics.Color) {
    Text(text, color = color, fontSize = 13.sp, modifier = Modifier.padding(start = 4.dp, top = 4.dp))
}

/** First contact: show the fingerprint and ask. Nothing is saved or sent before a yes. */
@Composable
fun TrustDialog(host: String, fingerprint: String, onTrust: () -> Unit, onCancel: () -> Unit) {
    AlertDialog(
        onDismissRequest = onCancel, containerColor = Raised,
        title = { Text("Trust $host?") },
        text = {
            Column {
                Text("This is the key the host offered. Compare it with the one on the machine (ssh-keygen -lf /etc/ssh/ssh_host_ed25519_key.pub).", color = TextSecondary, fontSize = 14.sp)
                Spacer(Modifier.height(12.dp))
                Text(fingerprint, color = TextPrimary, fontFamily = FontFamily.Monospace, fontSize = 12.sp)
            }
        },
        confirmButton = { TextButton(onClick = onTrust) { Text("Trust") } },
        dismissButton = { TextButton(onClick = onCancel) { Text("Cancel", color = TextSecondary) } },
    )
}

/** The host presented a different key than the one trusted. A hard stop: the only way on is to forget the old key on purpose. */
@Composable
fun KeyChangedDialog(host: String, fingerprint: String, onForget: () -> Unit, onCancel: () -> Unit) {
    AlertDialog(
        onDismissRequest = onCancel, containerColor = Raised,
        title = { Text("Host key changed", color = MaterialTheme.colorScheme.error) },
        text = {
            Column {
                Text("$host now shows a different key. Nothing was sent. This can mean a reinstall, or someone in between.", color = TextSecondary, fontSize = 14.sp)
                Spacer(Modifier.height(12.dp))
                Text(fingerprint, color = TextPrimary, fontFamily = FontFamily.Monospace, fontSize = 12.sp)
            }
        },
        confirmButton = { TextButton(onClick = onForget) { Text("Forget old key", color = MaterialTheme.colorScheme.error) } },
        dismissButton = { TextButton(onClick = onCancel) { Text("Stay disconnected") } },
    )
}
