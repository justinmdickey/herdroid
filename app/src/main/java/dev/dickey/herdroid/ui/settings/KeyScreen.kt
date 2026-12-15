package dev.dickey.herdroid.ui.settings

import android.content.ClipData
import android.content.ClipboardManager
import android.content.Context
import android.content.Intent
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import dev.dickey.herdroid.LocalContainer
import dev.dickey.herdroid.ssh.Identity
import dev.dickey.herdroid.ui.theme.Surface
import dev.dickey.herdroid.ui.theme.TextPrimary
import dev.dickey.herdroid.ui.theme.TextSecondary
import kotlinx.coroutines.launch

/** The phone's public key and the one line that authorizes it on a host. */
@Composable
fun KeyScreen(onBack: () -> Unit) {
    val c = LocalContainer.current
    val context = LocalContext.current
    val scope = rememberCoroutineScope()
    var pub by remember { mutableStateOf("") }
    var confirmNew by remember { mutableStateOf(false) }
    LaunchedEffect(Unit) { pub = c.identity.publicKey() }
    KeyContent(
        publicKey = pub, onBack = onBack,
        onCopyKey = { copy(context, "SSH public key", pub) },
        onShare = { share(context, pub) },
        onCopyCommand = { copy(context, "Authorize command", Identity.authorizeCommand(pub)) },
        onNew = { confirmNew = true },
    )
    if (confirmNew) {
        ConfirmDialog("Make a new key?", "Machines that trust the current key will refuse this phone until you authorize the new one.", "Make new key",
            onConfirm = { scope.launch { pub = c.identity.regenerate() } }, onDismiss = { confirmNew = false })
    }
}

@Composable
fun KeyContent(publicKey: String, onBack: () -> Unit, onCopyKey: () -> Unit, onShare: () -> Unit, onCopyCommand: () -> Unit, onNew: () -> Unit) {
    Column(Modifier.fillMaxSize()) {
        SettingsHeader("SSH key", onBack)
        Column(Modifier.fillMaxSize().verticalScroll(rememberScrollState()).padding(bottom = 24.dp)) {
            Column(Modifier.padding(horizontal = 12.dp, vertical = 12.dp)) {
                Text("Public key", color = TextSecondary, fontSize = 13.sp, modifier = Modifier.padding(start = 4.dp, bottom = 6.dp))
                Text(
                    publicKey.ifEmpty { "…" }, color = TextPrimary, fontFamily = FontFamily.Monospace, fontSize = 12.sp, lineHeight = 17.sp,
                    modifier = Modifier.fillMaxWidth().clip(RoundedCornerShape(12.dp)).background(Surface).padding(14.dp),
                )
                Spacer(Modifier.height(6.dp))
                Text("Run the copied command on the machine once, then add it here.", color = TextSecondary, fontSize = 13.sp, lineHeight = 18.sp, modifier = Modifier.padding(horizontal = 4.dp, vertical = 6.dp))
            }
            SettingsSection("Authorize") {
                ActionRow("Copy command", enabled = publicKey.isNotEmpty(), onClick = onCopyCommand)
                ActionRow("Copy key", enabled = publicKey.isNotEmpty(), onClick = onCopyKey)
                ActionRow("Share key", enabled = publicKey.isNotEmpty(), onClick = onShare)
            }
            SettingsSection("") { ActionRow("Make a new key", destructive = true, onClick = onNew) }
        }
    }
}

private fun copy(context: Context, label: String, text: String) {
    (context.getSystemService(Context.CLIPBOARD_SERVICE) as ClipboardManager).setPrimaryClip(ClipData.newPlainText(label, text))
}

private fun share(context: Context, text: String) {
    val send = Intent(Intent.ACTION_SEND).setType("text/plain").putExtra(Intent.EXTRA_TEXT, text)
    runCatching { context.startActivity(Intent.createChooser(send, null).addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)) }
}
