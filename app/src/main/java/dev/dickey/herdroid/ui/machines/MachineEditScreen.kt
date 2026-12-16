package dev.dickey.herdroid.ui.machines

import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import dev.dickey.herdroid.ui.rememberLocalNetworkAsker
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import dev.dickey.herdroid.LocalContainer
import dev.dickey.herdroid.backend.BackendKind
import dev.dickey.herdroid.backend.LinkLost
import dev.dickey.herdroid.data.AuthMode
import dev.dickey.herdroid.data.Machine
import dev.dickey.herdroid.data.MachineInput
import dev.dickey.herdroid.data.MachineStore
import dev.dickey.herdroid.ssh.HostKeyUnknown
import dev.dickey.herdroid.ui.settings.ActionRow
import dev.dickey.herdroid.ui.settings.ChoiceRow
import dev.dickey.herdroid.ui.settings.ConfirmDialog
import dev.dickey.herdroid.ui.settings.OpenRow
import dev.dickey.herdroid.ui.settings.PickerDialog
import dev.dickey.herdroid.ui.settings.PillButton
import dev.dickey.herdroid.ui.settings.SettingsField
import dev.dickey.herdroid.ui.settings.SettingsHeader
import dev.dickey.herdroid.ui.settings.SettingsSection
import dev.dickey.herdroid.ui.theme.Error
import dev.dickey.herdroid.ui.theme.Raised
import dev.dickey.herdroid.ui.theme.TextPrimary
import dev.dickey.herdroid.ui.theme.TextSecondary
import kotlinx.coroutines.launch

/** Add or edit one machine. A new or moved host is probed first and its fingerprint confirmed before anything is saved. */
@Composable
fun MachineEditScreen(machineId: String?, onBack: () -> Unit, onShowKey: () -> Unit) {
    val c = LocalContainer.current
    val scope = rememberCoroutineScope()
    val existing = remember(machineId) { c.connections.machines.value.firstOrNull { it.id == machineId } }
    var name by rememberSaveable { mutableStateOf(existing?.name.orEmpty()) }
    var host by rememberSaveable { mutableStateOf(existing?.let { if (it.port != 22) "${it.host}:${it.port}" else it.host }.orEmpty()) }
    var user by rememberSaveable { mutableStateOf(existing?.username.orEmpty()) }
    var auth by rememberSaveable { mutableStateOf(existing?.auth ?: AuthMode.Key) }
    // remember, not rememberSaveable: saved state would put the plaintext password in the instance-state bundle.
    var password by remember { mutableStateOf("") }
    var busy by remember { mutableStateOf(false) }
    var error by remember { mutableStateOf<String?>(null) }
    var server by rememberSaveable { mutableStateOf(existing?.server ?: BackendKind.Auto) }
    var pickServer by remember { mutableStateOf(false) }
    var pickAuth by remember { mutableStateOf(false) }
    var confirmDelete by remember { mutableStateOf(false) }
    var trust by remember { mutableStateOf<Pair<HostKeyUnknown, Machine>?>(null) }

    val parsed = MachineInput.parseHost(host)
    val canSave = name.isNotBlank() && user.isNotBlank() && parsed != null && !busy &&
        (auth == AuthMode.Key || password.isNotEmpty() || existing?.sealedPassword != null)

    fun commit(m: Machine) {
        scope.launch {
            c.machines.save(m, password = if (auth == AuthMode.Password && password.isNotEmpty()) password else if (auth == AuthMode.Key) "" else null)
            // A stopped machine (sign-in refused, host key) only retries when asked: saving is that ask.
            c.connections.reconnect(m.id)
            onBack()
        }
    }

    fun doSave() {
        val (h, p) = parsed ?: return
        val moved = existing == null || existing.host != h || existing.port != p
        val m = (existing ?: Machine(MachineStore.newId(), name, h, p, user.trim())).copy(
            name = name.trim(), host = h, port = p, username = user.trim(), auth = auth, server = server,
            hostKey = if (moved) null else existing?.hostKey,
        )
        busy = true; error = null
        scope.launch {
            if (m.hostKey != null) { commit(m); busy = false; return@launch }
            try {
                c.transport.probeHostKey(h, p)
            } catch (e: HostKeyUnknown) {
                trust = e to m
            } catch (e: LinkLost) {
                error = "Can't reach $h" + (e.message?.takeIf { it.isNotBlank() }?.let { ": $it" } ?: "")
            } catch (e: Exception) {
                error = e.message ?: "Failed"
            }
            busy = false
        }
    }

    val askLocalNetwork = rememberLocalNetworkAsker(androidx.compose.ui.platform.LocalContext.current)
    fun save() = askLocalNetwork { doSave() }

    Column(Modifier.fillMaxSize()) {
        SettingsHeader(if (existing == null) "Add machine" else "Edit machine", onBack)
        Column(Modifier.fillMaxSize().verticalScroll(rememberScrollState()).padding(bottom = 24.dp)) {
            Column(Modifier.padding(horizontal = 12.dp, vertical = 8.dp)) {
                SettingsField(name, { name = it; error = null }, "Name", placeholder = "Workstation")
                Spacer(Modifier.height(10.dp))
                SettingsField(host, {
                    val (u, h) = MachineInput.splitUserHost(it)
                    if (u != null) { user = u; host = h } else host = it
                    error = null
                }, "Host", placeholder = "host or host:port", keyboard = KeyboardOptions(keyboardType = KeyboardType.Uri))
                MachineInput.hostError(host)?.let { FieldNote(it, Error) }
                if (MachineInput.looksSwapped(host, user)) FieldNote("Looks like host and user are swapped.", TextSecondary)
                Spacer(Modifier.height(10.dp))
                SettingsField(user, { user = it; error = null }, "User")
            }
            SettingsSection("Sign in") {
                ChoiceRow("Method", if (auth == AuthMode.Key) "SSH key" else "Password") { pickAuth = true }
                if (auth == AuthMode.Key) OpenRow("Show SSH key", onClick = onShowKey)
            }
            SettingsSection("Server") {
                ChoiceRow("Herdr", if (server == BackendKind.Auto) "Auto-detect" else server.label) { pickServer = true }
            }
            if (auth == AuthMode.Password) {
                Column(Modifier.padding(horizontal = 12.dp, vertical = 10.dp)) {
                    SettingsField(password, { password = it }, "Password", placeholder = if (existing?.sealedPassword != null) "Saved. Type to change." else null, secret = true)
                }
            }
            Column(Modifier.padding(horizontal = 12.dp, vertical = 16.dp)) {
                error?.let { Text(it, color = Error, fontSize = 13.sp, modifier = Modifier.padding(bottom = 8.dp)) }
                PillButton(if (busy) "Checking…" else "Save", enabled = canSave, onClick = ::save)
            }
            if (existing != null) {
                SettingsSection("") { ActionRow("Delete machine", destructive = true) { confirmDelete = true } }
            }
        }
    }

    if (pickServer) PickerDialog("Herdr", BackendKind.entries, server, { if (it == BackendKind.Auto) "Auto-detect" else it.label }, { server = it }, { pickServer = false }, note = "Auto-detect uses whichever answers, and both when a machine runs herdr-core and the Herdr TUI.")
    if (pickAuth) PickerDialog("Method", AuthMode.entries, auth, { if (it == AuthMode.Key) "SSH key" else "Password" }, { auth = it }, { pickAuth = false })
    if (confirmDelete && existing != null) {
        ConfirmDialog("Delete ${existing.name}?", "Its saved sign-in and trusted host key go with it.", "Delete", onConfirm = { scope.launch { c.machines.remove(existing.id); onBack() } }, onDismiss = { confirmDelete = false })
    }
    trust?.let { (e, m) -> TrustDialog(m.host, e.fingerprint, onTrust = { trust = null; commit(m.copy(hostKey = e.hostKey)) }, onCancel = { trust = null }) }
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
